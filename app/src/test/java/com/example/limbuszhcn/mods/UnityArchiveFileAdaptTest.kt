package com.example.limbuszhcn.mods

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path

class UnityArchiveFileAdaptTest {
    @get:Rule val temp=TemporaryFolder()
    private val name="CAB-00112233445566778899aabbccddeeff"
    private val engine="6000.0.37f1"
    private val stream="$name.resS"
    private val base get()=temp.root.toPath()
    private fun bytes(text:String)=text.toByteArray(Charsets.UTF_8)
    private fun bundle(cab:ByteArray, side:ByteArray?=null)=UnityArchive.Bundle(8,"5.x.x",engine,
        listOf(UnityArchive.Entry(name,4,cab)) + (side?.let { listOf(UnityArchive.Entry(stream,0,it)) }?:emptyList()))
    private fun smallCab(firstClass:Long=49):ByteArray {
        val meta=ByteArrayOutputStream()
        val little=ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        fun n(v:Long,w:Int=4){ if(w==8)little.putLong(0,v) else little.putInt(0,v.toInt());meta.write(little.array(),0,w) }
        meta.write(bytes("$engine\u0000"));n(13);meta.write(0);n(2)
        for(id in listOf(firstClass,48L)){n(id);meta.write(ByteArray(19))}
        n(2);while((48+meta.size())%4!=0)meta.write(0)
        n(1,8);n(0,8);n(16);n(0)
        n(2,8);n(16,8);n(16);n(1)
        repeat(4){n(0)}
        val start=(48+meta.size()+15) and -16
        return ByteArray(start+32).also { out ->
            ByteBuffer.wrap(out).putInt(8,22).putInt(20,meta.size()).putLong(24,out.size.toLong()).putLong(32,start.toLong())
            meta.toByteArray().copyInto(out,48)
            bytes("original object!").copyInto(out,start)
            bytes("Android shader!!").copyInto(out,start+16)
        }
    }
    @Test fun outputMatchesTheLegacyWriterAndRetainsRequiredSidecar() {
        val was=smallCab()
        val source=UnityArchive.Serialized(was)
        val old=bundle(was,ByteArray(503){it.toByte()})
        val after=bundle(source.patch(listOf(UnityArchive.Patch(1,0,bytes("archive:/$name/$stream")))))
        val legacy=UnityArchive.write(UnityArchive.adapt(old,after))
        val original=Files.write(base.resolve("old.bundle"),UnityArchive.write(old))
        val incoming=Files.write(base.resolve("new.bundle"),UnityArchive.write(after))
        val output=base.resolve("candidate.bundle")
        UnityArchiveFileAdapt.adapt(original,incoming,output)
        assertArrayEquals(legacy,Files.readAllBytes(output))
        assertArrayEquals(UnityArchive.write(old),Files.readAllBytes(original))
        assertArrayEquals(UnityArchive.write(after),Files.readAllBytes(incoming))
        assertNoPending()
    }
    @Test fun readbackRejectsBadCabBodyWithUnchangedMetadata() = rejectsWrongOutput(inSidecar=false)
    @Test fun readbackRejectsBadResourceStreamWithUnchangedMetadata() = rejectsWrongOutput(inSidecar=true)

    private fun rejectsWrongOutput(inSidecar:Boolean) {
        val was=smallCab()
        val side=bytes("retained-resource-stream-exact-write")
        val item=bytes("archive:/$name/$stream incoming-object-exact-write")
        val old=bundle(was,side)
        val a=Files.write(base.resolve("base.bundle"),UnityArchive.write(old))
        val wanted=bundle(UnityArchive.Serialized(was).patch(listOf(UnityArchive.Patch(1,0,item))))
        val b=Files.write(base.resolve("author.bundle"),UnityArchive.write(wanted))
        val expected=UnityArchive.write(UnityArchive.adapt(old,wanted))
        val needle=if(inSidecar)side else item
        val index=(0..expected.size-needle.size).single{ i ->
            needle.indices.all{j->expected[i+j]==needle[j]}
        }
        val destination=base.resolve("generated.bundle")
        val error=assertThrows(UnityArchiveFileAdapt.Blocked::class.java) {
            UnityArchiveFileAdapt.adapt(a,b,destination) { file ->
                // A generated temporary writer emits one wrong data byte. Layout and size remain valid.
                val sink=Files.newOutputStream(file)
                object:OutputStream() {
                    var offset=0
                    override fun write(n:Int) {
                        sink.write(if(offset++==index)n xor 1 else n)
                    }
                    override fun write(b:ByteArray,off:Int,len:Int) {
                        val at=index-offset
                        if(at in 0 until len) {
                            val wrong=b.copyOfRange(off,off+len)
                            wrong[at]=(wrong[at].toInt() xor 1).toByte()
                            sink.write(wrong)
                        } else sink.write(b,off,len)
                        offset+=len
                    }
                    override fun close()=sink.close()
                }
            }
        }
        assertEquals("READBACK",error.reason.name)
        assertFalse(Files.exists(destination))
        assertArrayEquals(UnityArchive.write(old),Files.readAllBytes(a))
        assertArrayEquals(UnityArchive.write(wanted),Files.readAllBytes(b))
        assertNoPending()
    }

