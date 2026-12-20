package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Only rules and their turn schedule travel. A code must never enable play or replace the recipient's team. */
internal object SmartRuleShare {
    const val MAX_LENGTH = 64 * 1024

    private fun document(policy: SmartPolicy): String = policy.writeGuard(JSONObject())
        .put("type", "bybus.helm.rules")
        .put("rules", policy.ruleRows()).toString()

    /** Temporary ASCII frame, still bounded by the codec. The UI applies
     * MAX_LENGTH to the chosen clipboard or file representation, not this frame. */
    fun prepareClipboardSource(policy: SmartPolicy): String = CruiseShareCode.encodeRules(document(policy))

    fun export(policy: SmartPolicy): String =
        prepareClipboardSource(policy).also { require(it.length <= MAX_LENGTH) }

    fun preview(text: String, current: SmartPolicy): SmartPolicy {
        require(text.length in 1..MAX_LENGTH)
        val raw = CruiseShareCode.decodeRules(text)
        val root = JSONObject(raw)
        require(root.getString("type") == "bybus.helm.rules")
        val rules = SmartPolicy.readRows(root.getJSONArray("rules"), legacyDefaults = false)
        val result = SmartPolicy.readSchedule(root,rules,current.enabled)
        // JSONObject can coerce strings/fractions to numeric values. Reject lossy imports,
        // unknown fields and incomplete rows instead of quietly changing a condition.
        require(CruiseJsonImport(document(result)).read() == CruiseJsonImport(raw).read())
        return result
    }
}
