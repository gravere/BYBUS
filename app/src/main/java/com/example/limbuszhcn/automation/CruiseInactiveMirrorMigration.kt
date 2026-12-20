package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusGestureFrames
import com.lody.virtual.client.automation.LimbusParkedMirrorDirectory as Guard
import com.lody.virtual.client.automation.LimbusConsentedMirrorTrial
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

/**
 * One-time, user-selected migration of an old checkpoint with no durable run ID.
 * The user selects the specific currently displayed official save. This is not
 * evidence that it is the historical run. No old controller, receipt or result
 * is replayed. The exact two official navigation receipts must open the map.
 */
internal object CruiseInactiveMirrorMigration {
    internal const val KEY=Guard.KEY
    internal const val PROMPT="继续上次探索？"
    internal const val PRIOR="legacyMirrorBeforeAttach"
    private const val UI_OFFER="parkedMirrorOffer"
    private const val MAP="Dungeon.Mirror.MirrorDungeonUIManager"
    private const val NODE="Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI"
    private const val OFFER_MS=45_000L
    private const val ATTACH_MS=45_000L

    data class Offer(val task:String,val nonce:String,val description:String)
    private data class Live(val at:Long,val gen:Long,val draws:Long,val drawAt:Long)

    private fun long(o:JSONObject,k:String):Long?=when(val n=o.opt(k)) {
        is Int -> n.toLong()
        is Long -> n
        else -> null
    }

    private fun digest(o:JSONObject):String=MessageDigest.getInstance("SHA-256")
        .digest(o.toString().toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }

    private fun frame(f:CruiseFrame,now:Long):Live? {
        val r=f.raw
        if(!CruiseFrame.current(r,now)||r.optInt("pid")!=f.pid||r.optLong("generation")!=f.generation||
            !CruiseEntranceTargets.hasTypedTabs(f)||r.opt("touchActive")!=false||r.opt("displayTransition")!=false||
            r.opt("privateDisplay") !is Boolean||!(r.opt("focused")==true||r.opt("privateDisplay")==true))return null
        val cap=long(r,"capturedElapsed")?.takeIf{it>0&&now-it in 0L..2000}?:return null
        val draws=long(r,"displayFrames")?:0L
        val drawAt=long(r,"displayLastFrameElapsed")?:0L
        if(r.opt("privateDisplay")==true&&(draws<=0||now-drawAt !in 0L..1500))return null
        return Live(cap,f.generation,draws,drawAt)
    }

    private fun formation(f:CruiseFrame,slot:Int,code:String,wall:Long):String? {
        val r=f.raw
        val at=long(r,"formationsAt")?.takeIf{it>0&&wall-it in -250L..10_000L}?:return null
        val a=r.optJSONArray("formations")?:return null
        val all=(0 until a.length()).map { a.optJSONObject(it)?:return null }
        val row=all.singleOrNull{ long(it,"id")==slot.toLong() }?:return null
        if(all.singleOrNull{it.opt("current")==true}!==row||at<=0)return null
        return row.optString("code").takeIf{CruiseTeamChanges.known(it)!=null&&CruiseTeamBinding.sameCode(code,it)}
    }

    private fun retained(s:JSONObject,m:JSONObject):Boolean {
        val old=s.optJSONObject(CruiseMirrorMapRecovery.SCOPE)?:return false
        val cp=s.optJSONObject("checkpoint")?:return false
        val team=s.optJSONObject("teamSnapshot")?:return false
        return s.optString("id")==m.optString("task")&&s.optString("hostSession")==m.optString("host")&&
            s.optString("profileId")==m.optString("profile")&&old.optString("task")==m.optString("task")&&
            old.optInt("pid")==m.optInt("previousPid")&&cp.optInt("pid")==m.optInt("previousPid")&&
            cp.opt("battleActive")==false&&long(cp,"battle")==0L&&
            cp.optInt("mirrorDungeon")==m.optInt("dungeon")&&cp.optString("mirrorRun")==m.optString("run")&&
            digest(cp)==m.optString("oldCheckpoint")&&digest(old)==m.optString("oldScope")&&
            s.optJSONObject("plan")?.let(::digest)==m.optString("plan")&&
            team.optInt("_gameFormationId",-1)==m.optInt("slot",-2)&&team.optString("team_code")==m.optString("frozenCode")&&
            !s.has(PRIOR)&&CruiseMirrorMapRecovery.parkedBrowseAllowed(s,old)
    }

