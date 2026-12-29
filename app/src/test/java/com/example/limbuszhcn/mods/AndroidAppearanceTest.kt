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
    @Test fun localBoundsNamesAreEquivalentButTypeAndDependencyChangesAreNot() {
        fun encoded(local:String?,ref:Long=42,index:Int=1,dependency:Int=3):ByteArray {
            val data=java.nio.ByteBuffer.allocate(160).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            data.putInt(213).position(23)
            val pool=local?.let { (it+"\u0000").toByteArray() } ?: byteArrayOf()
            data.putInt(1).putInt(pool.size)
            data.putInt(1).putInt(if(local==null) Int.MIN_VALUE else 0).putInt(Int.MIN_VALUE+427)
            data.putInt(24).putInt(index).putInt(0).putLong(ref)
            data.put(pool).putInt(1).putInt(dependency)
            return data.array().copyOf(data.position())
        }
        val stock=encoded(null)
        assertTrue(AndroidVisualPair.sameArtType(stock,encoded("AABB")))
        for (other in listOf(encoded("AAAB"),encoded("AABB",ref=43),
                encoded("AABB",index=0),encoded("AABB",dependency=4))) {
            assertFalse(AndroidVisualPair.sameArtType(stock,other))
        }
    }

    @Test fun particleChildrenMayOnlyAppendLocalReferencesAndCannotRescaleTheirParent() {
        fun matrix(vararg ids:Long,scale:Int=1,file:Int=0):ByteArray {
            val data=java.nio.ByteBuffer.allocate(16+12*ids.size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            data.putInt(scale).putInt(ids.size)
            ids.forEach { data.putInt(file).putLong(it) }
            return data.putLong(99).array()
        }
        val old=matrix(7,8)
        fun append(next:ByteArray)=AndroidVisualPair.appendedChildren(old,4 until old.size-8,next,4 until next.size-8)
        assertEquals(listOf(9L),append(matrix(7,8,9)))
        for (invalid in listOf(matrix(7,8,9,scale=2),matrix(8,7,9),matrix(7,8,8),matrix(7,8,9,file=1),
                matrix(7,8),matrix(7,8,9).also { it[it.lastIndex]=1 })) {
            assertThrows(IllegalArgumentException::class.java) { append(invalid) }
        }
    }

    @Test fun androidAppearanceWithParticleChildrenKeepsItsOriginalBundle() {
        val file=System.getenv("BYBUS_ANDROID_PARTICLE_ARCHIVE")?.let(::File)
        Assume.assumeTrue(file?.isFile==true)
        val archive=requireNotNull(file)
        val root=tmp.newFolder().toPath()
        val files=root.resolve("files")
        val cache=files.resolve("UnityCache/Shared")
        val store=ModStore(root.resolve("mods"))
        val item=archive.inputStream().use { store.import(it,archive.name).item }
        val visuals=item.assets.filter{it.kind==ModStore.Kind.APPEARANCE}
        assertTrue(item.assets.none{it.kind==ModStore.Kind.BUNDLE})
        // Legacy packs hold four individual portraits. The current Android
        // importer retains the complete second CAB instead, including its
        // references and the full original particle graph.
        val separateArt=visuals.size==2
        if(separateArt)assertEquals(2,item.assets.size) else {
            assertEquals(1,visuals.size)
            assertEquals(4,item.assets.count {it.kind==ModStore.Kind.PORTRAIT})
        }
        val requests=ZipFile(archive).use { zip -> visuals.mapIndexed { index,visual ->
            val (id,group,version)=AndroidAppearance.parse(visual.target)
            assertEquals("10110",id)
            val original=cache.resolve(group).resolve(version).resolve("__data")
            Files.createDirectories(original.parent)
            val source=zip.entries().asSequence().single { it.name.endsWith("/original/$group/$version/__data") }
            zip.getInputStream(source).use { Files.copy(it,original) }
            val patched=zip.entries().asSequence().single { it.name.endsWith("/patched/$group/$version/__data") }
            val author=root.resolve("author-$index")
            val copy=zip.getInputStream(patched).use { Files.copy(it,author) }
            assertEquals(visual.bytes,copy)
            assertEquals(visual.sha256,ModStore.digest(author))
            assertEquals(visual.sha256,ModStore.digest(store.assetPath(item,visual)))
            original to visual.sha256
        }}
        store.select(item.id,true)
        val runtime=ModActivation(store)
        val roots=mapOf("game" to files)
        runtime.prepare(roots,"511")
        val state=ModLiveGeneration(store.root).refresh()
        val off=ModLiveGeneration.Selection("off",null,true)
        val live=ModReadRoutes(off,false)
        assertEquals(visuals.size,requireNotNull(state.runtime).appearanceCount)
        repeat(2) {
            live.publish(state)
            for((original,sha) in requests){
                val path=original.toString().replace('\\','/')
                assertEquals(sha,ModStore.digest(Paths.get(requireNotNull(live.appearance(path)))))
            }
            live.publish(off)
            for((original,_) in requests)assertNull(live.appearance(original.toString().replace('\\','/')))
        }
        Files.write(requests.first().first,byteArrayOf(0))
        live.publish(state)
        for((original,_) in requests)assertNull(live.appearance(original.toString().replace('\\','/')))
        assertFalse(runtime.prepareForLaunch(roots,"511"))
        assertNull(ModRuntime.open(store.root))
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
