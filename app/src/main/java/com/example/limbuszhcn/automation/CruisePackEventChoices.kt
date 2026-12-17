package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Per-pack overrides take priority over an explicitly shared event stage. */
internal data class CruisePackEventChoice(val pack: Int, val event: Int, val text: String) {
    init {
        require((pack > 0 || pack == CruisePackEventChoices.SHARED) && event > 0 && text.length in 1..159 && text.none { it.isISOControl() && !it.isWhitespace() })
        require(CruisePackEventChoices.usable(text))
    }
    fun json() = JSONObject().apply {
        if(pack==CruisePackEventChoices.SHARED)put("shared",true) else put("pack",pack)
    }.put("event",event).put("text",text)
}

internal object CruisePackEventChoices {
    const val LIMIT = 512 // Shared roots, branching stages and per-pack exceptions.
    const val SHARED = -1 // in memory only. Never infer shared from missing/invalid pack ids.
    private val tags = Regex("</?(?:b|i|u|s|color|size|style|alpha|align|font|link|mark|noparse|nobr|voffset|space|cspace|mspace|width|margin|sprite|br)(?:[ =][^<>]*)?\\s*/?>", RegexOption.IGNORE_CASE)
    private val spacing = Regex("[\\s\\p{Z}]+")
    private val hidden = Regex("[?？]{2,}")

    fun key(text: String): String = text.replace(tags, "").replace(spacing, " ").trim()
    fun usable(text: String): Boolean = key(text).isNotBlank() && !hidden.containsMatchIn(text)
    fun parse(a: JSONArray?): List<CruisePackEventChoice> {
        if (a == null) return emptyList()
        require(a.length() <= LIMIT)
        return List(a.length()) {
            val row = a.getJSONObject(it)
            val pack=if(row.has("shared")) {
                require(row.opt("shared")==true && !row.has("pack"))
                SHARED
            } else row.getInt("pack").also { require(it>0) }
            CruisePackEventChoice(pack, row.getInt("event"), row.getString("text"))
        }.also(::validate)
    }

    /** Consolidation is explicit and only affects this exact stage. */
    fun followShared(rules:List<CruisePackEventChoice>,stage:Int):List<CruisePackEventChoice> {
        if(rules.none{it.pack==SHARED && it.event==stage})return rules
        return rules.filterNot { it.event==stage && it.pack>0 }
    }

    fun validate(rows: List<CruisePackEventChoice>) {
        require(rows.size <= LIMIT && rows.map { it.pack to it.event }.distinct().size == rows.size)
    }

    sealed interface Decision {
        data object Default : Decision
        data object Unavailable : Decision
        data class Select(val control: CruiseControl) : Decision
    }

    private const val TX = "packEventChoiceTx"
    const val SELECT = "plan_pack_event_select"
    const val CONFIRM = "plan_pack_event_confirm"

    /** Unknown identity is relevant only when a rule might apply; other events stay unchanged. */
    fun restricted(rules: List<CruisePackEventChoice>, controller: JSONObject): Boolean {
        val event = controller.optInt("event", 0)
        val pack = controller.optInt("mirrorPack", 0)
        return rules.any { (pack <= 0 || it.pack == pack || it.pack == SHARED) && (event <= 0 || it.event == event) }
    }

    fun clear(s: JSONObject) { s.remove(TX) }
    fun leave(s: JSONObject, f: CruiseFrame, now: Long) {
        val tx = s.optJSONObject(TX) ?: return
        val absentAt = tx.optLong("absentAt", now)
        if (!tx.has("absentAt")) tx.put("absentAt", absentAt).put("absentGeneration", f.generation)
        if (f.generation > tx.optLong("absentGeneration") && now - absentAt >= 1200L) clear(s)
    }

    fun current(s: JSONObject, f: CruiseFrame, controller: JSONObject): JSONObject? {
        val tx = s.optJSONObject(TX) ?: return null
        tx.remove("absentAt"); tx.remove("absentGeneration")
        val current = tx.optInt("pid") == f.pid && tx.optInt("instance") == controller.optInt("instance") &&
            tx.optInt("pack") == controller.optInt("mirrorPack") && tx.optInt("event") == controller.optInt("event")
        // Missing identity can be a transient native observation; do not forget a possibly delivered input.
        if (!current && (tx.optInt("pid") != f.pid || (controller.optInt("mirrorPack") > 0 &&
                controller.optInt("event") > 0))) clear(s)
        return tx.takeIf { current }
    }