    /** Availability is not permission. The app pauses on the exact visible
     * server-backed existing item; only the dedicated UI can accept it. */
    fun offer(s:JSONObject,f:CruiseFrame,now:Long,dungeon:Int,run:String,wall:Long=System.currentTimeMillis()):Boolean {
        if(!CruiseParkedMirrorRecovery.inProgress(s)||s.has(KEY)||s.has(PRIOR))return false
        val p=frame(f,now)?:return false
        val owner=Guard.owner(f.raw,dungeon,run,false)?:return false
        val a=f.raw
        val i=a.optJSONObject("inventory")?:return false
        val manual=if(!a.has("lastUserInput"))0L else a.optJSONObject("lastUserInput")?.let{long(it,"at")}?:return false
        if(manual!=s.optLong("resumeTouchAt"))return false
        val team=s.optJSONObject("teamSnapshot")?:return false
        val profile=s.optString("profileId")
        val slot=team.optInt("_gameFormationId",-1).takeIf{it in 0..39}?:return false
        val frozen=team.optString("team_code")
        val slotCode=formation(f,slot,frozen,wall)?:return false
        val old=s.optJSONObject(CruiseMirrorMapRecovery.SCOPE)?:return false
        val cp=s.optJSONObject("checkpoint")?:return false
        val modules=long(i,"modules")?.takeIf{it>=old.optLong("moduleBank",Long.MAX_VALUE)}?:return false
        val stars=long(i,"starlight")?.takeIf{it>=0&&it==long(old,"accountStarlight")}?:return false
        val m=JSONObject().put("phase","offered").put("nonce",UUID.randomUUID().toString())
            .put("task",s.optString("id")).put("host",s.optString("hostSession")).put("profile",profile)
            .put("oldCheckpoint",digest(cp)).put("oldScope",digest(old)).put("plan",digest(s.getJSONObject("plan")))
            .put("previousPid",old.getInt("pid")).put("dungeon",dungeon).put("run",run)
            .put("panel",owner.getInt("panel")).put("item",owner.getInt("item")).put("review",owner.getInt("control"))
            .put("cost",owner.getLong("cost")).put("session",i.optString("session")).put("pid",f.pid)
            .put("manual",manual).put("display",a.getLong("displayEpoch")).put("private",a.opt("privateDisplay"))
            .put("width",f.width).put("height",f.height).put("slot",slot).put("frozenCode",frozen).put("slotCode",slotCode)
            .put("modules",modules).put("stars",stars).put("offerAt",p.at).put("offerGen",p.gen).put("deadline",now+OFFER_MS)
        if(!retained(s,m)||!Guard.sameContext(a,m))return false
        s.remove(CruiseParkedMirrorRecovery.ATTEMPT)
        s.put(KEY,m).put("status","paused").put("label",PROMPT)
        return true
    }

    private fun projection(s:JSONObject):JSONObject? {
        if(s.optString("status")!="paused")return null
        val m=s.optJSONObject(KEY)?.takeIf{it.optString("phase")=="offered"}?:return null
        val floor=(m.optString("run").substringBefore(':').toIntOrNull()?:return null)+1
        val description="第 ${m.optInt("slot")+1} 队 · 第 $floor 层\n无法确认是否为原探索，请核对后继续。\n只打普通战首回合，不开新局、不消耗资源、不领奖。"
        return JSONObject().put("task",m.getString("task")).put("nonce",m.getString("nonce"))
            .put("from",m.getLong("offerAt")).put("deadline",m.getLong("deadline")).put("description",description)
    }

    fun project(s:JSONObject,ui:JSONObject) { projection(s)?.let { ui.put(UI_OFFER,it) } }

