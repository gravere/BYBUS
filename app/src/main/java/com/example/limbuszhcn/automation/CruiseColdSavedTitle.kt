package com.example.limbuszhcn.automation

import org.json.JSONObject
import kotlin.math.abs

/** Apart from a single proved title action, an old-process exploration scope still blocks every input. */
internal object CruiseColdSavedTitle {
    private const val KEY="coldSavedTitleProof"
    private const val PATH="[Script]LoginSceneManager/[Canvas]/[Trigger]TouchArea"
    private val titlePaths=setOf(PATH,"[Script]LoginSceneManager/[Canvas]/Button_AllCacheClear",
        "[Script]LoginSceneManager/[Canvas]/Button_SwitchAccount")
    data class Title(val owner:Int,val c:CruiseControl,val at:Long,val epoch:Long,val draws:Long,val drawAt:Long)

    fun exactTitle(f:CruiseFrame,now:Long):Title? {
        val raw=f.raw
        if(!CruiseFrame.current(raw,now)||raw.optInt("pid")!=f.pid||raw.optLong("generation")!=f.generation||
            !CruiseEntranceTargets.hasTypedTabs(f)||raw.opt("touchActive")!=false||raw.opt("displayTransition")!=false||
            !(raw.opt("focused")==true||raw.opt("privateDisplay")==true)||raw.opt("privateDisplay") !is Boolean||
            raw.has("lastUserInput")||
            CruiseEntranceSafety.activeBattle(f))return null
        val owner=f.models("LoginSceneManager").singleOrNull()?.takeIf{it.opt("inputReady")==true&&it.optInt("instance")!=0}
            ?:return null
        val models=raw.optJSONArray("models")?:return null
        if((0 until models.length()).any { models.optJSONObject(it)?.optString("type") !in setOf("LoginSceneManager","Cruise.Localization") })
            return null
        val at=raw.optLong("capturedElapsed")
        val epoch=raw.optLong("displayEpoch",-1)
        val draws=raw.optLong("displayFrames")
        val drawAt=raw.optLong("displayLastFrameElapsed")
        if(at<=0||epoch<0||raw.optBoolean("privateDisplay")&&(draws<=0||now-drawAt !in 0..1500))return null
        val c=f.controls.singleOrNull{it.role=="login_start"}?.takeIf{it.id!=0&&it.path==PATH}?:return null
        val rawControls=raw.optJSONArray("controls")?:return null
        val rows=(0 until rawControls.length()).map{rawControls.optJSONObject(it)?:return null}
        fun path(o:JSONObject)=o.optJSONArray("path")?.let { a -> (0 until a.length()).joinToString("/"){a.optString(it)} }
        if(rows.any{path(it) !in titlePaths}||rows.count{path(it)==PATH}!=1)return null
        val row=rows.singleOrNull{it.optInt("id")==c.id}?:return null
        if(path(row)!=PATH||row.opt("role")!="login_start"||row.opt("enabled")!=true||row.opt("located")!=true||
            row.opt("centered")!=true||row.opt("navigationReachable")==false||
            !c.x.isFinite()||!c.y.isFinite()||c.x !in 0.0..<f.width.toDouble()||c.y !in 0.0..<f.height.toDouble()||
            abs(c.x-row.optDouble("x",-1.0))>0.01||abs(c.y-row.optDouble("y",-1.0))>0.01)return null
        return Title(owner.getInt("instance"),c,at,epoch,draws,drawAt)
    }

    fun needed(s:JSONObject,f:CruiseFrame):Boolean =
        s.optJSONObject(CruiseMirrorMapRecovery.SCOPE)?.let{it.optInt("pid")!=f.pid}==true

    /** Called only by explicit Continue. Do not advance the in-run scope or recapture its cutoff. */
    fun arm(s:JSONObject,f:CruiseFrame,now:Long) {
        s.remove(KEY)
        val scope=CruiseMirrorMapRecovery.coldTitleScopeKey(s,f)?:return
        val title=exactTitle(f,now)?:return
        if(s.optLong("resumeStartedAt")!=now||s.optLong("inputEpochStartedAt")!=now||s.optLong("resumeTouchAt")!=0L)return
        s.put(KEY,JSONObject().put("scope",scope).put("pid",f.pid).put("epoch",title.epoch).put("armed",now)
            .put("cutoff",title.at).put("owner",title.owner).put("control",title.c.id)
            .put("width",f.width).put("height",f.height).put("private",f.raw.optBoolean("privateDisplay"))
            .put("x",title.c.x).put("y",title.c.y).put("armedGeneration",f.generation))
    }

