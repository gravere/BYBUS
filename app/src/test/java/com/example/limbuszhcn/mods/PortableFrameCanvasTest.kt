package com.example.limbuszhcn.mods

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path

class PortableFrameCanvasTest {
    @get:Rule val tmp=TemporaryFolder()

    @Test fun alreadyRepresentableCanvasDoesNotChangePixelsOrPlacement() {
        val data=pixels(7,5)
        val canvas=requireNotNull(PortableFrameCanvas.fit(7,5,-.7,.5,.24,-.6))
        assertFalse(canvas.rebased)
        assertEquals(0,canvas.left)
        assertEquals(0,canvas.bottom)
        assertEquals(-.7,canvas.width,0.0)
        assertEquals(-.6,canvas.y,0.0)
        assertSame(data,canvas.pixels(data))
    }

    @Test fun fitsAllPixelCentersAndEdgesWithMirrorAndFractionalOutsideOrigins() {
        for (x in listOf(-1.0000001,-1.361194,2.75,3.25))
            for (y in listOf(-1.5,-2.38354,2.01,2.99))
                for (fx in listOf(-1.0,1.0)) for(fy in listOf(-1.0,1.0)) {
                    val w=57;val h=47;val width=fx*.57;val height=fy*.47
                    val canvas=requireNotNull(PortableFrameCanvas.fit(w,h,width,height,x,y))
                    assertTrue(canvas.rebased)
                    assertTrue(canvas.x in 0.0..1.0 && canvas.y in 0.0..1.0)
                    equivalence(canvas,w,h,width,height,x,y)
                }
    }

    @Test fun paddingAfterAtlasReversalAndMaskNeverChangesAnyCroppedPixel() {
        val w=21;val h=17
        val shape=requireNotNull(PortableFrameCanvas.fit(w,h,-1.1,2.1,2.477,-1.361194))
        // These are the four orientations accepted by the existing atlas crop.
        // Add some zeroed corner texels as expected from a tight sprite mesh.
        val input=pixels(w,h)
        for(flip in 0..3) {
            val crop=ByteArray(w*h*4)
            for(yy in 0 until h)for(xx in 0 until w) {
                val x=if(flip and 1!=0)w-1-xx else xx
                val y=if(flip and 2!=0)h-1-yy else yy
                val n=(y*w+x)*4
                if(xx+yy>3)input.copyInto(crop,(yy*w+xx)*4,n,n+4)
            }
            verifyEmbedding(shape,w,h,crop,shape.pixels(crop))
        }
    }

    @Test fun badAnchorsRejectBeforeAllocationOrUpload() {
        assertFalse(PortableFrameCanvas.sourcePivot(134,100f,Float.NaN))
        assertFalse(PortableFrameCanvas.sourcePivot(134,0f,-1.361194f))
        assertFalse(PortableFrameCanvas.sourcePivot(134,100f,99999f))
        assertFalse(PortableFrameCanvas.sourcePivot(2048,100f,-2f))
        assertNull(PortableFrameCanvas.fit(2048,2048,.5,-.7,-1.361,0.0))
        assertNull(PortableFrameCanvas.fit(466,134,4.66,90.0,.4,-1.361))
        assertNull(PortableFrameCanvas.fit(466,134,Double.POSITIVE_INFINITY,1.34,.4,-1.361))
        assertNull(PortableFrameCanvas.fit(466,134,4.66,1.34,Double.NaN,-1.361))
        val shifted=PortableSkin.Axes(1f,20f,0f,240f)
        assertTrue(shifted.requiresCanvas(466,134,100f,.463f,.5f))
        assertNull(shifted.canvas(466,134,100f,.463f,.5f))
    }

    @Test fun generationAndExistingRuntimeUseExactUnscaledRowsForRebasedCanvas() {
        val w=600;val h=48
        val shape=requireNotNull(PortableFrameCanvas.fit(w,h,-6.0,.48,.175,-1.361194))
        val rgba=shape.pixels(pixels(w,h))
        val dir=tmp.newFolder().toPath()
        val frame=JSONObject().put("kind","FRAME").put("target","10115/skill2_6_e.png").put("file","frame.png")
        val other=JSONObject().put("kind","FRAME").put("target","10115/Normal.png").put("file","normal.png")
        val style=JSONObject().put("kind","STYLE").put("target","10115/style.json").put("file","style.json")
        val spec=JSONObject().put("placement",shape.placement()).put(PortableFrameCanvas.MARKER,true)
        Files.write(dir.resolve("frame.png"),ModPortraitImage.png(rgba,0,shape.w,shape.h))
        Files.write(dir.resolve("normal.png"),ModPortraitImage.png(pixels(600,48),0,600,48))
        ModStore.writeJson(dir.resolve("style.json"),JSONObject().put("portableVisuals",true).put("frame",
            JSONObject().put("skill2_6_e",spec)))
        val rows=JSONArray(listOf(style,frame,other))
        SkinBattleFrames.compile(dir,rows)
        assertFalse(frame.has("render"))
        assertTrue(other.has("render"))
        val runtime=SkinRuntime(dir,rows)
        val wire=requireNotNull(runtime.request("skin-frame","10115/skill2_6_e"))
        assertTrue(wire.endsWith("|G"+listOf(shape.width,shape.height,shape.x,shape.y).joinToString(",")))
        val read=requireNotNull(runtime.request("skin-raw","frame.png")).split('|')
        assertEquals(listOf(shape.w,shape.h),read.drop(1).map{it.toInt()})
        assertArrayEquals(rgba,Files.readAllBytes(Path.of(read.first())))
    }

