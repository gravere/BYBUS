package com.example.limbuszhcn.automation

import org.json.JSONObject

/** The summary outlives the active save. Its final button is separate from page navigation. */
internal object CruiseMirrorSummary {
    const val TYPE = "MainUI.MirrorDungeonFinishedPanel"
    fun present(f: CruiseFrame) = CruisePlanRunner.data(f, TYPE).isNotEmpty()

    fun receipt(f: CruiseFrame): CruiseControl? {
        val panel = CruisePlanRunner.data(f, TYPE).singleOrNull() ?: return null
        val page = panel.optInt("page", -1)
        if (panel.optInt("instance") == 0 || page !in 0..20 ||
            page != panel.optInt("lastPage", -1) || !panel.has("nextAvailable") ||
            panel.optBoolean("nextAvailable")) return null
        return CruiseMirrorRewardNotices.dismissal(f)
    }

    fun next(s: JSONObject, f: CruiseFrame, step: AutomationStep, now: Long): CruiseBattle.Action? {
        val panel = CruisePlanRunner.data(f, TYPE).singleOrNull()
            ?: return CruisePlanRunner.stop(s, "结算页面尚未稳定，奖励已保留")
        val page = panel.optInt("page", -1)
        val last = panel.optInt("lastPage", -1)
        if (page !in 0..20 || last !in page..20 || !panel.has("nextAvailable"))
            return CruisePlanRunner.waitOrPause(s, now, "读取镜像迷宫结算")
        // Events may grant a separate item when the final summary opens the claim
        // screen. That one-button receipt can block the transition *before* a
        // settlement journal exists, and is safe to dismiss even when saving rewards.
        receipt(f)?.let { return CruiseMirrorRewardNotices.acknowledge(s,f,it,now) }
        CruiseMirrorRewardNotices.clear(s)
        val target = CruiseAdversity.target(step.options)
        if (target > 0 && s.optInt("verifiedConstraintScore") < target) {
            val scores = CruisePlanRunner.data(f, "MirrorDungeonFinishedPanelPage_Constraint")
                .mapNotNull { CruisePlanRunner.plainNumber(it.optString("scoreText")) }.distinct()
            if (scores.size == 1) {
                if (scores.single() < target)
                    return CruisePlanRunner.stop(s, "本轮制约 ${scores.single()}，未达到目标 $target；奖励已保留")
                s.put("verifiedConstraintScore", scores.single())
            } else if (page == last) {
                return CruisePlanRunner.stop(s, "未读到最终制约分数，奖励已保留")
            }
        }
        if (step.options.optBoolean("saveRewards", true) &&
            (target == 0 || s.optInt("verifiedConstraintScore") >= target)) {
            CruisePlanRunner.finishStep(s, step)
            s.put("label", "探索完成，奖励已保留")
            return null
        }
        val key = "${f.pid}:${panel.optInt("instance")}:$page"
        if (s.optString("mirrorSummaryPage") != key) {
            s.put("mirrorSummaryPage", key)
            s.remove("planNavigation")
        }
        val more = page < last
        if (panel.getBoolean("nextAvailable") != more)
            return CruisePlanRunner.waitOrPause(s, now, "等待结算动画结束")
        val control = CruisePlanRunner.button(f, panel, if (more) "next" else "confirm")
            ?.takeIf { it.path.startsWith("[Canvas]MirrorDungeonPanels/MirrorDungeonFinishedPanel/") }
        // This only opens the game's reward flow. Counts advance after its actual receipt.
        return CruisePlanRunner.send(s, f, control,
            if (more) "查看探索结果" else "打开镜像迷宫奖励", now,
            if (more) "plan_navigate" else "plan_mirror_summary_open")
    }
}
