package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Select from the controller's actionable hand only. Each plan gets a new
 * instance, so no slot, buff or target survives a wave, turn or roster change. */
internal class HelmTechniques(
    private val order:List<JSONObject>, private val enemies:List<JSONObject>, private val fixed:Set<Int>,
    private val book:SmartSkillBook.Book,private val reserves:Int=-1
) {
    private fun hand(s:JSONObject)=SmartPlanner.rows(s.optJSONArray("hand")).filter {
        it.optInt("id")!=0 && it.optInt("skill")>0 && !CruiseSmartClash.forbidden(it)
    }
    private fun effect(s:JSONObject?,key:String)=SmartPlanner.rows(s?.optJSONArray("effects")).firstOrNull{it.optString("key")==key}
    private fun stack(s:JSONObject?,key:String)=effect(s,key)?.optInt("stack")?:0
    private fun count(s:JSONObject?,key:String)=effect(s,key)?.optInt("turn")?:0
    private fun guard(s:JSONObject)=s.optJSONObject("guardCard")?.optInt("skill")?:0
    private fun guardMove(s:JSONObject,target:Int=0):SmartEncounter.Choice? {
        val unit=s.optInt("unit")
        val card=guard(s)
        if(unit==0 || card<=0 || card/100!=s.optInt("identity"))return null
        val own=order.filter{it.optInt("unit")==unit}
        if(own.any{it.optBoolean("selectedDefense")})return null
        val cheap=own.filter{it.optInt("action") !in fixed && it.optBoolean("playable") && guard(it)==card &&
            hand(it).none{c->c.optBoolean("ordered")||c.optInt("skill")==1041507}}
            .minByOrNull { hand(it).maxOfOrNull{c->c.optInt("tier")}?:4 }
        return if(s===cheap)SmartEncounter.Choice(defend=true,target=target) else null
    }

    /** A defensive slot follows its own incoming action, not another unit's fastest attacker. */
    fun evade(row:JSONObject,rule:SmartRule,round:Int,focused:Boolean):SmartEncounter.Choice? {
        val unit=row.optInt("unit")
        if(!focused||rule.smallEvade==0||unit==0||row.optInt("action") in fixed ||
            row.optJSONObject("guardCard")?.optString("kind")!="EVADE" ||
            row.optInt("sanity",-100)<0 || round<=0)return null
        val active=order.filter{it.optBoolean("playable")||it.optBoolean("selectedDefense")}
        val units=active.map{it.optInt("unit")}.toSet()
        if(0 in units || units.size>rule.smallEvade)return null
        val own=active.filter{it.optInt("unit")==unit}
        val incoming=own.flatMap(SmartEncounter::incoming).distinctBy{it.optInt("action")}
        if(incoming.isEmpty()||own.any{it.optInt("incoming",-1)!=SmartEncounter.incoming(it).size})return null
        if(round==1 && !rule.evadeOpening)return null
        if(round>1 && incoming.size<=own.size && incoming.none(CruiseSmartClash::red))return null
        val fastest=incoming.filter { attack->
            val action=attack.optInt("action")
            !CruiseSmartClash.forbidden(attack) && attack.has("speed") && action!=0 &&
                enemies.singleOrNull{it.optInt("action")==action}!=null &&
                order.none { other->other!==row && other.optInt("targetAction")==action &&
                    (other.optInt("unit")!=unit || !CruiseSmartClash.red(attack)) }
        }.maxByOrNull{it.optInt("speed")}?:return null
        return guardMove(row,fastest.getInt("action"))
    }

    private val outlay=mutableMapOf<Pair<Int,String>,Int>()
    private fun depletion(row:JSONObject,target:JSONObject,cards:List<JSONObject>,picked:JSONObject,rule:SmartRule):SmartEncounter.Choice? {
        if(!book.synced || !rule.conserveStacks && !rule.avoidSurge && !rule.avoidExplosion)return null
        val actor=target.optInt("enemyActor")
        val tags=cards.map{ book.skills[it.optInt("skill")]?:return null }
        if(tags.any{it.unknown})return null
        fun allowed(i:Int)=!(rule.avoidSurge&&tags[i].surge||rule.avoidExplosion&&tags[i].explosion)
        val options=cards.indices.filter(::allowed)
        val unopposed=row.optInt("incoming",-1)==0
        if(!unopposed)return null
        if(options.isEmpty())return guardMove(row)
        val selected=cards.indexOf(picked)
        if(selected<0)return null
        val sensitive=if(rule.conserveStacks&&actor!=0)listOf("Burst","Sinking").filter { count(target,it)>0 && stack(target,it)>0 } else emptyList()
        if(sensitive.isEmpty() && selected in options)return null
        // An applied stack is not a count. Debit visible coins in speed order.
        // Only a guaranteed count line may offset one hit in this conservative model.
        fun cost(index:Int,key:String):Int {
            val hits=cards[index].optInt("coins",-1)
            if(hits !in 1..24)return Int.MAX_VALUE
            val adds=if(key=="Burst")tags[index].addsRuptureCount else tags[index].addsSinkingCount
            return hits-if(adds)1 else 0
        }
        if(sensitive.any{key->cards.indices.any{cost(it,key)==Int.MAX_VALUE}})return null
        fun breakage(i:Int)=sensitive.sumOf { k->
            val left=count(target,k)-(outlay[actor to k]?:0)
            if(left<=0||cost(i,k)<left)0 else (stack(target,k).coerceAtMost(99)+1)*(1+cost(i,k)-left)
        }
        val i=options.minWith(compareBy<Int>{breakage(it)}.thenBy{if(it==selected)0 else 1}.thenByDescending{cards[it].optInt("tier")})
        val protecting=breakage(selected)>0
        for(k in sensitive)outlay[actor to k]=(outlay[actor to k]?:0)+cost(i,k)
        return if(i!=selected||protecting)SmartEncounter.Choice(card=cards[i]) else null
    }

    fun joint(row:JSONObject,cards:List<JSONObject>,picked:JSONObject?,rule:SmartRule):SmartEncounter.Choice? {
        if(picked==null||row.optInt("action") in fixed||row.optInt("unit")==0||row.optInt("hp")<=0||
            !row.has("sanity")||cards.any{CruiseSmartClash.forbidden(it)||it.optBoolean("ordered")})return null
        val id=row.optInt("identity")
        val aim=row.optInt("targetAction")
        val target=enemies.singleOrNull{it.optInt("action")==aim&&aim!=0}
        if(target!=null)depletion(row,target,cards,picked,rule)?.let{return it}
        if(!rule.techniques || !row.has("effects") || guard(row)/100!=id)return null
        val own=order.filter{it.optInt("unit")==row.optInt("unit")}
        val noThird=own.all{hand(it).none{c->c.optInt("tier")==3}}
        val threat=SmartEncounter.incoming(row).singleOrNull{it.optInt("action")==aim&&it.optBoolean("clashing")}
        val open=row.optInt("incoming",-1)==0
        fun skill(vararg ids:Int)=ids.asSequence().firstNotNullOfOrNull{wanted->cards.firstOrNull{it.optInt("skill")==wanted}}
            ?.let{SmartEncounter.Choice(card=it)}
        if(rule.offices)when(id) {
            10216,11216->{
                val charge=SmartPlanner.rows(row.optJSONArray("effects")).filter{
                    when(it.optString("key")){
                        "StigmaWorkshopCelloCaseOne","StigmaWorkshopCelloCaseTwo","StigmaWorkshopCelloCaseThree"->id==10216
                        "StigmaWorkshopHandStep1","StigmaWorkshopHandStep2","StigmaWorkshopHandStep3"->id==11216
                        else->false
                    }
                }.maxOfOrNull{it.optInt("stack")}?:0
                if(charge<30 || id==10216 && effect(row,"CaseOverheating")!=null)return null
                if(!noThird)return skill(id*100+3)
                if(threat!=null && guard(row)==id*100+4)return guardMove(row,aim)
            }
            10316,11017->{
                val key=if(id==10316)"WedgeMarkGreen" else "WedgeMarkYellow"
                val marked=enemies.filter{it.optInt("action")!=0 && stack(it,key)>=4}
                val mark=marked.firstOrNull{it.optInt("action")==aim}?:marked.singleOrNull()?.takeIf{open}
                if(mark!=null&&guard(row)==id*100+4)return guardMove(row,mark.optInt("action"))
            }
            11116->{
                skill(1111608,1111606)?.let{return it}
                if(stack(row,"ComboWedge")>=25||stack(target,"WedgeMarkGreen")+stack(target,"WedgeMarkYellow")>=3)
                    return skill(1111603,1111602)
            }
            10813->if(row===order.firstOrNull{it.optBoolean("playable")}) {
                val suit=listOf("HanafudaOne","HanafudaTwo","HanafudaThree").indexOfFirst{effect(row,it)!=null}
                if(suit>=0) {
                    val color=listOf(1,3,5)[suit]
                    val match=cards.filter{it.optInt("color")==color}.maxByOrNull{it.optInt("tier")}
                    return if(match!=null)SmartEncounter.Choice(card=match)
                        else if(threat!=null && guard(row)==1081304)guardMove(row,aim) else null
                }
            }
        }
        if(rule.houses)when(id){
            10117->if(threat!=null&&target!=null&&guard(row)==1011704){
                if(effect(target,"RuleDontB")!=null)return SmartEncounter.Choice(card=picked)
                if(effect(target,"RuleDontC")!=null&&noThird)return guardMove(row,aim)
            }
            10315->if(guard(row)==1031504 && threat!=null && cards.none{it.optInt("tier")==3} &&
                (stack(row,"NoirShieldUpDonQuixote")>=100 || noThird && effect(row,"OathFieldDonQuixote")==null))
                return guardMove(row,aim)
        }
        if(!rule.resonance)return null
        preparation(row,cards,target,rule.retreat,threat,own,aim)?.let{return it}
        when(id){
            10716->if(stack(target,"DuelEdgeAlly")==5)return skill(1071606,1071603)
            10916->{
                val hunted=enemies.singleOrNull{it.optInt("action")!=0 && effect(it,"TeachersPreyRodion")!=null}
                if(hunted!=null&&open&&hunted.optInt("action")!=aim)
                    return SmartEncounter.Choice(card=picked,target=hunted.optInt("action"))
                if(effect(row,"AccelBullet")!=null && stack(row,"AccelBullet")<=1 && guard(row)==1091604 && noThird)
                    return guardMove(row,aim)
            }
            10110->if(effect(row,"BulletLament")!=null && guard(row)==1011004) {
                val need=own.sumOf{slot->when(hand(slot).firstOrNull{it.optInt("id")==slot.optInt("picked")}?.optInt("skill")){
                    1011001->2L;1011002->6L;1011003->8L;else->0L}}
                if(stack(row,"BulletLament")+count(row,"BulletLament")<need)return guardMove(row,aim)
            }
            10514->if(guard(row)==1051404 && listOf("MeursaultSporeBulletLong","MeursaultSporeBulletShort").any{effect(row,it)!=null}) {
                val rifle=stack(row,"MeursaultSporeBulletLong")
                val rounds=stack(row,"MeursaultSporeBulletShort")
                val load=when(picked.optInt("skill")){1051401->rifle<2;1051402->rounds<3;1051403->rifle<3&&rounds<3;else->false}
                if(load)return guardMove(row,aim)
            }
            10611->if(guard(row)==1061107 && effect(row,"FullReloadConsumed")==null && noThird)
                return guardMove(row,aim)
            10213->if(guard(row)==1021304 && stack(row,"ArrowShiFau")>0 && effect(row,"SnipingArrowMode")==null &&
                own.none{hand(it).any{c->c.optInt("skill")==1021305}})return guardMove(row,aim)
        }
        return null
    }

    // Resolve one actor at a time against the *current* guard, incoming
    // action and status list. Never spend a covered clash on passive setup.
    private fun preparation(row:JSONObject,cards:List<JSONObject>,target:JSONObject?,retreat:Boolean,
        threat:JSONObject?,own:List<JSONObject>,aim:Int):SmartEncounter.Choice? {
        val id=row.optInt("identity")
        if(id !in staged||target==null||target.optInt("hp")<=0||row.optJSONArray("effects")==null||
            row.optBoolean("erodedThisTurn") ||row.optBoolean("unableToAct")||row.optBoolean("equipped"))return null
        val card=row.optJSONObject("guardCard")?:return null
        val sp=row.optInt("sanity")
        val shield=target.optInt("shield").coerceAtLeast(0)
        val remaining=target.optInt("hp").toLong()+shield
        // If the board already has a credible finishing hit, preserve it.
        val damage=cards.maxOfOrNull{CruiseSmartClash.damage(it,sp)?:0.0}?:0.0
        val finish=damage>0 && remaining<=damage
        val safe=row.optInt("incoming",-1)==0&&order.none{ally->
            SmartEncounter.incoming(ally).any{it.optInt("action")==aim&&it.optBoolean("clashing")}
        }
        val attacking by lazy(LazyThreadSafetyMode.NONE){order.any{SmartEncounter.incoming(it).isNotEmpty()}}
        val allies by lazy(LazyThreadSafetyMode.NONE){order.filter{it.optInt("unit")!=0&&it.optInt("hp")>0}.distinctBy{it.optInt("unit")}}
        val third by lazy(LazyThreadSafetyMode.NONE){own.any{hand(it).any{c->c.optInt("tier")==3}}}
        val feast by lazy(LazyThreadSafetyMode.NONE){allies.maxOfOrNull{stack(it,"BloodDinner")}?:0}
        val hp=row.optInt("hp").toLong()
        val max=row.optInt("maxHp").toLong()
        fun status(key:String)=stack(row,key)
        fun has(key:String)=effect(row,key)!=null
        fun above(percent:Int)=max>0&&100*hp>=percent*max
        fun setup(skill:Int=id*100+4,saveThird:Boolean=true,needsThreat:Boolean=true):SmartEncounter.Choice? {
            if(guard(row)!=skill || !safe || finish || (saveThird&&third) || (needsThreat&&!attacking))return null
            return guardMove(row,aim)
        }
        fun counter(min:Double):SmartEncounter.Choice? {
            if(guard(row)!=id*100+4 || finish || threat==null || third ||
                !threat.optBoolean("clashing")||!CruiseSmartClash.canClash(card)||card.opt("duel")!=true)return null
            val chance=CruiseSmartClash.estimate(card,sp,threat)?:return null
            if(chance<min || cards.any{(CruiseSmartClash.estimate(it,sp,threat)?:return null)>chance+.03})return null
            return guardMove(row,aim)
        }
        fun attack(vararg ids:Int):SmartEncounter.Choice? {
            val choice=ids.asSequence().firstNotNullOfOrNull{skill->cards.singleOrNull{it.optInt("skill")==skill}}?:return null
            if(!SmartAllies.safeCost(choice.optInt("skill"),row,order))return null
            if(!safe){
                if(threat==null)return null
                val win=CruiseSmartClash.estimate(choice,sp,threat)?:return null
                if(win<.55 || cards.any{(CruiseSmartClash.estimate(it,sp,threat)?:return null)>win+.03})return null
            }
            return SmartEncounter.Choice(card=choice)
        }
        return when(id) {
            10211->if(status("Combustion")>=28)setup(saveThird=false,needsThreat=false) else null
            11018->when {
                status("DrunkAwakeningAlly")>0->attack(1101806,1101805,1101803)
                has("Hoegwangbanjo") || row!==own.firstOrNull()->null
                cards.any{it.optInt("tier")==3&&it.optInt("id")==row.optInt("frontSkill")}->attack(1101802,1101801)
                else->null
            }
            10116->if(above(21)&&(!has("DriftingDimensionYisang")||!has("FourDimensionYisang")||count(row,"Charge")<7)&&
                own.none{slot->hand(slot).any{it.optInt("skill")==1011605||it.optInt("skill")==1011603&&count(row,"Charge")>=15}})
                setup(saveThird=false) else null
            10917->if(count(row,"ChargeKhakiAlly")<5||allies.any{it.optInt("maxHp")>0&&
                it.optInt("hp")*100L<it.optInt("maxHp")*75L})setup() else null
            10810->if(!has("DefensiveStance"))setup() else null
            11214->if(above(21)&&status("LanternGregBigBird")<=5&&
                enemies.all{it.has("effects")&&effect(it,"DelusionGregBigBird")==null})setup() else null
            10414->if(above(65)&&status("AlriuneEGOWe")<30)setup(needsThreat=false) else null
            10413->if(!has("ProtectStanceRyoshu"))setup() else null
            10915->if(!has("TestWaitDocentRodion")&&debuffs.count{effect(target,it)!=null}>=3)counter(.45) else null
            10615->if(stack(target,"TiedRopeHonglu")>=1)attack(1061503)
                else if(enemies.all{it.has("effects")&&effect(it,"TiedRopeHonglu")==null})counter(.40) else null
            10712->if(status("CloudWall")>=1)counter(.35) else null
            10412->if(stack(target,"ContemptRyoshu")>0||stack(target,"GazeRyoshu")>=7)attack(1041205,1041203)
                else if(!has("ContemptPersonality"))setup(needsThreat=false) else null
            11211->if(status("FirePunchFuel")<15&&!has("FirePunchFuelOverheated"))setup() else null
            10312->if(has("NoVillain")&&status("HystericGauge")>=3)attack(1031207,1031203)
                else if(count(row,"ThePowerOfLoveAndHate")<5)setup() else null
            10513->if(status("BloodArmorMeursault")>=5)attack(1051305,1051303) else counter(.50)
            10310->if(feast>=50&&status("BloodArmorPersonalityFirst")<10)setup() else null
            10911->if(status("BloomingThornsRodionFirst")<25||allies.any{stack(it,"Laceration")>=10})counter(.55) else null
            11210->if((max>0&&!above(40)&&feast>=20)||status("WornHeartGreg")<5)setup(needsThreat=false) else null
            11113,10309->if(count(row,"TimeRentalTwoPersonality")==0)setup(needsThreat=id==11113) else null
            10711,10910,11011,10812->{
                if(!retreat || reserves !in 1..12 || own.any{it.optBoolean("selectedDefense")})return null
                val sack=maxOf(status("DevyatDimensionalSack"),status("DevyatDimensionalSackSinclair"))
                val skill=guard(row)
                val ready=when(id) {
                    10711->skill in setOf(1071104,1071106)&&has("Bullet_LogicAtelier") &&
                        status("Bullet")==0&&status("Bullet_LogicAtelier")==0
                    10812->skill==1081204&&status("StartXichun")>=4
                    else->skill in setOf(id*100+4,id*100+5) && (sack>=30||sack>=15&&max>0&&!above(50))
                }
                if(ready)setup(skill,saveThird=false,needsThreat=false)else null
            }
            else->null
        }
    }

    private companion object {
        val staged=setOf(10211,11018,10116,10917,10810,11214,10414,10413,10915,10615,10712,
            10412,11211,10312,10513,10310,10911,11210,11113,10309,10711,10910,11011,10812)
        val debuffs=setOf("Combustion","Laceration","Vibration","Burst","Sinking","Paralysis","Fragile",
            "AttackDmgDown","Binding","DefenseDown","AttackDown","Vulnerable","DarkFlame","BurstPoison",
            "GazeRyoshu","ContemptRyoshu","TiedRopeHonglu","DelusionGregBigBird")
    }
}
