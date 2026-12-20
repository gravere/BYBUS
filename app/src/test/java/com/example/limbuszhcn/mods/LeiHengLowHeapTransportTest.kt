package com.example.limbuszhcn.mods

import org.apache.commons.compress.MemoryLimitException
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
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class LeiHengLowHeapTransportTest {
    @get:Rule val temp=TemporaryFolder()
    private fun root(name:String)=temp.newFolder(name).toPath().toAbsolutePath().normalize()
    private fun input(key:String):Path {
        val v=System.getenv(key)
        assumeNotNull(v)
        return Path.of(requireNotNull(v))
    }
    private fun canopy(folder:Path)=folder.resolve("files/UnityCache/Shared")
    private fun cache(shared:Path)=shared.resolve(LeiHengExactScene.CACHE).resolve(LeiHengExactScene.ANDROID_KEY).resolve("__data")

    @Test fun claimedDerivedFormatIsNotEnoughToCreateAPackage() {
        val outside=ModStore(root("bad-claim"))
        val data=ByteArrayOutputStream()
        ZipOutputStream(data).use { zip ->
            zip.putNextEntry(ZipEntry(LeiHengLowHeapTransport.NOTICE))
            zip.write("""{"originalSHA256":"${LeiHengExactScene.OUTER}","isAuthorOriginal":false}""".toByteArray())
            zip.closeEntry()
        }
        val fail=assertThrows(IllegalArgumentException::class.java) {
            outside.import(ByteArrayInputStream(data.toByteArray()),"环鸿低内存派生.zip")
        }
        assertTrue(fail.message.orEmpty().contains("核对版本不同"))
        assertTrue(outside.list().isEmpty())
        assertFalse(Files.exists(outside.root.resolve("active.json")))
    }

    @Test fun duplicateZIPMembersCannotAcquireDerivedOrigin() {
        val store=ModStore(root("duplicate-member"))
        val data=ByteArrayOutputStream()
        ZipOutputStream(data).use { zip ->
            for(name in listOf(LeiHengLowHeapTransport.NOTICE,LeiHengLowHeapTransport.NOTICE.lowercase())) {
                zip.putNextEntry(ZipEntry(name));zip.write(byteArrayOf(1));zip.closeEntry()
            }
        }
        assertThrows(IllegalArgumentException::class.java) { store.import(ByteArrayInputStream(data.toByteArray()),"derived.zip") }
        assertTrue(store.list().isEmpty())
        assertFalse(Files.exists(store.root.resolve("active.json")))
    }

    @Test fun everyDataMemberAndInertOriginalAreVerifiedBeforeSelection() {
        val fixture=input("BYBUS_LEIHENG_DERIVED_ZIP")
        assertEquals(LeiHengLowHeapTransport.ZIP_SHA,ModStore.digest(fixture))
        val raw=root("trust-readback")
        val contents=ZipFile(fixture.toFile()).use { source ->
            source.entries().asSequence().filterNot{it.isDirectory}.map { entry ->
                val name=ModStore.safePath(entry.name)
                val dest=raw.resolve(name)
                Files.createDirectories(dest.parent)
                source.getInputStream(entry).use { Files.copy(it,dest) }
                name
            }.toList()
        }
        assertTrue(LeiHengLowHeapTransport.claims(contents))
        assertEquals(10,contents.size)
        LeiHengLowHeapTransport.verifyMembers(raw,contents)
        assertThrows(IllegalArgumentException::class.java) {
            LeiHengLowHeapTransport.verifyMembers(raw,contents- LeiHengLowHeapTransport.EMBEDDED)
        }
        assertThrows(IllegalArgumentException::class.java) {
            LeiHengLowHeapTransport.verifyMembers(raw,contents.dropLast(1)+contents[0])
        }
        val info=raw.resolve(LeiHengLowHeapTransport.ROLLBACK_ENTRY.removeSuffix("__data")+"__info")
        val bytes=Files.readAllBytes(info)
        bytes[0]=(bytes[0].toInt() xor 1).toByte()
        Files.write(info,bytes) // Same-length substitution on an isolated QA copy, not the author archive.
        assertThrows(IllegalArgumentException::class.java) { LeiHengLowHeapTransport.verifyMembers(raw,contents) }
        assertEquals(LeiHengLowHeapTransport.ZIP_SHA,ModStore.digest(fixture))
    }

    @Test fun normalLowHeapDerivedImportIsDistinctAndColdSceneCanBeWithdrawn() {
        val fixture=input("BYBUS_LEIHENG_DERIVED_ZIP")
        val original=input("BYBUS_LEIHENG_ARCHIVE")
        val mobile=input("BYBUS_LEIHENG_B511_STOCK")
        assertEquals(LeiHengLowHeapTransport.ZIP_SHA,ModStore.digest(fixture))
        assertEquals(LeiHengExactScene.OUTER,ModStore.digest(original))
        assertEquals(LeiHengExactScene.BASE,ModStore.digest(mobile))
        val store=ModStore(root("library"))
        val plan=ModActivation(store)
        val shared=FileSetup(root("stock-world"),mobile)
        if(Runtime.getRuntime().maxMemory()/4096 < 131176) {
            assertThrows(MemoryLimitException::class.java) {store.import(Files.newInputStream(original),"author-original.7z")}
            assertTrue(store.list().isEmpty())
            assertFalse(Files.exists(store.root.resolve("active.json")))
        }
        val i=store.import(Files.newInputStream(fixture),"环鸿完整低内存派生载体.zip")
        val item=i.item
        assertFalse(i.duplicate);assertFalse(item.enabled)
        assertEquals(LeiHengLowHeapTransport.ZIP_SHA,item.id)
        assertNotEquals(LeiHengExactScene.OUTER,item.id)
        assertEquals(LeiHengLowHeapTransport.FORMAT,item.format)
        assertEquals(1,item.assets.size)
        assertEquals(LeiHengExactScene.AUTHOR,ModStore.digest(store.assetPath(item,item.assets.single())))
        val originalLocal=store.packages.resolve(item.id).resolve(LeiHengLowHeapTransport.PRIVATE_ORIGINAL)
        assertEquals(LeiHengExactScene.OUTER,ModStore.digest(originalLocal))
        assertEquals(LeiHengLowHeapTransport.ORIGINAL_BYTES,Files.size(originalLocal))
        assertEquals(1,plan.prepareCandidate(item,shared.roots,"511").files)
        assertFalse(Files.exists(store.root.resolve("active.json")))
        store.changeSelection({store.select(item.id,true)}){plan.prepare(shared.roots,"511")}
        val guest=ModLiveGuest(store.root,1)
        val path=requireNotNull(guest.resolveBundle(shared.needle))
        assertEquals(LeiHengExactScene.OUTPUT,ModStore.digest(Path.of(path)))
        assertNull(guest.resolveAppearance(shared.needle))
        val before=Files.readAllBytes(store.root.resolve("active.json"))
        // Modify a private artifact copy only; same size and unchanged scene
        // alone cannot revive a discarded origin when a generation is cached.
        RandomAccessFile(originalLocal.toFile(),"rw").use{ f ->
            f.seek(f.length()-1);val last=f.readUnsignedByte();f.seek(f.length()-1);f.write(last xor 1)
        }
        assertThrows(ModActivation.Blocked::class.java){plan.prepare(shared.roots,"511")}
        assertArrayEquals(before,Files.readAllBytes(store.root.resolve("active.json")))
        assertThrows(IllegalArgumentException::class.java) { store.import(Files.newInputStream(fixture),"repeat-derived.zip") }
        val old=originalLocal.resolveSibling("isolated-carbon-copy")
        Files.move(originalLocal,old)
        assertThrows(ModActivation.Blocked::class.java){plan.prepareCandidate(item,shared.roots,"511")}
        assertFalse(plan.prepareForLaunch(shared.roots,"511"))
        assertTrue(plan.launchSkipped())
        assertNull(ModLiveGuest(store.root,12).resolveBundle(shared.needle))
        assertTrue(store.list().single().enabled) // User selection retained, not loaded by an unverified new guest.
        Files.copy(original,originalLocal,REPLACE_EXISTING)
        assertEquals(LeiHengExactScene.OUTER,ModStore.digest(originalLocal))
        assertTrue(plan.prepareForLaunch(shared.roots,"511"))
        assertNotNull(ModLiveGuest(store.root,13).resolveBundle(shared.needle))
        assertTrue(store.import(Files.newInputStream(fixture),"repeat-verified.zip").duplicate)
        store.select(item.id,false);plan.prepare(shared.roots,"511")
        assertNull(ModLiveGuest(store.root,2).resolveBundle(shared.needle))
        assertNotNull(guest.resolveBundle(shared.needle)) // Previously loaded game must restart.
        assertEquals(LeiHengExactScene.BASE,ModStore.digest(shared.base))
        assertEquals(LeiHengExactScene.OUTER,ModStore.digest(original))
        assertEquals(LeiHengLowHeapTransport.ZIP_SHA,ModStore.digest(fixture))
    }

    private inner class FileSetup(world:Path,stock:Path) {
        private val shared=canopy(world)
        val roots=mapOf("official" to shared)
        val base=cache(shared).also{Files.createDirectories(it.parent);Files.copy(stock,it)}
        val needle=base.toString().replace('\\','/')
    }
}
