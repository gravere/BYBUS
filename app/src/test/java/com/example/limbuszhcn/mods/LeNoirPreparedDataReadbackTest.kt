package com.example.limbuszhcn.mods

import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Exercise prepared static bytes only. This never imports or enables a partial author Mod. */
class LeNoirPreparedDataReadbackTest {
    @get:Rule val temp=TemporaryFolder()

    private data class PairData(val cache:String,val android:String,val baseSha:String,val preparedSha:String,
                                val objects:Int,val added:Int,val changed:Int)
    private val main=PairData("a5ea16604ab6baf0071278f2ed5adbfd","76464dacb02cd1538205a05809a4014a",
        "66f1e1e2639a79790144a9527b29f0ebfaba491981cd803bec6d17a7a61f6131",
        "e8819097d6e22959b565296fc7d07b64712f6ea7c93148b42e84e456d54eeb62",2726,13,1)
    private val companions=listOf(
        PairData("558c071154fc23446f3f1b393f9b99e8","0279690c48c23323414078a39f1e81b4",
            "6f3cd7a2ab4a2ab5bc2049b133c248342803e812500669467c30fcaf421cdcb6",
            "52eae99da51525175f56fe6cf99d8fbeb5ee03fa618c3a6738b3fcc825730b6e",782,0,31),
        PairData("7f569558557f7c7d12be380ac0a0a464","ca513604a134acde4954b62d6a930bfa",
            "318a2ac3985069412bd22e3d9173e6bc9449f96a9e5984721a6ee6495df02140",
            "3ce93d792342f40fd8f85a796b396189811353a055db193daa0a258838a24079",800,0,27)
    )

    private fun entryHash(source:UnityArchive.Source,entry:UnityArchive.FileEntry):ByteArray {
        val buffer=ByteArray(128*1024)
        val hash=MessageDigest.getInstance("SHA-256")
        var at=0L
        while(at<entry.length) {
            val n=minOf(buffer.size.toLong(),entry.length-at).toInt()
            source.readEntry(entry.name,at,buffer,n)
            hash.update(buffer,0,n)
            at+=n
        }
        return hash.digest()
    }
    private fun readOpened(a:Path,b:Path,read:(UnityArchive.Source,UnityArchive.Source)->Unit) =
        RandomAccessFile(a.toFile(),"r").use { old -> RandomAccessFile(b.toFile(),"r").use { next ->
            read(UnityArchive.Source(old),UnityArchive.Source(next))
        } }

    private fun sameContent(a:Path,b:Path) = readOpened(a,b){expected,observed->
        assertEquals(expected.cabName,observed.cabName)
        assertEquals(13,observed.table.platform)
        assertEquals(expected.table.scriptReferences(),observed.table.scriptReferences())
        assertArrayEquals(expected.table.externalTable(),observed.table.externalTable())
        assertEquals(expected.objects.keys,observed.objects.keys)
        for((id,wanted) in expected.objects) {
            val actual=observed.objects.getValue(id)
            assertEquals(id.toString(),wanted.type to wanted.classId,actual.type to actual.classId)
            assertArrayEquals(id.toString(),expected.bytes(wanted),observed.bytes(actual))
        }
        val resourceStreams=expected.entries().filter { it.name!=expected.cabName }
        assertEquals(resourceStreams,observed.entries().filter { it.name!=observed.cabName })
        resourceStreams.forEach { assertArrayEquals(it.name,entryHash(expected,it),entryHash(observed,it)) }
    }

    private fun proof(id:PairData,reverse:Boolean) {
        val cache=System.getProperty("bybus.lenoir.android.cache")
        val staged=System.getProperty("bybus.lenoir.prepared.readback")
        assumeTrue("exact authorized Android and verify-only variant were not supplied",cache!=null && staged!=null)
        val stock=Path.of(requireNotNull(cache)).resolve(id.cache).resolve(id.android).resolve("__data")
        val desired=Path.of(requireNotNull(staged)).resolve(id.cache+".verify-only.unityfs")
        assertEquals(id.baseSha,ModStore.digest(stock));assertEquals(id.preparedSha,ModStore.digest(desired))
        readOpened(stock,desired){old,new->
            assertEquals(id.objects,new.objects.size)
            assertEquals(id.added,(new.objects.keys-old.objects.keys).size)
            assertTrue(new.objects.keys.containsAll(old.objects.keys))
            assertEquals(id.changed,old.objects.count { (key,row) ->
                !old.bytes(row).contentEquals(new.bytes(new.objects.getValue(key)))
            })
        }
        val dir=temp.newFolder().toPath()
        val forward=dir.resolve("verified-forward.bytes")
        UnityArchiveFileAdapt.adapt(stock,desired,forward)
        sameContent(desired,forward)
        if(reverse) {
            val back=dir.resolve("verified-rollback.bytes")
            UnityArchiveFileAdapt.adapt(forward,stock,back)
            sameContent(stock,back)
        }
        // Stock files are the coverage and rollback authority, never the output path.
        assertEquals(id.baseSha,ModStore.digest(stock));assertEquals(id.preparedSha,ModStore.digest(desired))
        Files.list(dir).use { files->assertFalse(files.anyMatch{it.fileName.toString().endsWith(".tmp")}) }
    }

    @Test fun firstCompanionExactObjectBytesForwardAndRollback()=proof(companions[0],true)
    @Test fun secondCompanionExactObjectBytesForwardAndRollback()=proof(companions[1],true)
    @Test fun hammerAddedStaticGraphReadbackPreservesStockStreamsWithoutClaimingPlayback()=proof(main,false)
}