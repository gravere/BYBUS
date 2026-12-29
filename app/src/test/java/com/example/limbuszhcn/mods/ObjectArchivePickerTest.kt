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

class ObjectArchivePickerTest {
    @get:Rule val tmp=TemporaryFolder()

    @Test fun unrelatedDocumentNeverRequestsGameStorage() {
        val store=ModStore(tmp.newFolder().toPath())
        val zip=ByteArrayOutputStream()
        ZipOutputStream(zip).use { out ->
            out.putNextEntry(ZipEntry("Localize/jp/JP_Tip.json"))
            out.write("""{"dataList":[{"id":1,"content":"tip"}]}""".toByteArray())
            out.closeEntry()
        }
        var scans=0
        val item=store.importForGame(zip.toByteArray().inputStream(),"example.zip",{scans++;emptyList()}).items.single().item
        assertEquals(0,scans)
        assertEquals(setOf(ModStore.Kind.TEXT),item.kinds)
        assertFalse(item.enabled)
    }

    @Test fun pairedClipsAndPackedPagesUseTheInstalledAndroidController() {
        checkOriginal("BYBUS_LEGACY_ATLAS","BYBUS_LEGACY_ATLAS_SOURCE","10312",33,8)
    }

    @Test fun renamedCacheWithStandaloneCellsRetainsAllMappedMotions() {
        checkOriginal("BYBUS_LEGACY_INDIVIDUAL","BYBUS_LEGACY_INDIVIDUAL_SOURCE","10104",51,0)
    }

    private fun checkOriginal(packageEnv:String,stockEnv:String,owner:String,frames:Int,images:Int) {
        val file=System.getenv(packageEnv)?.let(Path::of)
        val source=System.getenv(stockEnv)?.let(Path::of)
        assumeTrue(file!=null && source!=null)
        val raw=requireNotNull(file)
        val base=requireNotNull(source)
        val digest=ModStore.digest(raw)
        val store=ModStore(tmp.newFolder().toPath())
        val input=tmp.newFolder().toPath()
        val game=Files.createDirectories(input.resolve("files/UnityCache/Shared"))
        val asset=game.resolve(base.parent.parent.fileName).resolve(base.parent.fileName).resolve("__data")
        Files.createDirectories(asset.parent)
        Files.copy(base,asset)
        fun pick(s:ModStore)=Files.newInputStream(raw).use {
            s.importForGame(it,raw.fileName.toString(),{ listOf(game) }).items.single()
        }
        val p=pick(store).item
        assertNotNull(p.artworkNote)
        assertFalse(p.enabled)
        assertNull(ModRuntime.open(store.root))
        assertEquals(images,p.assets.count{it.kind==ModStore.Kind.PORTRAIT})
        val actions=p.assets.filter{it.kind==ModStore.Kind.FRAME}
        assertEquals(frames,actions.size)
        assertTrue(actions.all{it.target.startsWith("$owner/")})
        assertEquals(1,store.list().size)
        store.select(p.id,true)
        ModActivation(store).prepareLocal { error("fully staged visuals") }
        val live=requireNotNull(ModRuntime.open(store.root)).skins
        actions.forEach{assertNotNull(live.request("skin-frame",it.target.removeSuffix(".png")))}
        assertEquals(digest,ModStore.digest(raw))
        assertEquals(ModStore.digest(base),ModStore.digest(asset))
        // No prepared entry may silently win over another equally qualified
        // game directory. Keep the original object archive available.
        val duplicate=game.resolve("e".repeat(32)).resolve("f".repeat(32)).resolve("__data")
        Files.createDirectories(duplicate.parent)
        Files.copy(base,duplicate)
        val other=ModStore(tmp.newFolder().toPath())
        val fallback=pick(other).item
        assertEquals(setOf(ModStore.Kind.OBJECT),fallback.kinds)
        assertFalse(fallback.enabled)
        assertNull(ModRuntime.open(other.root))
    }
}
