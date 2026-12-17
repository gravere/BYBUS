package com.example.limbuszhcn.automation

import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class Cruise192PresentationTest {
    @get:Rule val compose=createComposeRule()
    private fun emulatorOnly()=check(android.os.Build.HARDWARE in setOf("ranchu","goldfish"))
    private fun shot(name:String) {
        val i=InstrumentationRegistry.getInstrumentation()
        val dir=File(i.targetContext.getExternalFilesDir(null),"cruise192").apply{mkdirs()}
        File(dir,"$name.png").outputStream().use{i.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG,100,it)}
    }
    @Test fun fullPlanKeepsFifteenFloorsAndZeroRoundsOnNarrowScreen() {
        emulatorOnly();var saved:CruisePlanSettings?=null
        val initial=CruisePlanSettings(mirror=true,saveRewards=false,mirrorRuns=0,endFloor=15)
        compose.setContent{LimbusZhCNTheme{CruiseQuickSetup({}, {saved=it},initial,imported=true)}}
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("运行轮次"))
        compose.onNodeWithText("运行轮次").assertIsDisplayed()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("无法领奖时停止"))
        compose.onNodeWithText("无法领奖时停止").assertIsDisplayed()
        shot("mirror-settings")
        compose.onNodeWithText("保存").performClick()
        compose.runOnIdle{assertEquals(15,saved!!.endFloor);assertEquals(0,saved!!.mirrorRuns)}
    }
    @Test fun finalShopChipIsReachableAndPersisted() {
        emulatorOnly();var saved:JSONObject?=null
        val code=FormationCode.write(Formation("bitset-553",(1..12).map{i->FormationMember(i,10000+i*100+1,if(i==1)1 else 0,List(5){0})}))
        val team=JSONObject().put("team_code",code).put("use_team_code",true).put("_gameFormationId",0)
        val profile=AutomationProfile("ui","破裂",AalcImportKind.Team,1,team,emptyList())
        val draft=CruiseTeamDraft(profile,CruisePlanSettings(hard=true))
        compose.setContent{LimbusZhCNTheme{CruiseTeamEditor(draft,false,{}){_,value,_->saved=value}}}
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("分层商店"))
        compose.onNodeWithText("分层商店").performScrollTo().performClick()
        compose.onAllNodesWithContentDescription("第 15 层")[0].performScrollTo().performClick()
        compose.onNodeWithText("这支队伍始终跳过本层").performScrollTo().performClick()
        shot("shop-fifteen")
        compose.onNodeWithText("完成").performClick()
        compose.onNodeWithText("保存").performClick()
        compose.runOnIdle{assertTrue(CruiseTeamChoices.skipShop(saved!!,14))}
    }
    @Test fun missingIdentityIsMarkedInsidePortrait() {
        emulatorOnly()
        val inventory=JSONObject().put("ready",true).put("complete",true).put("identities",JSONArray().put(10101))
        compose.setContent{LimbusZhCNTheme{CompositionLocalProvider(LocalCruiseInventory provides inventory){
            TeamArtGallery(listOf(10101,10102,10201))
        }}}
        compose.onAllNodesWithText("未拥有").assertCountEquals(2)
        compose.onAllNodesWithText("未拥有")[0].assertIsDisplayed()
        shot("missing-identities")
    }
}
