package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Presentation only, on the owned settlement summary or after a delivered claim.
 * Currency names, quantities and button labels are not enough to prove ownership.
 */
internal object CruiseMirrorRewardNotices {
    const val POPUP_ROOT = "[Canvas]RatioMainUI/[Rect]PopupRoot/"
    private val variants = setOf("ElementListPopup", "ElementListUIPopup")
    private val listButton = Regex("Button_Type[A-Z]_Ok")
    private val olderButtons = setOf("[Button]Confirm", "btn_confirm", "Button_Confirm", "[Button]OK")

    fun rootSegment(path: String): String? = path.takeIf { it.startsWith(POPUP_ROOT) }
        ?.removePrefix(POPUP_ROOT)?.substringBefore('/')?.takeIf(String::isNotBlank)

    fun dismissal(f: CruiseFrame): CruiseControl? {
        val modalControls = f.controls.filter { rootSegment(it.path) != null }
        val root = modalControls.mapNotNull { rootSegment(it.path) }.distinct().singleOrNull()
            ?: return null
        val owner = root.removeSuffix("(Clone)")
        if (owner !in variants) return null
        val within = POPUP_ROOT + root + "/"
        val candidates = modalControls.filter { control ->
            val parts = control.path.removePrefix(within).split('/')
            val leaf = parts.last()
            val standard = parts.size == 2 && parts.first() == "MainPanel" && listButton.matches(leaf)
            val older = owner == "ElementListUIPopup" && parts.size <= 8 && leaf in olderButtons
            control.id != 0 && (standard || older)
        }
        // Receipt cards may have details or scrolling, but never choose between
        // competing dismissal or cancellation controls.
        if (modalControls.any {
                val leaf = it.path.substringAfterLast('/').lowercase()
                leaf.contains("cancel") || leaf.contains("purchase") || leaf.contains("claim")
            }) return null
        return candidates.singleOrNull()
    }

    private const val ACK = "mirrorRewardNoticeAck"
    fun clear(s:JSONObject) { s.remove(ACK) }

    /** A pooled popup can reuse one button ID. Retry only this exact, harmless
     * acknowledgement on a new frame, with a bounded timeout. */
    fun acknowledge(s:JSONObject,f:CruiseFrame,c:CruiseControl,now:Long,label:String="确认镜像迷宫奖励通知"):CruiseBattle.Action? {
        val last=s.optJSONObject(ACK)
        val same=last!=null&&last.optInt("pid")==f.pid&&last.optInt("id")==c.id&&last.optString("path")==c.path
        val attempts=if(same)last!!.optInt("attempts") else 0
        if(same) {
            // Generation changes only when geometry changes. A fresh capture
            // of the same pooled popup still permits a bounded safe retry.
            if(f.elapsed<=last!!.optLong("frameAt") || now-last.optLong("at")<2500) {
                s.put("label","等待奖励通知关闭");return null
            }
            if(attempts>=3)return CruisePlanRunner.stop(s,"奖励通知未响应，已暂停；不会重复领取")
        }
        val openedAt=if(same)last!!.optLong("openedAt",now) else now
        val receipt=CruisePlanRunner.data(f,"ElementListUIPopup").singleOrNull { model ->
            val parts=model.optJSONArray("root") ?: return@singleOrNull false
            val root=(0 until parts.length()).joinToString("/") { parts.optString(it) }
            model.optInt("instance")!=0 && model.optInt("confirm")==c.id &&
                rootSegment(root)==rootSegment(c.path) && c.path.startsWith("$root/")
        }
        receipt?.optJSONArray("items")?.let { rows ->
            CruiseEarnings.recordReceipt(s,"receipt:${f.pid}:${receipt.optInt("instance")}:$openedAt",rows)
        }
        // The service's native current-frame hit test still owns actual delivery.
        s.put(ACK,JSONObject().put("pid",f.pid).put("id",c.id).put("path",c.path)
            .put("openedAt",openedAt).put("at",now).put("generation",f.generation).put("frameAt",f.elapsed).put("attempts",attempts+1))
        s.remove("planWait")
        s.put("label",label)
        return CruiseBattle.Action(c,"plan_mirror_notice")
    }
}
