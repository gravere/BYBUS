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
    private const val MIRROR_ROOT = "[Canvas]MirrorDungeonPanels/"

    // The same receipt prefab also lives directly on the dungeon canvas. Keep
    // the entire owner path: identically named pooled popups are not one owner.
    private fun modalRoot(path: String): String? {
        val parent = when {
            path.startsWith(POPUP_ROOT) -> POPUP_ROOT
            path.startsWith(MIRROR_ROOT) -> MIRROR_ROOT
            else -> return null
        }
        val root = path.removePrefix(parent).substringBefore('/').takeIf(String::isNotBlank) ?: return null
        if (parent == MIRROR_ROOT && root.removeSuffix("(Clone)") !in variants) return null
        return parent + root
    }

    fun rootSegment(path: String): String? = modalRoot(path)?.substringAfterLast('/')

    fun dismissal(f: CruiseFrame): CruiseControl? {
        val modalControls = f.controls.filter { modalRoot(it.path) != null }
        val root = modalControls.mapNotNull { modalRoot(it.path) }.distinct().singleOrNull()
            ?: return null
        val owner = root.substringAfterLast('/').removeSuffix("(Clone)")
        if (owner !in variants) return null
        val within = "$root/"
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
        val candidate = candidates.singleOrNull() ?: return null
        // For the dungeon-owned instance, require the actual popup's confirm
        // field, not only a familiar-looking object name behind another panel.
        if (root.startsWith(MIRROR_ROOT) && receiptOwner(f, candidate) == null) return null
        return candidate
    }

    // A visible pass panel retains all its buttons underneath the item sheet.
    // Exclude only this exact backdrop, never a second confirmation or choice.
    fun passDismissal(f:CruiseFrame,pass:JSONObject):CruiseControl? {
        if(f.raw.optBoolean("truncated") || pass.optInt("instance")==0 ||
            !pass.optBoolean("passVisible") && !pass.optBoolean("missionsVisible"))return null
        val parts=pass.optJSONArray("passRoot")?:return null
        val root=(0 until parts.length()).joinToString("/") {parts.optString(it)}
        if(!root.startsWith(POPUP_ROOT) || modalRoot(root)!=root ||
            !root.substringAfterLast('/').substringAfterLast(']').removeSuffix("(Clone)").contains("BattlePass"))return null
        return overPanel(f,root)
    }

    fun receiptOver(f:CruiseFrame,panel:JSONObject,field:String):CruiseControl? {
        if(f.raw.optBoolean("truncated") || f.raw.optBoolean("displayTransition") ||
            f.raw.optBoolean("touchActive") || panel.optInt("instance")==0)return null
        val pieces=panel.optJSONArray(field)?:return null
        val root=(0 until pieces.length()).joinToString("/"){pieces.optString(it)}
        if(!root.startsWith(POPUP_ROOT) || modalRoot(root)!=root)return null
        return overPanel(f,root)
    }

    private fun overPanel(f:CruiseFrame,root:String):CruiseControl? {
        val sheet=f.models("ElementListUIPopup").singleOrNull()?:return null
        if(sheet.opt("confirmReachable")!=true)return null
        val candidate=CruisePlanRunner.button(f,sheet,"confirm")?:return null
        if(receiptOwner(f,candidate)!==sheet || rootSegment(candidate.path)?.substringAfterLast(']')?.removeSuffix("(Clone)") !in variants)
            return null
        val sheetRoot=modalRoot(candidate.path)?:return null
        if(sheetRoot==root||!sheetRoot.startsWith(POPUP_ROOT))return null
        if(f.controls.any { c->
            val owner=modalRoot(c.path)
            owner!=null && owner!=root && (owner!=sheetRoot ||
                c.path.substringAfterLast('/').lowercase().let {it.contains("cancel")||it.contains("purchase")||it.contains("claim")})
        })return null
        return candidate
    }

    private fun receiptOwner(f: CruiseFrame, c: CruiseControl): JSONObject? =
        CruisePlanRunner.data(f,"ElementListUIPopup").singleOrNull { model ->
            val parts=model.optJSONArray("root") ?: return@singleOrNull false
            val root=(0 until parts.length()).joinToString("/") { parts.optString(it) }
            model.optInt("instance")!=0 && model.optInt("confirm")==c.id &&
                modalRoot(root)==root && modalRoot(c.path)==root && c.path.startsWith("$root/")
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
        val receipt=receiptOwner(f,c)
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
