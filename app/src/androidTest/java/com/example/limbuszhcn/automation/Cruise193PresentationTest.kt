package com.example.limbuszhcn.automation

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class Cruise193PresentationTest {
    @get:Rule val compose=createComposeRule()
    @Test fun confirmationKeepsActionsVisibleAndResourceChoicesReadable() {
        check(android.os.Build.HARDWARE in setOf("ranchu","goldfish"))
        var started=false;var cancelled=false
        val plan=CruisePlanSettings(daily=true,exp=1,thread=3,refill=true,refillTarget=2,lunacyLimit=78,
            modules=true,mirror=true,hard=true,endFloor=15,saveRewards=false,weeklyBonus=0,missions=true,pass=true)
        compose.setContent { LimbusZhCNTheme { CruiseStartDialog(plan,null,null,{cancelled=true},{started=true}) } }
        compose.onNodeWithText("取消").assertIsDisplayed()
        compose.onNode(hasText("开始巡航") and hasClickAction()).assertIsDisplayed()
        val i=InstrumentationRegistry.getInstrumentation()
        val dir=File(i.targetContext.getExternalFilesDir(null),"cruise193").apply{mkdirs()}
        File(dir,"confirmation-top.png").outputStream().use{i.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG,100,it)}
        compose.onNodeWithText("狂气上限").performScrollTo()
        compose.onNodeWithText("78").assertIsDisplayed()
        compose.onNodeWithText("每周加成").performScrollTo()
        compose.onNodeWithText("不使用").assertIsDisplayed()
        File(dir,"confirmation.png").outputStream().use{i.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG,100,it)}
        compose.onNodeWithText("取消").performClick()
        assertTrue(cancelled);assertFalse(started)
    }
}
