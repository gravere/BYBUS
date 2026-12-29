package com.example.limbuszhcn

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.activity.ComponentActivity
import com.example.limbuszhcn.mods.ModWorkspace
import com.example.limbuszhcn.mods.ExtensionGate
import com.example.limbuszhcn.mods.changeExtension
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.pressBack
import com.example.limbuszhcn.automation.CruiseFullScreenDialog
import com.example.limbuszhcn.automation.CruisePlanSettings
import com.example.limbuszhcn.automation.CruiseStartDialog
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class GamePanelNavigationTest {
    @get:Rule val compose=createComposeRule()

    @Test fun nestedEditingRetainsLocalStateWithoutCoveringTheGame() {
        val stack=GamePanelStack()
        val scope=compositionLocalOf { "outside" }
        var attached=0
        var clicks=0
        compose.setContent {
            LimbusZhCNTheme {
                Column(Modifier.fillMaxSize()) {
                    DisposableEffect(Unit){attached++;onDispose{}}
                    Button({clicks++},Modifier.height(84.dp).testTag("game")){Text("游戏画面")}
                    GamePanelHost(Modifier.fillMaxWidth().weight(1f),stack) {
                        var editing by remember { mutableStateOf(false) }
                        Button({editing=true}) { Text("编辑") }
                        if(editing) CompositionLocalProvider(scope provides "内嵌") {
                            CruiseFullScreenDialog({editing=false}) {
                                var picked by remember { mutableIntStateOf(0) }
                                var open by remember { mutableStateOf(false) }
                                Column {
                                    Text("${scope.current} $picked")
                                    Button({open=true}){ Text("选项") }
                                }
                                if(open)BybusDialog({open=false},
                                    confirmButton={Button({picked++;open=false}){Text("确定")}},
                                    dismissButton={TextButton({open=false}){Text("取消")}},
                                    title={Text("子页面")})
                            }
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("编辑").performClick()
        compose.onNodeWithText("内嵌 0").assertIsDisplayed()
        compose.onNodeWithText("选项").performClick()
        compose.onNodeWithText("子页面").assertIsDisplayed()
        val lower=compose.onNodeWithText("子页面").fetchSemanticsNode().boundsInRoot.top
        assertTrue(lower>=compose.onNodeWithTag("game").fetchSemanticsNode().boundsInRoot.bottom)
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        compose.onNodeWithTag("game").performClick()
        compose.onNodeWithText("确定").performClick()
        compose.onNodeWithText("内嵌 1").assertIsDisplayed()
        compose.onNodeWithText("选项").performClick()
        pressBack()
        compose.onNodeWithText("内嵌 1").assertIsDisplayed()
        pressBack()
        compose.onNodeWithText("编辑").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(1,attached)
            assertEquals(1,clicks)
            assertTrue(stack.pages.isEmpty())
        }
    }

    @Test fun switchingMusicDoesNotDiscardTheEmbeddedWorkspaceOrItsDocumentPickers() {
        org.junit.Assume.assumeTrue(android.os.Build.HARDWARE in setOf("ranchu","goldfish"))
        val context=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val was=ExtensionGate.MODS.enabled(context.filesDir.toPath())
        val stack=GamePanelStack()
        try {
            compose.runOnUiThread { check(changeExtension(context,ExtensionGate.MODS,true)) }
            compose.setContent {
                val owner=generateSequence(LocalContext.current) { (it as? android.content.ContextWrapper)?.baseContext }
                    .filterIsInstance<ComponentActivity>().first()
                LimbusZhCNTheme {
                    Column(Modifier.fillMaxSize()) {
                        Text("画面保留",Modifier.height(80.dp))
                        GamePanelHost(Modifier.weight(1f).fillMaxWidth(),stack) {
                            owner.ModWorkspace(embedded=true,close={})
                        }
                    }
                }
            }
            repeat(3) {
                compose.onNodeWithText("背景音乐").performClick()
                compose.waitForIdle()
                compose.onNodeWithContentDescription("背景音乐开关").assertIsDisplayed()
                compose.onNodeWithText("画面保留").assertIsDisplayed()
                compose.onNodeWithText("Mod").performClick()
                compose.waitForIdle()
                compose.onNodeWithContentDescription("Mod开关").assertIsDisplayed()
                compose.onNodeWithText("导入").assertIsDisplayed()
                compose.onAllNodes(isDialog()).assertCountEquals(0)
            }
        }finally{compose.runOnUiThread{changeExtension(context,ExtensionGate.MODS,was)}}
    }

    @Test fun startReviewReservesButtonsOnAShortPanelAndCancelDoesNotRun() {
        var started=false
        val stack=GamePanelStack()
        compose.setContent {
            LimbusZhCNTheme {
                GamePanelHost(Modifier.size(320.dp,270.dp),stack) {
                    var open by remember {mutableStateOf(true)}
                    if(open)CruiseStartDialog(CruisePlanSettings(daily=true,mirror=true,refill=true),null,null,
                        dismiss={open=false},start={started=true},replacesSolo=true)
                    else Text("仍在领航")
                }
            }
        }
        compose.onNodeWithText("核对巡航任务").assertIsDisplayed()
        compose.onNodeWithText("确认开始").assertIsDisplayed()
        compose.onNodeWithText("取消").assertIsDisplayed().performClick()
        compose.onNodeWithText("仍在领航").assertIsDisplayed()
        assertFalse(started)
        compose.runOnIdle { assertTrue(stack.pages.isEmpty()) }
    }
}
