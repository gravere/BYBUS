package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruisePackEventChoicesTest {
    private val root = "[Script]UIFrontCanvas/[Script]ChoiceEventController"
    private val event = 901003
    private val pack = 1402
    private val preference = CruisePackEventChoice(pack, event, "凝视浓雾。")
    private fun frame(
        packId: Int? = pack, eventId: Int = event, visible: List<Pair<String, Int>> =
            listOf("凝视浓雾。" to 1, "步入浓雾。" to 0), owned: Boolean = true
    ): CruiseFrame {
        val controller = JSONObject().put("type", "ChoiceEvent.ChoiceEventController")
            .put("root", JSONArray(root.split('/'))).put("instance", 11).put("active", true)
            .put("event", eventId).put("eventType", "EVENT")
        packId?.let { controller.put("mirrorPack", it) }
        val models = JSONArray().put(controller)
        val controls = visible.mapIndexed { i, (caption, index) ->
            val id = i + 20
            models.put(JSONObject().put("type", "ActionChoiceButton").put("select", id).put("instance", id)
                .put("index", index).put("text", caption))
            CruiseControl(id, "${if (owned) root else "Different/Screen"}/active/[Script]ChoiceSection/Buttons/Option$i",
                listOf(caption), 900.0, 400.0)
        }
        return CruiseFrame(7, 1, 100_000, 2400, 1600, controls, "event", JSONObject().put("models", models))
    }

    private fun next(frame: CruiseFrame, rules: List<CruisePackEventChoice> = listOf(preference)): CruiseBattle.Action? {
        val state = JSONObject()
        assertNull(CruiseMirrorScenes.event(state, frame, 100_000, rules))
        return CruiseMirrorScenes.event(state, frame.copy(generation = 2, elapsed = 101_500), 101_500, rules)
    }

    @Test fun selectsSpecifiedSecondChoiceOnlyInMatchingLivePackAndEvent() {
        assertEquals(20, next(frame())?.control?.id)
        assertEquals(21, next(frame(packId = 1403))?.control?.id)
        assertEquals(21, next(frame(eventId = event + 1))?.control?.id)
        assertEquals(21, next(frame(), emptyList())?.control?.id)
    }

    @Test fun chickenIgnoresOrderAndUnownedOrHiddenButtonsNeverWin() {
        val caption="鸡胸，肯定的，纯净无瑕。"
        val entries=listOf("鸡肉就是鸡肉喽。" to 0,caption to 2,"绝对是鸡腿，满满的汁液。" to 1)
        val rules=listOf(CruisePackEventChoice(1101,971001,caption))
        assertEquals(21,next(frame(1101,971001,entries),rules)?.control?.id)
        assertEquals(22,next(frame(1101,971001,listOf(entries[2],entries[0],entries[1])),rules)
            ?.control?.id)
        assertNull(next(frame(1101,971001,entries.dropLast(2)),rules))
        assertNull(next(frame(owned=false),emptyList()))
        assertEquals(21,next(frame(visible=listOf("  " to 0,"选项" to 2,"???" to 1)),emptyList())?.control?.id)
    }

    @Test fun configuredChoiceWillNotSelectAReplacementOrAnUnownedButton() {
        assertNull(next(frame(visible = listOf("???" to 1, "步入浓雾。" to 0))))
        assertNull(next(frame(visible = listOf("凝视浓雾。" to 1, "凝视浓雾。" to 0))))
        assertNull(next(frame(visible = listOf("凝望浓雾。" to 1, "步入浓雾。" to 0))))
        assertNull(next(frame(owned = false)))
        assertNull(next(frame(packId = null)))
        assertNull(next(frame(eventId = -1)))
    }

    @Test fun matchingTextIgnoresOnlyDisplayMarkupAndWhitespaceNotPunctuationOrOrder() {
        assertEquals(20, next(frame(visible = listOf("<color=#fff>凝视浓雾。</color>" to 0, "步入浓雾。" to 1)))?.control?.id)
        assertNull(next(frame(visible = listOf("凝视浓雾！" to 1))))
        assertEquals("旁白<没有标签> 文字", CruisePackEventChoices.key("旁白<没有标签>\u00a0文字"))
    }

    @Test fun preexistingConfirmNeedsARealReceiptAndNeverSendsTwice() {
        val base = frame()
        val s = JSONObject()
        fun tick(f: CruiseFrame, generation: Long) = CruiseMirrorScenes.event(s,
            f.copy(generation = generation, elapsed = 100_000 + generation * 1500), 100_000 + generation * 1500, listOf(preference))
        val raw = JSONObject().put("models", JSONArray().put(base.raw.getJSONArray("models").getJSONObject(0))
            .put(JSONObject().put("type", "ChoiceEvent.ChoiceConfirmButton").put("confirm", 50).put("opened", true)))
        val confirm = base.copy(controls = listOf(CruiseControl(50, "$root/active/Confirm", listOf("确认"), 1000.0, 800.0)), raw = raw)

        assertNull(next(confirm))
        assertEquals(50, next(confirm, emptyList())?.control?.id)
        assertNull(tick(base, 1))
        val tap = checkNotNull(tick(base, 2))
        assertEquals(CruisePackEventChoices.SELECT, tap.purpose)
        assertNull(tick(base, 3))
        assertNull(tick(confirm, 4))
        assertNull(tick(confirm, 5))
        val pending = JSONObject().put("id", "tap").put("pid", base.pid).put("generation", 2).put("path", tap.control.path)
            .put("control", tap.control.id).put("purpose", CruisePackEventChoices.SELECT)
        s.put("pending", pending)
        assertTrue(CruiseReceipts.settle(s, JSONObject().put("id", "tap").put("delivered", true)))
        val afterManualTouch = confirm.copy(raw = JSONObject(raw.toString()).put("lastUserInput", JSONObject().put("at", 110_000)))
        assertNull(tick(afterManualTouch, 6))
        assertEquals(CruisePackEventChoices.CONFIRM, tick(confirm, 7)?.purpose)
        assertNull(tick(confirm, 8))
    }

    @Test fun existingStrategyParsesAndConfiguredRulesRoundTrip() {
        assertTrue(MirrorStrategy.parse(JSONObject()).eventChoices.isEmpty())
        assertFalse(MirrorStrategy().json().has("eventChoices"))
        val choices = listOf(preference, preference.copy(pack = 1403, text = "步入浓雾。"))
        assertEquals(choices, MirrorStrategy.parse(MirrorStrategy(eventChoices = choices).json()).eventChoices)
        assertThrows(IllegalArgumentException::class.java) { MirrorStrategy(eventChoices = listOf(preference, preference)) }
    }

    @Test fun untitledEventUsesTheFirstReadableGameLineAsHeading() {
        val data = JSONObject().put("dataList", JSONArray().put(JSONObject().put("id", 901003)
            .put("name", "").put("desc", "\n<b>浓雾从远方涌来。</b>\n描述第二行")
            .put("options", JSONArray().put(JSONObject().put("message", "踏入浓雾")))))
        val row = CruisePackEventCatalog.rows(data).single()
        assertEquals("浓雾从远方涌来。", row.title)
        assertEquals(listOf("踏入浓雾"), row.options.map { it.message })
    }
    @Test fun choiceDescriptionAndInlineConditionAreVisibleWithoutChangingRuntimeCaption() {
        val caption = "给予泪锋之剑。\n<size=75%><color=#a16a3b>持有泪锋之剑时可选择</color></size>"
        val row = CruisePackEventCatalog.rows(JSONObject().put("dataList", JSONArray().put(JSONObject()
            .put("id", 971123).put("name", "绝望骑士").put("options", JSONArray()
                .put(JSONObject().put("message", caption).put("messageDesc", "<b>选择后，获得1件沉沦饰品</b>")
                    .put("result", JSONArray().put("事后剧情不可出现在选项中")))
                .put(JSONObject().put("message", "拒绝加护。")))))).single()
        val option = row.options.first()
        assertEquals("给予泪锋之剑。", option.label)
        assertEquals(listOf("持有泪锋之剑时可选择", "选择后，获得1件沉沦饰品"), option.notes)
        assertEquals(caption, option.message)
        assertTrue(row.options.last().notes.isEmpty())
        assertEquals(caption, CruisePackEventChoice(1129, row.id, option.message).text)
    }
    @Test fun localizedCatalogOnlyExposesIdentifiableOptionCaptions() {
        val data = JSONObject().put("dataList", JSONArray().put(JSONObject().put("id", 901003).put("name", "浓雾")
            .put("options", JSONArray()
                .put(JSONObject().put("message", "凝视浓雾。"))
                .put(JSONObject().put("message", "???"))
                .put(JSONObject().put("message", "离开"))
                .put(JSONObject().put("message", "<b>离开</b>")))))
        val row = CruisePackEventCatalog.rows(data).single()
        assertEquals(event, row.id)
        assertEquals(listOf("凝视浓雾。"), row.options.map { it.message })
    }

    @Test fun enteringNextChoiceOfSameEventGroupRetiresFirstStageTransactionAndSelectsOwnRule() {
        val first = frame(eventId = 971088, visible = listOf("转动轮盘。" to 1, "停手。" to 0))
        val second = frame(eventId = 97108801, visible = listOf("继续转动轮盘。" to 0, "停手。" to 1))
        val choices = listOf(
            CruisePackEventChoice(pack, 971088, "转动轮盘。"),
            CruisePackEventChoice(pack, 97108801, "停手。")
        )
        val state = JSONObject()
        fun tick(f: CruiseFrame, generation: Long) = CruiseMirrorScenes.event(state,
            f.copy(generation = generation, elapsed = 100_000 + generation * 1500), 100_000 + generation * 1500, choices)

        assertNull(tick(first, 1))
        assertEquals(20, tick(first, 2)?.control?.id)
        assertNotNull(state.optJSONObject("packEventChoiceTx"))
        assertNull(tick(second, 3))
        assertNull(state.optJSONObject("packEventChoiceTx"))
        assertEquals(21, tick(second, 4)?.control?.id)
        assertEquals(97108801, state.getJSONObject("packEventChoiceTx").getInt("event"))
        assertEquals(20, next(second.copy(raw = JSONObject(second.raw.toString()).apply {
            getJSONArray("models").getJSONObject(0).put("mirrorPack", pack + 1)
        }), choices)?.control?.id)
    }
}
