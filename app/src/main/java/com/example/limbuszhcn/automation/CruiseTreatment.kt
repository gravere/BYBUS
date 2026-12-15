package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** One ordinary all-party treatment per shop; a touch is not a payment receipt. */
internal object CruiseTreatment {
    /** Older task serializers omitted this option, but the frozen imported team may retain it. */
    internal fun strategy(raw:JSONObject?,team:JSONObject?):MirrorStrategy {
        val parsed=MirrorStrategy.parse(raw)
        if(raw?.optJSONObject("shop")?.has("heal")==true)return parsed
        val saved=team?.optJSONObject("_bybus_team_plan")?:team?.optJSONObject("_bybus_plan")
        val shop=saved?.optJSONObject("strategy")?.optJSONObject("shop")
        val enabled=if(shop?.has("heal")==true)shop.optBoolean("heal") else
            team?.has("do_not_heal")==true&&!team.optBoolean("do_not_heal")
        return parsed.copy(shop=parsed.shop.copy(heal=enabled))
    }
    private fun rows(a:JSONArray?)=a?.let{(0 until it.length()).mapNotNull(it::optJSONObject)}.orEmpty()
    private fun plain(s:String)=s.replace(Regex("<[^>]+>"),"").trim()
        .replace(Regex("^\\d{1,2}\\.\\s*"),"").trimEnd('。','.')
    internal fun party(shop:JSONObject):List<JSONObject>? {
        val a=rows(shop.optJSONArray("party"))
        return a.takeIf{it.size in 1..12&&it.map{v->v.optInt("identity")}.distinct().size==it.size&&it.all{v->
            v.optInt("identity")>0&&v.has("hp")&&v.optInt("maxHp")>0&&v.getInt("hp") in 0..v.getInt("maxHp")}}
    }
    internal fun allTitle(s:String)=plain(s) in setOf(
        "治疗全体","全体治疗","全体恢复","恢复全体","全体回复","恢复所有罪人","治疗所有罪人","全体罪人少量恢复","全部罪人少量恢复",
        "Heal All","Heal All Sinners","Heal all Sinners","전체 회복","전체 치료","全体回復","全員回復")
    internal fun reviveTitle(s:String)=plain(s) in setOf("复活一名罪人","复活1名罪人","Revive a Sinner","Revive One Sinner","Revive 1 Sinner","죄인 1명 부활","囚人1名を復活")
    private fun visibleChoice(v:JSONObject,revive:Boolean):Boolean {
        val match=if(revive)::reviveTitle else ::allTitle
        return v.has("shownTitle")&&match(v.optString("title"))&&match(v.optString("shownTitle"))
    }
    private fun menuVisible(shop:JSONObject)=rows(shop.optJSONArray("treatmentChoices")).any {
        it.has("select")&&(visibleChoice(it,false)||visibleChoice(it,true))
    }
    private fun storefront(shop:JSONObject)=!menuVisible(shop)&&plain(shop.optString("mainText")) in
        setOf("离开","离开商店","Leave","Leave Shop","나가기","떠나기","離れる","退出")
    internal fun received(tx:JSONObject,shop:JSONObject,generation:Long):Boolean {
        if(generation<=tx.optLong("generation")||!tx.has("before")||!tx.has("price")||
            shop.optInt("cost",-1)!=tx.getInt("before")-tx.getInt("price"))return false
        val before=rows(tx.optJSONArray("party"));val after=party(shop)?:return false
        if(before.isEmpty()||before.size!=after.size||before.map{it.optInt("identity")}.toSet()!=after.map{it.getInt("identity")}.toSet())return false
        var improved=false
        for(old in before) {
            val next=after.single{it.getInt("identity")==old.optInt("identity")}
            if(next.getInt("maxHp")!=old.optInt("maxHp")||next.getInt("hp")<old.optInt("hp"))return false
            if(next.getInt("hp")>old.optInt("hp"))improved=true
        }
        if(tx.optString("action")=="revive") {
            val id=tx.optInt("identity")
            if(before.singleOrNull{it.optInt("identity")==id}?.optInt("hp")!=0||
                after.singleOrNull{it.optInt("identity")==id}?.optInt("hp",0)?.let{it>0}!=true)return false
        }
        return improved
    }
    private fun wait(s:JSONObject,tx:JSONObject,now:Long,label:String):CruiseBattle.Action? {
        if(CruiseWaitClock.expired(s,tx.optLong("at"),now))return CruisePlanRunner.stop(s,"$label，已暂停核对")
        s.put("label",label);return null
    }
    internal fun isReturn(shop:JSONObject)=plain(shop.optString("mainText")) in
        setOf("返回","返回商店","返回店铺","Back","Return","Return to Shop","상점으로 돌아가기","돌아가기","戻る","ショップに戻る")
    private fun back(s:JSONObject,f:CruiseFrame,shop:JSONObject,tx:JSONObject,now:Long):CruiseBattle.Action? {
        if(isReturn(shop))
            return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,shop,"main"),"返回商店",now)
        return wait(s,tx,now,"等待治疗页面关闭")
    }
    fun pending(s:JSONObject,f:CruiseFrame,strategy:MirrorStrategy,p:JSONObject,shop:JSONObject?,tx:JSONObject,now:Long):CruiseBattle.Action? {
        if(shop==null||!shop.has("cost"))return wait(s,tx,now,"正在核对治疗结果")
        val phase=tx.optString("phase")
        if(phase=="sent") {
            if(!received(tx,shop,f.generation))return wait(s,tx,now,"等待治疗到账，未重复付款")
            p.put("spent",p.optInt("spent")+tx.getInt("price"))
            if(tx.optString("action")=="revive") {
                val revived=p.optJSONArray("revived")?:JSONArray().also{p.put("revived",it)}
                revived.put(tx.getInt("identity"))
            }else p.put("healDone",true)
            tx.put("phase","closing").put("at",now);s.remove("planNavigation")
        }
        if(tx.optString("phase")=="closing") {
            val again=CruisePlanRunner.button(f,shop,"treatmentAgain")?.takeIf {
                plain(shop.optString("treatmentAgainText")) in setOf("额外恢复","Additional Recovery","Additional Healing","추가 회복","追加回復")
            }
            if(again!=null) {
                if(!p.optBoolean("healDone")) {
                    tx.put("phase","reopen").put("at",now);s.remove("planNavigation")
                    return CruisePlanRunner.send(s,f,again,"继续队员治疗",now)
                }
                if(storefront(shop)) {
                    val leave=CruisePlanRunner.button(f,shop,"main")?:return wait(s,tx,now,"等待治疗结束按钮")
                    s.remove("shopTransaction");s.remove("planNavigation")
                    return CruisePlanRunner.send(s,f,leave,"结束队员治疗",now)
                }
            }
            if(storefront(shop)) {
                s.remove("shopTransaction");s.remove("planNavigation");s.put("label","队员治疗完成");return null
            }
            return back(s,f,shop,tx,now)
        }
        if(tx.optString("phase")=="reopen") {
            if(!menuVisible(shop))return wait(s,tx,now,"等待治疗选项")
            s.put("shopTransaction",JSONObject().put("kind","heal").put("phase","open").put("at",now))
            s.remove("planNavigation");return null
        }
        if(tx.optString("phase") in setOf("reviveSelect","reviveConfirm")) {
            if(shop.getInt("cost")!=tx.getInt("before")||shop.has("confirm"))
                return CruisePlanRunner.stop(s,"复活信息已变化，未继续付款")
            val people=party(shop)?:return wait(s,tx,now,"等待复活队员信息")
            val target=people.singleOrNull{it.getInt("identity")==tx.optInt("identity")&&it.optBoolean("dead")&&it.getInt("hp")==0}
                ?:return CruisePlanRunner.stop(s,"复活对象已变化，未付款")
            if(tx.optString("phase")=="reviveConfirm") {
                if(shop.optInt("treatmentSelectedIdentity")!=target.getInt("identity"))return wait(s,tx,now,"核对复活对象")
                val confirm=CruisePlanRunner.button(f,shop,"treatmentConfirm")?:return wait(s,tx,now,"等待复活确认")
                tx.put("retryPhase","reviveConfirm").put("phase","sent").put("at",now).put("generation",f.generation)
                return CruisePlanRunner.send(s,f,confirm,"确认复活队员",now,"plan_shop_service")
            }
            if(!shop.has("treatmentUsesConfirm")||!target.has("blocked")||target.getBoolean("blocked"))
                return wait(s,tx,now,"等待复活选择")
            val button=CruisePlanRunner.button(f,target,"select")?:return wait(s,tx,now,"等待复活队员按钮")
            tx.put("retryPhase","reviveSelect").put("phase",if(shop.getBoolean("treatmentUsesConfirm"))"reviveConfirm" else "sent").put("at",now).put("generation",f.generation)
            s.remove("planNavigation")
            return CruisePlanRunner.send(s,f,button,"选择复活队员",now,if(shop.getBoolean("treatmentUsesConfirm"))"plan_navigate" else "plan_shop_service")
        }
        if(!menuVisible(shop))return wait(s,tx,now,"等待治疗选项")
        if(shop.has("confirm"))return CruisePlanRunner.stop(s,"治疗出现额外确认，未继续付款")
        val people=party(shop)?:return wait(s,tx,now,"正在核对队员状态")
        val choices=rows(shop.optJSONArray("treatmentChoices"))
        val revived=p.optJSONArray("revived")?.let{a->(0 until a.length()).map(a::optInt)}.orEmpty()
        val wanted=runCatching{CruiseSinners.order(s.optJSONObject("teamSnapshot")?:JSONObject())}.getOrNull().orEmpty()
        val casualty=wanted.firstNotNullOfOrNull {index->people.singleOrNull{CruiseSinners.index(it.getInt("identity"))==index&&
            it.optBoolean("dead")&&it.getInt("hp")==0&&it.getInt("identity") !in revived}}
        val revive=casualty!=null
        val choice=choices.singleOrNull{visibleChoice(it,revive)}
            ?:return wait(s,tx,now,"正在核对全体治疗选项")
        if(!choice.has("allowed")||!choice.has("usesCost")||!choice.has("price"))
            return wait(s,tx,now,"正在核对治疗费用")
        if(!choice.optBoolean("allowed")||people.none{it.getInt("hp")>0&&it.getInt("hp")<it.getInt("maxHp")}&&!revive||
            !CruiseShopServices.affordable(strategy,choice.getInt("price"),shop.getInt("cost"),p.optInt("spent"))) {
            p.put("healDone",true);tx.put("phase","closing").put("at",now);s.remove("planNavigation")
            return back(s,f,shop,tx,now)
        }
        if(!choice.getBoolean("usesCost"))return CruisePlanRunner.stop(s,"治疗不是使用费用，未付款")
        val button=CruisePlanRunner.button(f,choice,"select")?:return wait(s,tx,now,"等待治疗按钮就绪")
        tx.put("phase",if(revive)"reviveSelect" else "sent").put("action",if(revive)"revive" else "heal").put("at",now).put("generation",f.generation)
            .put("before",shop.getInt("cost")).put("price",choice.getInt("price"))
            .put("party",JSONArray(people.map{JSONObject(it.toString())}))
        if(casualty!=null)tx.put("identity",casualty.getInt("identity"))
        s.remove("planNavigation")
        return CruisePlanRunner.send(s,f,button,if(revive)"查看复活队员" else "治疗全体队员",now,if(revive)"plan_navigate" else "plan_shop_service")
    }
    fun begin(s:JSONObject,f:CruiseFrame,strategy:MirrorStrategy,p:JSONObject,items:List<JSONObject>,now:Long):CruiseShopServices.Step? {
        if(!strategy.shop.heal||p.optBoolean("healDone"))return null
        val entry=items.singleOrNull{it.optString("kind")=="heal"&&it.optBoolean("clickable")}
        if(entry==null){p.put("healDone",true);return null}
        val button=CruisePlanRunner.button(f,entry,"select")?:return CruiseShopServices.Step(CruisePlanRunner.waitOrPause(s,now,"等待商店治疗入口"))
        s.put("shopTransaction",JSONObject().put("kind","heal").put("phase","open").put("at",now))
        return CruiseShopServices.Step(CruisePlanRunner.send(s,f,button,"查看队员治疗",now))
    }
}