    fun visibleOffer(s:JSONObject?,now:Long):Offer? {
        if(s?.optString("status")!="paused")return null
        val view=s.optJSONObject(UI_OFFER)?:projection(s)?:return null
        if(now !in view.optLong("from")..view.optLong("deadline"))return null
        return Offer(view.getString("task"),view.getString("nonce"),view.getString("description"))
    }

    fun accept(s:JSONObject,f:CruiseFrame,task:String,nonce:String,now:Long,wall:Long=System.currentTimeMillis()):Boolean {
        val m=s.optJSONObject(KEY)?:return false
        val v=visibleOffer(s,now) ?: return false
        val p=frame(f,now) ?: return false
        val owner=Guard.owner(f.raw,m.getInt("dungeon"),m.getString("run"),false) ?: return false
        if(task!=v.task||nonce!=v.nonce||!retained(s,m)||!Guard.sameContext(f.raw,m)||
            p.at<m.optLong("offerAt")||p.gen<m.optLong("offerGen")||
            owner.optInt("control")!=m.optInt("review")||!sameOwner(owner,m)||
            formation(f,m.getInt("slot"),m.getString("frozenCode"),wall)!=m.optString("slotCode"))return false
        m.put("phase","review").put("approval","user_confirmed_existing").put("epoch",now)
            .put("deadline",now+ATTACH_MS).put("afterAt",p.at).put("afterGen",p.gen)
        s.put("status","recovering").put("label","正在读取探索进度")
            .put("inputEpochStartedAt",now).put("resumeStartedAt",now).put("resumeTouchAt",m.optLong("manual"))
            .put("nextActionAt",now)
        return true
    }

    fun dismiss(s:JSONObject,task:String,nonce:String):Boolean {
        val m=s.optJSONObject(KEY)?:return false
        if(s.optString("status")!="paused"||m.optString("phase")!="offered"||
            task!=m.optString("task")||nonce!=m.optString("nonce"))return false
        s.remove(KEY);s.put("label","已保留原探索")
        return true
    }

    fun offered(s:JSONObject):Boolean=s.optJSONObject(KEY)?.optString("phase")=="offered"
    fun inProgress(s:JSONObject):Boolean=s.optString("status")=="recovering"&&
        s.optJSONObject(KEY)?.optString("approval")=="user_confirmed_existing"
    fun ownsTeam(s:JSONObject):Boolean=offered(s)||inProgress(s)

    fun continuity(s:JSONObject,f:CruiseFrame?,now:Long) {
        val m=s.optJSONObject(KEY) ?: return
        if(!offered(s)&&!inProgress(s)){s.remove(KEY);return}
        if(now>m.optLong("deadline")){stop(s,"确认超时，请重试");return}
        val p=f?.let{frame(it,now)}
        if(p==null){m.remove("sample");return}
        if(conflicting(f,m)){
            stop(s,"探索状态已变化")
            return
        }
        if(!Guard.sameContext(f.raw,m)){m.remove("sample");return}
        val sample=m.optJSONObject("sample")?:return
        val mode=m.optString("phase")
        val key=if(mode=="readMap") map(f,m) else
            Guard.owner(f.raw,m.getInt("dungeon"),m.getString("run"),mode=="confirm")?.takeIf{sameOwner(it,m)}?.let(::ownerKey)
        if(key==null||key!=sample.optString("key"))m.remove("sample")
    }

