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

class DesktopPortableTextAssetsTest {
    @get:Rule val temp=TemporaryFolder()

    @Test fun reboxedNikaidouCannotSilentlyDiscardTheAuthoredIdleSkeleton() {
        val file=System.getenv("BYBUS_NIKAIDOU_REPACK_ZIP")?.let(Path::of)
        assumeTrue(file!=null && Files.isRegularFile(file))
        val archive=requireNotNull(file)
        val digest="eb6416a68b0da14c35ab32e0ef873064a34b62e478a452bb5fe3c1b36f51a914"
        assertEquals(digest,ModStore.digest(archive))
        val store=ModStore(temp.newFolder().toPath())
        val item=Files.newInputStream(archive).use{store.import(it,"repacked.zip").item}
        val asset=item.assets.single()
        assertTrue(ExactSceneProfile.HIRO.owns(item,asset))
        assertEquals(ModStore.Kind.BUNDLE,asset.kind)
        assertEquals(HiroExactScene.AUTHOR,ModStore.digest(store.assetPath(item,asset)))
        assertFalse(item.enabled)
        assertNull(ModRuntime.open(store.root))
        assertEquals(digest,ModStore.digest(archive))
    }

    @Test fun catherineCannotSilentlyDiscardTheAuthoredPaperKumaSkeleton() {
        rejects("BYBUS_CATHERINE_ZIP","50175a3e7c502fa7a306c9435293e30c94cd05464bcfd8109ca0be6e01f09a05")
    }

    private fun rejects(env:String,expected:String) {
        val fixture=System.getenv(env)?.let(Path::of)
        assumeTrue("Verified original archive is available: $env",fixture!=null&&Files.isRegularFile(fixture))
        val archive=requireNotNull(fixture)
        val original=ModStore.digest(archive)
        assertEquals(expected,original)
        val store=ModStore(temp.newFolder().toPath())
        val bytes=ByteArrayOutputStream()
        ZipOutputStream(bytes).use {
            it.putNextEntry(ZipEntry("Localize/jp/JP_guard.json"))
            it.write("""{"dataList":[{"id":1,"content":"old"}]}""".toByteArray())
            it.closeEntry()
        }
        val old=store.import(bytes.toByteArray().inputStream(),"old.zip").item
        store.select(old.id,true)
        ModActivation(store,false).prepare(emptyMap(),"511")
        val active=store.root.resolve("active.json")
        val before=Files.readAllBytes(active)
        val blocked=assertThrows(PortableSkin.Incomplete::class.java) {
            Files.newInputStream(archive).use{store.import(it,archive.fileName.toString())}
        }
        assertTrue(blocked.message.orEmpty().contains("骨骼动画数据"))
        assertArrayEquals(before,Files.readAllBytes(active))
        assertEquals(listOf(old.id),store.list().map{it.id})
        assertEquals(original,ModStore.digest(archive))
    }
}
