package com.example.limbuszhcn.automation

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import com.example.limbuszhcn.update.PatchFileEntry
import com.example.limbuszhcn.update.PatchManifest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class CruisePackEventPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun illustratedPackOpensItsEventsAndSavesOnlyConfiguredStages() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val version = "999999999999999998"
        val fixture = File(context.filesDir, "translation-cache/patch-cache/$version")
        check(!fixture.exists() && fixture.mkdirs())
        val eventFile = File(fixture, "ActionEvents_fixture.json")
        val manifest = File(fixture, "manifest.json")
        try {
            fun row(id: Int, title: String, captions: List<String>) = JSONObject().put("id", id).put("name", title)
                .put("options", JSONArray(captions.map { JSONObject().put("message", it) }))
            val title = "绝望骑士测试事件"
            val root = row(971123, title, listOf("进入后续阶段", "离开"))
            val second = row(97112302, title, listOf("接受加护", "拒绝加护"))
            eventFile.writeText(JSONObject().put("dataList", JSONArray().put(root).put(second)).toString())
            val hash = MessageDigest.getInstance("SHA-256").digest(eventFile.readBytes())
                .joinToString("") { "%02x".format(it) }
            manifest.writeText(PatchManifest(version, version.toLong(), hash, 1, 1,
                listOf(PatchFileEntry(eventFile.name, eventFile.name, eventFile.name, eventFile.length(), hash))).toJson())
            val value = mutableStateOf(MirrorStrategy())
            compose.setContent {
                LimbusZhCNTheme {
                    val page=androidx.compose.runtime.remember { mutableStateOf<MirrorPage?>(null) }
                    CruisePackEventOption(value.value, true) { page.value=MirrorPage.Events }
                    MirrorEditorPage(page.value,CruisePlanSettings(strategy=value.value),emptySet(),{page.value=null}) {
                        value.value=it.strategy
                    }
                }
            }
            compose.onNodeWithTag("pack-event-open").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("选择卡包").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("pack-event-theme-grid").performScrollToNode(hasTestTag("theme-search"))
            compose.onNodeWithContentDescription("卡包难度：普通").performClick()
            compose.onNodeWithTag("theme-floor-list").performScrollToKey(5)
            compose.onNodeWithTag("theme-floor-5").performClick()
            compose.onNodeWithTag("theme-search").performTextReplacement("1129")
            compose.waitUntil(10_000) {
                runCatching {
                    compose.onNodeWithTag("pack-event-theme-grid").performScrollToKey(1129)
                    true
                }.getOrDefault(false)
            }
            compose.onNodeWithTag("pack-event-pack-1129").performClick()
            compose.onNodeWithText("多阶段", useUnmergedTree = true).performClick()
            compose.onNodeWithTag("pack-event-event-971123").performClick()
            compose.onNodeWithTag("pack-event-choice-971123-0").performClick().assertIsSelected()
            compose.onNode(hasScrollToIndexAction()).performScrollToIndex(2)
            compose.onNodeWithTag("pack-event-choice-97112302-1").performClick().assertIsSelected()
            compose.runOnIdle { assertEquals(emptyList<CruisePackEventChoice>(), value.value.eventChoices) }
            compose.onNodeWithTag("pack-event-save").performClick()
            compose.onNodeWithTag("pack-event-list").assertExists()
            compose.onNodeWithTag("pack-event-event-971123").assertExists()
            compose.onNodeWithTag("pack-event-save").performClick()
            compose.onNodeWithTag("pack-event-theme-grid").performScrollToNode(hasTestTag("theme-search"))
            compose.onNodeWithTag("theme-search").assertTextContains("1129")
            compose.onNodeWithTag("theme-floor-5").assertIsSelected()
            compose.onNodeWithTag("pack-event-save").performClick()
            compose.onNodeWithTag("pack-event-theme-grid").assertDoesNotExist()
            compose.runOnIdle {
                assertEquals(listOf(
                    CruisePackEventChoice(1129, 971123, "进入后续阶段"),
                    CruisePackEventChoice(1129, 97112302, "拒绝加护")
                ), value.value.eventChoices)
            }
        } finally {
            manifest.delete()
            eventFile.delete()
            fixture.delete()
        }
    }
}
