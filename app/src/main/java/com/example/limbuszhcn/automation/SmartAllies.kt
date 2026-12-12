package com.example.limbuszhcn.automation

import org.json.JSONObject
import kotlin.math.min

/** Second pass over the actual chain. Compare whole hands, keeping the first
 * pass as the baseline. No reordering, invented passives, or retargeting. */
internal object SmartAllies {
    private val noir=setOf(10117,10315,10416,10617)
    private val rouge=setOf(10717,10816,11016,11217)
    private val wedge=setOf(10316,11017,11116)
    private val blades=setOf(10103,10208,10308,10508,10815,11002,11102)
    private val warps=setOf(10106,10202,10302,10405,10503,10606,10713,11110)
    private val clash=CruiseSmartClash

    private fun effect(row:JSONObject,key:String)=SmartPlanner.rows(row.optJSONArray("effects"))
        .firstOrNull{it.optString("key")==key}
    private fun healthy(row:JSONObject,pct:Int)=row.optInt("maxHp")>0&&
        row.optLong("hp")*100>=row.optLong("maxHp")*pct

    // A game-legal red skill needn't be a sensible way to trigger a link.
    // Never promote a transformed HP drain with unknown health or exposed recipients.
    fun safeCost(skill:Int,row:JSONObject,all:List<JSONObject>):Boolean {
        val charge=effect(row,"ChargeRougeAlly")?.optInt("turn")?:0
        return when(skill) {
            1101603,1101607,1101610,1101611->{
                val others=all.filter{it.optInt("unit")!=row.optInt("unit")}.distinctBy{it.optInt("unit")}
                val half=skill==1101611
                (!half||(effect(row,"HungrySinclair")?.optInt("turn")?:0)>=150)&&
                    others.isNotEmpty()&&(!half||others.any{it.optInt("identity") in rouge||it.optInt("identity") in SmartSkillBook.current.red})&&
                    others.all{it.optInt("unit")!=0&&healthy(it,if(half)85 else 60)}&&
                    all.none{it.optInt("unit")!=row.optInt("unit")&&it.optInt("incoming",-1)!=0}
            }
            1071701,1121701->charge>=5||healthy(row,60)
            1071702->charge>=10||healthy(row,70)
            1081602,1081603->charge>=(if(skill==1081602)10 else 15)&&healthy(row,70)
            1070902,1021002->(effect(row,"Charge")?.optInt("turn")?:0)>=10
            1100905->row.optInt("sanity",-45)>=20
            else->true
        }
    }

    private class Card(val data:JSONObject,book:SmartSkillBook.Book) {
        val skill=data.getInt("skill")
        val color=data.optInt("color").takeIf{it in 1..7}?:0
        private val hint=book.skills[skill]
        val applies=if(book.synced)hint?.applies?:0 else SmartSkillLinks.applies(skill)
        val checks=if(book.synced)hint?.checks?:0 else SmartSkillLinks.checks(skill)
        val partner=hint?.partner?:0
        val assists=hint?.assists.orEmpty()
    }

    private class Slot(val row:JSONObject,val base:Card,val selected:Int,val next:Card?,val cost:Double) {
        val action=row.optInt("action")
        val id=row.optInt("identity")
        val unit=row.optInt("unit")
        val target=row.optInt("targetUnit")
        val speed=row.optInt("speed",-1)
        val linked=effect(row,"RougeGregLink")!=null
        val hurt=row.optInt("maxHp")>0&&!healthy(row,80)
        val bullets=effect(row,"Bullet")?.let{maxOf(it.optInt("turn"),it.optInt("stack"))}?:0
        val ammo=effect(row,"Bullet_LogicAtelier")!=null||bullets>0
        val tremor=effect(row,"Vibration")?.optInt("turn")?:0
        val charge=effect(row,"Charge")?.optInt("turn")?:0
    }

    // No exchange for an unsafe clash, a likely kill, a different target or
    // an unmeasured alternative. Tradeoffs use the same forecast as the solo pass.
    private fun price(row:JSONObject,base:Card,alt:Card,original:JSONObject,threshold:Int):Double? {
        if(!row.has("sanity")||row.optInt("targetHp")<=0||row.optBoolean("targetDefense")||
            row.optString("targetKind") in setOf("COUNTER","GUARD","EVADE")||
            SmartEncounter.area(base.data)||SmartEncounter.area(alt.data))return null
        val sp=row.optInt("sanity")
        val threats=SmartEncounter.incoming(row)
        if(threats.size!=row.optInt("incoming",-1)||threats.size>1)return null
        val hp=row.optInt("targetHp")+row.optInt("targetShield")
        val damage=clash.damage(base.data,sp)?:return null
        val other=clash.damage(alt.data,sp)?:return null
        if(damage>=hp&&other<hp)return null
        var penalty=0.0
        if(threats.isNotEmpty()) {
            val t=threats.single()
            if(!t.optBoolean("clashing")||t.optInt("action")!=row.optInt("targetAction")||
                SmartEncounter.area(t)||clash.green(t)||clash.red(t)||!clash.canClash(t))return null
            val best=clash.estimate(base.data,sp,t)?:return null
            val prior=if(original===base.data)best else clash.estimate(original,sp,t)?:return null
            val win=clash.estimate(alt.data,sp,t)?:return null
            val loss=maxOf(prior,best)-win
            if(win*100<threshold||loss>.04)return null
            penalty=loss.coerceAtLeast(0.0)*120
        }
        return 1.0+penalty+(min(damage,hp.toDouble())-min(other,hp.toDouble())).coerceAtLeast(0.0)
    }