    // During page loading a field may disappear. That clears a sample, but
    // only a positive contradiction retires the one-time authorization.
    private fun conflicting(f:CruiseFrame,m:JSONObject):Boolean {
        val r=f.raw
        if(f.pid!=m.optInt("pid")||f.width!=m.optInt("width")||f.height!=m.optInt("height")||
            r.opt("privateDisplay")!=m.opt("private")||r.optLong("displayEpoch",-1)!=m.optLong("display",-2)||
            CruiseEntranceSafety.activeBattle(f))return true
        val touch=r.optJSONObject("lastUserInput")?.let{long(it,"at")}
        if(touch?.let{it!=m.optLong("manual")}==true)return true
        val i=r.optJSONObject("inventory")?.takeIf{it.opt("ready")==true}
        if(i!=null && (i.optString("session").let{it.isNotBlank()&&it!=m.optString("session")}||
                long(i,"modules")?.let{it!=m.optLong("modules")}==true||
                long(i,"starlight")?.let{it!=m.optLong("stars")}==true))return true
        val a=r.optJSONArray("formations")
        val rows=(0 until (a?.length()?:0)).mapNotNull { a?.optJSONObject(it) }
        return rows.filter{it.opt("current")==true}.let{ selected->
            selected.size>1 || selected.singleOrNull()?.let{
                it.optInt("id",-1)!=m.optInt("slot",-2) || it.optString("code").let{c->c.isNotBlank()&&c!=m.optString("slotCode")}
            }==true
        }
    }

    private fun sameOwner(o:JSONObject,m:JSONObject)=
        o.optInt("panel")!=0&&o.optInt("panel")==m.optInt("panel")&&
            o.optInt("item")!=0&&o.optInt("item")==m.optInt("item")&&o.optLong("cost",-1)==m.optLong("cost",-2)

    private fun ownerKey(o:JSONObject)="${o.getInt("panel")}:${o.getInt("item")}:${o.getInt("control")}:${o.getInt("ask")}"

    private fun stable(o:JSONObject,key:String,p:Live,f:CruiseFrame,team:Boolean):Boolean {
        val sample=o.optJSONObject("sample")
        val delta=p.at-(sample?.optLong("at")?:0)
        val teamAt=if(team) f.raw.optLong("formationsAt") else 0
        val inventoryAt=if(team) f.raw.optJSONObject("inventory")?.optLong("sampledAt")?:0 else 0
        if(sample?.optString("key")!=key||delta !in 0..(if(team) 6000L else 2200L)||
            p.gen<sample.optLong("gen")||teamAt<sample.optLong("teamAt")||inventoryAt<sample.optLong("inventoryAt")) {
            o.put("sample",JSONObject().put("key",key).put("at",p.at).put("gen",p.gen).put("draws",p.draws)
                .put("teamAt",teamAt).put("inventoryAt",inventoryAt))
            return false
        }
        return delta>=350&&p.gen>sample.optLong("gen")&&(!team||teamAt>sample.optLong("teamAt")&&inventoryAt>sample.optLong("inventoryAt"))&&
            (f.raw.opt("privateDisplay")!=true||p.draws>sample.optLong("draws")&&p.drawAt>sample.optLong("at"))
    }

    private fun map(f:CruiseFrame,m:JSONObject):String? {
        if(LimbusConsentedMirrorTrial.stagePresent(f.raw)||CruiseEntranceSafety.protectedSurface(f)||CruisePopups.present(f)||CruiseShop.present(f)||
            CruiseMirrorScenes.eventPresent(f)||listOf(Guard.DIRECTORY,"MainUI.FormationUIPanel",
                "MirrorDungeonBattleRewardPopup","MirrorDungeonBattleRewardCardUI",CruiseObservation.PANEL,
                "MirrorDungeonStartBuffCardUIPanel",PossibilityGifts.PANEL).any{f.models(it).isNotEmpty()})return null
        val manager=f.models(MAP).singleOrNull()?.takeIf{it.optInt("instance")!=0}?:return null
        val stored=f.models(Guard.SAVE).singleOrNull()?:return null
        if(listOf(manager,stored).any{it.optInt("dungeon")!=m.optInt("dungeon")||
                    Guard.run(it)!=m.optString("run")||long(it,"cost")!=long(m,"cost")})return null
        val stars=long(stored,"totalStarlight")?.takeIf{it>=0}?:return null
        val models=f.models(NODE)
        if(models.size !in 2..64)return null
        val rows=sortedMapOf<Int,String>()
        val allEdges=mutableListOf<Int>()
        var reachable=false
        for(o in models) {
            val id=(o.opt("node") as? Int)?.takeIf{it>=0}?:return null
            val sector=(o.opt("sector") as? Int)?.takeIf{it>=0}?:return null
            val room=(o.opt("room") as? Int)?.takeIf{it>=0}?:return null
            val encounter=(o.opt("encounter") as? Int)?.takeIf{it>=0}?:return null
            val visited=o.opt("visited") as? Boolean?:return null
            val next=o.opt("next") as? Boolean?:return null
            val edges=o.optJSONArray("routeNext")?.takeIf{it.length()<=16}?:return null
            val links=(0 until edges.length()).map { edges.opt(it) as? Int?:return null }
            if(id in rows||id in links||links.distinct().size!=links.size||
                o.opt("shown")!=true||o.opt("nodeFloor")!=manager.optInt("floor",-1))return null
            rows[id]=listOf(id,sector,room,encounter,visited,next,links.sorted().joinToString(",")).joinToString(":")
            allEdges+=links
            if(next&&o.opt("interactable")==true&&CruisePlanRunner.button(f,o,"enter")?.let {
                    it.path.startsWith("Map Canvas/MirrorDungeonFloorUI_ScrollRect/")&&
                        it.path.contains("/MirrorDungeonNodeUI")&&CruiseNavigation.rejoinControl(f,it)
                }==true)reachable=true
        }
        if(!reachable||allEdges.any{it !in rows})return null
        return "${manager.getInt("instance")}:$stars:"+rows.values.joinToString(";")
    }

