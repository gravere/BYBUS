package com.example.limbuszhcn.automation

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Runs only against a disposable Android SDK emulator, without the game or a task. */
class MirrorEditorRotationTest {
    @get:Rule val compose=createEmptyComposeRule()

    private fun screen(block:(ActivityScenario<AutomationActivity>)->Unit) {
        check(Build.HARDWARE in setOf("ranchu","goldfish"))
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val settings=CruiseSettings(context)
        check(!settings.enabled)
        val old=CruisePresetSelection.load(context)
        val plan=CruisePlanSettings(mirror=true,battle=false,hard=true,daily=false,
            strategy=MirrorStrategy(buy=true,shop=CruiseShopOptions(enhance=true)))
        try {
            CruisePresetSelection.saveDraft(context,CruisePresetSelection.Draft(null,"winrate",plan))
            ActivityScenario.launch(AutomationActivity::class.java).use{scenario->
                compose.waitUntil(15000){compose.onAllNodesWithText("我的任务").fetchSemanticsNodes().isNotEmpty()}
                block(scenario)
            }
        } finally {
            CruisePresetSelection.write(settings.preferences,old)
        }
    }

    private fun open(text:String,dialog:Boolean=false) {
        val list=hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        // A tall staggered-grid item can leave the button partially clipped.
        // Activate the actual control, not the center of its clipped bounds.
        val parent=if(dialog)hasAnyAncestor(isDialog()) else !hasAnyAncestor(isDialog())
        compose.onAllNodes(list and parent)[0].performScrollToNode(hasText(text))
        compose.onNode(hasText(text) and parent).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun rotate(scenario:ActivityScenario<AutomationActivity>,landscape:Boolean) {
        val desired=if(landscape)Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
        scenario.onActivity{it.requestedOrientation=if(landscape)ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT}
        compose.waitUntil(12000){
            InstrumentationRegistry.getInstrumentation().targetContext.resources.configuration.orientation==desired
        }
        compose.waitForIdle()
    }

    @Test fun packTabFloorAndFilterSurviveBothOrientations()=screen {scenario->
        open("卡包")
        compose.onNodeWithText("第 2 层").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("123")
        for(landscape in listOf(true,false)) {
            rotate(scenario,landscape)
            compose.onNodeWithText("主题卡包").assertIsDisplayed()
            compose.onNodeWithText("第 2 层").assertIsSelected()
            compose.onNode(hasSetTextAction()).assertTextContains("123")
        }
    }

    @Test fun quickSetupKeepsItsOwnPackPicker()=screen {scenario->
        open("套用模板")
        compose.onNodeWithText("困难镜像迷宫").performClick()
        compose.onNodeWithText("应用到下次任务").performClick()
        open("卡包")
        compose.onNodeWithText("第 2 层").performClick()
        rotate(scenario,true)
        compose.onNodeWithText("第 2 层").assertIsSelected()
        compose.onNodeWithText("完成").performClick()
        compose.onNodeWithText("套用模板").assertIsDisplayed()
    }

    @Test fun teamDraftKeepsReorderedPacksAndHighlight()=screen {scenario->
        val team=org.json.JSONObject().put("_gameFormationId",0).put("team_number",1)
        val profile=AutomationProfile("ui","测试",AalcImportKind.Team,0L,team,emptyList())
        val ids=listOf(1113,1109)
        val plan=CruisePlanSettings(mirror=true,hard=true,
            strategy=MirrorStrategy(floorThemes=mapOf("hard:2" to ids)))
        lateinit var editor:CruiseTeamEdits
        scenario.onActivity {
            editor=androidx.lifecycle.ViewModelProvider(it)[CruiseTeamEdits::class.java]
            editor.open(profile,plan)
            editor.current!!.page=1
        }
        open("逐层卡包与通用备选",dialog=true)
        compose.onNodeWithText("第 2 层").performClick()
        val inPacks=hasAnyAncestor(hasTestTag("theme-grid"))
        compose.onNode(inPacks and hasText("1  ",substring=true) and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(inPacks and hasText("后移")).performSemanticsAction(SemanticsActions.OnClick)
        rotate(scenario,true)
        compose.onNodeWithText("第 2 层").assertIsSelected()
        rotate(scenario,false)
        compose.onNode(inPacks and hasText("提前")).assertIsEnabled()
        compose.onNodeWithText("完成").performClick()
        compose.runOnIdle {
            assertEquals(ids.reversed(),editor.current!!.plan.value.strategy.floorThemes["hard:2"])
        }
    }

    @Test fun fifthFloorAndUnsavedShopChoiceSurviveRotation()=screen {scenario->
        open("商店")
        compose.onAllNodesWithContentDescription("第 5 层")[0].performClick()
        compose.onNodeWithText("购买").performScrollTo().performClick()
        compose.onAllNodesWithText("强化").assertCountEquals(2)
        rotate(scenario,true)
        compose.onNodeWithText("第 5 层").assertIsDisplayed()
        compose.onNodeWithText("完成").performClick()
        compose.runOnIdle {
            val context=InstrumentationRegistry.getInstrumentation().targetContext
            val s=CruisePresetSelection.load(context).plan.strategy
            assertFalse(s.picks.restrict(s,4,false).buy)
            assertTrue(s.picks.restrict(s,4,false).shop.enhance)
            assertTrue(s.picks.restrict(s,3,false).buy)
        }
    }
}
