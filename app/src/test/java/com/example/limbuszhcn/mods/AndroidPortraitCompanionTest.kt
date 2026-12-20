package com.example.limbuszhcn.mods

import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AndroidPortraitCompanionTest {
    @get:Rule val tmp=TemporaryFolder()
    private val art="abf695735187f92d5de4bcf9741e6248/8da6b5c621307ffe7665c62044ce9cac"
    private val sd="32e38d0a8afc93c2b87bfaf43475e293/ddd7685979ca65d8eaeea16878da858c"
    private val keys=setOf(art,sd)
    private fun fixture():Path {
        val zip=System.getenv("BYBUS_KURUMI_ANDROID")?.let(Path::of)
        assumeTrue("Original community Kurumi pack",zip!=null && Files.isRegularFile(zip))
        return requireNotNull(zip).also {
            assertEquals("9de080b08843388a63142b006916a053c04173a83e0d4309d7a841ebe8b6c975",ModStore.digest(it))
        }
    }
    private fun stock():Path {
        val root=System.getenv("BYBUS_KURUMI_ANDROID_GAME_ROOT")?.let(Path::of)
        assumeTrue("Installed stock Android resources",root!=null && keys.all{Files.isRegularFile(root.resolve("$it/__data"))})
        return requireNotNull(root)
    }
    private fun stageOriginal(from:Path,to:Path,key:String):Path = to.resolve("$key/__data").also {
        Files.createDirectories(it.parent);Files.copy(from.resolve("$key/__data"),it)
    }
    private fun prior(store:ModStore):ModStore.Package {
        val b=ByteArrayOutputStream()
        ZipOutputStream(b).use { z ->
            z.putNextEntry(ZipEntry("Localize/jp/JP_guard.json"))
            z.write("""{"dataList":[{"id":"old","content":"untouched"}]}""".toByteArray());z.closeEntry()
        }
        return store.import(b.toByteArray().inputStream(),"previous.zip").item.also{store.select(it.id,true)}
    }
    private fun q(zip:Path,path:String,branch:String):ByteArray = ZipFile(zip.toFile()).use { z ->
        val e=z.entries().asSequence().single{it.name.endsWith("/$branch/$path/__data")}
        z.getInputStream(e).use{it.readBytes()}
    }
    @Test fun realKurumiRetainsBothOriginalArtistCabsAndRollsBackAsAUnit() {
        val zip=fixture();val game=stock();val work=tmp.newFolder().toPath()
        val cache=work.resolve("game/files/UnityCache/Shared")
        val originals=keys.associateWith{stageOriginal(game,cache,it)}
        val sourceHash=originals.mapValues{ModStore.digest(it.value)}
        val store=ModStore(work.resolve("mods"));val old=prior(store);val activation=ModActivation(store,false)
        val roots=mapOf("installed-511" to cache)
        activation.prepare(roots,"511");val active=store.root.resolve("active.json");val before=Files.readAllBytes(active)
        val p=Files.newInputStream(zip).use{store.import(it,zip.fileName.toString()).item}
        assertEquals(2,p.assets.size);assertEquals(setOf(ModStore.Kind.APPEARANCE),p.kinds)
        assertFalse(p.enabled);assertArrayEquals(before,Files.readAllBytes(active))
        val expected=keys.associateWith{ModStore.sha256(q(zip,it,"patched"))}
        assertEquals(expected.values.toSet(),p.assets.map{it.sha256}.toSet())
        for(a in p.assets)assertEquals(a.sha256,ModStore.digest(store.assetPath(p,a)))
        val prepare=activation.prepareCandidate(p,roots,"511")
        assertEquals(2,prepare.files);assertArrayEquals(before,Files.readAllBytes(active))
        val generation=store.root.resolve("generations").resolve(requireNotNull(prepare.generation))
        val rows=ModStore.readObject(generation.resolve("generation.json")).getJSONArray("resources")
        assertEquals(2,rows.length())
        for(i in 0 until rows.length()) {
            val row=rows.getJSONObject(i);val source=Path.of(row.getString("source"))
            val key=originals.entries.single{it.value==source}.key
            assertEquals(key==art,row.getBoolean("portraitCompanion"))
            assertEquals(expected.getValue(key),ModStore.digest(generation.resolve(row.getString("file"))))
            val deps=row.getJSONArray("appearanceDependencies");assertEquals(1,deps.length())
            val other=originals.getValue(keys.single{it!=key})
            assertEquals(other,Path.of(deps.getJSONObject(0).getString("source")))
        }
        store.select(p.id,true);activation.prepare(roots,"511")
        val runtime=requireNotNull(ModRuntime.open(store.root))
        fun request(key:String)=originals.getValue(key).toString().replace('\\','/')
        for(key in keys)assertEquals(expected.getValue(key),ModStore.digest(Path.of(requireNotNull(runtime.appearanceRead(request(key))))))
        assertEquals(sourceHash,originals.mapValues{ModStore.digest(it.value)})
        Files.write(originals.getValue(art),byteArrayOf(0)) // fixture-local only
        for(key in keys)assertNull(runtime.appearanceRead(request(key)))
        assertTrue(activation.prepareForLaunch(roots,"511"))
        assertFalse(ModRuntime.open(store.root)?.hasAppearances==true)
        assertTrue(store.list().single{it.id==old.id}.enabled)
        assertTrue(store.list().single{it.id==p.id}.enabled) // preserve the saved selection for repair
    }
    @Test fun missingEitherStockMemberCannotPublishTheOtherCab() {
        val zip=fixture();val game=stock()
        for(missing in keys) {
            val work=tmp.newFolder().toPath();val cache=work.resolve("game/files/UnityCache/Shared")
            stageOriginal(game,cache,keys.single{it!=missing})
            val roots=mapOf("installed-511" to cache);val store=ModStore(work.resolve("mods"));val previous=prior(store)
            val activation=ModActivation(store,false);activation.prepare(roots,"511")
            val active=store.root.resolve("active.json");val before=Files.readAllBytes(active)
            val p=Files.newInputStream(zip).use{store.import(it,zip.fileName.toString()).item}
            val e=assertThrows(ModActivation.Blocked::class.java){activation.prepareCandidate(p,roots,"511")}
            assertEquals(ModActivation.Category.UNVERIFIED_TARGET,e.category)
            assertEquals(setOf(p.id),e.unavailable); assertArrayEquals(before,Files.readAllBytes(active))
            assertEquals(listOf(previous.id),store.list().filter{it.enabled}.map{it.id})
        }
    }
    @Test fun appendingANonArtSerializedChangeCannotUseTheCompanionQualifier() {
        val zip=fixture();val out=tmp.newFolder().toPath()
        val original=Files.write(out.resolve("old.bundle"),q(zip,art,"original"))
        val catalog=UnityArchive.read(q(zip,art,"patched"))
        val i=catalog.entries.indexOfFirst{it.name.startsWith("CAB-")&&!it.name.endsWith(".resS")}
        assertTrue(i>=0);val entry=catalog.entries[i];val bytes=entry.bytes.copyOf()
        val serialized=UnityArchive.Serialized(bytes);val renderer=serialized.objects.first{it.classId==199}
        bytes[renderer.start]=(bytes[renderer.start].toInt() xor 1).toByte() // synthetic, not installed
        val entries=catalog.entries.toMutableList();entries[i]=entry.copy(bytes=bytes)
        val damaged=Files.write(out.resolve("bad.bundle"),UnityArchive.write(catalog.copy(entries=entries)))
        val error=assertThrows(IllegalStateException::class.java){AndroidAppearance.inspect(original,damaged,art.substringBefore('/'))}
        assertTrue(error.message.orEmpty().contains("非贴图/材质修改"))
    }
}