    fun markSelection(s: JSONObject, f: CruiseFrame, controller: JSONObject, control: CruiseControl, now: Long) {
        val retries=s.optJSONObject(TX)?.takeIf {it.optString("phase")=="retry"}?.optInt("retries")?:0
        s.put(TX, JSONObject().put("phase", "select").put("retries",retries).put("control", control.id).put("path", control.path)
            .put("at", now).put("generation", f.generation).put("elapsed", f.elapsed).put("pid", f.pid)
            .put("instance", controller.optInt("instance")).put("pack", controller.optInt("mirrorPack"))
            .put("event", controller.optInt("event")).put("lastTouch", f.raw.optJSONObject("lastUserInput")?.optLong("at") ?: 0L))
    }

    // A rejected pre-DOWN gesture can be re-planned. An attempted or unknown
    // result is never replayed. Both phases share one budget per event instance.
    fun recheckUntouched(s:JSONObject,f:CruiseFrame,p:JSONObject,r:JSONObject,now:Long):Boolean {
        val confirm=when(p.optString("purpose")) { SELECT->false; CONFIRM->true; else->return false }
        if(p.optString("id").isBlank() || r.optString("id")!=p.optString("id") ||
            r.opt("attempted")!=false || r.opt("delivered")!=false ||
            r.optString("reason") !in setOf("target_not_ready","target_missing","target_disabled","target_unlocated",
                "occluded","capture_incomplete","hit_test_pending") ||
            f.pid!=p.optInt("pid") || f.generation<p.optLong("generation"))return false
        val tx=s.optJSONObject(TX)?:return false
        val owner=f.models("ChoiceEvent.ChoiceEventController").singleOrNull{it.optBoolean("active")}?:return false
        if(tx.optInt("pid")!=f.pid || tx.optInt("instance")==0 || tx.optInt("instance")!=owner.optInt("instance") ||
            tx.optInt("pack")!=owner.optInt("mirrorPack") || tx.optInt("event")!=owner.optInt("event") ||
            tx.optString("phase")!=(if(confirm)"confirm" else "select") || tx.optInt("retries")>=2 ||
            p.optInt("control")!=tx.optInt(if(confirm)"confirmId" else "control") ||
            p.optLong("generation")!=tx.optLong(if(confirm)"confirmGeneration" else "generation") ||
            p.optString("path")!=tx.optString(if(confirm)"confirmPath" else "path") ||
            (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L)>tx.optLong("lastTouch"))return false
        tx.put("phase",if(confirm)"selected" else "retry").put("retries",tx.optInt("retries")+1)
            .put("retryGeneration",f.generation)
        s.put("nextActionAt",now+450)
        return true
    }

    fun sameRetry(tx:JSONObject,f:CruiseFrame,c:CruiseControl)=tx.optString("phase")=="retry" &&
        f.generation>tx.optLong("retryGeneration") && f.elapsed>tx.optLong("elapsed") &&
        tx.optInt("control")==c.id && tx.optString("path")==c.path &&
        (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L)<=tx.optLong("lastTouch")

    fun canConfirm(tx: JSONObject?, f: CruiseFrame, control: CruiseControl, controller: JSONObject): Boolean {
        if (tx?.optString("phase") != "selected" || controller.optInt("mirrorPack") <= 0 ||
            controller.optInt("event") <= 0 || controller.optInt("instance") == 0 ||
            f.generation <= tx.optLong("generation") || f.elapsed <= tx.optLong("elapsed") ||
            (f.raw.optJSONObject("lastUserInput")?.optLong("at") ?: 0L) > tx.optLong("lastTouch")) return false
        if(tx.has("retryGeneration") && (f.generation<=tx.optLong("retryGeneration") ||
            tx.optInt("confirmId")!=control.id || tx.optString("confirmPath")!=control.path))return false
        val root = root(controller)
        return root.isNotBlank() && control.path.startsWith("$root/") && control.id != tx.optInt("control")
    }

