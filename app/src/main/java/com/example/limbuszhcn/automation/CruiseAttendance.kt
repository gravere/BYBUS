package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Login bonuses can show an item sheet on top of a still active event.
 * Only the popup's own enabled close field or a verified item OK can be used.
 * The make-up dialog, preview and purchase actions are outside this handler. */
internal object CruiseAttendance {
    const val KEY="attendanceNotice"
    internal const val DAILY="MainUI.DailyLoginEventPopupBase"
    internal const val CUMULATIVE="MainUI.DailyLoginCumulativeEventPopup"
    internal const val MAKEUP="MainUI.Xmas26AttendanceMakeupPopup"

    fun purchasing(f:CruiseFrame)=f.models(MAKEUP).isNotEmpty()
    fun present(f:CruiseFrame)=f.models(DAILY).isNotEmpty() || f.models(CUMULATIVE).isNotEmpty() || purchasing(f)

    fun next(s:JSONObject,f:CruiseFrame,now:Long):CruisePopups.Decision {
        val proof=s.optJSONObject(KEY)?:JSONObject().put("since",now).also{s.put(KEY,it)}
        fun hold(message:String):CruisePopups.Decision {
            s.put("label",message)
            if(CruiseWaitClock.elapsed(s,proof.optLong("since",now),now)>30_000)
                CruisePlanRunner.stop(s,"签到提示尚未关闭，请核对活动页面")
            return CruisePopups.Decision(true)
        }
        val panels=f.models(DAILY)+f.models(CUMULATIVE)
        val panel=panels.singleOrNull()
        if(panel==null || panel.optInt("instance")==0 || s.has("pending") || s.optBoolean("smartOnly") ||
            f.raw.optBoolean("truncated") || f.raw.optBoolean("displayTransition") ||
            f.raw.optBoolean("touchActive") || purchasing(f) || CruiseEntranceSafety.activeBattle(f) ||
            f.models("MainUI.MailUIPopup").isNotEmpty() || f.models("MainUI.BattlePassUIPopup").isNotEmpty() ||
            f.models("MainUI.TextOkUIPopup").isNotEmpty() || f.models("MainUI.MinimalTextOkUIPopup").isNotEmpty())
            return hold("核对签到提示")
        val receipt=f.models("ElementListUIPopup").isNotEmpty()
        val button=if(receipt)CruiseMirrorRewardNotices.receiptOver(f,panel,"attendanceRoot")
        else if(panel.opt("closeReachable")==true && !panel.optBoolean("claimBlocked")) {
            val root=panel.optJSONArray("attendanceRoot")
            val owner=root?.let{(0 until it.length()).joinToString("/"){ i -> it.optString(i) }}
            CruisePlanRunner.button(f,panel,"close")?.takeIf {
                !owner.isNullOrBlank() && it.path.startsWith("$owner/") &&
                    f.controls.none{c->c.path.startsWith(CruiseMirrorRewardNotices.POPUP_ROOT) &&
                        !c.path.startsWith("$owner/")}
            }
        } else null
        if(button==null)return hold(if(receipt)"等待签到奖励显示" else "等待签到页关闭按钮")
        val key="${f.pid}:${panel.optInt("instance")}:${button.id}:$receipt"
        if(proof.optString("key")!=key) {
            proof.put("key",key).put("frame",f.elapsed).put("tries",0).put("at",now)
            return hold("核对签到提示")
        }
        val tries=proof.optInt("tries")
        if(f.elapsed<=proof.optLong("frame") || now-proof.optLong("at") < (if(tries==0)180 else 2400))
            return hold("等待签到提示关闭")
        if(tries>=3)return hold("未确认签到提示关闭")
        proof.put("frame",f.elapsed).put("at",now).put("tries",tries+1)
        s.put("label",if(receipt)"确认已获得的签到奖励" else "关闭签到页")
        return CruisePopups.Decision(true,CruiseBattle.Action(button,CruisePopups.ACK))
    }
}
