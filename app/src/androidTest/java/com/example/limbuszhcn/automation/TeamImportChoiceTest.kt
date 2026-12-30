package com.example.limbuszhcn.automation

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class TeamImportChoiceTest {
    @get:Rule val ui = createComposeRule()

    @Test fun confirmOrDeferOnlyTheShownSubstitution() {
        assumeTrue(android.os.Build.HARDWARE in setOf("ranchu","goldfish"))
        val missing = CruiseTeamSubstitution.Changes(listOf(1,3),2)
        var accepted = 0
        var deferred = 0
        ui.setContent {
            LimbusZhCNTheme {
                CruiseDuplicateDialog(
                    "测试编队", game=true, conflict=CruiseTeamDuplicates.SUBSTITUTE,
                    detail=missing.detail, missingIdentities=missing.sinners.size,
                    dismiss={deferred++}, create={accepted++}, reuse={error("不能沿用其他队伍")}
                )
            }
        }
        ui.onNodeWithText("缺少指定人格").assertIsDisplayed()
        ui.onNodeWithText("李箱、堂吉诃德",substring=true).assertIsDisplayed()
        ui.onNodeWithText("使用其他空位").assertDoesNotExist()
        val confirm=ui.onNodeWithText("使用初始人格继续")
        confirm.performScrollTo().assertIsDisplayed()
        val i=InstrumentationRegistry.getInstrumentation()
        i.uiAutomation.waitForIdle(350,3500)
        File(i.targetContext.getExternalFilesDir(null),"import-choice.png").outputStream().use {
            i.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG,100,it)
        }
        ui.onNodeWithText("稍后选择").assertIsDisplayed().performClick()
        ui.runOnIdle { assertEquals(1,deferred); assertEquals(0,accepted) }
        confirm.performClick()
        ui.runOnIdle { assertEquals(1,accepted) }
    }
}
