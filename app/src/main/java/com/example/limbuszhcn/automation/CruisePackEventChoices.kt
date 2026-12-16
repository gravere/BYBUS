package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Scope every override to the game's current theme and its exact event/stage ID. */
internal data class CruisePackEventChoice(val pack: Int, val event: Int, val text: String) {
    init {
        require(pack > 0 && event > 0 && text.length in 1..159 && text.none { it.isISOControl() && !it.isWhitespace() })
        require(CruisePackEventChoices.usable(text))
    }
    fun json() = JSONObject().put("pack", pack).put("event", event).put("text", text)
}

internal object CruisePackEventChoices {
    const val LIMIT = 200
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
            CruisePackEventChoice(row.getInt("pack"), row.getInt("event"), row.getString("text"))
        }.also(::validate)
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
        return rules.any { (pack <= 0 || it.pack == pack) && (event <= 0 || it.event == event) }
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
        s.put(TX, JSONObject().put("phase", "select").put("control", control.id).put("path", control.path)
            .put("at", now).put("generation", f.generation).put("elapsed", f.elapsed).put("pid", f.pid)
            .put("instance", controller.optInt("instance")).put("pack", controller.optInt("mirrorPack"))
            .put("event", controller.optInt("event")).put("lastTouch", f.raw.optJSONObject("lastUserInput")?.optLong("at") ?: 0L))
    }

    fun canConfirm(tx: JSONObject?, f: CruiseFrame, control: CruiseControl, controller: JSONObject): Boolean {
        if (tx?.optString("phase") != "selected" || controller.optInt("mirrorPack") <= 0 ||
            controller.optInt("event") <= 0 || controller.optInt("instance") == 0 ||
            f.generation <= tx.optLong("generation") || f.elapsed <= tx.optLong("elapsed") ||
            (f.raw.optJSONObject("lastUserInput")?.optLong("at") ?: 0L) > tx.optLong("lastTouch")) return false
        val root = root(controller)
        return root.isNotBlank() && control.path.startsWith("$root/") && control.id != tx.optInt("control")
    }

    fun receipt(s: JSONObject, pending: JSONObject, receipt: JSONObject) {
        val tx = s.optJSONObject(TX) ?: return
        val purpose = pending.optString("purpose")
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
        val forPack = rules.filter { it.pack == pack }
        if (forPack.isEmpty()) return Decision.Default
        if (event <= 0) return Decision.Unavailable
        val rule = forPack.singleOrNull { it.event == event } ?: return Decision.Default
        val root = root(controller)
        if (root.isBlank()) return Decision.Unavailable
        val label = key(rule.text)
        val matching = choices.filter { (model, button) ->
            button.path.startsWith("$root/") && model.has("index") && model.optInt("index", -1) >= 0 &&
                model.optString("text").let { it.length < 160 && usable(it) && key(it) == label } &&
                button.labels.any { usable(it) && key(it) == label }
        }.singleOrNull() ?: return Decision.Unavailable
        return Decision.Select(matching.second)
    }
}
