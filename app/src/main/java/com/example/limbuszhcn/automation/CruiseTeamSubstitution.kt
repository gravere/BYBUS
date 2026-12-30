package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Only the execution copy can be changed. This decision never grants permission
 * to overwrite a different game formation. */
internal object CruiseTeamSubstitution {
    data class Changes(val sinners: List<Int>, val egos: Int) {
        val detail: String get() = buildList {
            if (sinners.isNotEmpty()) {
                val names = sinners.joinToString("、") { CruiseSinners.names[it - 1] }
                add(names + "未持有指定人格，将改用初始人格。")
            }
            if (egos > 0) add("缺少 " + egos + " 件 E.G.O，将使用初始装备或留空。")
            add("只调整游戏内阵容，BYBUS 保留原配置。")
        }.joinToString("\n")
    }

    fun changes(team: JSONObject): Changes? {
        val requested = team.optString("_requestedCode")
        if (requested.isBlank() || requested == team.optString("team_code")) return null
        val before = CruiseTeamChanges.known(requested) ?: return null
        val after = CruiseTeamChanges.known(team.optString("team_code")) ?: return null
        val pairs = before.members.zip(after.members)
        val sinners = pairs.filter { (a,b) -> a.identity > 0 && a.identity != b.identity }.map { it.first.sinner }
        val egos = pairs.sumOf { (a,b) -> a.egos.indices.count { a.egos[it] > 0 && a.egos[it] != b.egos[it] } }
        return if (sinners.isEmpty() && egos == 0) null else Changes(sinners, egos)
    }

    fun ask(s: JSONObject, tx: JSONObject, profile: AutomationProfile, wanted: JSONObject,
            session: String, changes: Changes) {
        tx.remove("fallbackApproved")
        tx.put("fallbackSession",session).put("fallbackProfileCode",CruiseTeams.displayCode(CruiseTeams.resolve(profile)))
        CruiseTeamDuplicates.request(s,profile,emptyList(),conflict=CruiseTeamDuplicates.SUBSTITUTE)
        s.getJSONObject("teamDuplicate").put("detail",changes.detail)
            .put("identityCount",changes.sinners.size).put("egoCount",changes.egos)
            .put("slot",wanted.getInt("_gameFormationId"))
        s.put("label", if (changes.sinners.isNotEmpty()) "缺少指定人格，请确认是否使用初始人格" else "缺少指定 E.G.O，请确认替代方案")
    }

    /** After a confirmed paste, the formation model and its name can arrive
     * separately. A repeated observer frame is not a second receipt. */
    fun awaitingReceipt(s: JSONObject, tx: JSONObject, f: CruiseFrame, row: JSONObject,
                        wanted: JSONObject, now: Long): Boolean {
        val pending = s.optJSONObject("teamApplyWait") ?: return false
        if (pending.optString("phase") != "confirm" || s.optString("appliedTeamCode") != wanted.optString("team_code"))
            return false
        val sent = pending.optLong("at")
        val receipt = s.optJSONObject("lastInput")?.takeIf {
            it.optString("purpose") == "plan_team_confirm" && it.opt("delivered") == true &&
                it.optInt("pid") == f.pid && it.optLong("at") >= sent
        }
        val after = receipt?.optLong("at") ?: sent
        val age = now - after
        if (age !in 0..12000L) return false
        if (receipt == null || !f.raw.has("formationsAt")) return age < 3000L
        // formationsAt is wall time, whereas input receipts are elapsed time.
        // Compare each only to its own clock, even over a suspend/resume.
        val sample = f.raw.optLong("formationsAt")
        if (sample <= pending.optLong("rosterAt") ||
            f.raw.has("capturedElapsed") && f.raw.optLong("capturedElapsed") <= after ||
            f.generation <= pending.optLong("generation") ||
            f.raw.optBoolean("truncated") || f.raw.optBoolean("displayTransition") ||
            f.raw.optBoolean("touchActive")) return true
        val prior = tx.optJSONObject("afterConfirm")
        val code = row.optString("code")
        if (prior == null || prior.optInt("pid") != f.pid || prior.optLong("confirmed") != after ||
            !CruiseTeamBinding.sameCode(prior.optString("code"),code)) {
            tx.put("afterConfirm",JSONObject().put("pid",f.pid).put("confirmed",after)
                .put("sample",sample).put("code",code))
            return true
        }
        return age < 3000L || sample - prior.optLong("sample") < 1000
    }
}
