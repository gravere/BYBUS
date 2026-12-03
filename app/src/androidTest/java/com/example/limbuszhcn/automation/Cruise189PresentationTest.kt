package com.example.limbuszhcn.automation

import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class Cruise189PresentationTest {
    @get:Rule val compose = createComposeRule()
    private fun task() = JSONObject().put("status", "paused").put("id", "preview").put("planStep", 2)
        .put("plan", AutomationPlan(listOf(AutomationStep(AutomationJob.RefillEnergy, 1),
            AutomationStep(AutomationJob.MakeModules, 1), AutomationStep(AutomationJob.Thread, 3)), AutomationBudget(30, 1)).json())
    @Test fun reminderHasClearTaskAndSeparateGameAndDismissActions() {
        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
        var running by mutableStateOf(false)
        var viewed = 0; var opened = 0; var dismissed = 0
        compose.setContent { LimbusZhCNTheme {
            CruiseReminderDialog(task(), running, { dismissed++ }, { viewed++ }, { opened++ })
        } }
        compose.onNodeWithText("巡航已暂停").assertIsDisplayed()
        compose.onNodeWithText("纺锤采光").assertIsDisplayed()
        compose.onNodeWithText("已完成 2 / 3 项").assertIsDisplayed()
        compose.onNodeWithContentDescription("查看任务").performClick(); assertEquals(1, viewed)
        compose.onNodeWithText("启动游戏").assertIsDisplayed().performClick(); assertEquals(1, opened)
        compose.onNodeWithText("稍后").assertIsDisplayed().performClick(); assertEquals(1, dismissed)
        compose.runOnIdle { running = true }
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
        val i = InstrumentationRegistry.getInstrumentation()
        i.waitForIdleSync()
        val dir = File(i.targetContext.getExternalFilesDir(null), "cruise189").apply { mkdirs() }
        i.uiAutomation.takeScreenshot().let { bitmap ->
            File(dir, "reminder.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        compose.onNodeWithText("返回游戏").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { get ->
            val results = mutableListOf<TextLayoutResult>(); get(results)
            assertTrue(results.joinToString { "lines=${it.lineCount} size=${it.size} max=${it.layoutInput.constraints} width=${it.didOverflowWidth} height=${it.didOverflowHeight}" }, results.all { it.lineCount == 1 && !it.didOverflowHeight && !it.isLineEllipsized(0) && it.getLineRight(0) <= it.size.width + 1f })
        }
    }
}
