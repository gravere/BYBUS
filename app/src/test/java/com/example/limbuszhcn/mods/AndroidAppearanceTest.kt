package com.example.limbuszhcn.mods

import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import java.util.zip.ZipFile
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class AndroidAppearanceTest {
    @get:Rule val tmp=TemporaryFolder()
    @Test fun anAppearanceMustBeBoundToOneExactCacheVersionAndDigest() {
        val key="10615/"+"a".repeat(32)+"/"+"b".repeat(32)+"/"+"c".repeat(64)
        assertEquals("10615",AndroidAppearance.parse(key).first())
        for(invalid in listOf(key.dropLast(1),key.replace("10615","0"),"../$key",key.replace('/','\\'))) {
            assertThrows(IllegalArgumentException::class.java){AndroidAppearance.parse(invalid)}
        }
    }
    @Test fun retainedAndroidPrefabRoundTripAndRefusalOnSourceChange() {
        val originalZip=System.getenv("BYBUS_ANDROID_APPEARANCE")?.let(::File)
        Assume.assumeTrue(originalZip?.isFile==true)
        val zip=requireNotNull(originalZip)
        val root=tmp.newFolder().toPath()
        val files=root.resolve("files")
        val store=ModStore(root.resolve("mods"))
        val (source,patched)=ZipFile(zip).use { z ->
            val entries=z.entries().asSequence().toList()
            fun unpack(folder:String):java.nio.file.Path {
                val e=entries.single{it.name.contains("/$folder/")&&it.name.endsWith("/__data")}
                val dest=(if(folder=="original")files.resolve("UnityCache/Shared") else root.resolve("patch"))
                    .resolve(ModStore.safePath(e.name.substringAfter("/$folder/")))
                Files.createDirectories(dest.parent)
                z.getInputStream(e).use{Files.copy(it,dest)}
                return dest
            }
            unpack("original") to unpack("patched")
        }
        val cache=source.parent.parent.fileName.toString()
        val unit=AndroidAppearance.qualify(source,patched,cache)
        val digest=ModStore.digest(patched)
        val imported=zip.inputStream().use{store.import(it,"appearance.zip").item}
        val row=imported.assets.single()
        assertEquals(ModStore.Kind.APPEARANCE,row.kind)
        assertEquals(unit,AndroidAppearance.parse(row.target).first())
        assertEquals(digest,row.sha256)
        store.select(imported.id,true)
        val roots=mapOf("game" to files)
        val loader=ModActivation(store)
        val first=loader.prepare(roots,"509")
        assertEquals(first.generation,loader.prepare(roots,"509").generation)
        val live=requireNotNull(ModRuntime.open(store.root))
        val path=source.toString().replace('\\','/')
        val resolved=requireNotNull(live.appearanceRead(path))
        assertEquals(resolved,live.resolve(path,"bundle"))
        assertEquals(digest,ModStore.digest(Paths.get(resolved)))
        assertNull(live.appearanceRead(path.replace("/files/","/other/files/")))
        assertNull(live.resolve(path.replace("/files/","/other/files/"),"bundle"))
        val saved=root.resolve("export.zip")
        Files.newOutputStream(saved).use{store.export(imported.id,it)}
        val copied=Files.newInputStream(saved).use{ModStore(root.resolve("again")).import(it,"export.zip").item}
        assertEquals(imported.id,copied.id)
        Files.write(source,byteArrayOf(0))
        assertNull(live.appearanceRead(path))
        assertFalse(loader.prepareForLaunch(roots,"509"))
        assertNull(ModRuntime.open(store.root))
    }
}
