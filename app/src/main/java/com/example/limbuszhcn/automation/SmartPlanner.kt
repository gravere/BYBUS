package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Plans on the game's ordered hand, never on preset portrait order. Unavailable cards
 * have no score. Original assignments are the fallback, including forced actions. */
internal object SmartPlanner {
    private val spiderAllies=setOf(10115,10215,10314,10614,10814,10916,11015,11115)
    val middle=setOf(10306,10507,10715,10814,11012,11115)
    data class Pick(val action:Int,val identity:Int,val skill:Int=0,val guard:Boolean=false,
        val target:Int=0,val source:String="",val slot:Int=0,val control:Int=0)
    fun rows(a:JSONArray?)=(0 until (a?.length()?:0)).mapNotNull{a?.optJSONObject(it)}
    private fun effects(row:JSONObject)=rows(row.optJSONArray("effects"))
    private fun has(row:JSONObject,key:String)=effects(row).any{it.optString("key")==key}
    private fun marked(row:JSONObject)=effects(row).any{it.optString("key") in setOf(
        "IndexPrescriptTargetMarkToEnemy","IndexPrescriptTargetToEnemy","IndexCommonPrescriptTarget")}
    private fun activeSlots(b:JSONObject)=rows(b.optJSONArray("defenseSlots"))
    private fun cards(s:JSONObject)=rows(s.optJSONArray("hand")).filter{it.optInt("id")!=0&&it.optInt("skill")>0}
    private fun hasColor(s:JSONObject,color:Int)=cards(s).any{it.optInt("color")==color} ||
        color==7&&s.optInt("identity") in middle&&s.optBoolean("playable")
    private fun stacks(row:JSONObject,key:String)=effects(row).firstOrNull{it.optString("key")==key}?.optInt("stack")?:0
    private fun editable(row:JSONObject)=row.optBoolean("playable")&&!row.optBoolean("selectedDefense")&&
        (row.optInt("picked")==0||cards(row).any{it.optInt("id")==row.optInt("picked")})
    // A-Resonance counts the sum of runs of three or more. A blocked slot breaks the run.
    internal fun resonant(mask:List<Boolean>):Set<Int> {
        val hit=mutableSetOf<Int>()
        var start=0
        for(i in 0..mask.size)if(i==mask.size||!mask[i]) {
            if(i-start>=3)hit.addAll(start until i)
            start=i+1
        }
        return hit
    }
    private fun score(card:JSONObject,sp:Int):Int {
        val heads=(50+sp.coerceIn(-45,45))
        return card.optInt("power").coerceIn(0,200)*100+
            card.optInt("coins").coerceIn(0,50)*card.optInt("scale").coerceIn(-100,100)*heads
    }
    private fun matches(r:SmartRule,slot:JSONObject,b:JSONObject,order:Int,one:Boolean,all:List<JSONObject>):Boolean {
        val round=b.optInt("round")
        if(r.identity!=0&&slot.optInt("identity")!=r.identity||r.solo&&!one||r.slot>0&&order!=r.slot||
            round !in r.from..r.to||(round-r.from)%r.every!=0)return false
        if(r.encounter!=CruiseEgoEncounter.Any&&(!b.has("focused")||b.optBoolean("focused")!=(r.encounter==CruiseEgoEncounter.Focused)))return false
        if((r.minSanity> -45||r.maxSanity<45)&&slot.optInt("sanity",-100) !in r.minSanity..r.maxSanity)return false
        if(r.hpAtMost<100&&(!slot.has("hp")||slot.optInt("maxHp")<=0||
            slot.optLong("hp")*100>slot.optLong("maxHp")*r.hpAtMost))return false
        if(r.need>0&&all.count{hasColor(it,r.color)}<r.need)return false
        if(r.missing>0&&(cards(slot).size!=2||cards(slot).any{it.optInt("tier")==r.missing}))return false
        return r.effect.isEmpty()||effects(slot).any{it.optString("key")==r.effect&&
            it.optInt("stack")>=r.minStacks&&it.optInt("turn")>=r.minCount}
    }
    private fun best(hand:List<JSONObject>,move:SmartMove,color:Int,sp:Int):JSONObject?=when(move) {
        SmartMove.First,SmartMove.Second,SmartMove.Third->hand.firstOrNull{it.optInt("tier")==move.ordinal}
        SmartMove.Affinity->hand.filter{it.optInt("color")==color}.maxByOrNull{score(it,sp)}
        SmartMove.Weight->hand.filter{it.has("weight")}.maxByOrNull{it.optInt("weight")}
        SmartMove.Coins->hand.filter{it.has("coins")}.maxByOrNull{it.optInt("coins")}
        SmartMove.Power->hand.filter{it.has("power")&&it.has("scale")&&it.has("coins")}.maxByOrNull{score(it,sp)}
        else->null
    }
    private fun target(enemies:List<JSONObject>,strategy:SmartTarget):Int {
        val e=when(strategy){
            SmartTarget.Game->null
            SmartTarget.Mark->enemies.firstOrNull(::marked)
            SmartTarget.Weak->enemies.filter{it.optInt("hp")>0}.minByOrNull{it.getInt("hp")}
            SmartTarget.Fast->enemies.filter{it.has("speed")}.maxByOrNull{it.getInt("speed")}
        }
        return e?.optInt("action")?:0
    }
    fun plan(b:JSONObject,p:SmartPolicy):List<Pick> {
        val all=activeSlots(b)
        if(!p.enabled||!b.optBoolean("tactics")||!b.optBoolean("turnKnown")||!b.optBoolean("defenseComplete")||
            all.isEmpty()||all.size!=b.optInt("slotCount")||all.any{it.optInt("action")==0}||
            all.distinctBy{it.optInt("action")}.size!=all.size)return emptyList()
        val enemies=rows(b.optJSONArray("defenseTargets"))
        val one=all.all{it.optInt("unit")!=0&&it.optInt("unit")==all.first().optInt("unit")}
        val auto=p.style==SmartStyle.Auto
        // The visual order of equally fast slots is stable. Never sort by saved sinner order.
        val order=if(all.all{it.has("speed")})all.sortedByDescending{it.optInt("speed")} else all
        val canCounter=mutableSetOf<Int>()
        order.groupBy{it.optInt("unit")}.values.forEach{group->
            group.take(2).filter{it.optInt("identity") in middle&&editable(it)}.forEach{canCounter+=it.optInt("action")}
        }
        val envy=resonant(order.map{row->
            row.optInt("action") in canCounter || row.optInt("pickedColor")==7 ||
                cards(row).any{it.optInt("color")==7&&(editable(row)||it.optInt("id")==row.optInt("picked"))}
        }).mapTo(mutableSetOf()){order[it].optInt("action")}
        val middleReady=(auto||p.style==SmartStyle.Middle)&&envy.size>=6&&
            all.any{it.optInt("action") in envy&&it.optInt("action") in canCounter&&it.optInt("identity")!=10507}
        val threats=all.flatMap{rows(it.optJSONArray("threats"))}.distinctBy{it.optInt("action")}
        val attacks=all.sumOf{it.optInt("incoming").coerceIn(0,40)}
        val customColor=p.resonance.takeIf{it>0&&all.count{s->editable(s)&&cards(s).any{c->c.optInt("color")==it}}>=p.minimum}
        val slotCount=mutableMapOf<Int,Int>()
        return order.mapIndexedNotNull { _,row->
            val id=row.optInt("identity")
            val action=row.optInt("action")
            val ordinal=(slotCount[row.optInt("unit")]?:0)+1
            slotCount[row.optInt("unit")]=ordinal
            val base=Pick(action,id,slot=ordinal)
            if(!row.optBoolean("playable")||id<=0||row.optBoolean("selectedDefense"))return@mapIndexedNotNull null
            val hand=cards(row)
            val picked=hand.firstOrNull{it.optInt("id")==row.optInt("picked")}
            if(row.optInt("picked")!=0&&picked==null)return@mapIndexedNotNull null // locked, E.G.O or stale
            val sp=row.optInt("sanity")
            fun guard(why:String,t:Int=0)=base.copy(guard=true,source=why,target=t)
            fun card(c:JSONObject?,why:String,t:Int=0)=c?.let{
                if(it===picked&&(t==0||t==row.optInt("targetAction")))null
                else base.copy(skill=it.getInt("skill"),target=t,source=why,control=it.getInt("id"))
            }
            for((n,r) in p.rules.withIndex()) {
                if(!matches(r,row,b,ordinal,one,all))continue
                val t=target(enemies,r.target)
                if(r.move==SmartMove.Defense)return@mapIndexedNotNull guard("规则 "+(n+1),t)
                val c=if(r.move==SmartMove.Keep)picked else best(hand,r.move,r.color,sp)
                if(c!=null)return@mapIndexedNotNull card(c,"规则 "+(n+1),t)
            }
            if(auto&&id==11115&&row.optInt("maxHp")>0&&row.optLong("hp")*10<=row.optLong("maxHp")*7&&
                all.none{it.optInt("identity")==id&&it.optBoolean("equipped")}&&
                row===order.filter{it.optInt("identity")==id&&editable(it)}.minByOrNull{cards(it).minOfOrNull{c->c.optInt("tier")}?:4})
                return@mapIndexedNotNull guard("奥提斯护盾")
            if(middleReady&&action in envy&&(attacks>0||threats.isNotEmpty())) {
                if(action !in canCounter)return@mapIndexedNotNull card(best(hand,SmartMove.Affinity,7,sp),"补齐嫉妒连段")
                val third=hand.firstOrNull{it.optInt("tier")==3&&it.optInt("color")==7}
                if(id==10507 || ordinal>2 || row.optInt("incoming")==0 ||
                    row.optInt("maxHp")>0&&row.optLong("hp")*100<=row.optLong("maxHp")*20) {
                    val envyAttack=best(hand,SmartMove.Affinity,7,sp)
                    if(envyAttack!=null)return@mapIndexedNotNull card(envyAttack,"嫉妒连段")
                    if(ordinal>2)return@mapIndexedNotNull null
                }
                if(third!=null)return@mapIndexedNotNull card(third,"嫉妒三技能")
                return@mapIndexedNotNull guard("中指完全共鸣")
            }
            if((auto||p.style==SmartStyle.Solo)&&id==10415&&one) {
                val protected=hand.firstOrNull{it.optInt("skill")==1041507}
                if(protected!=null)return@mapIndexedNotNull card(protected,"空间斩·残",
                    enemies.firstOrNull{has(it,"SojiRyoshuEchoFuture")}?.optInt("action")?:0)
                val risk=attacks>all.size||threats.any{it.optBoolean("red")}
                val evadeSlot=all.filter{it.optBoolean("playable")&&cards(it).none{c->c.optInt("skill")==1041507}}
                    .minByOrNull{cards(it).maxOfOrNull{c->c.optInt("tier")}?:4}
                if(row===evadeSlot&&(b.optInt("round")<=p.soloTurns||
                        risk&&p.soloTurns>0&&sp>=0&&all.size>1)) {
                    val fast=threats.maxByOrNull{it.optInt("speed")}?.optInt("action")?:0
                    return@mapIndexedNotNull guard("小指良闪避",fast)
                }
                val third=best(hand,SmartMove.Third,0,sp)
                if(third!=null)return@mapIndexedNotNull card(third,"小指良三技能",
                    enemies.firstOrNull{has(it,"SojiRyoshuEchoFuture")}?.optInt("action")?:0)
            }
            if(auto&&id==10415&&!one) {
                val slash=hand.firstOrNull{it.optInt("skill")==1041507}
                if(slash!=null)return@mapIndexedNotNull card(slash,"空间斩·残",
                    enemies.firstOrNull{has(it,"SojiRyoshuEchoFuture")}?.optInt("action")?:0)
                if(stacks(row,"SojiRyoshuEntangle")>=1&&ordinal<=2&&hand.none{it.optInt("tier")==3}&&
                    all.any{it.optInt("identity") in spiderAllies})return@mapIndexedNotNull guard("断缘 · 残像步")
            }
            if(auto&&id==10617&&ordinal==1&&row.has("effects")&&!has(row,"SupportProtect")&&
                all.any{it.optInt("unit")!=row.optInt("unit")&&it.optInt("incoming")>0})
                return@mapIndexedNotNull guard("鸿璐援护")
            if(auto&&id==11016) {
                val transform=hand.firstOrNull{it.optInt("skill") in 1101610..1101611}
                if(transform!=null)return@mapIndexedNotNull card(transform,"红派强化")
            }
            if(auto&&p.index&&id in setOf(10115,10214,10314)) {
                val order=hand.singleOrNull{it.optBoolean("ordered")}
                val release=hand.firstOrNull{it.optInt("tier")==3&&it.optInt("skill")%100>=5}
                val c=if(p.prioritizeRelease)release?:order else order?:release
                if(c!=null)return@mapIndexedNotNull card(c,"食指指令",target(enemies,SmartTarget.Mark))
            }
            if(auto&&p.hunt&&id==10710&&ordinal==1&&row.has("effects")&&row.has("sanity")) {
                val riding=has(row,"WildHunt")
                if(!riding||sp>=15&&hand.none{it.optInt("tier")==3})return@mapIndexedNotNull guard("荒猎反击")
            }
            if(auto&&p.reload&&ordinal==1&&id==10512&&b.optInt("round")==1&&hand.none{it.optInt("tier")==3}&&has(row,"BulletPropellantAlly")&&!has(row,"BulletPropellantSpecialAlly"))
                return@mapIndexedNotNull guard("首回合装填")
            if(p.style==SmartStyle.Custom)return@mapIndexedNotNull null
            if(customColor!=null) {
                val c=best(hand,SmartMove.Affinity,customColor,sp)
                if(c!=null)return@mapIndexedNotNull card(c,"罪孽共鸣")
            }
            if(p.power)card(best(hand,SmartMove.Power,0,sp),"预估威力") else null
        }
    }
}
