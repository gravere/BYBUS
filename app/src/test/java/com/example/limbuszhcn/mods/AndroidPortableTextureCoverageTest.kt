package com.example.limbuszhcn.mods

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AndroidPortableTextureCoverageTest {
    @get:Rule val tmp=TemporaryFolder()
    @Test fun successfullyWrittenWholePortraitsAreRequiredForEachChangedTexture() {
        PortableSkin.AndroidTextureCoverage(emptySet()).requireComplete()
        val coverage=PortableSkin.AndroidTextureCoverage(setOf(4L,5L))
        val portrait=part(ModStore.Kind.PORTRAIT,32,32)
        coverage.recordWholePortrait(4L,portrait,32,32)
        val error=assertThrows(PortableSkin.Incomplete::class.java){coverage.requireComplete()}
        assertTrue(error.message.orEmpty().contains("1 个已修改纹理"))
        coverage.recordWholePortrait(5L,portrait,32,32);coverage.requireComplete()
    }
    @Test fun halfPageCropAndFullSizeTightMaskedFrameCannotClaimTheTexturePage() {
        val coverage=PortableSkin.AndroidTextureCoverage(setOf(4L))
        for(frame in listOf(part(ModStore.Kind.FRAME,32,32),part(ModStore.Kind.FRAME,32,64))) {
            assertThrows(PortableSkin.Incomplete::class.java){coverage.recordWholePortrait(4L,frame,32,64)}
            assertThrows(PortableSkin.Incomplete::class.java){coverage.requireComplete()}
        }
    }
    @Test fun validButSmallerPngAndMissingWriteNeverCountAsCompletedPortraits() {
        val coverage=PortableSkin.AndroidTextureCoverage(setOf(4L))
        val crop=part(ModStore.Kind.PORTRAIT,32,32)
        assertThrows(PortableSkin.Incomplete::class.java){coverage.recordWholePortrait(4L,crop,32,64)}
        assertThrows(PortableSkin.Incomplete::class.java){coverage.requireComplete()}
        val absent=SkinPack.Part(ModStore.Kind.PORTRAIT,"10117_normal",tmp.newFolder().toPath().resolve("not-written.png"))
        assertThrows(IOException::class.java){coverage.recordWholePortrait(4L,absent,32,64)}
        assertThrows(PortableSkin.Incomplete::class.java){coverage.requireComplete()}
    }
    private fun part(kind:ModStore.Kind,w:Int,h:Int):SkinPack.Part {
        val file=tmp.newFile().toPath()
        // Mostly transparent pixels, as a tight mesh may leave outside its triangles.
        val data=ByteArray(w*h*4).apply{this[0]=4;this[3]=(-1).toByte()}
        Files.write(file,ModPortraitImage.png(data,0,w,h))
        return SkinPack.Part(kind,if(kind==ModStore.Kind.FRAME)"10117/idle.png" else "10117_normal",file)
    }
    @Test fun exactMetadataAndOnlyTextureBytesCanRemainPortable() {
        pair(28,ByteArray(32),ByteArray(32).apply{this[31]=1}) { a,b ->
            assertEquals(setOf(1L),PortableSkin.androidTextureOnlyChanges(a,b))
        }
    }
    @Test fun sameRootDoesNotHideChangedParticleComponent() {
        pair(198,ByteArray(32),ByteArray(32).apply{this[31]=1}) { a,b ->
            val e=assertThrows(PortableSkin.Incomplete::class.java){PortableSkin.androidTextureOnlyChanges(a,b)}
            assertTrue(e.message.orEmpty().contains("粒子与特效组件"))
        }
    }
    @Test fun differencePastFirstComparisonChunkCannotHideInTransform() {
        val length=256*1024+7
        pair(4,ByteArray(length),ByteArray(length).apply{this[lastIndex]=1}) { a,b ->
            val e=assertThrows(PortableSkin.Incomplete::class.java){PortableSkin.androidTextureOnlyChanges(a,b)}
            assertTrue(e.message.orEmpty().contains("对象与变换层级"))
        }
    }
    private fun pair(type:Int,old:ByteArray,next:ByteArray,check:(UnityArchive.Source,UnityArchive.Source)->Unit) {
        val a=tmp.newFile().toPath();val b=tmp.newFile().toPath()
        Files.write(a,bundle(type,old));Files.write(b,bundle(type,next))
        RandomAccessFile(a.toFile(),"r").use { x->RandomAccessFile(b.toFile(),"r").use { y->
            check(UnityArchive.Source(x),UnityArchive.Source(y))
        } }
    }
    // Serialized-field comparison fixtures only. These bytes are never rendered or installed.
    private fun bundle(type:Int,payload:ByteArray):ByteArray {
        val meta=ByteArrayOutputStream();val word=ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        fun n(v:Long,w:Int=4){if(w==8)word.putLong(0,v)else word.putInt(0,v.toInt());meta.write(word.array(),0,w)}
        val engine="6000.0.37f1"
        meta.write("$engine\u0000".toByteArray());n(13);meta.write(0);n(1);n(type.toLong());meta.write(ByteArray(19))
        n(1);while((48+meta.size())%4!=0)meta.write(0);n(1,8);n(0,8);n(payload.size.toLong());n(0)
        repeat(4){n(0)}
        val start=(48+meta.size()+15) and -16
        val cab=ByteArray(start+payload.size)
        ByteBuffer.wrap(cab).putInt(8,22).putInt(20,meta.size()).putLong(24,cab.size.toLong()).putLong(32,start.toLong())
        meta.toByteArray().copyInto(cab,48);payload.copyInto(cab,start)
        return UnityArchive.write(UnityArchive.Bundle(8,"5.x.x",engine,listOf(UnityArchive.Entry("CAB-shape-comparison-only",4,cab))))
    }
}
