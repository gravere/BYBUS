package com.example.limbuszhcn.mods

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class SpriteMotionTest {
    @get:Rule val tmp=TemporaryFolder()

    @Test fun routeOnlyCompressedAtlasesThroughTheCrunchDecoder() {
        for (format in listOf(10,12,28,29)) {
            val blocks = ByteArray(if (format==12 || format==29) 16 else 8)
            var calls=0
            val plain=UnityTexture.decodeBlocks(if (format>=28) byteArrayOf(9) else blocks,4,4,1,format) { data,w,h,levels,alpha ->
                calls++
                assertArrayEquals(byteArrayOf(9),data)
                assertEquals(listOf(4,4,1),listOf(w,h,levels))
                assertEquals(format==29,alpha)
                blocks
            }
            assertEquals(if (format>=28) 1 else 0,calls)
            assertEquals(64,plain.size)
        }
        assertTrue(runCatching { UnityTexture.decodeBlocks(ByteArray(0),4,4,1,29) { _,_,_,_,_ -> ByteArray(8) } }.isFailure)
    }

    @Test fun renamedRarHasActionableErrorAndNoInstalledPackage() {
        val store=ModStore(tmp.root.toPath())
        val bytes=byteArrayOf(0x52,0x61,0x72,0x21,0x1a,0x07,0x01,0x00)
        val failure=runCatching { store.import(bytes.inputStream(),"wrong.zip") }.exceptionOrNull()
        assertTrue(failure?.message.orEmpty().contains("RAR"))
        assertTrue(store.list().isEmpty())
    }

    @Test fun matchesRendererAndTimeNotSharedReferencePoolOrder() {
        val before=mapOf(9 to listOf(SpriteMotion.Key(0f,1),SpriteMotion.Key(.5f,2)))
        val after=mapOf(87 to listOf(SpriteMotion.Key(0f,13)),
            9 to listOf(SpriteMotion.Key(0f,4),SpriteMotion.Key(.3f,5),SpriteMotion.Key(.7f,6)))
        val rows=SpriteMotion.pair("action_1",before,after)
        assertEquals(listOf(1L to 4L,1L to 5L,2L to 5L,2L to 6L),rows.map { it.source to it.target })
        assertEquals(listOf(0f,.3f,.5f,.7f),rows.map { it.from })
        assertTrue(SpriteMotion.pair("../other",before,after).isEmpty())
    }

    @Test fun unityEndMarkerIsNotAKeyAndNeverCarriesASample() {
        val buf=ByteBuffer.allocate(76).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(1).putInt(234).putInt(0).putInt(0).putLong(0).putInt(212).put(23).put(1).putShort(0)
        buf.putInt(9).putFloat(-Float.MAX_VALUE).putInt(1).putInt(0).putLong(0).putLong(0)
        buf.putFloat(Float.POSITIVE_INFINITY).putInt(0).putShort(0).putShort(1)
        fun decode()=SpriteMotion.decode(buf,0..31,32..75,listOf(57L),0f,1f)
        assertEquals(listOf(SpriteMotion.Key(0f,57)),decode()[234])
        buf.putFloat(36,Float.POSITIVE_INFINITY)
        assertTrue(runCatching{decode()}.isFailure)
        buf.putFloat(36,0f).putFloat(60,23f)
        assertTrue(runCatching{decode()}.isFailure)
    }

    @Test fun selectionDoesNotLeakBetweenActionsOrUsers() {
        val rows=JSONArray()
        fun add(clip:String,from:Double,to:Double,key:String){
            rows.put(JSONArray().put("idle").put(clip).put(from).put(to).put(key))
        }
        add("one",0.0,.4,"motion_0");add("one",.4,1.0,"motion_1");add("two",0.0,1.0,"motion_2")
        fun rules()=SpriteMotion.Resolver(JSONObject().put("motionTracks",rows))
        assertEquals("motion_0",rules().resolve("idle","one",.3))
        assertEquals("motion_1",rules().resolve("idle","one",.4))
        assertEquals("motion_2",rules().resolve("idle","two",.3))
        assertNull(rules().resolve("idle","two",Double.NaN))
        assertNull(rules().resolve("idle","three",.1))
        add("two",.5,.7,"motion_0")
        assertNull(rules().resolve("idle","two",.6))
        add("two",.8,.9,"../other")
        assertTrue(runCatching{rules()}.isFailure)
    }

    @Test fun literalNamesWinAndRangesAreBounded() {
        val rows=JSONArray()
        listOf("skill1_3~6","skill1_4","skill1_6,8","skill2_1~999").forEachIndexed { i,frame->
            rows.put(JSONObject().put("kind","FRAME").put("target","10916/$frame.png").put("file","f$i"))
        }
        val skin=SkinRuntime(tmp.root.toPath(),rows)
        fun request(s:String)=skin.request("skin-frame","10916/$s")?.substringBefore('|')?.substringAfterLast(java.io.File.separator)
        assertEquals("f0",request("skill1_3"))
        assertEquals("f1",request("skill1_4"))
        assertNull(request("skill1_6"))
        assertNull(request("skill1_7"))
        assertEquals("f2",request("skill1_8"))
        assertNull(request("skill2_2"))
    }
}
