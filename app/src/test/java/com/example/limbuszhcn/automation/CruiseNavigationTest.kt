package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseNavigationTest {
    private fun frame(vararg paths: String, pid: Int = 123, now: Long = 1000): CruiseFrame {
        val json = JSONObject().put("schema",1).put("status","observing").put("receivedElapsed",now)
            .put("pid",pid).put("generation",20).put("width",1200).put("height",800).put("truncated",false)
            .put("controls",JSONArray(paths.mapIndexed { index,path ->JSONObject().put("id",index+1)
                .put("path",JSONArray(path.split('/'))).put("labels",JSONArray()).put("enabled",true)
                .put("located",true).put("centered",true).put("x",100).put("y",100)}))
        return requireNotNull(CruiseFrame.read(json,now))
    }
    private fun edge(from:CruiseFrame,to:CruiseFrame,control:String)=JSONObject().put("pid",from.pid)
        .put("from",from.scene).put("to",to.scene).put("control",control)

    @Test fun backgroundStaleAndTruncatedFramesCannotResumeOrDriveInput() {
        val f=frame("Home/Tab_Settings")
        assertNull(CruiseFrame.read(JSONObject(f.raw.toString()).put("status","game_not_foreground"),1000))
        assertNull(CruiseFrame.read(f.raw,3501))
        assertNull(CruiseFrame.read(f.raw,999))
        assertNull(CruiseFrame.read(JSONObject(f.raw.toString()).put("truncated",true),1000))
        assertNotNull(CruiseFrame.read(f.raw,2000))
    }
    @Test fun recoveryFollowsWitnessedRoutesWithoutGuessingCoordinates() {
        val home=frame("Home/Tab_Settings");val settings=frame("Settings/Button_Back")
        assertNull(CruiseNavigation.route(home.checkpoint(),settings,JSONArray()))
        val witnessed=JSONArray().put(edge(home,settings,"Home/Tab_Settings"))
        assertEquals(listOf("Settings/Button_Back"),CruiseNavigation.route(home.checkpoint(),settings,witnessed))
        assertNull(CruiseNavigation.route(home.checkpoint(),frame("Settings/Button_Back",pid=456),witnessed))
        assertEquals(emptyList<String>(),CruiseNavigation.route(home.checkpoint(),home,JSONArray()))
    }
    @Test fun paymentClaimsUnknownAndAmbiguousDialogsAreNotNavigationShortcuts() {
        assertFalse(CruiseNavigation.reversible("Shop/Button_Purchase"))
        assertFalse(CruiseNavigation.reversible("Menu/Button_Claim"))
        assertFalse(CruiseNavigation.reversible("Login/Button_SwitchAccount"))
        val home=frame("Home/Tab_Settings")
        val two=frame("Popup/Button_Close","Settings/Button_Back")
        assertNull(CruiseNavigation.route(home.checkpoint(),two,JSONArray().put(edge(home,two,"Home/Tab_Settings"))))
        val battle=frame("Battle/Button_Back")
        assertNull(CruiseNavigation.route(home.checkpoint(),battle,JSONArray().put(edge(home,battle,"Home/Tab_Settings"))))
    }
    @Test fun sceneIdentityDoesNotDependOnLanguageOrPooledInstanceIds() {
        val f=frame("Home/Tab_Settings")
        val other=JSONObject(f.raw.toString())
        other.getJSONArray("controls").getJSONObject(0).put("id",9201).put("labels",JSONArray(listOf("设置")))
        assertEquals(f.scene,CruiseFrame.read(other,1000)?.scene)
    }
    @Test fun battleActionsRequireTypedRolesAndObservedSelection() {
        val f=frame("Battle/Controls/Button_WinRate")
        f.raw.getJSONArray("controls").getJSONObject(0).put("labels",JSONArray(listOf("胜率")))
        assertNull(CruiseNavigation.battleControl(requireNotNull(CruiseFrame.read(f.raw,1000)),"winrate",false))
        f.raw.getJSONArray("controls").getJSONObject(0).put("role","battle_winrate")
        f.raw.put("battle",JSONObject().put("supported",true).put("active",true).put("selectedAll",false).put("endEnabled",true))
        val battle=requireNotNull(CruiseFrame.read(f.raw,1000))
        assertNotNull(CruiseNavigation.battleControl(battle,"winrate",false))
        assertNull(CruiseNavigation.battleControl(battle,"damage",false))
        assertNull(CruiseNavigation.battleControl(battle,"winrate",true))
        f.raw.getJSONArray("controls").getJSONObject(0).put("role","battle_start")
        assertNull(CruiseNavigation.battleControl(requireNotNull(CruiseFrame.read(f.raw,1000)),"winrate",true))
        f.raw.getJSONObject("battle").put("selectedAll",true)
        assertNotNull(CruiseNavigation.battleControl(requireNotNull(CruiseFrame.read(f.raw,1000)),"winrate",true))
    }
    @Test fun bracketedNavigationCanReturnThroughWitnessedMenuButCannotAbandonRun() {
        val battle=frame("BattleUI/[Button]Setting")
        val menu=frame("[Canvas]Settings/[Button]Back","BattleUI/[Button]Setting")
        assertTrue(CruiseNavigation.reversible("BattleUI/[Button]Setting"))
        assertFalse(CruiseNavigation.reversible("MirrorDungeon/[Button]StopDungeon"))
        assertNull(CruiseNavigation.route(battle.checkpoint(),menu,JSONArray()))
        assertEquals(listOf("[Canvas]Settings/[Button]Back"),CruiseNavigation.route(battle.checkpoint(),menu,
            JSONArray().put(edge(battle,menu,"BattleUI/[Button]Setting"))))
    }
    @Test fun nextTurnOfSameBattleCanResumeButManualNavigationAndNewBattlesCannot() {
        val animation=frame("BattleUI/[Button]Pause")
        animation.raw.put("battle",JSONObject().put("active",true).put("controllerId",15))
        animation.raw.put("lastUserInput",JSONObject().put("at",20))
        val checkpoint=animation.checkpoint()
        val next=frame("BattleUI/WinRate")
        next.raw.put("battle",JSONObject().put("active",true).put("controllerId",15))
        next.raw.put("lastUserInput",JSONObject().put("at",20))
        assertTrue(CruiseNavigation.sameCheckpoint(checkpoint,next))
        next.raw.getJSONObject("lastUserInput").put("at",30)
        assertFalse(CruiseNavigation.sameCheckpoint(checkpoint,next))
        next.raw.getJSONObject("lastUserInput").put("at",20)
        next.raw.getJSONObject("battle").put("controllerId",16)
        assertFalse(CruiseNavigation.sameCheckpoint(checkpoint,next))
    }
    @Test fun witnessedBattleMenuUsesOnlyItsContinueControlNotRetryOrExit() {
        val base="[Script]BattleUIRoot/[Canvas]BattleFrontUI/[Script]BattlePopupController/[Canvas]OptionPopUp/Prefab_OptionPopUp(Clone)/[Rect]Active/[Rect]ButtonField/"
        val battle=frame("BattleUI/[Button]Setting")
        val menu=frame(base+"[Button]Resumption",base+"[Button]Retry",base+"[Button]Exit")
        assertNull(CruiseNavigation.route(battle.checkpoint(),menu,JSONArray()))
        assertEquals(listOf(base+"[Button]Resumption"),CruiseNavigation.route(battle.checkpoint(),menu,
            JSONArray().put(edge(battle,menu,"BattleUI/[Button]Setting"))))
        assertFalse(CruiseNavigation.reversible(base+"[Button]Retry"))
        assertFalse(CruiseNavigation.reversible(base+"[Button]Exit"))
        assertFalse(CruiseNavigation.reversible("Shop/[Button]Resumption"))
    }
    @Test fun closingTheCheckpointPauseMenuReturnsToTheSameBattleOnly() {
        val base="[Script]BattleUIRoot/[Canvas]BattleFrontUI/[Script]BattlePopupController/[Canvas]OptionPopUp/Prefab_OptionPopUp(Clone)/[Rect]Active/[Rect]ButtonField/"
        val original=frame("BattleUI/WinRate",base+"[Button]Resumption",base+"[Button]Retry",base+"[Button]Exit")
        val menu=original.copy(controls=original.controls+CruiseControl(8,"BattleUI/Announcer",emptyList(),1.0,1.0,"battle_description"))
        menu.raw.put("battle",JSONObject().put("active",true).put("controllerId",15))
        menu.raw.put("lastUserInput",JSONObject().put("at",20))
        val after=frame("BattleUI/WinRate")
        after.raw.put("battle",JSONObject().put("active",true).put("controllerId",15))
        after.raw.put("lastUserInput",JSONObject().put("at",30).put("path",base+"[Button]Resumption"))
        assertTrue(CruiseNavigation.sameCheckpoint(menu.checkpoint(),after))
        after.raw.getJSONObject("lastUserInput").put("path",base+"[Button]Retry")
        assertFalse(CruiseNavigation.sameCheckpoint(menu.checkpoint(),after))
        after.raw.getJSONObject("lastUserInput").put("path",base+"[Button]Resumption")
        assertFalse(CruiseNavigation.sameCheckpoint(menu.checkpoint(),after.copy(controls=after.controls+CruiseControl(3,"Unknown/Modal",emptyList(),1.0,1.0))))
        after.raw.getJSONObject("battle").put("controllerId",16)
        assertFalse(CruiseNavigation.sameCheckpoint(menu.checkpoint(),after))
    }
}
