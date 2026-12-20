package com.example.limbuszhcn.mods

import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AndroidRetainedVisualGraphTest {
    @get:Rule val tmp=TemporaryFolder()

    @Test fun realAndroidControllerKeepsTheEntireGraphAndRequiresItsStockDependency() {
        val zip=System.getenv("BYBUS_ANDROID_CONTROLLER_PACK")?.let(Path::of)
        val originals=System.getenv("BYBUS_ANDROID_CONTROLLER_GAME_ROOT")?.let(Path::of)
        assumeTrue(zip!=null && Files.isRegularFile(zip) && originals!=null && Files.isDirectory(originals))
        val fixture=requireNotNull(zip)
        val source=requireNotNull(originals)
        assertEquals("88959b70c5589598c56eaaab17c06a6caa676500b66c4a18fdc757bd54cb4793",ModStore.digest(fixture))
        // The input's replacement path omits the cache-id layer. Its unique
        // sibling rollback provides both the path identity and complete source.
        val root=tmp.newFolder().toPath()
        val files=root.resolve("files")
        val cache=files.resolve("UnityCache/Shared")
        fun copy(key:String):Path {
            val output=cache.resolve(key)
            Files.createDirectories(output.parent)
            Files.copy(source.resolve(key),output)
            return output
        }
        val base=copy("1fd7995030d669e5cc6ab5630a0d2574/0790354157899984e38c11df2186d822/__data")
        val stock="b7422ce97c4fcb0cb986c55cc49505fb1149e7e96ad2029bff161464d2c35c93"
        assertEquals(stock,ModStore.digest(base))
        val store=ModStore(root.resolve("mods"))
        val candidate=Files.newInputStream(fixture).use { store.import(it,fixture.fileName.toString()).item }
        val asset=candidate.assets.single()
        assertEquals(ModStore.Kind.APPEARANCE,asset.kind)
        assertTrue(asset.target.startsWith("10117/1fd7995030d669e5cc6ab5630a0d2574/0790354157899984e38c11df2186d822/"))
        assertEquals("c6004df7f99799ffbe26f6fc5d2b24567c2d822d6f12378ea80fe74ea85358cb",asset.sha256)
        RandomAccessFile(store.assetPath(candidate,asset).toFile(),"r").use {
            val file=UnityArchive.Source(it)
            assertEquals(4559,file.objects.size)
            assertEquals("CAB-c53558050cb4b4313fc2325bfc8fdad0",file.cabName)
        }

        val activation=ModActivation(store,false)
        val roots=mapOf("game" to files)
        val missing=assertThrows(ModActivation.Blocked::class.java){ activation.prepareCandidate(candidate,roots,"511") }
        assertTrue(missing.message.orEmpty().contains("依赖"))
        assertFalse(Files.exists(store.root.resolve("active.json")))
        assertFalse(store.list().single().enabled)

        val official=copy("bb7922b2da6f79f99800cab305f9a032/2882ec4abd5ce57bd64ce6278dbcff50/__data")
        assertEquals("6c1a2f716571d82ad2ce7c5e64d1504afa53cee9c012d6ebf0018910a6789a57",ModStore.digest(official))
        store.select(candidate.id,true)
        val first=activation.prepare(roots,"511")
        val generation=store.root.resolve("generations").resolve(requireNotNull(first.generation))
        val row=ModStore.readObject(generation.resolve("generation.json")).getJSONArray("resources").getJSONObject(0)
        assertTrue(row.getBoolean("sceneRestart"))
        assertEquals("10117",row.getString("appearanceUnit"))
        assertEquals(1,row.getJSONArray("appearanceDependencies").length())
        assertEquals(asset.sha256,ModStore.digest(generation.resolve(row.getString("file"))))
        val live=requireNotNull(ModRuntime.open(store.root))
        val key=base.toString().replace('\\','/')
        assertEquals(asset.sha256,ModStore.digest(Path.of(requireNotNull(live.appearanceRead(key)))))
        assertEquals(first.generation,activation.prepare(roots,"511").generation)

        // A second cache path with the same CAB cannot satisfy a unique lookup.
        val duplicate=official.parent.parent.resolve("a".repeat(32)).resolve("__data")
        Files.createDirectories(duplicate.parent)
        Files.copy(official,duplicate)
        val inv=mutableListOf(base,official,duplicate)
        val graph=AndroidAppearance.inspect(base,store.assetPath(candidate,asset),base.parent.parent.fileName.toString())
        assertEquals(2,graph.dependencies.size)
        assertThrows(IllegalArgumentException::class.java) {
            AndroidRetainedVisualGraph.installedDependencies(base,graph.dependencies,inv)
        }
        Files.delete(duplicate)
        Files.write(official,byteArrayOf(0))
        assertNull(live.appearanceRead(key))
        activation.prepareForLaunch(roots,"511")
        assertFalse(ModRuntime.open(store.root)?.hasAppearances==true)
        assertEquals(stock,ModStore.digest(base))
        assertEquals(asset.sha256,ModStore.digest(store.assetPath(candidate,asset)))
    }
}
