package com.example.limbuszhcn.automation

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class CruiseTeamGearSaveTest {
    @get:Rule val ui=createComposeRule()
    @Test fun nativeCopyContainsOnlyGameCodeOnEmulator() {
        org.junit.Assume.assumeTrue(android.os.Build.HARDWARE in setOf("ranchu","goldfish"))
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val draft=CruiseLoadouts.fresh()
        val expected=CruiseTeams.gameCode(draft)
        ui.setContent {
            LimbusZhCNTheme {
                CruiseDialogChoice("复制游戏编队码",CruiseIcon.Crew) {copyGameRoster(ctx,draft)}
            }
        }
        ui.onNodeWithText("复制游戏编队码").performClick()
        ui.runOnIdle {
            val clipboard=requireNotNull(ctx.getSystemService(android.content.ClipboardManager::class.java))
            val plain=clipboard.primaryClip?.getItemAt(0)?.text?.toString()
            assertEquals(expected,plain)
            assertTrue(FormationCode.read(requireNotNull(plain)) is FormationRead.Known)
        }
    }

    @Test fun editedMemberSurvivesDoneSaveAndOldRosterRefresh() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val base=File(ctx.cacheDir,"editor-test-"+System.nanoTime()).apply{mkdirs()}
        val store=AutomationStore(base)
        val form=CruiseLoadouts.base().let{f-> f.copy(members=f.members.map{it.copy(order=it.sinner)})}
        val code=FormationCode.write(form)
        val row=JSONObject().put("id",6).put("name","编辑测试").put("code",code)
            .put("nameParts",JSONArray()).put("empty",false).put("current",true)
        store.syncGameTeams(JSONArray().put(row))
        val original=store.profiles().single()
        val draft=CruiseTeamDraft(original,CruisePlanSettings())
        var saved:AutomationProfile?=null
        val label=GearCatalogue.load(ctx).title(10102)
        ui.setContent {
            LimbusZhCNTheme {
                CruiseTeamEditor(draft,false,{error("cancel")}) { name,team,plan->
                    saved=store.update(original.id,name,team,plan,
                        rosterBase=draft.startingCode.takeIf { it.isNotBlank() })
                }
            }
        }
        val edit=ui.onNode(hasContentDescription("修改"+CruiseSinners.names[0]) and isEnabled())
        ui.waitUntil(20000){edit.isDisplayed()}
        edit.performClick()
        ui.onNodeWithText(label).performClick()
        ui.onNodeWithText("完成").performClick()
        ui.runOnIdle { assertEquals(10102,CruiseLoadouts.member(draft.team.value,1).identity) }
        ui.onNodeWithText("保存").performClick()
        ui.runOnIdle { assertNotNull(saved) }
        assertEquals(10102,CruiseLoadouts.member(CruiseTeams.resolve(saved),1).identity)
        store.syncGameTeams(JSONArray().put(row))
        val reopened=CruiseTeamDraft(store.profiles().single(),CruisePlanSettings())
        assertEquals(10102,CruiseLoadouts.member(reopened.team.value,1).identity)
    }
}