    fun receipt(s: JSONObject, pending: JSONObject, receipt: JSONObject) {
        val tx = s.optJSONObject(TX) ?: return
        val purpose = pending.optString("purpose")
        if(purpose==CONFIRM && tx.optString("phase")=="confirm" && receipt.optBoolean("delivered") &&
            pending.optInt("pid")==tx.optInt("pid") && pending.optInt("control")==tx.optInt("confirmId") &&
            pending.optLong("generation")==tx.optLong("confirmGeneration") && pending.optString("path")==tx.optString("confirmPath"))
            tx.put("phase","confirmed")
        if (purpose != SELECT || tx.optString("phase") != "select" ||
            pending.optInt("pid") != tx.optInt("pid") || pending.optInt("control") != tx.optInt("control") ||
            pending.optLong("generation") != tx.optLong("generation") || pending.optString("path") != tx.optString("path")) return
        if (receipt.optBoolean("delivered")) tx.put("phase", "selected")
        // Do not resubmit an uncertain or rejected tap to a changed event screen.
    }

    private fun root(controller: JSONObject): String = controller.optJSONArray("root")?.let { p ->
        (0 until p.length()).joinToString("/") { p.optString(it) }
    }.orEmpty()

    // Exclude lingering buttons from a prior panel, blank hints and hidden choices.
    fun fallback(controller:JSONObject,choices:List<Pair<JSONObject,CruiseControl>>,guide:MirrorGuide?=null):CruiseControl? {
        val path=root(controller)
        val available=choices.filter{(model,button)->
            val caption=model.optString("text")
            (path.isEmpty()||button.path.startsWith("$path/")) && usable(caption) &&
                model.optInt("index",-1)>=0 && (button.labels.isEmpty()||button.labels.any{key(it)==key(caption)})
        }
        if(guide!=null&&path.isNotBlank()&&controller.optInt("mirrorPack")>0&&controller.optString("eventType")=="EVENT"&&
            choices.size in 2..12&&available.size==choices.size&&available.map{it.first.optInt("index")}.sorted()==available.indices.toList()) {
            val preferred=MirrorGuideEvents.preferred(controller.optInt("event"),available.size)
            available.singleOrNull{it.first.optInt("index")==preferred}?.let{return it.second}
        }
        val index=available.minOfOrNull{it.first.optInt("index")}?:return null
        return available.singleOrNull{it.first.optInt("index")==index}?.second
    }

    fun resolve(
        rules: List<CruisePackEventChoice>, controller: JSONObject,
        choices: List<Pair<JSONObject, CruiseControl>>
    ): Decision {
        if (rules.isEmpty() || choices.isEmpty()) return Decision.Default
        val event = controller.optInt("event", 0)
        val pack = controller.optInt("mirrorPack", 0)
        if (pack <= 0) return if (event <= 0 || rules.any { it.event == event }) Decision.Unavailable else Decision.Default
        if(event<=0)return if(restricted(rules,controller))Decision.Unavailable else Decision.Default
        val rule=rules.singleOrNull { it.pack==pack && it.event==event }
            ?: rules.singleOrNull { it.pack==SHARED && it.event==event } ?: return Decision.Default
        val root = root(controller)
        if (root.isBlank()) return Decision.Unavailable
        val label = key(rule.text)
        val matching = choices.filter { (model, button) ->
            button.path.startsWith("$root/") && model.has("index") && model.optInt("index", -1) >= 0 &&
                model.optString("text").let { it.length < 160 && usable(it) && key(it) == label } &&
                (button.labels.any { usable(it) && key(it) == label } ||
                    // TMP child enumeration may omit the label. The native tmp_button
                    // field is read from the visible ActionChoiceButton itself. Require
                    // the same typed instance, slot and owner, never a conflicting caption.
                    button.labels.isEmpty() && button.id!=0 && model.optString("type")=="ActionChoiceButton" &&
                    model.optInt("instance")==button.id && model.optInt("select")==button.id)
        }.singleOrNull() ?: return Decision.Unavailable
        return Decision.Select(matching.second)
    }
}
