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

    @Test fun realMobileArchiveFollowsAnimatorRedirectAndLooseSpritesWhenProvided() {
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
        // This headless test verifies object bindings, payload lengths and
        // routing. Actual block decompression requires the Android GL driver.
        val formats=mutableSetOf<Int>()
        val parts=PortableSkin.read(root,pair){ _,w,h,format->
            formats+=format
            ByteArray(w*h*4)
        }
        val frames=parts.filter{it.kind==ModStore.Kind.FRAME}.map{it.target.substringAfter('/')}
        assertTrue(parts.any{it.kind==ModStore.Kind.PORTRAIT})
        assertTrue("Missing poses: $frames",frames.containsAll(listOf("Default.png","Move.png","Damaged.png")))
        assertTrue(frames.any{it.startsWith("skill")})
        assertEquals(setOf(50,56),formats)
        assertEquals(parts.size,parts.distinctBy{it.kind to it.target}.size)
    }
}