    @Test fun rebasedIdleWithDeclaredSpineLoopIsRejectedRatherThanDroppingTheLoop() {
        val dir=tmp.newFolder().toPath()
        val idle=JSONObject().put("kind","FRAME").put("target","10115/idle.png").put("file","idle-frame.png")
        fun row(kind:String,target:String,file:String)=JSONObject().put("kind",kind).put("target","10115/"+target).put("file",file)
        val rows=JSONArray(listOf(
            row("STYLE","style.json","style.json"),idle,
            row("SPINE","owned_idle.json","idle-spine.json"),
            row("SPINE","owned_idle.atlas","idle-spine.atlas")
        ))
        ModStore.writeJson(dir.resolve("style.json"),JSONObject().put("portableVisuals",true)
            .put("frame",JSONObject().put("idle",JSONObject().put(PortableFrameCanvas.MARKER,true)))
            .put("spine",JSONObject().put("owned_idle","sd")))
        ModStore.writeJson(dir.resolve("idle-spine.json"),JSONObject())
        val error=assertThrows(PortableSkin.Incomplete::class.java) { SkinIdle.compile(dir,rows) }
        assertTrue(error.message.orEmpty().contains("骨骼动画"))
        assertFalse(idle.has("sheet"))
        assertFalse(Files.exists(dir.resolve("idle-0.png")))
    }

    @Test fun actualRolandSkillSpriteRebasesExactDecodedCrop() {
        val base=fixture("BYBUS_ROLAND_CURRENT","6eefb11fccbae43027b8cdaaf2e802fa6be2fdceca277247c863aa2cfef2ccf0")
        val patch=fixture("BYBUS_ROLAND_RAW_PATCH","f1a1105e8913b8e56d6921eeeae63e92f213c13545281edd24e728da19f1358a")
        val cropPath=fixture("BYBUS_ROLAND_SKILL_CROP","674953ea05d46dc2dba6080345907984b34b0eeee070fdc5ef7b7012fd6baf39")
        val stock=sprite(base,-1246896152420593471L)
        val next=sprite(patch,-4822028207198846337L)
        assertEquals(stock,next)
        assertEquals("skill2_6_e",next.name)
        assertEquals(466,next.w)
        assertEquals(134,next.h)
        assertEquals(100f,next.ppu,0f)
        assertEquals(-1.361194f,next.y,0f)
        assertTrue(PortableFrameCanvas.sourcePivot(next.h,next.ppu,next.y))
        val crop=SkinPixels.rgba(cropPath,false)
        assertTrue(crop.indices.any{it%4==3 && crop[it].toInt()!=0})
        // Exercise signed placement with the same serialized shape and
        // independently decoded real source RGBA, not a zero-filled decoder.
        val width=-next.w.toDouble()/next.ppu;val height=next.h.toDouble()/next.ppu
        val shape=requireNotNull(PortableFrameCanvas.fit(next.w,next.h,width,height,next.x.toDouble(),next.y.toDouble()))
        assertEquals(466,shape.w)
        assertEquals(317,shape.h)
        assertEquals(183,shape.bottom)
        equivalence(shape,next.w,next.h,width,height,next.x.toDouble(),next.y.toDouble())
        val rebased=shape.pixels(crop)
        val out=tmp.newFile().toPath()
        Files.write(out,ModPortraitImage.png(rebased,0,shape.w,shape.h))
        verifyEmbedding(shape,next.w,next.h,crop,SkinPixels.rgba(out,false))
    }

    private data class Sprite(val name:String,val w:Int,val h:Int,val ppu:Float,val x:Float,val y:Float)
    private fun sprite(p:Path,id:Long):Sprite = RandomAccessFile(p.toFile(),"r").use { input ->
        val source=UnityArchive.Source(input)
        val row=source.objects.getValue(id)
        assertEquals(213,row.classId)
        val bytes=source.bytes(row)
        val tree=requireNotNull(source.table.trees[row.type])
        val fields=tree.fields(bytes,true)
        val data=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val rect=fields.getValue("m_Rect").first
        val pivot=fields.getValue("m_Pivot").first
        Sprite(source.name(row),data.getFloat(rect+8).toInt(),data.getFloat(rect+12).toInt(),
            data.getFloat(fields.getValue("m_PixelsToUnits").first),data.getFloat(pivot),data.getFloat(pivot+4))
    }

    private fun fixture(varname:String,sha:String):Path {
        val p=System.getenv(varname)?.let(Path::of)
        assumeTrue("$varname is an optional file",p!=null && Files.isRegularFile(p))
        return requireNotNull(p).also { assertEquals(sha,ModStore.digest(it)) }
    }
    private fun pixels(w:Int,h:Int):ByteArray=ByteArray(w*h*4){i->((i*29+i/17)%256).toByte()}
    private fun equivalence(canvas:PortableFrameCanvas,w:Int,h:Int,width:Double,height:Double,x:Double,y:Double) {
        for (i in 0..w*2) {
            val t=i*.5
            assertEquals((t/w-x)*width,((t+canvas.left)/canvas.w-canvas.x)*canvas.width,5e-12)
        }
        for (i in 0..h*2) {
            val t=i*.5
            assertEquals((t/h-y)*height,((t+canvas.bottom)/canvas.h-canvas.y)*canvas.height,5e-12)
        }
    }
    private fun verifyEmbedding(shape:PortableFrameCanvas,w:Int,h:Int,crop:ByteArray,padded:ByteArray) {
        assertEquals(shape.w*shape.h*4,padded.size)
        for(y in 0 until shape.h)for(x in 0 until shape.w) {
            val col=x-shape.left;val row=y-shape.bottom
            val shift=(y*shape.w+x)*4
            for(c in 0..3)
                assertEquals(if(col in 0 until w && row in 0 until h)crop[(row*w+col)*4+c] else 0.toByte(),padded[shift+c])
        }
    }
}
