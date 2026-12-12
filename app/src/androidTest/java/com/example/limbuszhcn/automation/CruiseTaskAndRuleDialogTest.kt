package com.example.limbuszhcn.automation

import android.content.ClipboardManager
import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class CruiseTaskAndRuleDialogTest {
    @get:Rule val ui = createComposeRule()

    private fun capture(name: String) {
        val test = InstrumentationRegistry.getInstrumentation()
        ui.waitForIdle()
        test.uiAutomation.waitForIdle(350, 3500)
        File(test.targetContext.getExternalFilesDir(null), "$name.png").outputStream().use {
            test.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun taskActionsHaveMatchingWidthsAndKeepTheirMeaning() {
        assumeTrue(android.os.Build.HARDWARE in setOf("ranchu","goldfish"))
        var loaded = 0
        var dismissed = 0
        var prompt by mutableStateOf(0)
        ui.setContent {
            LimbusZhCNTheme {
                LoadTeamTaskDialog("中指 · 五层困难", "镜像迷宫 · 5 层 · 3 轮", prompt != 0, prompt == 2,
                    enabled = prompt != 3, dismiss = { dismissed++ }, load = { loaded++ })
            }
        }
        val left = ui.onNodeWithText("取消").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val right = ui.onNodeWithText("载入任务").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(left.right < right.left)
        assertEquals(left.width, right.width, 1f)
        assertEquals(left.height, right.height, 1f)
        capture("task-load")
        ui.onNodeWithText("载入任务").performClick()
        ui.runOnIdle { prompt = 1 }
        ui.onNodeWithText("仅保存").assertIsDisplayed().performClick()
        ui.runOnIdle { prompt = 2 }
        val cancel = ui.onNodeWithText("取消").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val replace = ui.onNodeWithText("覆盖并载入").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(cancel.right < replace.left || cancel.bottom < replace.top)
        assertEquals(cancel.width, replace.width, 1f)
        capture("task-large")
        ui.runOnIdle { prompt = 3 }
        ui.onNodeWithText("载入任务").assertIsNotEnabled()
        assertEquals(1, loaded)
        assertEquals(1, dismissed)
    }

    @Test fun ruleImportNeedsConfirmationAndNeverStartsPlay() {
        assumeTrue(android.os.Build.HARDWARE in setOf("ranchu","goldfish"))
        val rules = listOf(SmartRule(identity = 10415, slot = 1))
        val valid = SmartRuleShare.export(SmartPolicy(true, rules))
        var policy by mutableStateOf(SmartPolicy())
        ui.setContent { LimbusZhCNTheme { SmartRuleExchange(policy) { policy = it } } }
        ui.onNodeWithText("导入规则").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("bad")
        ui.onNodeWithText("替换规则").assertIsNotEnabled()
        ui.onNode(hasSetTextAction()).performTextReplacement(valid)
        ui.waitUntil(5000) { ui.onAllNodes(hasText("替换规则") and isEnabled()).fetchSemanticsNodes().size == 1 }
        assertEquals(SmartPolicy(), policy)
        capture("rule-import")
        ui.onNodeWithText("替换规则").performClick()
        ui.runOnIdle { assertEquals(SmartPolicy(false, rules), policy) }
        ui.onNodeWithText("导出规则").performClick()
        ui.onNodeWithText("复制规则码").assertIsEnabled()
        ui.onNodeWithText("保存为文件").assertIsEnabled()
        ui.onNodeWithText("复制规则码").performClick()
        ui.onNodeWithText("复制规则码").assertDoesNotExist()
        ui.runOnIdle {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val clipboard = requireNotNull(context.getSystemService(ClipboardManager::class.java))
            val copied = requireNotNull(clipboard.primaryClip).getItemAt(0).text.toString()
            assertEquals(policy, SmartRuleShare.preview(copied, SmartPolicy()))
        }
    }
}
