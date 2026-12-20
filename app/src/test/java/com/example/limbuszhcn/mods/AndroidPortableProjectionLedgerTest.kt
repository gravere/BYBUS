package com.example.limbuszhcn.mods

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Exercises the real installer pair entry point without Android or a game process. */
class AndroidPortableProjectionLedgerTest {
    @get:Rule val tmp=TemporaryFolder()
    private val target="a".repeat(32)+"/"+"b".repeat(32)+"/__data"
    private val normal="10117_normal"
    private val awakened="10117_gacksung"
    private val w=32
    private val h=32
    private val original=ByteArray(w*h*4){i->(i*13+i/4).toByte()}
    // Keep changed samples on both sides of any half-page crop, including alpha=0.
    private val revised=original.copyOf().apply{
        this[0]=12;this[3]=0;this[(w*h-1)*4]=41;this[lastIndex]=0
    }

    @Test fun fullInlinePixelOnlyPortraitRoundTripsEverySampleAtOriginalDimensions() {
        val store=ModStore(tmp.newFolder().toPath())
        val p=store.import(pair(listOf(tex(normal,original)),listOf(tex(normal,revised))).inputStream(),"portrait.zip").item
        val a=p.assets.single{it.kind==ModStore.Kind.PORTRAIT}
        assertEquals(normal,a.target);assertFalse(p.enabled)
        val out=store.assetPath(p,a)
        assertEquals(w to h,SkinPixels.size(out,true))
        assertArrayEquals(revised,SkinPixels.rgba(out,true))
    }

    @Test fun changedSamplingMetadataFailsInsteadOfPublishingAnImageOnlyPack() {
        val bad=pair(listOf(tex(normal,original)),listOf(tex(normal,revised,colorSpace=1)))
        assertRejectedWithoutPublishing(bad,"像素以外的纹理属性变化")
    }

    @Test fun changedImageDimensionsCannotBeClaimedByLargerValidPng() {
        val bad=pair(listOf(tex(normal,original)),listOf(tex(normal,revised+revised,height=64)))
        assertRejectedWithoutPublishing(bad,"尺寸")
    }

    @Test fun changedAtlasPageOutsidePortraitRemainsUncoveredAfterFirstWrite() {
        val oldPage=tex("sd_atlas_page",original)
        val newPage=tex("sd_atlas_page",original.copyOf().apply{this[lastIndex]=111})
        assertRejectedWithoutPublishing(pair(listOf(tex(normal,original),oldPage),listOf(tex(normal,revised),newPage)),
            "1 个已修改纹理未完整转换")
    }

    @Test fun failureInSecondRequiredTextureDoesNotReturnOnlyTheFirstPortrait() {
        val path=tmp.newFolder().toPath()
        val stockBlocks=ByteArray(1024)
        val invalid=stockBlocks.copyOf().apply{this[lastIndex]=8}
        Files.write(path.resolve("original.bundle"),bundle(listOf(tex(normal,original),tex(awakened,stockBlocks,format=54))))
        Files.write(path.resolve("patched.bundle"),bundle(listOf(tex(normal,revised),tex(awakened,invalid,format=54))))
        var calls=0
        val error=assertThrows(PortableSkin.Incomplete::class.java) {
            PortableSkin.read(path,InstallerBundles.Entry("patched.bundle","fixture","original.bundle")){_,_,_,_->
                calls++
                Files.list(path).use{files->assertTrue(files.anyMatch{it.fileName.toString().startsWith("skin-")})}
                error("fixture late decode failure")
            }
        }
        assertEquals(1,calls);assertTrue(error.message.orEmpty().contains(awakened))
    }