    fun next(s:JSONObject,f:CruiseFrame,now:Long,wall:Long=System.currentTimeMillis()):CruiseBattle.Action? {
        if(!inProgress(s))return null
        val m=s.getJSONObject(KEY)
        val p=frame(f,now)?:return wait(s,m,"等待探索界面")
        if(!retained(s,m)||conflicting(f,m)||now>m.optLong("deadline")||
            m.optLong("epoch")!=s.optLong("inputEpochStartedAt"))
            return stop(s,"原探索已变化")
        if(!Guard.sameContext(f.raw,m))return wait(s,m,"正在读取探索进度")
        if(p.at<=maxOf(m.optLong("afterAt"),m.optLong("epoch"))||p.gen<=m.optLong("afterGen")||m.has("issued"))return null
        if(formation(f,m.getInt("slot"),m.getString("frozenCode"),wall)!=m.optString("slotCode"))
            return wait(s,m,"正在读取队伍")
        val phase=m.optString("phase")
        if(phase=="readMap") {
            val key=map(f,m)?:return wait(s,m,"等待地图加载")
            val formationAt=f.raw.optLong("formationsAt")
            val inventoryAt=f.raw.optJSONObject("inventory")?.optLong("sampledAt")?:0
            val mark=m.optJSONObject("mapWatermark")
            if(mark==null) {
                // Native formation (wall clock) and inventory (uptime) are
                // independently cached. This first frame supplies watermarks
                // after Confirm, not evidence for either of the two reads.
                m.put("mapWatermark",JSONObject().put("formation",formationAt).put("inventory",inventoryAt))
                return wait(s,m,"正在同步队伍")
            }
            if(formationAt<=mark.optLong("formation")||inventoryAt<=mark.optLong("inventory"))
                return wait(s,m,"正在同步队伍")
            if(!stable(m,key,p,f,team=true)){s.put("label","正在读取探索进度");return null}
            val save=f.models(Guard.SAVE).single()
            if(!CruiseMirrorMapRecovery.adoptConsentedMap(s,m,f,p.at,save.getLong("totalStarlight")))
                return stop(s,"未能确认原探索")
            s.remove(KEY);s.put("status","running").put("checkpoint",f.checkpoint())
                .put("label","已继续探索")
            // Normal navigation publishes the confirmed floor in CruisePlanRunner.
            // A consented re-entry bypasses that runner, but has the same map now.
            CruiseProgress.observe(s,f)
            return null
        }
        val confirm=phase=="confirm"
        if(!confirm&&phase!="review")return stop(s,"探索状态已变化")
        val owner=Guard.owner(f.raw,m.getInt("dungeon"),m.getString("run"),confirm)?.takeIf{sameOwner(it,m)}
            ?:return wait(s,m,"准备继续探索")
        if(!confirm&&owner.optInt("control")!=m.optInt("review"))return stop(s,"探索入口已变化")
        val id=owner.getInt("control")
        val path=if(confirm)Guard.CONFIRM else Guard.REVIEW
        val c=f.controls.singleOrNull{it.id==id&&it.path==path}?:return wait(s,m,"等待探索入口")
        if(now+LimbusGestureFrames.START_WINDOW_MS>m.optLong("deadline"))return stop(s,"确认超时，请重试")
        if(!stable(m,ownerKey(owner),p,f,team=false))return null
        m.remove("sample")
        m.put("issued",JSONObject().put("generation",p.gen).put("capture",p.at).put("control",id)
            .put("path",path).put("ask",owner.getInt("ask")))
        return CruiseBattle.Action(c,Guard.PURPOSE)
    }

