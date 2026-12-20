package com.example.limbuszhcn.mods

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UnityTextureStreamingTest {
    @get:Rule val tmp=TemporaryFolder()
    private val dir get()=tmp.root.toPath()
    private val engine="6000.0.37f1"
    private val cab="CAB-streamed-exact-bc"
    private val target="d067a2332e9b45bbac4e403639ae40fe"

    private class Writer:ByteArrayOutputStream() {
        private val b=ByteBuffer.allocate(8).order(LITTLE_ENDIAN)
        fun int(n:Int)=write(b.putInt(0,n).array(),0,4)
        fun short(n:Int)=write(b.putShort(0,n.toShort()).array(),0,2)
        fun long(n:Long)=write(b.putLong(0,n).array(),0,8)
        fun text(s:String){write(s.toByteArray(Charsets.UTF_8));write(0)}
        fun align(n:Int){while(size()%n!=0)write(0)}
    }
    private data class Field(val name:String,val level:Int,val length:Int,val flags:Int=0,val meta:Int=0)
    private fun fields(path:String) = listOf(
        Field("root",0,-1),Field("m_Width",1,4),Field("m_Height",1,4),
        Field("m_TextureFormat",1,4),Field("m_MipCount",1,4),Field("m_CompleteImageSize",1,4),
        Field("m_ColorSpace",1,4),Field("image data",1,-1,1,0x4000),
        Field("Size",2,4),Field("Data",2,1),Field("m_StreamData",1,16+path.length)
    )
    private fun treeEntries(rows:List<Field>):Pair<List<UnityTypeTree.Node>,ByteArray> {
        val names=Writer()
        val nodes=rows.map { f ->
            val n=names.size()
            names.text(f.name)
            UnityTypeTree.Node(f.level,f.flags,0,n,f.length,f.meta)
        }
        return nodes to names.toByteArray()
    }
    private fun tree(path:String=""):UnityTypeTree = treeEntries(fields(path)).let{(nodes,strings)->
        UnityTypeTree(nodes,strings)
    }
    private fun texture(w:Int,h:Int,mips:Int,format:Int,block:ByteArray,path:String=""):ByteArray = Writer().apply {
        int(w);int(h);int(format);int(mips);int(block.size);int(1)
        if(path.isEmpty()){int(block.size);write(block)}else int(0)
        align(4);long(if(path.isEmpty())0L else 10L);int(if(path.isEmpty())0 else block.size)
        int(path.length)
        write(path.toByteArray())
    }.toByteArray()
    private fun inlineOnly(name:String,at:Long,n:Int):ByteArray=error("Unexpected external read: $name/$at/$n")

    @Test fun externallyStoredOddBc1MipTailMatchesTheExistingWriter() {
        // Odd 9x5, 4x2, 2x1: 6, 1, 1 BC1 blocks; each block has a distinct pattern.
        val bc=ByteArray(8*8){(it*19).toByte()}
        val path="fixture.resS"
        val bytes=texture(9,5,3,10,bc,path)
        val t=tree(path)
        var reads=0
        val read:(String,Long,Int)->ByteArray={name,at,n->
            assertEquals(path,name);assertEquals(10L,at);assertEquals(bc.size,n);reads++;bc
        }
        val old=UnityTexture.normalizeBounded(bytes,t,true,read,1024*1024)
        val out=ByteArrayOutputStream()
        val size=UnityTexture.writeNormalizedBounded(bytes,t,true,read,1024*1024,{
            assertEquals(0,out.size());assertEquals(old.size,it)
        },out)
        assertEquals(2,reads);assertEquals(old.size,size)
        assertArrayEquals(old,out.toByteArray())
    }

    @Test fun insufficientBudgetTruncatedOrTrailingBlocksAndFailedReservationWriteNothing() {
        val bc3=ByteArray(32)
        val normal=texture(8,4,1,12,bc3)
        val out=ByteArrayOutputStream()
        val denied:(Int)->Unit={error("Disk reservation denied")}
        assertThrows(UnityArchive.RewriteMemoryExceeded::class.java){
            UnityTexture.writeNormalizedBounded(normal,tree(),true,::inlineOnly,normal.size.toLong(),denied,out)
        }
        for(badLength in listOf(31,33)) {
            assertThrows(IllegalArgumentException::class.java){
                UnityTexture.writeNormalizedBounded(texture(8,4,1,12,ByteArray(badLength)),tree(),true,
                    ::inlineOnly,1024*1024,denied,out)
            }
        }
        assertThrows(IllegalStateException::class.java){
            UnityTexture.writeNormalizedBounded(normal,tree(),true,::inlineOnly,1024*1024,denied,out)
        }
        assertEquals(0,out.size())
    }

    @Test fun blockRowBoundIsSmallerThanARealAtlasSizeAndRetainsTransparentRgb() {
        val rgbaBytes=16*1024*1024
        val record=texture(2048,2048,1,12,transparentRedBc3())
        val budget=12L*1024*1024
        assertThrows(UnityArchive.RewriteMemoryExceeded::class.java){
            UnityTexture.normalizeBounded(record,tree(),true,::inlineOnly,budget)
        }
        var total=0;var maxChunk=0;var payload=0
        val sink=object:OutputStream(){
            override fun write(b:Int){fail("Unexpected single-byte write")}
            override fun write(b:ByteArray,off:Int,len:Int) {
                maxChunk=maxOf(maxChunk,len)
                if(total in 28 until 28+rgbaBytes){
                    assertTrue((0 until len).all { i -> b[off+i]==if(i%4==0)255.toByte() else 0.toByte() })
                    payload+=len
                }
                total+=len
            }
        }
        val n=UnityTexture.writeNormalizedBounded(record,tree(),true,::inlineOnly,budget,{assertEquals(0,total)},sink)
        assertEquals(rgbaBytes,payload)
        assertEquals(28+rgbaBytes+16,total)
        assertEquals(total,n)
        assertEquals(32768,maxChunk)
    }

    private fun transparentRedBc3()=ByteArray(4*1024*1024) { i ->
        if(i%16==9)0xf8.toByte() else 0.toByte()
    }

    // Synthetic whole Android pair with a full-size BC3 atlas and enough
    // unmodified content to use the same file-backed path as very large Mods.
    private fun makeBundle(path:Path,texture:ByteArray,platform:Int=13):Path {
        val texBytes=(texture.size+7) and -8
        val peers=12
        val peerBytes=6*1024*1024
        val meta=Writer()
        meta.text(engine);meta.int(platform);meta.write(1);meta.int(2)
        for((kind,rows) in listOf(28 to fields(""),49 to listOf(Field("root",0,-1)))) {
            meta.int(kind);meta.write(ByteArray(19))
            val(nodes,strings)=treeEntries(rows)
            meta.int(nodes.size);meta.int(strings.size)
            for(node in nodes){
                meta.short(1);meta.write(node.level);meta.write(node.flags)
                meta.int(node.type);meta.int(node.name);meta.int(node.bytes);meta.int(0);meta.int(node.meta);meta.long(0)
            }
            meta.write(strings);meta.int(0)
        }
        meta.int(1+peers);meta.align(4)
        meta.long(1);meta.long(0);meta.int(texture.size);meta.int(0)
        repeat(peers){i->
            meta.long((i+2).toLong());meta.long(texBytes+i.toLong()*peerBytes);meta.int(peerBytes);meta.int(1)
        }
        repeat(4){meta.int(0)}
        val hdr=ByteArray((48+meta.size()+15) and -16)
        val cabBytes=hdr.size+texBytes+peers.toLong()*peerBytes
        ByteBuffer.wrap(hdr).putInt(8,22).putInt(20,meta.size()).putLong(24,cabBytes).putLong(32,hdr.size.toLong())
        meta.toByteArray().copyInto(hdr,48)
        val chunk=ByteArray(128*1024){31}
        Files.newOutputStream(path).buffered().use{ sink->
            sink.write(UnityArchive.fileBundlePrefix(8,"5.x.x",engine,listOf(UnityArchive.FileEntry(cab,4,cabBytes))))
            sink.write(hdr);sink.write(texture);sink.write(ByteArray(texBytes-texture.size))
            repeat(peers*peerBytes/chunk.size){sink.write(chunk)}
        }
        return path
    }

    @Test fun userImportAndCandidateKeepEveryRowAndExactPixelsWithoutReplacingStock() {
        val root=Files.createDirectories(dir.resolve("game/files/UnityCache/Shared"))
        val stock=Files.createDirectories(root.resolve("cache").resolve(target)).resolve("__data")
        makeBundle(stock,texture(4,4,1,4,ByteArray(64)))
        val before=ModStore.digest(stock)
        val incoming=makeBundle(dir.resolve("declared.bundle"),texture(2048,2048,1,12,transparentRedBc3()))
        val manifest="""{"schema":1,"name":"Exact streaming atlas","assets":[{"kind":"BUNDLE","file":"declared.bundle","target":"$target"}]}"""
        val zip=dir.resolve("import.zip")
        ZipOutputStream(Files.newOutputStream(zip)).use { z ->
            z.putNextEntry(ZipEntry("bybus-mod.json"));z.write(manifest.toByteArray());z.closeEntry()
            z.putNextEntry(ZipEntry("declared.bundle"));Files.copy(incoming,z);z.closeEntry()
        }
        val store=ModStore(dir.resolve("mods"))
        val item=store.import(Files.newInputStream(zip),"import.zip").item
        assertFalse(item.enabled)
        val result=ModActivation(store).prepareCandidate(item,mapOf("shared" to root),"511")
        assertNotNull(result.generation)
        assertFalse(Files.exists(store.root.resolve("active.json")))
        assertFalse(store.list().single().enabled)
        assertEquals(before,ModStore.digest(stock))
        val candidate=Files.walk(store.root.resolve("generations")).use{ it.filter { p->
            p.fileName.toString().startsWith("resource-")
        }.findFirst().orElseThrow() }
        RandomAccessFile(candidate.toFile(),"r").use { f ->
            val source=UnityArchive.Source(f)
            assertEquals(13,source.table.platform)
            assertEquals((1L..13L).toList(),source.table.objects.map{it.pathId})
            val row=source.objects.getValue(1L)
            val hdr=ByteBuffer.wrap(source.prefix(row,28)).order(LITTLE_ENDIAN)
            assertEquals(2048,hdr.getInt(0));assertEquals(2048,hdr.getInt(4))
            assertEquals(4,hdr.getInt(8));assertEquals(1,hdr.getInt(12));assertEquals(1,hdr.getInt(20))
            val expected=16*1024*1024
            assertEquals(expected,hdr.getInt(16));assertEquals(expected,hdr.getInt(24))
            assertEquals(28+expected+16,row.size)
            val block=ByteArray(16384)
            for(offset in 0 until expected step block.size) {
                source.readObject(row,28+offset,block,block.size)
                assertTrue(block.indices.all { i -> block[i]==if(i%4==0)255.toByte() else 0.toByte() })
            }
        }
    }

    @Test fun twoActualPublishedRolandTexturesStreamToIndependentAllMipOracles() {
        val sourcePath=System.getProperty("bybus.roland.original.cab")
        assumeTrue("Authorized Roland PC CAB not supplied",sourcePath!=null)
        val pc=Path.of(requireNotNull(sourcePath))
        val android=Path.of(requireNotNull(System.getProperty("bybus.roland.fixture"))).resolve("patched.bundle")
        assertEquals("3cb021359c8792fcf6fc8d0e6cbc294991e61548cfee6686b4ee8e1c667458cd",ModStore.digest(pc))
        assertEquals("f1a1105e8913b8e56d6921eeeae63e92f213c13545281edd24e728da19f1358a",ModStore.digest(android))
        val actual=mapOf(
            6485223101029956005L to Triple(1,16777216,"2f73cf2de7d1808878b6a22c9efc73c9ec3442d11e98dbbc9bf7b9eae4d9f65c"),
            4334679787025257544L to Triple(9,349524,"9e62930439fcae2c30112e2b1ccfd39a0c650a61e9fe654fef9c971a0d5f54aa")
        )
        RandomAccessFile(pc.toFile(),"r").use { a ->
            RandomAccessFile(android.toFile(),"r").use { b ->
                val source=UnityArchive.Source(a);val other=UnityArchive.Source(b)
                assertEquals(19,source.table.platform);assertEquals(13,other.table.platform)
                for((id,oracle) in actual) {
                    val row=source.objects.getValue(id);val port=other.objects.getValue(id)
                    assertEquals(28,row.classId);assertEquals(row.classId,port.classId);assertEquals(row.type,port.type)
                    assertTrue(source.table.sameTypeAt(other.table,row.type))
                    val tree=source.table.trees[row.type]!!
                    val raw=source.bytes(row);val fields=tree.fields(raw,true)
                    fun at(name:String)=fields.getValue(name).first
                    val old=ByteBuffer.wrap(raw).order(LITTLE_ENDIAN)
                    assertEquals(12,old.getInt(at("m_TextureFormat")));assertEquals(oracle.first,old.getInt(at("m_MipCount")))
                    val start=at("image data")+4
                    val digest=MessageDigest.getInstance("SHA-256")
                    var before=0;var imageBytes=0;var largestPixelWrite=0
                    val sink=object:OutputStream(){
                        override fun write(n:Int){throw AssertionError("An entire serialized field is expected")}
                        override fun write(p:ByteArray,off:Int,len:Int){
                            if(before==0) {
                                assertEquals(start,len)
                                val want=raw.copyOf(start)
                                ByteBuffer.wrap(want).order(LITTLE_ENDIAN).putInt(at("m_TextureFormat"),4)
                                    .putInt(at("m_CompleteImageSize"),oracle.second).putInt(at("image data"),oracle.second)
                                assertArrayEquals(want,p.copyOfRange(off,off+len))
                            } else if(before in start until start+oracle.second) {
                                assertTrue(before+len<=start+oracle.second)
                                imageBytes+=len;largestPixelWrite=maxOf(largestPixelWrite,len);digest.update(p,off,len)
                            }
                            before+=len
                        }
                    }
                    val budget=12L*1024*1024
                    if(oracle.first==1)assertThrows(UnityArchive.RewriteMemoryExceeded::class.java) {
                        UnityTexture.normalizeBounded(raw,tree,true,source::resolveStream,budget)
                    }
                    val count=UnityTexture.writeNormalizedBounded(raw,tree,true,source::resolveStream,budget,
                        { assertEquals(0,before) },sink)
                    assertEquals(before,count);assertEquals(oracle.second,imageBytes)
                    assertEquals(oracle.third,digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)})
                    assertTrue(largestPixelWrite<=old.getInt(at("m_Width"))*16)
                    println("Roland texture $id: "+oracle.first+" mips; $imageBytes oracle-verified RGBA bytes; max decoded write $largestPixelWrite")
                }
            }
        }
    }

    @Test fun originalRolandInputNeverPublishesAPartialAndroidGeneration() {
        val p=System.getProperty("bybus.roland.original.archive")
        assumeTrue("Authorized Roland PC archive not supplied",p!=null)
        val zip=Path.of(requireNotNull(p))
        assertEquals("40c9a43c9f87314c1f29f0dbad9c289a5545378a3881b01fa0a4a4d5ade47049",ModStore.digest(zip))
        val stockDir=System.getProperty("bybus.roland.fixture")
        requireNotNull(stockDir)
        val root=Files.createDirectories(dir.resolve("game/files/UnityCache/Shared"))
        val stock=Path.of(stockDir).resolve("original.bundle")
        val installed=Files.createDirectories(root.resolve("cache").resolve("de76ce7d7730494ea8a8e1d0fa7ce747")).resolve("__data")
        Files.copy(stock,installed)
        val store=ModStore(dir.resolve("mods"))
        val package_=try {
            store.import(Files.newInputStream(zip),"roland-original.7z").item
        } catch (e:PortableSkin.Incomplete) {
            println("Original Roland normal import remains blocked: "+e.message)
            assertTrue(store.list().isEmpty())
            assertFalse(Files.exists(store.root.resolve("active.json")))
            return
        }
        assertEquals(setOf(ModStore.Kind.BUNDLE),package_.kinds) // A dormant raw resource is not a port.
        val blocked=assertThrows(ModActivation.Blocked::class.java) {
            ModActivation(store).prepareCandidate(package_,mapOf("shared" to root),"511")
        }
        assertEquals(ModActivation.Category.UNVERIFIED_TARGET,blocked.category)
        assertFalse(Files.exists(store.root.resolve("active.json")))
        assertFalse(store.list().single().enabled)
        assertEquals(ModStore.digest(stock),ModStore.digest(installed))
    }
}
