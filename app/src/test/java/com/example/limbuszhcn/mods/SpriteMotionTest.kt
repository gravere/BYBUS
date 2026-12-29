package com.example.limbuszhcn.mods

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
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

    @Test fun renamedLegacyRarHasActionableErrorAndNoInstalledPackage() {
        val root = tmp.root.toPath()
        val store = ModStore(root)
        val rar4 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1a, 0x07, 0x00)
        val failure = assertThrows(IllegalArgumentException::class.java) {
            store.import(rar4.inputStream(), "wrong.zip")
        }
        assertEquals("请先解压 RAR，保留原目录结构重新压成 ZIP 或 7z 后导入。直接改后缀无效。", failure.message)
        assertTrue(store.list().isEmpty())
        assertNoImportStage(root)
    }

    @Test fun renamedTruncatedRar5ReachesExactPreflightAndNeverDecodesOrInstalls() {
        val root = tmp.root.toPath()
        val rar5SignatureOnly = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1a, 0x07, 0x01, 0x00)
        var preflightCalls = 0
        var decodeCalls = 0
        val store = ModStore(root) { source, _ ->
            // The Android descriptor is unavailable on a host JVM. Use the store's existing
            // host seam and the exact production scanner; the actual Android opener is unmodified.
            preflightCalls++
            FileChannel.open(source).use { input ->
                Rar5Index.scan(input, Rar5Index.Limits(
                    ModStore.MAX_PACKAGE, ModStore.MAX_FILE, ModStore.MAX_PACKAGE, ModStore.MAX_ENTRIES
                ))
            }
            decodeCalls++
            error("Truncated RAR5 must fail before any decoder or staging")
        }
        val failure = assertThrows(IllegalArgumentException::class.java) {
            store.import(rar5SignatureOnly.inputStream(), "wrong.zip")
        }
        assertEquals("RAR5 缺少完整结束标记。请重新下载完整原档，或使用作者提供的 ZIP 或 7z 版。直接改后缀无效。", failure.message)
        assertEquals(1, preflightCalls)
        assertEquals(0, decodeCalls)
        assertTrue(store.list().isEmpty())
        assertNoImportStage(root)
    }

    private fun assertNoImportStage(root: Path) {
        Files.list(root).use { paths ->
            assertFalse(paths.anyMatch { it.fileName.toString().startsWith("import-") })
        }
    }

    @Test fun onlyUnreachableVariantsWithAnActiveSiblingRedirect() {
        fun seq(vararg ids:Long)=SkinTimeline.Sequence("test",ids.map {
            SkinTimeline.Part(it,0.0,1.0,0.0,1.0,false)
        })
        val names=mapOf(1L to "Actor_S5",2L to "Actor_Phase2_S5",
            3L to "Actor_Phase3_S5",4L to "Other_S5",5L to "Actor_S6")
        val stock=seq(1,2,3,4,5)
        assertEquals(mapOf(1L to 2L),SkinTimeline.redirects(listOf(stock to seq(2,4,5)),names))
        assertTrue(SkinTimeline.redirects(listOf(stock to seq(1,2,3)),names).isEmpty())
        assertTrue(SkinTimeline.redirects(listOf(stock to seq(2),stock to seq(3)),names).isEmpty())
        assertTrue(SkinTimeline.redirects(listOf(stock to seq(4,5)),names).isEmpty())
        // A clip absent in one scene can still be live in another. Exercise
        // that invariant without also introducing an unused third variant.
        val two=seq(1,2)
        assertTrue(SkinTimeline.redirects(listOf(two to seq(2),two to seq(1)),names).isEmpty())
        // Both live clips stay untouched. The orphan Phase3 has a unique
        // matching parent (1), never the unrelated sibling Phase2 (2).
        assertEquals(mapOf(3L to 1L),SkinTimeline.redirects(listOf(stock to seq(2),stock to seq(1)),names))
    }

    @Test fun endpointUsesTheObservedPoseAndTheVisualTrackOnly() {
        val rows=JSONArray()
            .put(JSONArray(listOf("body","attack",0,.12,"motion_1")))
            .put(JSONArray(listOf("body","attack",.987654328,1,"motion_2")))
            .put(JSONArray(listOf("body","other",.9,1,"motion_3")))
            .put(JSONArray(listOf(SkinTimeline.BODY,"director",.5,1,"motion_4")))
        val r=SpriteMotion.Resolver(JSONObject().put("motionTracks",rows))
        assertEquals(listOf("attack","other"),r.clips)
        assertEquals("motion_2",r.resolve("body","attack",1.0))
        assertNull(r.resolve("body","attack",.45))
        assertNull(r.resolve("prop","attack",1.0))
        assertNull(r.resolve("body","idle",1.0))
        assertEquals("motion_4",r.resolve(SkinTimeline.BODY,"director",1.0))
    }

    @Test fun projectOnlyReachableBodyClipsAtAuthoredTimes() {
        val first=SkinTimeline.Part(1,0.0,.25,.25,2.0,true)
        val next=SkinTimeline.Part(2,.75,.25,0.0,1.0,false)
        fun project(vararg parts:SkinTimeline.Part)=SkinTimeline.project(SkinTimeline.Sequence("a",parts.toList())) {
            when(it) {
                1L->SkinTimeline.Curve(1.0,listOf(SpriteMotion.Key(0f,18),SpriteMotion.Key(.5f,19)))
                2L->SkinTimeline.Curve(1.0,listOf(SpriteMotion.Key(0f,21)))
                else->null
            }
        }
        val rules=project(next,first,first,next,first.copy(clip=3))
        assertEquals(listOf(18L,19L,21L),rules.map { it.sprite })
        assertEquals(listOf(.125f,.75f,1f),rules.map { it.until })
        assertEquals(.25f,project(first.copy(hold=false),next)[1].until)
        assertTrue(project(first,next.copy(start=.125)).isEmpty())
        val rows=JSONArray().put(JSONArray(listOf(SkinTimeline.BODY,"a",.25,.5,"motion_1")))
        val resolver=SpriteMotion.Resolver(JSONObject().put("motionTracks",rows))
        assertNull(resolver.resolve(SkinTimeline.BODY,"a",.501))
        assertEquals("motion_1",resolver.resolve(SkinTimeline.BODY,"a",.3))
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

    @Test fun adjacentClockOnlyBridgesTheObservedClipAndNeverPicksAnAmbiguousFrame() {
        val rows=JSONArray()
        fun add(pose:String,start:Double,end:Double,key:String){
            rows.put(JSONArray().put(pose).put("attack").put(start).put(end).put(key))
        }
        add("skill2_2",.30,.40,"motion_3")
        add("skill2_1",.10,.20,"motion_1")
        add("skill2_1",.22,.26,"motion_2")
        val r=SpriteMotion.Resolver(JSONObject().put("motionTracks",rows))
        assertEquals(listOf("motion_1","motion_2","motion_3"),r.upcoming("attack",.01))
        assertEquals(listOf("motion_3"),r.upcoming("attack",.25))
        assertEquals("motion_3",r.resolve("skill2_2","attack",.2999))
        assertNull(r.resolve("skill2_2","attack",.15))
        assertNull(r.resolve("skill2_1","attack",.21))
        assertNull(r.resolve("skill2_2","different",.301))
        assertTrue(r.upcoming("attack",Double.NaN).isEmpty())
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
