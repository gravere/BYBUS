package com.example.limbuszhcn.mods

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** End-to-end generation tests are JVM-only and never mount or start the game. */
class ModStreamingActivationTest {
    @get:Rule val tmp=TemporaryFolder()
    private val local get()=tmp.root.toPath()
    private var target="de76ce7d7730494ea8a8e1d0fa7ce747"
    private val cache="56fa6a86fb5194e55948325f410fea8c"
    private val root get()=Files.createDirectories(local.resolve("game/files/UnityCache/Shared"))
    private val original get()=Files.createDirectories(root.resolve(cache).resolve(target)).resolve("__data")
    private val roots get()=mapOf("shared" to root)
    private fun data(text:String)=text.toByteArray(Charsets.UTF_8)
    private fun archive(store:ModStore,bundle:Path):ModStore.Package {
        val manifest=JSONObject().put("schema",1).put("name","Streaming fixture").put("assets",JSONArray().put(
            JSONObject().put("kind","BUNDLE").put("file","bundle.bin").put("target",target)))
        val zip=local.resolve("test-payload.zip")
        ZipOutputStream(Files.newOutputStream(zip).buffered()).use { stream ->
            stream.putNextEntry(ZipEntry("bybus-mod.json"));stream.write(data(manifest.toString()));stream.closeEntry()
            stream.putNextEntry(ZipEntry("bundle.bin"));Files.copy(bundle,stream);stream.closeEntry()
        }
        return store.import(Files.newInputStream(zip),"test-payload.zip").item
    }
    private fun rendered(store:ModStore):Path=Path.of(requireNotNull(ModRuntime.open(store.root)?.resolveCacheRead(
        original.toString().replace('\\','/'))))
    private fun assertNoPending(store:ModStore){
        val generation=store.root.resolve("generations")
        if(Files.exists(generation))Files.list(generation).use { paths ->
            assertFalse(paths.anyMatch { it.fileName.toString().startsWith("pending-") })
        }
    }
    private fun small():Pair<UnityArchive.Bundle,UnityArchive.Bundle> {
        val meta=ByteArrayOutputStream();val word=ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        fun n(v:Long,w:Int=4){ if(w==8)word.putLong(0,v) else word.putInt(0,v.toInt());meta.write(word.array(),0,w) }
        val engine="6000.0.37f1"
        meta.write(data("$engine\u0000"));n(13);meta.write(0);n(1);n(49);meta.write(ByteArray(19))
        n(1);while((48+meta.size())%4!=0)meta.write(0);n(1,8);n(0,8);n(8);n(0)
        repeat(4){n(0)}
        val start=(48+meta.size()+15) and -16
        val cab=ByteArray(start+8)
        ByteBuffer.wrap(cab).putInt(8,22).putInt(20,meta.size()).putLong(24,cab.size.toLong()).putLong(32,start.toLong())
        meta.toByteArray().copyInto(cab,48)
        data("original").copyInto(cab,start)
        val baseline=UnityArchive.Bundle(8,"5.x.x",engine,listOf(UnityArchive.Entry("CAB-time",4,cab)))
        val changed=UnityArchive.Serialized(cab).patch(listOf(UnityArchive.Patch(1,0,data("changed!"))))
        val incoming=baseline.copy(entries=listOf(baseline.entries.single().copy(bytes=changed)))
        Files.write(original,UnityArchive.write(baseline))
        return baseline to incoming
    }
    @Test fun smallBundleStillUsesLegacyOutput() {
        val (baseline,incoming)=small()
        val input=Files.write(local.resolve("small.bundle"),UnityArchive.write(incoming))
        val store=ModStore(local.resolve("mods"));val package_=archive(store,input)
        store.select(package_.id,true)
        ModActivation(store).prepare(roots,"511")
        assertArrayEquals(UnityArchive.write(UnityArchive.adapt(baseline,incoming)),Files.readAllBytes(rendered(store)))
        assertArrayEquals(UnityArchive.write(baseline),Files.readAllBytes(original));assertNoPending(store)
    }
    @Test fun catalogueFilenameAndCacheDirectoriesResolveTheCorrectGameFile() {
        val (baseline,incoming)=small()
        val payload=UnityArchive.write(incoming)
        val expected=UnityArchive.write(UnityArchive.adapt(baseline,incoming))
        for(name in listOf("p10101_sd_assets_all_$target.bundle","${target.uppercase()}.unity3d",target)) {
            val store=ModStore(tmp.newFolder().toPath())
            val item=store.importLibrary(payload.inputStream(),name).items.single().item
            assertEquals(target,item.assets.single().target)
            store.select(item.id,true)
            ModActivation(store).prepare(roots,"511")
            assertArrayEquals(expected,Files.readAllBytes(rendered(store)))
        }
        val other=Files.createDirectories(root.resolve("d".repeat(32)).resolve(target)).resolve("__data")
        Files.copy(original,other)
        val store=ModStore(tmp.newFolder().toPath())
        val zip=ByteArrayOutputStream().also{out->ZipOutputStream(out).use { stream->
            stream.putNextEntry(ZipEntry("Shared/$cache/$target/__data"));stream.write(payload);stream.closeEntry()
        }}.toByteArray()
        val item=store.importLibrary(zip.inputStream(),"cache.zip").items.single().item
        assertEquals("$cache/$target",item.assets.single().target)
        store.select(item.id,true)
        ModActivation(store).prepare(roots,"511")
        assertArrayEquals(expected,Files.readAllBytes(rendered(store)))
        assertNull(ModRuntime.open(store.root)!!.resolveCacheRead(other.toString().replace('\\','/')))
        for(path in listOf(original,other))assertArrayEquals(UnityArchive.write(baseline),Files.readAllBytes(path))
        val unscoped=ModStore(tmp.newFolder().toPath())
        val anonymous=unscoped.import(payload.inputStream(),"p10101_assets_all_$target.bundle").item
        unscoped.select(anonymous.id,true)
        assertThrows(ModActivation.Blocked::class.java){ModActivation(unscoped).prepare(roots,"511")}
        assertThrows(IllegalArgumentException::class.java){store.import(payload.inputStream(),"__data")}
    }