    private fun inspect(row:JSONObject,plan:SmartPlanner.Pick?,canSwap:Boolean,all:List<JSONObject>,
                        threshold:Int,book:SmartSkillBook.Book):Slot? {
        val id=row.optInt("identity")
        if(!row.optBoolean("playable")||row.optInt("unit")==0||row.optInt("hp")<=0||
            row.optBoolean("selectedDefense")||row.optInt("targetAction")==0||
            plan?.guard==true||plan?.cover==true||plan!=null&&plan.target!=0)return null
        val hand=SmartPlanner.rows(row.optJSONArray("hand"))
        if(hand.size !in 1..2)return null
        val selected=row.optInt("picked")
        val original=hand.singleOrNull{it.optInt("id")==selected&&selected!=0}?:return null
        val control=plan?.control?:selected
        val base=hand.singleOrNull{it.optInt("id")==control&&control!=0}?:return null
        if(base.optInt("skill")/100!=id||clash.forbidden(base)||clash.forbidden(original))return null
        val current=Card(base,book)
        val other=hand.singleOrNull{it!==base&&it.optInt("id")!=0&&it.optInt("skill")!=current.skill}
        if(canSwap&&other!=null&&other.optInt("skill")/100==id&&!clash.forbidden(other)&&
            safeCost(other.optInt("skill"),row,all)) {
            val alt=Card(other,book)
            val cost=price(row,current,alt,original,threshold)
            if(cost!=null)return Slot(row,current,selected,alt,cost)
        }
        return Slot(row,current,selected,null,0.0)
    }

    private class Board(val slots:List<Slot>,val rule:SmartRule,book:SmartSkillBook.Book) {
        private val black=noir+book.black
        private val redIds=rouge+book.red
        val ids=slots.mapTo(HashSet()){it.id}
        val colors=IntArray(8)
        val cards=Array(slots.size){slots[it].base}
        private val noirCount=ids.count{it in black}
        private val redCount=ids.count{it in redIds}
        private val bladesCount=ids.count{it in blades}
        private val wedgeCount=ids.count{it in wedge}
        private val warpCount=ids.count{it in warps}
        private val fullStop=slots.any{it.id==10711&&it.ammo}
        private val link=slots.firstOrNull{it.linked&&it.id!=11217}
        private val allyHit=slots.any{it.row.optInt("incoming")>0}

