package com.example.limbuszhcn.automation

import androidx.compose.runtime.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class CruiseLessonDeviceTest {
    @get:Rule val ui=createComposeRule()

    @Test fun activeEditorsUseTheirOwnWindowAndRealControls()=walk(
        "team-helm scene guard-plan helm-advanced branches rule actor condition ego ego-packs rule-share")
    @Test fun mirrorEditorsScrollToTheirOwnControls()=walk(
        "packs shop events constraints observation priority buy enhance gift-book fusion locks trigger")
    @Test fun draftEditorsStayLocal()=walk(
        "team-edit order bench gear opening mirror daily energy rewards shop-skills")

    @Test fun allOtherWorkspaceEntriesFocusTheActualActions()=walk(
        "helm cruise teams discover team-share team-import backup team-task preset start run")

    private fun walk(topics:String) {
        var current by mutableStateOf<String?>(null)
        val misses=mutableListOf<String>()
        ui.setContent {LimbusZhCNTheme{
            current?.let { CruiseLessonPage(it){current=null} }
        }}
        for(id in topics.split(' ')) {
            ui.runOnIdle {current=id}
            val panel=hasTestTag("tour-$id")
            ui.waitUntil(6000){ui.onAllNodes(panel).fetchSemanticsNodes().size==1}
            repeat(3){step->
                ui.mainClock.advanceTimeBy(1200)
                ui.waitForIdle()
                val targets=ui.onAllNodesWithTag("tour-highlight",useUnmergedTree=true)
                    .fetchSemanticsNodes()
                val target=targets.singleOrNull()
                val source=target?.config?.getOrElse(SemanticsProperties.StateDescription){"?"}
                if(target==null || source!="当前步骤" || target.boundsInRoot.isEmpty)misses.add("$id:$step $source")
                val button=if(step==2)"完成" else "下一步"
                ui.onNode(hasText(button) and hasAnyAncestor(panel)).assertIsDisplayed().performClick()
            }
            ui.runOnIdle {assertNull(current)}
        }
        assertTrue(misses.joinToString(),misses.isEmpty())
    }
}
