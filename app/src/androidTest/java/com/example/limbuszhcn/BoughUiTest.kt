package com.example.limbuszhcn

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.automation.*
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class BoughUiTest {
    @get:Rule val ui=createComposeRule()

    @Test fun fiveImagesTargetedChoiceAndRemovingARule(){
        var rules by mutableStateOf(emptyList<BoughRule>())
        ui.setContent {
            LimbusZhCNTheme {
                Box(Modifier.width(282.dp).verticalScroll(rememberScrollState())) {
                    BoughSettings(rules){rules=it}
                }
            }
        }
        ui.onNodeWithText("金枝").performClick()
        for(power in Bough.entries)ui.onNodeWithContentDescription(power.inscription).assertExists()
        ui.onNodeWithText("固定硬币").performScrollTo().performClick()
        ui.onNodeWithText("启用").performScrollTo().assertIsNotEnabled()
        ui.onNodeWithText("浮士德").performScrollTo().performClick()
        ui.onNodeWithText("反面").performScrollTo().performClick()
        ui.onNodeWithText("启用").performScrollTo().performClick()
        ui.runOnIdle{assertEquals(listOf(BoughRule(Bough.Side,1,2,true)),rules)}
        ui.onNodeWithText("固定硬币").performScrollTo().performClick()
        ui.onNodeWithText("停用").performScrollTo().performClick()
        ui.runOnIdle{assertTrue(rules.isEmpty())}
    }
}