    private fun assertRejectedWithoutPublishing(bytes:ByteArray,reason:String) {
        val root=tmp.newFolder().toPath()
        val store=ModStore(root)
        val prior=store.import(zip("Localize/jp/JP_guard.json" to """{"dataList":[{"id":"a","content":"existing"}]}""".toByteArray()).inputStream(),"prior.zip").item
        store.select(prior.id,true)
        ModActivation(store,false).prepare(emptyMap(),"511")
        val selection=Files.readAllBytes(root.resolve("selection.json"))
        val active=Files.readAllBytes(root.resolve("active.json"))
        val e=assertThrows(PortableSkin.Incomplete::class.java){store.import(bytes.inputStream(),"bad.zip")}
        assertTrue(e.message,e.message.orEmpty().contains(reason))
        assertEquals(listOf(prior.id),store.list().map{it.id})
        assertArrayEquals(selection,Files.readAllBytes(root.resolve("selection.json")))
        assertArrayEquals(active,Files.readAllBytes(root.resolve("active.json")))
        Files.list(root).use { paths -> assertFalse(paths.anyMatch{it.fileName.toString().startsWith("import-")}) }
    }

    private fun pair(old:List<ByteArray>,next:List<ByteArray>):ByteArray = zip(
        "fixture/original/$target" to bundle(old),"fixture/patched/$target" to bundle(next))
    private fun zip(vararg entries:Pair<String,ByteArray>):ByteArray = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { z->entries.forEach{(path,payload)->z.putNextEntry(ZipEntry(path));z.write(payload);z.closeEntry()} }
    }.toByteArray()
    private fun tex(name:String,bytes:ByteArray,height:Int=h,format:Int=4,colorSpace:Int=0):ByteArray {
        val id=name.toByteArray(Charsets.UTF_8)
        val nameBytes=(4+id.size+3) and -4
        val body=ByteBuffer.allocate(nameBytes+6*4+bytes.size+16).order(ByteOrder.LITTLE_ENDIAN)
        body.putInt(id.size).put(id).position(nameBytes)
        body.putInt(w).putInt(height).putInt(format).putInt(1).putInt(colorSpace).putInt(bytes.size).put(bytes)
        return body.array()
    }
    private fun bundle(objects:List<ByteArray>):ByteArray {
        val engine="6000.0.37f1"
        val meta=ByteArrayOutputStream();val pool=ByteArrayOutputStream()
        val word=ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        fun n(v:Long,size:Int=4){word.putLong(0,v);meta.write(word.array(),0,size)}
        fun node(name:String,level:Int=1,size:Int=4,flags:Int=0,align:Int=0):UnityTypeTree.Node {
            val offset=pool.size();pool.write("$name\u0000".toByteArray())
            return UnityTypeTree.Node(level,flags,0,offset,size,align)
        }
        val tree=listOf(node("Texture2D",0,-1),node("m_Name",1,-1,1,0x4000),node("size",2),node("data",2,1),
            node("m_Width"),node("m_Height"),node("m_TextureFormat"),node("m_MipCount"),node("m_ColorSpace"),
            node("image data",1,-1,1,0x4000),node("size",2),node("data",2,1),node("m_StreamData",1,16))
        meta.write("$engine\u0000".toByteArray());n(13);n(1,1);n(1);n(28);meta.write(ByteArray(19))
        n(tree.size.toLong());n(pool.size().toLong())
        for(t in tree){n(1,2);n(t.level.toLong(),1);n(t.flags.toLong(),1);n(t.type.toLong());n(t.name.toLong());n(t.bytes.toLong());n(0);n(t.meta.toLong());n(0,8)}
        meta.write(pool.toByteArray());n(0)
        n(objects.size.toLong());while((48+meta.size())%4!=0)meta.write(0)
        var relative=0
        for((i,payload) in objects.withIndex()) {n(i+1L,8);n(relative.toLong(),8);n(payload.size.toLong());n(0);relative+=payload.size}
        repeat(4){n(0)}
        val start=(48+meta.size()+15) and -16
        val cab=ByteArray(start+relative)
        ByteBuffer.wrap(cab).putInt(8,22).putInt(20,meta.size()).putLong(24,cab.size.toLong()).putLong(32,start.toLong())
        meta.toByteArray().copyInto(cab,48)
        relative=start
        for(p in objects){p.copyInto(cab,relative);relative+=p.size}
        return UnityArchive.write(UnityArchive.Bundle(8,"5.x.x",engine,listOf(UnityArchive.Entry("CAB-inline-portrait-fixture",4,cab))))
    }
}