        // Once-per-turn bonuses use the strongest eligible link, not a sum
        // over portraits. Unknown or interrupted links do not create resonance.
        fun value():Int {
            colors.fill(0)
            var high=0
            for(c in cards)if(c.color!=0)high=maxOf(high,++colors[c.color])
            var assist=0;var pair=0;var don=0;var sinclair=0;var wedgeBuff=0;var faust=0;var gregor=0
            var dawn=0;var support=0;var noir=0;var red=0;var spool=0;var other=0
            for(i in cards.indices) {
                val s=slots[i];val c=cards[i]
                if(rule.offices&&c.assists.isNotEmpty())
                    assist=maxOf(assist,9*c.assists.count{it in ids&&it!=s.id})
                if(rule.offices&&c.partner!=0&&s.id!=10316&&s.id!=11017&&c.color>0&&
                    cards.indices.any{j->slots[j].id==c.partner&&slots[j].unit!=s.unit&&cards[j].color==c.color})pair=14
                if(rule.offices)when(c.skill) {
                    1031601,1031603,1031605,1101701,1101703,1101705->{
                        val partner=if(s.id==10316)11017 else 10316
                        if(c.color>0&&cards.indices.any{j->slots[j].id==partner&&cards[j].color==c.color}) {
                            if(s.id==10316)don=14 else sinclair=14
                        }
                    }
                    1111602->if(wedgeCount>=2)wedgeBuff=maxOf(wedgeBuff,4*wedgeCount)
                    1021603,1021606,1021607->faust=maxOf(faust,
                        (if(11216 in ids)14 else 0)+(if(c.skill==1021607)ids.count{it==10316||it==11017}*8 else 0))
                    1121603,1121605->gregor=maxOf(gregor,
                        (if(10216 in ids)14 else 0)+(if(c.skill==1121605&&11116 in ids)15 else 0))
                    1100903,1100905->dawn=ids.count{it==11216||it==10216}*13
                    1061102,1061103->if(fullStop&&s.bullets>0)
                        support=maxOf(support,if(c.skill==1061103)16 else min(4,high)*4)
                    1070903->if(s.target!=0&&s.speed>0&&slots.any{
                        it.id==10210&&it.speed in 0 until s.speed&&it.target==s.target
                    })support=maxOf(support,7)
                    1021002->if(10709 in ids&&s.charge>=10&&c.color>0&&colors[c.color]>=3)support=maxOf(support,11)
                }
                if(rule.houses) {
                    if(s.id==10315&&noirCount>1)noir=maxOf(noir,when(c.skill) {
                        1031506->noirCount*6+min(4,high)
                        1031503->11+min(4,high)
                        1031501->if(slots.any{it.id!=10315&&it.id in black&&it.charge<10})6 else 0
                        1031502->min(4,high)
                        else->0
                    })
                    if(s.linked&&s.id!=11217&&11217 in ids&&c.color==2)spool=14
                    if(s.id==11217)red=maxOf(red,when(c.skill){
                        1121701->if(link?.hurt==true)15 else 0
                        1121702->if(redCount>=2||link!=null)4*min(4,redCount)+(if(link!=null)5 else 0) else 0
                        1121703->if(link!=null)if(link.id in redIds)21 else 15 else 0
                        else->0
                    })
                }
                if(rule.resonance)other=maxOf(other,when(c.skill){
                    1030802,1030803->if(bladesCount>=2)6 else 0
                    1070703->if((10107 in ids||10808 in ids)&&colors[7]>=3)3*min(4,colors[7]) else 0
                    1080802->if(10107 in ids||10707 in ids)min(high,5)*3 else 0
                    1111002->if(warpCount>=2&&s.charge>=6)10 else 0
                    1111003->if(warpCount>=2)min(warpCount,high)*3 else 0
                    1120603->if(allyHit&&ids.any{it!=11206&&it in zwei})10 else 0
                    else->0
                })
            }
            var total=assist+pair+don+sinclair+wedgeBuff+faust+gregor+dawn+support+red+spool+noir+other
            if(rule.houses&&redCount>=2&&(11016 in ids||11217 in ids)) {
                if(11016 in ids&&colors[2]>=3)total+=10
                if(11217 in ids)total+=min(colors[2],7)*2
            }
            if(rule.resonance&&bladesCount>=2&&10815 in ids)total+=min(colors[6],6)*2
            if(rule.relay)for(j in cards.indices) {
                val after=slots[j]
                if(after.target==0||after.speed<0||cards[j].checks==0)continue
                // One setup per beneficiary. Never infer the order of speed ties.
                if(cards.indices.any{i->val before=slots[i]
                    before.target==after.target&&before.unit!=after.unit&&before.speed>after.speed&&
                        (cards[i].applies and cards[j].checks)!=0})total+=6
            }
            return total
        }
    }
    private val zwei=setOf(10205,10810,10906,11003,11010,11206)

    fun coordinate(order:List<JSONObject>,planned:List<SmartPlanner.Pick>,free:Set<Int>,held:Set<Int>,
                   rule:SmartRule):List<SmartPlanner.Pick> {
        val book=SmartSkillBook.current
        val picks=planned.associateBy{it.action}
        val slots=order.mapNotNull{row->
            val action=row.optInt("action")
            if(action in held)null else inspect(row,picks[action],action in free,order,rule.threshold,book)
        }
        if(slots.size<2||slots.all{it.unit==slots.first().unit})return planned
        val board=Board(slots,rule,book)
        // At most 256 evaluations, with forecasts computed once above. No Unity
        // access during the search. Keep earlier player choices on equal scores.
        val changes=slots.indices.filter{slots[it].next!=null}.sortedBy{slots[it].cost}.take(8)
        if(changes.isEmpty())return planned
        var best=board.value().toDouble()
        var winner=0
        for(mask in 1 until (1 shl changes.size)) {
            var cost=0.0
            for(k in changes.indices) {
                val i=changes[k]
                val swap=mask and (1 shl k)!=0
                board.cards[i]=if(swap)slots[i].next!! else slots[i].base
                if(swap)cost+=slots[i].cost
            }
            val score=board.value()-cost
            if(score>best) {best=score;winner=mask}
        }
        if(winner==0)return planned
        val result=picks.toMutableMap()
        for(k in changes.indices)if(winner and (1 shl k)!=0) {
            val s=slots[changes[k]];val c=s.next!!
            if(c.data.getInt("id")==s.selected)result.remove(s.action)
            else result[s.action]=SmartPlanner.Pick(s.action,s.id,c.skill,source=SmartFamily.Allies.title,
                control=c.data.getInt("id"),slot=order.takeWhile{it!==s.row}.count{it.optInt("unit")==s.unit}+1)
        }
        return order.mapNotNull{result[it.optInt("action")]}
    }
}