    private fun pending(s:JSONObject,y:JSONObject,now:Long):Boolean {
        val armed=y.optLong("armed")
        return s.optString("status")=="recovering"&&!y.optBoolean("used")&&armed>0&&now-armed in 0..8_000&&
            s.optLong("resumeStartedAt")==armed&&s.optLong("inputEpochStartedAt")==armed&&s.optLong("resumeTouchAt")==0L
    }

    /** A transient non-title surface may only wait out an unconsumed explicit title attempt. */
    fun awaiting(s:JSONObject,now:Long):Boolean = s.optJSONObject(KEY)?.let{pending(s,it,now)}==true

    private fun matches(s:JSONObject,f:CruiseFrame,y:JSONObject,t:Title,now:Long):Boolean {
        return pending(s,y,now)&&t.at>y.optLong("armed")&&
            y.optString("scope").isNotEmpty()&&y.optString("scope")==CruiseMirrorMapRecovery.coldTitleScopeKey(s,f)&&
            y.optInt("pid")==f.pid&&y.optLong("epoch",-1)==t.epoch&&y.optInt("owner")==t.owner&&y.optInt("control")==t.c.id&&
            y.optInt("width")==f.width&&y.optInt("height")==f.height&&y.optBoolean("private")==f.raw.optBoolean("privateDisplay")&&
            f.generation>=y.optLong("armedGeneration")&&abs(y.optDouble("x")-t.c.x)<=1.0&&abs(y.optDouble("y")-t.c.y)<=1.0
    }

    private fun clearSamples(y:JSONObject) {
        for(k in listOf("sample","accepted","acceptedGeneration"))y.remove(k)
    }

    private fun interrupt(s:JSONObject,y:JSONObject,raw:JSONObject?) {
        // A current (including blank-target) gesture permanently retires this explicit attempt.
        if(raw?.let{it.has("lastUserInput")||it.optBoolean("touchActive")}==true)s.remove(KEY)
        else clearSamples(y)
    }

    /** Invalidate also on observations where the service cannot run the planner. */
    fun interruptUnlessCurrentTitle(s:JSONObject,f:CruiseFrame?,raw:JSONObject?,now:Long) {
        val y=s.optJSONObject(KEY)?.takeUnless{it.optBoolean("used")}?:return
        val title=f?.let{exactTitle(it,now)}
        if(f==null||title==null||!matches(s,f,y,title,now))interrupt(s,y,raw)
    }

    fun observe(s:JSONObject,f:CruiseFrame,now:Long):Boolean {
        fun hold():Boolean {s.put("label","等待游戏登录");return false}
        val y=s.optJSONObject(KEY)?:return hold()
        val t=exactTitle(f,now)
        if(t==null||!matches(s,f,y,t,now)) {
            interrupt(s,y,f.raw)
            return hold()
        }
        val prior=y.optJSONObject("sample")
        if(prior!=null&&(f.generation<prior.optLong("generation")||t.at<prior.optLong("at"))) {
            clearSamples(y);return hold()
        }
        if(prior==null||t.at-prior.optLong("at")>1500L) {
            y.remove("accepted");y.remove("acceptedGeneration")
            y.put("sample",JSONObject().put("at",t.at).put("generation",f.generation).put("draws",t.draws))
            return hold()
        }
        if(t.at-prior.optLong("at")<120L||f.raw.optBoolean("privateDisplay")&&
            (t.draws<=prior.optLong("draws")||t.drawAt<=prior.optLong("at")))return hold()
        y.put("accepted",t.at).put("acceptedGeneration",f.generation)
        return true
    }

    /** The guest's existing DOWN/UP cutoff also uses this unchanged earlier capture. */
    fun dispatchCutoff(s:JSONObject,f:CruiseFrame,c:CruiseControl,purpose:String,now:Long):Long? {
        if(purpose!="plan_login"||c.path!=PATH||c.role!="login_start")return null
        if(CruiseLateColdSavedTitle.owns(s))return CruiseLateColdSavedTitle.dispatch(s,f,c,purpose,now)
        if(f.raw.has("lastUserInput")||f.raw.optBoolean("touchActive")) {s.remove(KEY);return null}
        val y=s.optJSONObject(KEY)?:return null
        val t=exactTitle(f,now)?:return null
        if(t.c!=c||!matches(s,f,y,t,now)||y.optLong("accepted")!=t.at||y.optLong("acceptedGeneration")!=f.generation)
            return null
        val cutoff=y.optLong("cutoff").takeIf{it in 1 until y.optLong("armed")}?:return null
        y.put("used",true)
        return cutoff
    }
}