    @Test fun exactOriginalShaderAliasesWorkAndForeignShadersDoNotPublish() {
        val was=smallCab();val table=UnityArchive.Serialized(was)
        val original=Files.write(base.resolve("old.bundle"),UnityArchive.write(bundle(was)))
        val androidShader=bytes("Android shader!!")
        val okay=bundle(table.patch(listOf(UnityArchive.Patch(3,1,androidShader))))
        val incoming=Files.write(base.resolve("new.bundle"),UnityArchive.write(okay))
        val output=base.resolve("candidate.bundle")
        UnityArchiveFileAdapt.adapt(original,incoming,output)
        assertArrayEquals(UnityArchive.write(UnityArchive.adapt(bundle(was),okay)),Files.readAllBytes(output))
        val corruptedCab=okay.entries.single().bytes.copyOf()
        val added=UnityArchive.Serialized(corruptedCab).objects.single { it.pathId==3L }
        corruptedCab[added.start]=0
        val altered=Files.write(base.resolve("bad.bundle"),UnityArchive.write(bundle(corruptedCab)))
        val rejected=base.resolve("rejected.bundle")
        val e=assertThrows(UnityArchiveFileAdapt.Blocked::class.java){UnityArchiveFileAdapt.adapt(original,altered,rejected)}
        assertEquals(UnityArchiveFileAdapt.Reason.OBJECT_GRAPH,e.reason)
        assertFalse(Files.exists(rejected));assertNoPending()
    }
    @Test fun existingModifiedShaderIsNotSilentlyReplacedForAnAndroidPackage() {
        val original=smallCab();val shader=UnityArchive.Serialized(original).objects.single { it.classId==48 }
        val modified=original.copyOf().apply { this[shader.start]=0 }
        val output=base.resolve("output.bundle")
        val a=Files.write(base.resolve("root.bundle"),UnityArchive.write(bundle(original)))
        val b=Files.write(base.resolve("mod.bundle"),UnityArchive.write(bundle(modified)))
        val error=assertThrows(UnityArchiveFileAdapt.Blocked::class.java){UnityArchiveFileAdapt.adapt(a,b,output)}
        assertEquals(UnityArchiveFileAdapt.Reason.OBJECT_GRAPH,error.reason)
        assertFalse(Files.exists(output));assertNoPending()
    }
    @Test fun largerThanOldWholeBundleLimitWorksOnBoundedHeapWithoutTouchingInputs() {
        val was=smallCab();val table=UnityArchive.Serialized(was)
        val orig=Files.write(base.resolve("old.bundle"),UnityArchive.write(bundle(was)))
        val inFile=base.resolve("large.bundle")
        val out=base.resolve("output.bundle")
        val count=12;val per=7*1024*1024
        val rows=table.objects.map { it.copy(start=if(it.pathId==1L)0 else 16) } +
            List(count){i->UnityArchive.ObjectInfo(1000L+i,0,49,32+i*per,per)}
        val payloadSize=32+count.toLong()*per
        val prefix=table.filePatchPrefix(rows,payloadSize)
        Files.newOutputStream(inFile).buffered().use { sink ->
            sink.write(UnityArchive.fileBundlePrefix(8,"5.x.x",engine,listOf(UnityArchive.FileEntry(name,4,prefix.size+payloadSize))))
            sink.write(prefix)
            table.objects.forEach { sink.write(was,it.start,it.size) }
            val chunk=ByteArray(128*1024)
            repeat(count){i->chunk.fill((88+i).toByte());repeat(per/chunk.size){sink.write(chunk)}}
        }
        val packed=ModStore.digest(inFile)
        assertTrue(UnityArchive.expandedSize(inFile)>64L*1024*1024)
        UnityArchiveFileAdapt.adapt(orig,inFile,out)
        assertEquals(UnityArchive.entryContentDigest(inFile),UnityArchive.entryContentDigest(out))
        assertEquals(packed,ModStore.digest(inFile))
        assertArrayEquals(UnityArchive.write(bundle(was)),Files.readAllBytes(orig))
        assertNoPending()
    }
    @Test fun changedSidecarCannotClobberAnyUnreplacedObject() {
        val was=smallCab();val old=UnityArchive.Serialized(was)
        val ref=old.patch(listOf(UnityArchive.Patch(1,0,bytes("archive:/$name/$stream"))))
        val original=Files.write(base.resolve("old.bundle"),UnityArchive.write(bundle(ref,bytes("original pixels"))))
        val noTextCab=old.filePatchPrefix(listOf(old.objects[1].copy(start=0)),16) + was.copyOfRange(was.size-16,was.size)
        val altered=Files.write(base.resolve("new.bundle"),UnityArchive.write(bundle(noTextCab,bytes("replaced pixels"))))
        val rejected=base.resolve("rejected.bundle")
        val e=assertThrows(UnityArchiveFileAdapt.Blocked::class.java){UnityArchiveFileAdapt.adapt(original,altered,rejected)}
        assertEquals(UnityArchiveFileAdapt.Reason.STREAM,e.reason)
        assertFalse(Files.exists(rejected));assertNoPending()
    }
    @Test fun actualRolandDoesNotLoseItsUnqualifiedReferenceGraph() {
        val fixture=System.getProperty("bybus.roland.fixture")
        assumeTrue("local Roland reference fixture not supplied",fixture!=null)
        val dir=Path.of(requireNotNull(fixture))
        val orig=dir.resolve("original.bundle");val incoming=dir.resolve("patched.bundle")
        val out=base.resolve("roland.bundle")
        val before=ModStore.digest(orig);val source=ModStore.digest(incoming)
        assertEquals(317210808L,UnityArchive.expandedSize(incoming))
        val error=assertThrows(UnityArchiveFileAdapt.Blocked::class.java){UnityArchiveFileAdapt.adapt(orig,incoming,out)}
        assertEquals(UnityArchiveFileAdapt.Reason.DEPENDENCY_TABLE,error.reason)
        assertFalse(Files.exists(out));assertEquals(before,ModStore.digest(orig));assertEquals(source,ModStore.digest(incoming))
        assertNoPending()
    }
    @Test fun actualAndroidHundredMegabytePairMatchesIndependentRepackExactly() {
        val folder=System.getProperty("bybus.large.compatible.fixture")
        assumeTrue("local accepted Android fixture not supplied",folder!=null)
        val root=Path.of(requireNotNull(folder))
        val orig=root.resolve("bybus-1.2-269-qa/p10807_assets_all_6fcedd077873cdc4d02e2d004da38936.bundle")
        val desired=root.resolve("bybus-static-independent-qa/independent.bundle")
        val expected=root.resolve("bybus-static-independent-qa/bybus.bundle")
        assertEquals(100504584L,UnityArchive.expandedSize(orig))
        assertEquals(102276608L,UnityArchive.expandedSize(desired))
        val output=base.resolve("large-android.bundle")
        val before=ModStore.digest(orig);val source=ModStore.digest(desired)
        UnityArchiveFileAdapt.adapt(orig,desired,output)
        assertEquals(ModStore.digest(expected),ModStore.digest(output))
        assertEquals(UnityArchive.entryContentDigest(desired),UnityArchive.entryContentDigest(output))
        assertEquals(before,ModStore.digest(orig));assertEquals(source,ModStore.digest(desired));assertNoPending()
    }
    @Test fun lateTextureFailureDiscardsSpoolAndNeverReplacesExistingOutput() {
        val cab=smallCab(firstClass=28)
        val source=UnityArchive.Serialized(cab)
        val changed=cab.copyOf().apply { this[source.objects.first().start]=85 }
        val a=Files.write(base.resolve("old.bundle"),UnityArchive.write(bundle(cab)))
        val b=Files.write(base.resolve("new.bundle"),UnityArchive.write(bundle(changed)))
        val out=base.resolve("candidate.bundle")
        assertThrows(IllegalArgumentException::class.java){UnityArchiveFileAdapt.adapt(a,b,out)}
        assertFalse(Files.exists(out));assertNoPending()
        Files.write(out,bytes("prior candidate"))
        assertThrows(IllegalArgumentException::class.java){UnityArchiveFileAdapt.adapt(a,b,out)}
        assertArrayEquals(bytes("prior candidate"),Files.readAllBytes(out));assertNoPending()
    }

    private fun assertNoPending(){
        Files.list(base).use { paths->assertFalse(paths.anyMatch { it.fileName.toString().endsWith(".tmp") }) }
    }
}