    @Test fun actualLargeAndroidInputImportsQualifiesAndCommitsOneVerifiedGeneration() {
        val fixture=System.getProperty("bybus.large.compatible.fixture")
        assumeTrue("local accepted Android fixture not supplied",fixture!=null)
        val dir=Path.of(requireNotNull(fixture))
        val old=dir.resolve("bybus-1.2-269-qa/p10807_assets_all_6fcedd077873cdc4d02e2d004da38936.bundle")
        val new=dir.resolve("bybus-static-independent-qa/independent.bundle")
        val expected=dir.resolve("bybus-static-independent-qa/bybus.bundle")
        target="6fcedd077873cdc4d02e2d004da38936"
        Files.copy(old,original)
        val store=ModStore(local.resolve("mods"));val item=archive(store,new)
        assertEquals(setOf(ModStore.Kind.BUNDLE),item.kinds)
        val loader=ModActivation(store)
        assertNotNull(loader.prepareCandidate(item,roots,"511").generation)
        assertFalse(Files.exists(store.root.resolve("active.json")));assertFalse(store.list().single().enabled)
        store.changeSelection({store.select(item.id,true)},{loader.prepare(roots,"511")})
        assertEquals(ModStore.digest(expected),ModStore.digest(rendered(store)))
        assertEquals(ModStore.digest(old),ModStore.digest(original));assertNoPending(store)
    }
    @Test fun actualRolandRejectionCannotDisplaceAnAlreadyWorkingGeneration() {
        val fixture=System.getProperty("bybus.roland.fixture")
        val archive=System.getProperty("bybus.roland.archive")
        assumeTrue("local Roland fixtures not supplied",fixture!=null && archive!=null)
        val dir=Path.of(requireNotNull(fixture));val zip=Path.of(requireNotNull(archive))
        Files.copy(dir.resolve("original.bundle"),original)
        val store=ModStore(local.resolve("mods"));val loader=ModActivation(store)
        val priorZip=ByteArrayOutputStream()
        ZipOutputStream(priorZip).use { z ->
            z.putNextEntry(ZipEntry("Localize/jp/JP_UI.json"))
            z.write(data("""{"dataList":[{"id":1,"content":"prior"}]}"""))
            z.closeEntry()
        }
        val prior=store.import(priorZip.toByteArray().inputStream(),"prior.zip")
        store.select(prior.item.id,true)
        loader.prepare(roots,"511")
        val active=store.root.resolve("active.json");val before=Files.readAllBytes(active)
        assertEquals("65217ee38245ca9cf4207e7f25b7a1935ac024d0fadcd50039f5f6b686101b3e",ModStore.digest(zip))
        // A rejected Android graph must not become a partial portable skin,
        // even when the real device can decode all of its ASTC textures.
        val pack=try {
            store.import(Files.newInputStream(zip),zip.fileName.toString()).item
        } catch (e: PortableSkin.Incomplete) {
            assertTrue(e.message.orEmpty().contains("完整适配"))
            assertTrue(e.message.orEmpty().contains("资源依赖表"))
            assertTrue(e.message.orEmpty().contains("不能降级"))
            assertArrayEquals(before,Files.readAllBytes(active))
            assertEquals(listOf(prior.item.id),store.list().map { it.id })
            assertNoPending(store)
            // Independently pin the author's exact nested CAB and exercise
            // the independent full-BUNDLE activation-stage dependency rejection.
            val payload=dir.resolve("patched.bundle")
            assertEquals("f1a1105e8913b8e56d6921eeeae63e92f213c13545281edd24e728da19f1358a",ModStore.digest(payload))
            archive(store,payload)
        }
        assertTrue(pack.kinds.contains(ModStore.Kind.BUNDLE))
        val error=assertThrows(ModActivation.Blocked::class.java) {
            store.changeSelection({store.select(pack.id,true)},{loader.prepare(roots,"511")})
        }
        assertEquals(ModActivation.Category.INCOMPATIBLE_DATA,error.category)
        assertTrue(error.message.orEmpty().contains("CAB"))
        assertArrayEquals(before,Files.readAllBytes(active))
        assertFalse(store.list().single{it.id==pack.id}.enabled)
        assertEquals(ModStore.digest(dir.resolve("original.bundle")),ModStore.digest(original));assertNoPending(store)
    }
}
