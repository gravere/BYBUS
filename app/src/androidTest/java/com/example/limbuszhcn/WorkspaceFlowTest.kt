package com.example.limbuszhcn

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.limbuszhcn.automation.*
import com.example.limbuszhcn.migration.MigrationScreen
import com.example.limbuszhcn.migration.MigrationState
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.Assume.assumeTrue

@OptIn(ExperimentalFoundationApi::class)
class WorkspaceFlowTest {
    @get:Rule val compose=createComposeRule()

    @Test fun idleHelmRequiresTheActualSwitchAndKeepsOneTap() {
        var on by mutableStateOf(false)
        var calls=0
        compose.setContent {
            LimbusZhCNTheme {
                DeckSwitch(CruiseIcon.Compass,"战斗领航",on,true,wholeRow=on){next->
                    calls++
                    on=next
                }
            }
        }
        compose.onNodeWithText("战斗领航").assertHasNoClickAction().performTouchInput{click()}
        compose.runOnIdle {assertFalse(on);assertEquals(0,calls)}
        compose.onNodeWithContentDescription("战斗领航").assertIsOff().performClick()
        compose.runOnIdle {assertTrue(on);assertEquals(1,calls)}
        compose.onNodeWithText("战斗领航").assertIsOn().performClick()
        compose.runOnIdle {assertFalse(on);assertEquals(2,calls)}
    }

    @Test fun releaseAtLastTabDoesNotMoveBothPagers() {
        var change=0
        compose.setContent {
            val state=rememberPagerState(initialPage=2){4}
            val go:(Int)->Unit={change+=it}
            CompositionLocalProvider(LocalQuickEdge provides go) {
                HorizontalPager(state, Modifier.fillMaxSize().testTag("inner").quickPageBoundary(state,true)){
                    Text("tab $it")
                }
            }
        }
        compose.onNodeWithTag("inner").performTouchInput { swipeLeft() }
        compose.onNodeWithText("tab 3").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0,change) }
        compose.onNodeWithTag("inner").performTouchInput { swipeUp() }
        compose.runOnIdle { assertEquals(0,change) }
        compose.onNodeWithTag("inner").performTouchInput { swipeLeft() }
        compose.runOnIdle { assertEquals(1,change) }
        compose.onNodeWithTag("inner").performTouchInput { swipeRight() }
        compose.onNodeWithText("tab 2").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1,change) }
    }

    @Test fun migrationIncludesBothDirectionsAndBothKindsWithoutStartingAnything() {
        var events=0
        val action:()->Unit={events++}
        compose.setContent {
            LimbusZhCNTheme {
                MigrationScreen(MigrationState(canExport=true),action,action,action,action,action,action,
                    onExport=action,onImportGame=action,onExportGame=action,quick=true)
            }
        }
        compose.onNodeWithText("导入完整游戏").performScrollTo().assertIsEnabled()
        compose.onNodeWithText("选择资源包").performScrollTo().assertIsEnabled()
        compose.onNodeWithText("从原版导入（Root）").performScrollTo().assertExists()
        compose.onNodeWithText("迁出").performScrollTo().performClick()
        compose.onNodeWithText("整体导出").performScrollTo().assertIsEnabled()
        compose.onNodeWithText("保存资源包").performScrollTo().assertIsEnabled()
        compose.runOnIdle { assertEquals(0,events) }
    }

    @Test fun customTurnRuleCanBeMadeWithoutOpeningAdvancedSettings() {
        assumeTrue(android.os.Build.HARDWARE in setOf("ranchu","goldfish"))
        var edited:CruiseBattleOptions?=null
        compose.setContent {
            LimbusZhCNTheme {
                SmartOptions(CruiseBattleOptions(),listOf(FormationMember(3,10315,1,listOf(20301,0,0,0,0))),
                    teamEditor=true,entryTitle="规则入口") {edited=it}
            }
        }
        compose.onNodeWithText("规则入口").performClick()
        compose.onNodeWithText("常用打法",substring=true).assertDoesNotExist()
        compose.onNodeWithText("新建规则").performScrollTo().performClick()
        compose.onNodeWithText("执行者").assertExists()
        fun choose(title:String) {
            val entry=hasText(title)
            if(compose.onAllNodes(entry).fetchSemanticsNodes().isEmpty())
                compose.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToNode(entry)
            compose.onNode(entry).performScrollTo().performClick()
        }
        choose("首回合")
        choose("缺三技能")
        // The hand filter adds a second row. Move the action section itself
        // into the viewport before tapping on short landscape displays.
        compose.waitForIdle()
        compose.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToIndex(2)
        compose.waitForIdle()
        compose.onNodeWithText(SmartMove.Defense.title).assertIsDisplayed().performClick()
        compose.onNodeWithText("保存").assertIsEnabled().performClick()
        compose.runOnIdle { assertNull(edited) }
        compose.onNodeWithText("完成").performClick()
        compose.runOnIdle {
            val r=requireNotNull(edited).smart.rules.first()
            assertEquals(10315,r.identity)
            assertEquals(1,r.from)
            assertEquals(1,r.to)
            assertEquals(3,r.missing)
            assertTrue(r.wholeHand)
            assertEquals(SmartMove.Defense,r.move)
        }
    }
}
