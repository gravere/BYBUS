package com.example.limbuszhcn.mods

import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LeiHengExactSceneTest {
    @get:Rule val temp=TemporaryFolder()
    private fun p(name:String)=temp.newFolder(name).toPath().toAbsolutePath().normalize()
    private fun cache(shared:Path)=shared.resolve(LeiHengExactScene.CACHE).resolve(LeiHengExactScene.ANDROID_KEY).resolve("__data")
    private fun stock(tt:Path,path:Path):Path = cache(tt).also { Files.createDirectories(it.parent);Files.copy(path,it) }
    private fun baselineZip():ByteArray {
        val b=ByteArrayOutputStream()
        ZipOutputStream(b).use{ z->
            z.putNextEntry(ZipEntry("Localize/jp/JP_MainUIText.json"))
            z.write("""{"dataList":[{"id":"mainui_main_button1","content":"stock control"}]}""".toByteArray())
            z.closeEntry()
        }
        return b.toByteArray()
    }

    @Test fun cacheMustBeRegisteredCanonicalAndroidVersionAndNotDesktopKey() {
        val dir=p("layout")
        val canonical=dir.resolve("files/UnityCache/Shared")
        assertEquals(canonical,LeiHengExactScene.sharedRoot(cache(canonical)))
        assertNull(LeiHengExactScene.sharedRoot(cache(dir.resolve("Assets"))))
        assertNull(LeiHengExactScene.sharedRoot(cache(dir.resolve("old/UnityCache/Shared"))))
        assertNull(LeiHengExactScene.sharedRoot(canonical.resolve(LeiHengExactScene.CACHE).resolve(LeiHengExactScene.PC_KEY).resolve("__data")))
    }

    @Test fun anExtractedAssetWithoutTheExactAuthorOriginalCannotOwnTheProfile() {
        val asset=ModStore.Asset(ModStore.Kind.BUNDLE,LeiHengExactScene.ANDROID_KEY,"files/0",LeiHengExactScene.AUTHOR,104121712)
        val original=ModStore.Package(LeiHengExactScene.OUTER,"环鸿",listOf(asset),format=LeiHengExactScene.FORMAT)
        assertEquals(ExactSceneProfile.LEI_HENG,ExactSceneProfile.reserved(asset))
        assertTrue(ExactSceneProfile.LEI_HENG.owns(original,asset))
        assertFalse(ExactSceneProfile.LEI_HENG.owns(original.copy(id="a".repeat(64)),asset))
        assertFalse(ExactSceneProfile.LEI_HENG.owns(original.copy(format="7Z"),asset))
        assertFalse(ExactSceneProfile.LEI_HENG.owns(original.copy(assets=listOf(asset,asset)),asset))
        assertTrue(ExactSceneProfile.exportNotice(original).orEmpty().contains("原始 7z"))
    }

    @Test fun wrongBaseAndExistingDestinationAreNotTouched() {
        val temp=p("preimage")
        val mobile=cache(temp.resolve("files/UnityCache/Shared"))
        Files.createDirectories(mobile.parent);Files.write(mobile,byteArrayOf(2))
        val input=Files.write(temp.resolve("invalid-source"),byteArrayOf(3))
        val dest=temp.resolve("generated.bundle")
        assertThrows(IllegalArgumentException::class.java){ LeiHengExactScene.adapt("511",mobile,input,dest) }
        assertFalse(Files.exists(dest));assertArrayEquals(byteArrayOf(2),Files.readAllBytes(mobile))
        Files.write(dest,byteArrayOf(7))
        assertThrows(IllegalArgumentException::class.java){ LeiHengExactScene.adapt("512",mobile,input,dest) }
        assertArrayEquals(byteArrayOf(7),Files.readAllBytes(dest))
    }

    @Test fun completeOriginalArchiveColdReadsAndWithdrawsTheEntireConvertedScene() {
        val orig=System.getenv("BYBUS_LEIHENG_ARCHIVE")
        val genuine=System.getenv("BYBUS_LEIHENG_B511_STOCK")
        assumeNotNull(orig,genuine)
        val archive=Path.of(requireNotNull(orig));val mobileFixture=Path.of(requireNotNull(genuine))
        assertEquals(LeiHengExactScene.OUTER,ModStore.digest(archive));assertEquals(LeiHengExactScene.BASE,ModStore.digest(mobileFixture))
        val store=ModStore(p("library"));val plan=ModActivation(store)
        val baseline=store.import(ByteArrayInputStream(baselineZip()),"existing.zip").item
        store.select(baseline.id,true)
        val baselineGeneration=requireNotNull(plan.prepare(emptyMap(),"511").generation)
        val old=Files.readAllBytes(store.root.resolve("active.json"))
        val imported=store.import(Files.newInputStream(archive),"leiheng_v09-author.7z")
        val item=imported.item
        assertFalse(imported.duplicate);assertFalse(item.enabled);assertEquals(LeiHengExactScene.OUTER,item.id)
        assertEquals(LeiHengExactScene.FORMAT,item.format);assertEquals(1,item.assets.size)
        val a=item.assets.single()
        val stored=store.assetPath(item,a)
        assertEquals(LeiHengExactScene.AUTHOR,ModStore.digest(stored))
        val nested=stored.fileName.toString()
        val incomplete=InstallerBundles.Entry(nested,LeiHengExactScene.PC_KEY,null)
        assertThrows(IllegalArgumentException::class.java) {
            // Full authored scene data alone does not replace the complete
            // byte-verified author archive and its paired rollback.
            LeiHengExactScene.candidate(archive,stored.parent,listOf(nested),listOf(incomplete))
        }
        val dir=p("scene")
        val shared=dir.resolve("files/UnityCache/Shared")
        val cached=stock(shared,mobileFixture)
        val roots=mapOf("primary" to shared)
        val wrong=dir.resolve("OtherAssetTree");stock(wrong,mobileFixture)
        assertThrows(ModActivation.Blocked::class.java){plan.prepareCandidate(item,mapOf("unqualifiedPath" to wrong),"511")}
        assertThrows(ModActivation.Blocked::class.java){plan.prepareCandidate(item,roots,"512")}
        assertThrows(ModActivation.Blocked::class.java){plan.prepareCandidate(item.copy(format="ZIP"),roots,"511")}
        val duplicate=dir.resolve("other/files/UnityCache/Shared");stock(duplicate,mobileFixture)
        assertThrows(ModActivation.Blocked::class.java){plan.prepareCandidate(item,roots+("duplicate" to duplicate),"511")}
        assertArrayEquals(old,Files.readAllBytes(store.root.resolve("active.json")))
        assertFalse(store.list().single{it.id==item.id}.enabled)
        val zipped=ByteArrayOutputStream()
        assertThrows(IllegalArgumentException::class.java){store.export(item.id,zipped)}
        assertEquals(0,zipped.size())
        assertEquals(1,plan.prepareCandidate(item,roots,"511").files)
        assertArrayEquals(old,Files.readAllBytes(store.root.resolve("active.json")))
        store.changeSelection({store.select(item.id,true)}){plan.prepare(roots,"511")}
        val unit=ModLiveGuest(store.root,11)
        val lookup=cached.toString().replace('\\','/')
        val loaded=Path.of(requireNotNull(unit.resolveBundle(lookup)))
        assertNull(unit.resolveAppearance(lookup)) // Do not open the ordinary raw appearance-only bridge.
        assertEquals(58272601L,Files.size(loaded));assertEquals(LeiHengExactScene.OUTPUT,ModStore.digest(loaded))
        RandomAccessFile(loaded.toFile(),"r").use { file ->
            val s=UnityArchive.Source(file);assertEquals(13,s.table.platform);assertEquals(5082,s.objects.size)
        }
        // The replacement already contains authored IDs and cannot act as an
        // Android preimage. A failed activation leaves the previous exact image.
        val occupied=dir.resolve("occupied/files/UnityCache/Shared")
        stock(occupied,loaded)
        val priorOn=Files.readAllBytes(store.root.resolve("active.json"))
        assertThrows(IllegalArgumentException::class.java){plan.prepare(mapOf("wrongButValidBundle" to occupied),"511")}
        assertArrayEquals(priorOn,Files.readAllBytes(store.root.resolve("active.json")))
        store.select(item.id,false)
        assertEquals(baselineGeneration,plan.prepare(roots,"511").generation)
        assertNull(ModLiveGuest(store.root,12).resolveBundle(lookup))
        assertNotNull(unit.resolveBundle(lookup)) // Old Unity guest is intentionally pinned until restart.
        assertTrue(store.list().single{it.id==baseline.id}.enabled)
        assertFalse(store.list().single{it.id==item.id}.enabled)
        assertEquals(LeiHengExactScene.BASE,ModStore.digest(cached))
        assertEquals(LeiHengExactScene.BASE,ModStore.digest(mobileFixture))
        assertEquals(LeiHengExactScene.OUTER,ModStore.digest(archive))
    }
}
