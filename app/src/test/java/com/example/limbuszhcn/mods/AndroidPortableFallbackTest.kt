package com.example.limbuszhcn.mods

import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AndroidPortableFallbackTest {
    @get:Rule val tmp=TemporaryFolder()
    private fun sample(name:String,value:String?):Path {
        assumeTrue("$name fixture not supplied",!value.isNullOrBlank())
        return Path.of(requireNotNull(value))
    }
    private fun fixture():Path = sample("bybus.roland.fixture",System.getProperty("bybus.roland.fixture"))
    private fun archive():Path = sample("bybus.roland.archive",System.getProperty("bybus.roland.archive")).also {
        assertEquals("65217ee38245ca9cf4207e7f25b7a1935ac024d0fadcd50039f5f6b686101b3e",ModStore.digest(it))
    }
    private fun raw():Path = tmp.newFolder().toPath().also { out ->
        for(name in listOf("original.bundle","patched.bundle"))Files.copy(fixture().resolve(name),out.resolve(name))
    }
    @Test fun realRolandCannotFallBackTo269PartialImagesWhenDecoderIsAvailable() {
        val root=raw();val old=ModStore.digest(root.resolve("original.bundle"));val next=ModStore.digest(root.resolve("patched.bundle"))
        var calls=0
        val failure=assertThrows(PortableSkin.Incomplete::class.java) {
            PortableSkin.read(root,InstallerBundles.Entry("patched.bundle","fixture","original.bundle")) { _,w,h,_ ->
                calls++;ByteArray(w*h*4)
            }
        }
        assertTrue(failure.message.orEmpty().contains("Android"))
        assertTrue(failure.message.orEmpty().contains("资源依赖表"))
        assertTrue(failure.message.orEmpty().contains("不能降级"))
        assertEquals("Reject before any pixel decoder or generated image",0,calls)
        Files.list(root).use { paths -> assertFalse(paths.anyMatch{it.fileName.toString().startsWith("skin-")}) }
        assertEquals(old,ModStore.digest(root.resolve("original.bundle")))
        assertEquals(next,ModStore.digest(root.resolve("patched.bundle")))
    }
    @Test fun realRolandRetainsAllComponentsButCannotActivateWithoutItsInstalledDependencies() {
        val root=tmp.newFolder().toPath().resolve("mods");val store=ModStore(root)
        val previous=store.import(sentinel().inputStream(),"previous.zip").item
        store.select(previous.id,true)
        ModActivation(store,false).prepare(emptyMap(),"511")
        val selected=Files.readAllBytes(root.resolve("selection.json"))
        val active=Files.readAllBytes(root.resolve("active.json"))
        val zip=archive()
        val item=Files.newInputStream(zip).use { store.import(it,zip.fileName.toString()).item }
        // Import adds exactly one disabled row. Checking that candidate must
        // preserve both the previous row and the currently active generation.
        val order=Files.readAllBytes(root.resolve("selection.json"))
        val oldRows=org.json.JSONObject(String(selected,Charsets.UTF_8)).getJSONArray("packages")
        val rows=org.json.JSONObject(String(order,Charsets.UTF_8)).getJSONArray("packages")
        assertEquals(oldRows.length()+1,rows.length())
        assertEquals(oldRows.getJSONObject(0).toString(),rows.getJSONObject(0).toString())
        assertEquals(item.id,rows.getJSONObject(1).getString("id"))
        assertFalse(rows.getJSONObject(1).getBoolean("enabled"))
        val scene=item.assets.single()
        assertEquals(ModStore.Kind.APPEARANCE,scene.kind)
        assertEquals("10115",AndroidAppearance.parse(scene.target).first())
        assertEquals(57_350_867L,scene.bytes)
        assertEquals("f1a1105e8913b8e56d6921eeeae63e92f213c13545281edd24e728da19f1358a",scene.sha256)
        assertEquals(scene.sha256,ModStore.digest(store.assetPath(item,scene)))
        val (_,cache,version)=AndroidAppearance.parse(scene.target)
        val files=tmp.newFolder().toPath().resolve("files")
        val original=files.resolve("UnityCache/Shared/$cache/$version/__data")
        Files.createDirectories(original.parent)
        Files.copy(fixture().resolve("original.bundle"),original)
        val activation=ModActivation(store,false)
        val failure=assertThrows(ModActivation.Blocked::class.java) {
            activation.prepareCandidate(item,mapOf("files" to files),"514")
        }
        assertTrue(failure.message.orEmpty().contains("依赖"))
        assertEquals(setOf(item.id),failure.unavailable)
        assertFalse(item.enabled)
        assertEquals(listOf(previous.id),store.list().filter{it.enabled}.map{it.id})
        assertArrayEquals(order,Files.readAllBytes(root.resolve("selection.json")))
        assertArrayEquals(active,Files.readAllBytes(root.resolve("active.json")))
        Files.list(root).use { paths -> assertFalse(paths.anyMatch{it.fileName.toString().startsWith("import-")}) }
        assertEquals("65217ee38245ca9cf4207e7f25b7a1935ac024d0fadcd50039f5f6b686101b3e",ModStore.digest(zip))
    }
    @Test fun qualifiedWholeControllerStillImportsWithoutPortableProjection() {
        val zip=sample("BYBUS_ANDROID_CONTROLLER_PACK",System.getenv("BYBUS_ANDROID_CONTROLLER_PACK"))
        assertEquals("88959b70c5589598c56eaaab17c06a6caa676500b66c4a18fdc757bd54cb4793",ModStore.digest(zip))
        val store=ModStore(tmp.newFolder().toPath().resolve("mods"))
        val p=Files.newInputStream(zip).use{store.import(it,zip.fileName.toString()).item}
        assertEquals(setOf(ModStore.Kind.APPEARANCE),p.kinds)
        assertEquals(1,p.assets.size)
        assertFalse(p.enabled)
        assertEquals("c6004df7f99799ffbe26f6fc5d2b24567c2d822d6f12378ea80fe74ea85358cb",ModStore.digest(store.assetPath(p,p.assets.single())))
        assertFalse(Files.exists(store.root.resolve("active.json")))
    }
    @Test fun unchangedAndroidReferenceRemainsANoOpNotAFalseIncompatibility() {
        val root=tmp.newFolder().toPath()
        Files.copy(fixture().resolve("original.bundle"),root.resolve("original.bundle"))
        var calls=0
        val parts=PortableSkin.read(root,InstallerBundles.Entry("original.bundle","fixture","original.bundle")) { _,_,_,_->
            calls++;error("identity pair must not decode")
        }
        assertTrue(parts.isEmpty());assertEquals(0,calls)
    }
    private fun sentinel():ByteArray {
        val out=ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("Localize/jp/JP_guard.json"))
            z.write("""{"dataList":[{"id":"sentinel","content":"prior"}]}""".toByteArray())
            z.closeEntry()
        }
        return out.toByteArray()
    }
}
