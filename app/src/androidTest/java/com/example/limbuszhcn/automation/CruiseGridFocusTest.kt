package com.example.limbuszhcn.automation

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.Rule
import org.junit.Test

class CruiseGridFocusTest {
    @get:Rule val compose=createComposeRule()

    @Test fun searchSurvivesRecyclingKeyboardAndTabChanges() {
        // In-memory profiles only. Never read or modify the device's team store.
        val sample=CruiseLoadouts.fresh()
        val profiles=(1..24).map { sample.copy(id="sample-$it",name="Test $it") }
        val many=CruiseLibraryIndex.build(profiles)
        val few=CruiseLibraryIndex.build(profiles.take(2))
        check(many.teams.size==24)
        val data=mutableStateOf(many)
        val wide=mutableStateOf(false)
        val front=mutableStateOf(true)
        compose.setContent {
            LimbusZhCNTheme {
                CruiseLibraryPage(data.value,null,true,wide.value,{},{},false,null,{},{},{},{},{},{},{},{},{},
                    inFront=front.value)
            }
        }
        fun grid()=compose.onAllNodes(hasScrollToIndexAction()).onFirst()
        for (cycle in 0..3) {
            grid().performScrollToIndex(1)
            val field=compose.onNode(hasSetTextAction())
            field.performClick().performTextReplacement("Test")
            field.assertIsFocused()
            grid().performScrollToIndex(20)
            compose.waitForIdle()
            grid().performScrollToIndex(1)
            compose.onNode(hasSetTextAction()).performClick().performTextClearance()
            compose.runOnIdle { front.value=false }
            compose.waitForIdle()
            compose.onNode(hasSetTextAction()).assertIsNotFocused()
            compose.runOnIdle { data.value=few;wide.value=!wide.value }
            compose.waitForIdle()
            compose.onNode(hasSetTextAction()).assertDoesNotExist()
            compose.runOnIdle { data.value=many;front.value=true }
            compose.waitForIdle()
        }
    }
}
