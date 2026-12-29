package com.example.limbuszhcn.mods

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Paths

class ModPresentationContentTest {
    private fun row(kind:String,target:String,key:Char,file:String=target)=JSONObject()
        .put("kind",kind).put("target",target).put("file",file).put("sha256",key.toString().repeat(64))
    private val pose=row("FRAME","10315/idle.png",'a')
    private val style=row("STYLE","10315/style.json",'b')
    private val voice=row("VOICE","10315/battle_break_10315_1",'c')
    private val locale=row("LOCALE","10315/skillList/one",'d')
    private fun runtime(key:String,vararg entries:JSONObject)=SkinRuntime(Paths.get(key),JSONArray(entries.toList()))

    @Test fun languageChangesAndRepackingDoNotRestartFramesOrMuteCurrentSpeech() {
        val first=runtime("old",pose,style,voice)
        val next=runtime("new",voice,locale,style,row("FRAME","10315/idle.png",'a',"renumbered"))
        for(k in listOf("skin-visual-content","skin-audio-content")) {
            val original=first.request(k,"old")
            assertEquals(64,original?.length)
            assertEquals(original,next.request(k,"new"))
            assertNull(next.request(k,"old"))
        }
        assertNull(runtime("off",locale).request("skin-audio-content","off"))
        assertNull(runtime("bad",JSONObject(pose.toString()).put("sha256","")).request("skin-visual-content","bad"))
    }

    @Test fun changedEffectsVoiceOrOwnershipDoInvalidateTheirOwnBindings() {
        val original=runtime("a",pose,style,voice)
        val fx=runtime("b",pose,style,voice,row("FX","10315/spark.png",'e'))
        val moved=runtime("c",row("FRAME","10415/idle.png",'a'),style,voice)
        val gain=runtime("d",pose,style,row("VOICE","10315/battle_break_10315_1",'e'))
        val art=original.request("skin-visual-content","a")
        val audio=original.request("skin-audio-content","a")
        assertNotEquals(art,fx.request("skin-visual-content","b"))
        assertNotEquals(art,moved.request("skin-visual-content","c"))
        assertEquals(art,gain.request("skin-visual-content","d"))
        assertNotEquals(audio,gain.request("skin-audio-content","d"))
        assertEquals(audio,fx.request("skin-audio-content","b"))
        assertNull(runtime("empty").request("skin-units",""))
        assertEquals("empty",runtime("empty").request("skin-generation",""))
    }

    @Test fun resourceReceiptsDescribeRequestsAndRejectImpossibleCounts() {
        val r=JSONObject()
        assertNull(appearanceReadHint(r))
        r.put("appearanceResources",5)
        assertNull(appearanceReadHint(r))
        assertTrue(appearanceReadHint(r.put("appearanceRequests",0))!!.contains("等"))
        assertTrue(appearanceReadHint(r.put("appearanceRequests",3))!!.contains("3 / 5"))
        assertNull(appearanceReadHint(r.put("appearanceRequests",6)))
        assertNull(appearanceReadHint(r.put("appearanceRequests",-1)))
    }
}