    fun dispatch(s:JSONObject,f:CruiseFrame,c:CruiseControl,request:JSONObject,now:Long):Long? {
        if(request.optString("purpose")!=Guard.PURPOSE||!inProgress(s))return null
        val m=s.getJSONObject(KEY)
        val d=m.optJSONObject("issued")?.takeUnless{it.has("request")}?:return null
        val p=frame(f,now)?:return null
        val confirm=m.optString("phase")=="confirm"
        val owner=Guard.owner(f.raw,m.optInt("dungeon"),m.optString("run"),confirm)?.takeIf{sameOwner(it,m)}?:return null
        if(!retained(s,m)||!Guard.sameContext(f.raw,m)||now+LimbusGestureFrames.START_WINDOW_MS>m.optLong("deadline")||
            d.getLong("generation")!=p.gen||d.getLong("capture")!=p.at||d.optInt("control")!=c.id||
            owner.optInt("control")!=c.id||owner.optInt("ask")!=d.optInt("ask")||d.optString("path")!=c.path)return null
        d.put("request",request.getString("id")).put("issuedAt",now)
        request.put("parkedConsent",m.getString("nonce"))
        return m.getLong("manual")+1
    }

    fun receipt(s:JSONObject,pending:JSONObject,result:JSONObject,now:Long):Boolean {
        if(pending.optString("purpose")!=Guard.PURPOSE)return false
        val m=s.optJSONObject(KEY)
        val d=m?.optJSONObject("issued")
        val id=pending.optString("id")
        val at=long(result,"at")
        if(!inProgress(s)||m==null||d==null||id.isEmpty()||id!=result.optString("id")||id!=d.optString("request")||
            pending.optString("parkedConsent")!=m.optString("nonce")||pending.optString("task")!=m.optString("task")||
            pending.optInt("pid")!=m.optInt("pid")||pending.optLong("displayEpoch")!=m.optLong("display")||
            pending.optInt("control")!=d.optInt("control")||pending.optString("path")!=d.optString("path")||
            pending.optLong("generation")!=d.optLong("generation")||pending.optLong("createdAt")!=d.optLong("issuedAt")||
            at==null||at !in d.optLong("issuedAt")..minOf(now,m.optLong("deadline"))||
            result.opt("attempted")!=true||result.opt("delivered")!=true) {
            stop(s,"继续失败，进度已保留")
            return true
        }
        val phase=m.optString("phase")
        val next=when(phase) {"review"->"confirm";"confirm"->"readMap";else->null}
        if(next==null){stop(s,"继续失败，进度已保留");return true}
        m.put(phase+"At",at).put(phase+"Request",id).put("phase",next)
            .put("afterAt",at).put("afterGen",d.getLong("generation"))
        m.remove("issued");m.remove("sample")
        return true
    }

    fun stop(s:JSONObject,label:String):CruiseBattle.Action? {
        s.remove(KEY);s.put("status","paused").put("label",label);return null
    }
    private fun wait(s:JSONObject,m:JSONObject,label:String):CruiseBattle.Action? {
        m.remove("sample");s.put("label",label);return null
    }
}
