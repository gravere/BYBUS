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

    @Test fun sharedChoicesUseTheExactStageAndAllowSinglePackExceptions() {
        val shared=preference.copy(pack=CruisePackEventChoices.SHARED)
        val rules=listOf(shared,preference.copy(text="步入浓雾。"))
        assertEquals(21,next(frame(),rules)?.control?.id)
        assertEquals(20,next(frame(packId=1403),rules)?.control?.id)
        assertEquals(21,next(frame(eventId=event+1),rules)?.control?.id)
        assertNull(next(frame(packId=null),rules))
        assertNull(next(frame(owned=false),rules))
        assertEquals(rules,CruiseEventShare.preview(CruiseEventShare.export(rules)))
        assertEquals(rules,MirrorStrategy.parse(MirrorStrategy(eventChoices=rules).json()).eventChoices)
        val other=preference.copy(event=event+1)
        val original=rules+listOf(other,preference.copy(pack=1404))
        val merged=CruisePackEventChoices.followShared(original,event)
        assertEquals(listOf(shared,other),merged)
        assertEquals(20,next(frame(),merged)?.control?.id)
        assertEquals(original,CruisePackEventChoices.followShared(original,event+1))
        assertEquals(4,original.size)
        assertFalse(shared.json().has("pack"))
        for(bad in listOf(shared.json().put("pack",pack), preference.json().put("pack",-1),
            shared.json().put("shared",false),shared.json().apply{remove("shared")})) {
            assertTrue(runCatching{CruisePackEventChoices.parse(JSONArray().put(bad))}.isFailure)
        }
        assertEquals(mapOf(event to 2),CruisePackEventCatalog.sharedCounts(
            mapOf(1 to listOf(event,event+1,event+1),2 to listOf(event),-1 to listOf(event+1))))
    }

    @Test fun onlyOwnedReadyEmptyResultsAdvanceAndOnlyOnce() {
        val f=frame(visible=emptyList())
        val models=f.raw.getJSONArray("models")
        val c=models.getJSONObject(0).put("resultVisible",true)
        val section=JSONObject().put("type","ChoiceEvent.ResultSectionUI").put("blocked",false)
        models.put(section).put(JSONObject().put("type","ChoiceEvent.ChoiceConfirmButton").put("confirm",50).put("opened",true))
        val confirm=CruiseControl(50,"$root/active/Confirm",emptyList(),400.0,400.0)
        val ready=f.copy(controls=listOf(confirm))
        assertNull(next(ready.copy(controls=listOf(confirm.copy(path="Other/Confirm")))))
        val s=JSONObject()
        fun tick(i:Long)=CruiseMirrorScenes.event(s,ready.copy(generation=i,elapsed=100000+i*1800),100000+i*1800,listOf(preference))
        assertNull(tick(1));assertEquals(50,tick(2)?.control?.id);assertNull(tick(3))
        section.put("blocked",true)
        assertNull(next(ready))
        c.put("resultVisible",false)
        assertNull(next(ready))
    }

    @Test fun matchingRuleCannotTrapAnActiveJudgementBehindAnOldSelection() {
        val s=JSONObject()
        val initial=frame()
        val rules=listOf(preference)
        CruiseMirrorScenes.event(s,initial,100000,rules)
        val tap=CruiseMirrorScenes.event(s,initial.copy(generation=2,elapsed=101500),101500,rules)!!
        val f=frame(visible=emptyList())
        val models=f.raw.getJSONArray("models")
        val controller=models.getJSONObject(0).put("eventType","COIN_EVENT").put("judgementVisible",true)
            .put("canSelectPersonality",true).put("selectedPeople",0)
        val pending=JSONObject().put("pid",7).put("generation",2).put("path",tap.control.path)
            .put("control",tap.control.id).put("purpose",tap.purpose)
        CruisePackEventChoices.receipt(s,pending,JSONObject().put("delivered",true))
        val model=JSONObject().put("type","ChoiceEvent.PersonalityChoiceButton").put("select",45)
            .put("success",.9).put("selected",false).put("blocked",false)
        models.put(model)
        val f1=f.copy(controls=listOf(CruiseControl(45,"$root/active/Person",emptyList(),400.0,400.0)))
        fun tick(f:CruiseFrame,g:Long)=CruiseMirrorScenes.event(s,f.copy(generation=g,elapsed=100000+g*1500),100000+g*1500,rules)
        assertNull(tick(f1,3));assertEquals(45,tick(f1,4)?.control?.id)
        controller.put("selectedPeople",1).put("judgementReady",true)
        model.put("selected",true)
        models.put(JSONObject().put("type","ChoiceEvent.ChoiceConfirmButton").put("confirm",46).put("opened",true))
        val f2=f1.copy(controls=f1.controls+CruiseControl(46,"$root/active/Confirm",emptyList(),480.0,500.0))
        assertNull(tick(f2,5));assertEquals(46,tick(f2,6)?.control?.id);assertNull(tick(f2,7))
    }

    @Test fun nextNarrativePageCanReuseTheSameControlButIdenticalPageHasBoundedRetries() {
        val f=frame(visible=emptyList()).copy(controls=listOf(CruiseControl(52,"$root/active/Story",emptyList(),400.0,400.0,"event_dialogue")))
        val box=JSONObject().put("visible",true).put("blocked",false).put("text","第一页")
        f.raw.getJSONArray("models").put(JSONObject().put("type","ChoiceEvent.ChoiceSectionUI").put("scenario",box))
        val s=JSONObject()
        fun tick(i:Long)=CruiseMirrorScenes.event(s,f.copy(generation=i,elapsed=100000+i*2000),100000+i*2000)
        assertNull(tick(1));assertEquals(52,tick(2)?.control?.id)
        assertNull(tick(2));assertEquals(52,tick(3)?.control?.id);assertEquals(52,tick(4)?.control?.id)
        assertNull(tick(5));box.put("text","第二页");assertEquals(52,tick(6)?.control?.id)
        box.put("blocked",true);assertNull(tick(7))
    }

    @Test fun onlyDefinitelyUntouchedSelectionCanBeResolvedAgain() {
        val f=frame()
        val s=JSONObject()
        CruiseMirrorScenes.event(s,f,100000,listOf(preference))
        val a=CruiseMirrorScenes.event(s,f.copy(generation=2,elapsed=101500),101500,listOf(preference))!!
        val p=JSONObject().put("purpose",a.purpose).put("id","a").put("pid",7).put("generation",2)
            .put("path",a.control.path).put("control",a.control.id)
        val r=JSONObject().put("id","a").put("attempted",false).put("delivered",false).put("reason","occluded")
        fun retry(f:CruiseFrame)=CruisePackEventChoices.recheckUntouched(s,f.copy(generation=3),p,r,102000)
        assertFalse(retry(frame(packId=1403)))
        r.put("attempted",true);assertFalse(retry(f))
        r.put("attempted",false);assertTrue(retry(f))
        s.put("pending",p)
        CruiseReceipts.settle(s,r)
        val updated=f.copy(generation=4,elapsed=103000)
        assertEquals(a.control.id,CruiseMirrorScenes.event(s,updated,103000,listOf(preference))?.control?.id)
        assertFalse(retry(f))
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

    @Test fun typedVisibleCaptionSurvivesMissingChildLabelsButNotAConflict() {
        val f=frame()
        val empty=f.copy(controls=f.controls.map{it.copy(labels=emptyList())})
        assertEquals(20,next(empty)?.control?.id)
        assertNull(next(empty.copy(controls=empty.controls.map{it.copy(labels=listOf("另一个选项"))})))
        val model=f.raw.getJSONArray("models").getJSONObject(1)
        model.put("instance",21)
        assertNull(next(empty))
        model.put("instance",20).put("text","???")
        assertNull(next(empty))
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
        val p=JSONObject().put("id","confirm").put("pid",7).put("purpose",CruisePackEventChoices.CONFIRM)
            .put("control",50).put("path",confirm.controls.single().path).put("generation",7)
        s.put("pending",p)
        assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","confirm").put("delivered",true)))
        val narration=frame(visible=emptyList()).copy(controls=listOf(
            CruiseControl(60,"$root/active/Text",emptyList(),800.0,400.0,"event_dialogue")))
        assertNull(tick(narration,9))
        assertEquals(60,tick(narration,10)?.control?.id)
        assertNull(tick(confirm,11));assertNull(tick(confirm,12))
    }

    @Test fun eventDiagnosticsExposePhaseButNeverScenarioOrCaptions() {
        val f=frame()
        val models=f.raw.getJSONArray("models")
        models.put(JSONObject().put("type","ChoiceEvent.ResultSectionUI").put("blocked",false)
            .put("scenario",JSONObject().put("text","PRIVATE_SCENARIO")))
        val s=JSONObject().put("packEventChoiceTx",JSONObject().put("phase","retry").put("retries",2)
            .put("path","PRIVATE_PATH"))
        val snapshot=CruiseDiagnostics.snapshot(s,f.raw,null,null,101500)
        val report=snapshot.getJSONObject("choiceEvent")
        assertEquals("retry",report.getString("phase"));assertEquals(2,report.getInt("choices"))
        assertFalse(report.getJSONObject("result").getBoolean("blocked"))
        assertFalse(snapshot.toString().contains("PRIVATE"))
        assertFalse(snapshot.toString().contains(preference.text))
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
