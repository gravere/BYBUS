package com.example.limbuszhcn.mods

import java.io.File
import java.util.zip.ZipFile
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class InstallerBundlesTest {
    @get:Rule val tmp=TemporaryFolder()
    private val version="c".repeat(32)
    private val cache="b".repeat(32)
    private val stock="wrapper/original/$cache/$version/__data"
    private val patch="wrapper/patched/$version/__data"

    @Test fun matchBackupsByRootAndVersionOnlyOnce() {
        val unrelated="other/original/$cache/$version/__data"
        val result=InstallerBundles.find(listOf(unrelated,patch,stock,"wrapper/mod_info.txt"))
        assertEquals(InstallerBundles.Entry(patch,version,stock),result.single())
        assertNull(InstallerBundles.find(listOf(unrelated,patch)).single().reference)
        assertEquals(stock,InstallerBundles.find(listOf(stock,patch.uppercase())).single().reference)
        assertTrue(InstallerBundles.find(listOf("$cache/$version/__data")).isEmpty())
        val old="pack/Assets/Installation/$cache/$version/__data"
        val undo=old.replace("/Installation/","/Uninstallation/")
        assertEquals(undo,InstallerBundles.find(listOf(old,undo)).single().reference)
    }

    @Test fun conflictingReplacementsOrRollbackOnlyAreNeverAutoInstalled() {
        for(paths in listOf(listOf(stock),listOf(patch,patch.replace("wrapper","other")),
            listOf(patch,stock,stock.replace(cache,"e".repeat(32))))) {
            assertThrows(IllegalArgumentException::class.java){InstallerBundles.find(paths)}
        }
    }

    @Test fun realMobileInstallerKeepsWholeAppearanceInsteadOfFrameProjectionWhenProvided() {
        val pack=System.getenv("BYBUS_MOBILE_PACK")?.let(::File)
        Assume.assumeTrue(pack?.isFile==true)
        val root=tmp.newFolder().toPath()
        val paths=ZipFile(requireNotNull(pack)).use{zip->
            zip.entries().asSequence().filterNot{it.isDirectory}.map{entry->
                val name=ModStore.safePath(entry.name)
                val file=root.resolve(name).toFile()
                file.parentFile.mkdirs()
                zip.getInputStream(entry).use{src->file.outputStream().use{src.copyTo(it)}}
                name
            }.toList()
        }
        val pair=InstallerBundles.find(paths).single()
        assertNotNull(pair.reference)
        val store=ModStore(tmp.newFolder().toPath())
        val source=requireNotNull(pack)
        val item=source.inputStream().use{store.import(it,source.name).item}
        assertEquals(setOf(ModStore.Kind.APPEARANCE),item.kinds)
        val resource=item.assets.single()
        assertEquals(ModStore.digest(root.resolve(pair.path)),resource.sha256)
        assertEquals(ModStore.digest(root.resolve(pair.path)),ModStore.digest(store.assetPath(item,resource)))
        assertFalse(item.enabled)
        assertFalse(java.nio.file.Files.exists(store.root.resolve("active.json")))
    }
}
