package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Plans on the game's ordered hand, never on preset portrait order. Unavailable cards
 * have no score. Original assignments are the fallback, including forced actions. */
internal object SmartPlanner {
    private val spiderAllies=setOf(10115,10215,10314,10614,10716,10814,10916,11015,11115)
    private fun liveSpider(slot:JSONObject)=slot.optInt("identity") in spiderAllies &&
        slot.optInt("unit")!=0 && slot.optInt("hp")>0
    val middle=setOf(10306,10507,10715,10814,11012,11115)
    data class Pick(val action:Int,val identity:Int,val skill:Int=0,val guard:Boolean=false,
        val target:Int=0,val source:String="",val slot:Int=0,val control:Int=0,val cover:Boolean=false,val requireGuard:Boolean=false,
        val guardOn:Int=0,val guardIfInHand:Boolean=false)
    fun rows(a:JSONArray?)=(0 until (a?.length()?:0)).mapNotNull{a?.optJSONObject(it)}
    private fun effects(row:JSONObject)=rows(row.optJSONArray("effects"))
    private fun has(row:JSONObject,key:String)=effects(row).any{it.optString("key")==key}
    private fun marked(row:JSONObject)=effects(row).any{it.optString("key") in setOf(
        "IndexPrescriptTargetMarkToEnemy","IndexPrescriptTargetToEnemy","IndexCommonPrescriptTarget")}
    private fun activeSlots(b:JSONObject)=rows(b.optJSONArray("defenseSlots"))
    private fun cards(s:JSONObject)=rows(s.optJSONArray("hand")).filter{it.optInt("id")!=0&&it.optInt("skill")>0}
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
    internal fun matches(r:SmartRule,slot:JSONObject,b:JSONObject,order:Int,one:Boolean,all:List<JSONObject>,
        checkCard:Boolean=true):Boolean {
        val round=b.optInt("round")
        if(r.identity!=0&&slot.optInt("identity")!=r.identity||r.solo&&!one||r.slot>0&&order!=r.slot||
            round !in r.from..r.to||(round-r.from)%r.every!=0)return false
        if(!r.wave.accepts(b))return false
        if(r.targetEffect.isNotEmpty()){
            // Effects belong to the exact action currently aimed at, never a neighbouring boss part.
            val action=slot.optInt("targetAction")
            if(action==0||!b.optBoolean("focused"))return false
            val enemy=rows(b.optJSONArray("defenseTargets")).singleOrNull{it.optInt("action")==action}?:return false
            if(effects(enemy).none{it.optString("key")==r.targetEffect&&it.optInt("stack")>=r.targetStacks})return false
        }
        if(r.encounter!=CruiseEgoEncounter.Any&&(!b.has("focused")||b.optBoolean("focused")!=(r.encounter==CruiseEgoEncounter.Focused)))return false
        if((r.minSanity> -45||r.maxSanity<45)&&slot.optInt("sanity",-100) !in r.minSanity..r.maxSanity)return false
        if(r.hpAtMost<100&&(!slot.has("hp")||slot.optInt("maxHp")<=0||
            slot.optLong("hp")*100>slot.optLong("maxHp")*r.hpAtMost))return false
        if(r.need>0&&all.count{editable(it)&&cards(it).any{c->c.optInt("color")==r.color}}<r.need)return false
        val incoming=slot.optInt("incoming",-1)
        if(when(r.threat) {
            SmartThreat.Any->false
            SmartThreat.Attacked->incoming<=0
            SmartThreat.Free->incoming!=0
            SmartThreat.Red->SmartEncounter.incoming(slot).none(CruiseSmartClash::red)
            SmartThreat.Green->SmartEncounter.incoming(slot).none(CruiseSmartClash::green)
            SmartThreat.Area->SmartEncounter.incoming(slot).none(SmartEncounter::area)
            SmartThreat.Unclashable->SmartEncounter.incoming(slot).none{it.optBoolean("noDuel")||it.has("duel")&&!it.optBoolean("duel")}
            SmartThreat.Fixed->SmartEncounter.incoming(slot).none{it.has("redirect")&&!it.optBoolean("redirect")}
            SmartThreat.Counter->slot.optString("targetKind")!="COUNTER"
            SmartThreat.Shielded->slot.optInt("targetShield")<=0
            SmartThreat.Guarding->slot.optString("targetKind")!="GUARD"
            SmartThreat.Evading->slot.optString("targetKind")!="EVADE"
            SmartThreat.Staggered->!slot.optBoolean("targetStaggered")
            SmartThreat.Outnumbered->all.filter{it.optInt("unit")==slot.optInt("unit")}.let{group->
                group.sumOf{it.optInt("incoming").coerceIn(0,40)}<=group.size}
        })return false
        if(checkCard && r.guardOn!=0) {
            // Resolve against the original, per-action dashboard. A neighbouring
            // slot of the same unit, an E.G.O or an already selected guard is not a match.
            val pile=cards(slot)
            val picked=slot.optInt("picked")
            if(!slot.optBoolean("playable")||slot.optBoolean("selectedDefense") || picked==0 ||
                pile.map{it.optInt("id")}.distinct().size!=pile.size)return false
            val selected=pile.singleOrNull{it.optInt("id")==picked}?:return false
            fun matchesCard(card:JSONObject):Boolean {
                if(CruiseSmartClash.forbidden(card) || card.optInt("skill")/100!=slot.optInt("identity"))return false
                return if(r.guardOn in 1..3)card.optInt("tier")==r.guardOn else card.optInt("skill")==r.guardOn
            }
            if(!(if(r.guardIfInHand)pile.any(::matchesCard) else matchesCard(selected)))return false
        }
        if (r.missing > 0) {
            // Only a pair of distinct, known cards proves absence. Check the initial hand
            // before editing any slot; the execution queue retains this decision.
            fun lacksCard(row: JSONObject): Boolean {
                val hand = cards(row)
                return hand.size == 2 && hand[0].getInt("id") != hand[1].getInt("id") &&
                    hand.all { it.optInt("tier") in 1..3 && it.optInt("tier") != r.missing }
            }
            if (!lacksCard(slot)) return false
            if (r.wholeHand) {
                val unit = slot.optInt("unit")
                if (unit == 0 || all.any { it.optInt("unit") == 0 }) return false
                if (all.any { it !== slot && it.optInt("unit") == unit &&
                        (it.optInt("identity") != slot.optInt("identity") || !lacksCard(it)) }) return false
            }
        }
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
    @JvmOverloads
    fun plan(b:JSONObject,p:SmartPolicy,visibleOrder:List<JSONObject>?=null,held:Set<Int> = emptySet(),
             orders:MutableMap<Int,Pick>?=null,onAssist:((List<JSONObject>,Int)->Unit)?=null):List<Pick> =
        CruiseSmartClash.decide { evaluate(b,p,visibleOrder,held,orders,onAssist) }

    private fun evaluate(b:JSONObject,p:SmartPolicy,visibleOrder:List<JSONObject>?,held:Set<Int>,
                         orders:MutableMap<Int,Pick>?,onAssist:((List<JSONObject>,Int)->Unit)?):List<Pick> {
        val all=visibleOrder?:activeSlots(b)
        if(!p.enabled||!b.optBoolean("tactics")||!b.optBoolean("turnKnown")||!b.optBoolean("defenseComplete")||
            all.isEmpty()||all.size!=b.optInt("slotCount")||all.any{it.optInt("action")==0}||
            all.distinctBy{it.optInt("action")}.size!=all.size)return emptyList()
        val enemies=rows(b.optJSONArray("defenseTargets"))
        val one=all.all{it.optInt("unit")!=0&&it.optInt("unit")==all.first().optInt("unit")}
        val deployed=all.mapTo(mutableSetOf()){it.optInt("identity")}
        val rules=p.rules.withIndex().filter{it.value.enabled&&it.value.venue.accepts(b)&&it.value.family!=SmartFamily.Rabbit&&it.value.appliesTo(deployed)}
        val middleRule=rules.firstOrNull{it.value.family==SmartFamily.Middle}?.value
        // The visual order of equally fast slots is stable. Never sort by saved sinner order.
        val order=if(visibleOrder==null&&all.all{it.has("speed")})all.sortedByDescending{it.optInt("speed")} else all
        val slotCount=mutableMapOf<Int,Int>()
        val ordinals=order.associate { row->
            val unit=row.optInt("unit")
            val ordinal=(slotCount[unit]?:0)+1
            slotCount[unit]=ordinal
            row.optInt("action") to ordinal
        }
        // Phantom Step (1041504) targets a deployed House ally even at zero
        // Entanglement. Stacks can add a second target, not unlock the first.
        val spiderRule=rules.firstOrNull{it.value.family==SmartFamily.Spider}?.value
        val spiderSteps by lazy(LazyThreadSafetyMode.NONE) {
            val rule=spiderRule ?: return@lazy emptySet<Int>()
            val allies=order.filter(::liveSpider).distinctBy{it.optInt("unit")}.size
            val slots=order.filter{it.optInt("identity")==10415}
            val used=slots.count{it.optBoolean("selectedDefense")}
            val remaining=(minOf(2,rule.limit,allies)-used).coerceAtLeast(0)
            slots.filterIndexed{i,s->s.optInt("action") !in held&&editable(s)&&matches(rule,s,b,i+1,one,all)&&
                stacks(s,"SojiRyoshuEntangle")>=rule.threshold&&cards(s).none{it.optInt("skill")==1041507}}
                .sortedBy{s->cards(s).maxOfOrNull{it.optInt("tier")}?:4}
                .take(remaining).mapTo(mutableSetOf()){it.optInt("action")}
        }
        val canCounter=mutableSetOf<Int>()
        order.groupBy{it.optInt("unit")}.values.forEach{group->
            // Preserve board order for resonance, but spend a unit's counter
            // allowance on threatened slots before unopposed fillers.
            group.filter{it.optInt("identity") in middle&&it.optInt("action") !in held&&
                editable(it)&&it.optInt("hp",1)>0}
                .sortedByDescending{it.optInt("incoming")>0}
                .take(middleRule?.limit?:0).forEach{canCounter+=it.optInt("action")}
        }
        val envy=resonant(order.map{row->
            row.optInt("action") in canCounter || row.optInt("pickedColor")==7 ||
                cards(row).any{it.optInt("color")==7&&
                    (it.optInt("id")==row.optInt("picked")||row.optInt("action") !in held&&editable(row))}
        }).mapTo(mutableSetOf()){order[it].optInt("action")}
        val middleReady=middleRule!=null&&envy.size>=middleRule.threshold.coerceAtLeast(3)&&
            all.any{it.optInt("action") in envy&&it.optInt("action") in canCounter&&it.optInt("identity")!=10507}
        val threats=all.flatMap{rows(it.optJSONArray("threats"))}.distinctBy{it.optInt("action")}
        val attacks=all.sumOf{it.optInt("incoming").coerceIn(0,40)}
        val response=rules.firstOrNull{it.value.family==SmartFamily.Response}
        val assists=if(b.optBoolean("focused")&&response!=null&&response.value.cover&&
            response.value.move==SmartMove.Adaptive&&response.value.target==SmartTarget.Game) {
            val eligible=order.filter { row->
                val action=row.optInt("action")
                val slot=ordinals.getValue(action)
                action !in held&&editable(row)&&matches(response.value,row,b,slot,one,all)&&
                    rules.none{(idx,rule)->(idx<response.index||rule.family==SmartFamily.Personal)&&
                        matches(rule,row,b,slot,one,all)}
            }
            // If a Middle counter depends on being hit, don't transfer
            // that attack to a faster teammate before the counter is armed.
            val counters=if(!middleReady||middleRule==null)emptySet() else order.filter{row->
                val id=row.optInt("action")
                id in canCounter&&id in envy&&row.optInt("identity")!=10507&&row.optInt("incoming")>0&&
                    matches(middleRule,row,b,ordinals.getValue(id),one,all)&&
                    cards(row).none{it.optInt("tier")==3&&it.optInt("color")==7}
            }.mapTo(mutableSetOf()){it.optInt("action")}
            onAssist?.invoke(eligible,response.value.threshold)
            SmartEncounter.cover(all,enemies,eligible,response.value.threshold,keepIncoming=counters)
        }else emptyMap()
        val evadeSlots=mutableMapOf<Pair<Int,Int>,Int>()
        val catalog=SmartSkillBook.current
        val joint=rules.firstOrNull{it.value.family==SmartFamily.Allies}?.value
        // Eligibility belongs to this hand. Never spend a reserved E.G.O,
        // a manual rule, or a skill the game has already locked.
        val protected=order.filter { row->
            val act=row.optInt("action")
            act in held || rules.any{(_,r)-> r.family==SmartFamily.Personal &&
                matches(r,row,b,ordinals.getValue(act),one,all)}
        }.mapTo(mutableSetOf()){it.optInt("action")}
        val tactics=HelmTechniques(order,enemies,protected,catalog,b.optInt("backupCount",-1))
        val raid=if(response?.value?.raidMechanics==true)HelmMapping.read(b,enemies,order,protected) else null
        val free=mutableSetOf<Int>()
        val planned=order.mapIndexedNotNull { _,row->
            val id=row.optInt("identity")
            val action=row.optInt("action")
            val ordinal=ordinals.getValue(action)
            val base=Pick(action,id,slot=ordinal)
            if(!row.optBoolean("playable")||id<=0||row.optBoolean("selectedDefense"))return@mapIndexedNotNull null
            val hand=cards(row)
            val picked=hand.firstOrNull{it.optInt("id")==row.optInt("picked")}
            if(row.optInt("picked")!=0&&picked==null)return@mapIndexedNotNull null // locked, E.G.O or stale
            if(picked!=null&&CruiseSmartClash.forbidden(picked))return@mapIndexedNotNull null
            val unknown=hand.any{card->
                val trait=catalog.skills[card.optInt("skill")]
                (trait==null&&card.optInt("skill")/100==id&&SmartSkillBook.newer(id))||trait?.unknown==true
            }
            val sp=row.optInt("sanity")
            val threat=rows(row.optJSONArray("threats")).firstOrNull{it.optInt("action")==row.optInt("targetAction")}
            val clashes by lazy(LazyThreadSafetyMode.NONE) {
                if(threat!=null&&threat.optBoolean("clashing",true)&&row.has("sanity"))hand.mapNotNull{choice->
                    CruiseSmartClash.estimate(choice,sp,threat)?.let{choice to it}
                } else emptyList()
            }
            val bestClash by lazy(LazyThreadSafetyMode.NONE){clashes.maxByOrNull{it.second}}
            val echo=enemies.firstOrNull{has(it,"SojiRyoshuEchoFuture")}?.optInt("action")?:0
            // A conditional personal defense also limits automatic evasion and
            // counters for this slot. Do not let a built-in response turn a
            // nonmatching attack into defense. Other explicit user rules keep
            // their order. A different wave, slot or turn is unaffected.
            val limited=rules.any { (_,rule) -> rule.guardOn!=0 &&
                matches(rule,row,b,ordinal,one,all,checkCard=false) }
            val prescribed=limited && rules.any{(_,rule)->rule.guardOn!=0 && matches(rule,row,b,ordinal,one,all)}
            for((n,r) in rules) {
                if(prescribed && r.family!=SmartFamily.Personal)continue
                if(!matches(r,row,b,ordinal,one,all))continue
                if(unknown&&r.family!=SmartFamily.Personal&&r.family!=SmartFamily.Response)continue
                var guard=false
                var choice:JSONObject?=null
                var preferred=0
                var technique=""
                if(r.family==SmartFamily.Response||r.move==SmartMove.Response) {
                    val adaptive=r.family==SmartFamily.Response && r.move==SmartMove.Adaptive &&
                        action !in protected && r.target==SmartTarget.Game && !unknown
                    val mapMove=if(adaptive&&action !in assists)raid?.pick(row,hand,picked,catalog) else null
                    val evade=if(adaptive&&mapMove==null && action !in assists &&
                        !(id==10415&&one&&rules.any{it.value.family==SmartFamily.Solo}))
                        tactics.evade(row,r,b.optInt("round"),b.optBoolean("focused")) else null
                    if(mapMove!=null)technique=raid?.label.orEmpty()
                    if(evade!=null)technique="少人连闪"
                    val answer=assists[action]?.takeIf{r.family==SmartFamily.Response}?:mapMove?:evade
                        ?:SmartEncounter.response(row,hand,picked,r.family==SmartFamily.Response)?:continue
                    choice=answer.card
                    guard=answer.defend
                    preferred=answer.target
                } else when(r.family) {
                    SmartFamily.Response,SmartFamily.Personal,SmartFamily.Color,SmartFamily.Power->Unit
                    SmartFamily.Allies->{
                        // Only actions left by higher-priority rules may participate in
                        // a swap. The later individual rules supply the comparison hand.
                        val move=if(r.move==SmartMove.Adaptive)tactics.joint(row,hand,picked,r) else null
                        if(move==null){
                            if(action !in protected)free+=action
                            continue
                        }
                        choice=move.card
                        guard=move.defend
                        preferred=move.target
                        technique=if(guard)"人格守备与转技" else "队伍联携"
                    }
                    SmartFamily.Rabbit->continue // evaluated before the E.G.O selector
                    SmartFamily.Shield->{
                        if(all.any{it.optInt("identity")==id&&it.optBoolean("equipped")}||
                            row!==order.filter{it.optInt("identity")==id&&editable(it)}
                                .minByOrNull{cards(it).minOfOrNull{c->c.optInt("tier")}?:4})continue
                        guard=true
                    }
                    SmartFamily.Middle->{
                        if(!middleReady||action !in envy||attacks<=0&&threats.isEmpty())continue
                        // Some House members also belong to the Middle. Do not spend
                        // Ryoshu's designated evade/finisher as a generic resonance filler.
                        if(id==10415 && spiderRule!=null && (action in spiderSteps ||
                            hand.any{it.optInt("skill")==1041507} && matches(spiderRule,row,b,ordinal,one,all)
                                && all.any(::liveSpider)))continue
                        val third=hand.firstOrNull{it.optInt("tier")==3&&it.optInt("color")==7}
                        val noCounter=action !in canCounter
                        val preferAttack=noCounter||id==10507||row.optInt("incoming")==0||
                            row.optInt("maxHp")>0&&row.optLong("hp")*100<=row.optLong("maxHp")*20
                        choice=third?:if(preferAttack)best(hand,SmartMove.Affinity,7,sp)else null
                        if(choice==null&&noCounter)continue
                        guard=choice==null
                    }
                    SmartFamily.Solo->{
                        val protected=hand.firstOrNull{it.optInt("skill")==1041507}
                        val risk=attacks>all.size||threats.any(CruiseSmartClash::red)||
                            (bestClash?.second?.let{it<.4}==true&&clashes.size==hand.size)
                        // A preselected evade already covers the opening. Respect
                        // fixed skills and E.G.O reservations in the cheapest-slot search.
                        val unit=row.optInt("unit")
                        val evadeSlot=evadeSlots.getOrPut(n to unit) {
                            if(order.any{it.optInt("unit")==unit&&it.optBoolean("selectedDefense")&&
                                (it.optBoolean("evade")||it.optJSONObject("guardCard")?.optString("kind")=="EVADE")})0
                            else order.filter { candidate->
                                val candidateId=candidate.optInt("action")
                                val index=ordinals.getValue(candidateId)
                                candidate.optInt("unit")==unit&&candidateId !in held&&editable(candidate)&&
                                    matches(r,candidate,b,index,one,all)&&rules.none{(k,prior)->
                                        k<n&&prior.family==SmartFamily.Personal&&matches(prior,candidate,b,index,one,all)}&&
                                    cards(candidate).none{it.optInt("skill")==1041507}
                            }.minByOrNull{cards(it).maxOfOrNull{c->c.optInt("tier")}?:4}?.optInt("action")?:0
                        }
                        if(action==evadeSlot&&(b.optInt("round")<=r.threshold||risk&&r.threshold>0&&sp>=0&&all.size>1)) {
                            guard=true
                            val incoming=threats.filter{it.optInt("action")!=0}
                            // Sharing the only/red attack with an ally slot of
                            // this same solo unit is intentional. Do not redirect
                            // an ordinary clash when another attack is open.
                            preferred=incoming.filter{t->one&&(CruiseSmartClash.red(t)||incoming.size==1)||
                                all.none{it!==row&&it.optInt("targetAction")==t.optInt("action")}}
                                .maxByOrNull{it.optInt("speed")}?.optInt("action")?:0
                        } else {
                            choice=protected?:best(hand,SmartMove.Third,0,sp)
                            preferred=echo
                        }
                    }
                    SmartFamily.Spider->{
                        if(one||id!=10415||all.none(::liveSpider))continue
                        choice=hand.firstOrNull{it.optInt("skill")==1041507}
                        if(choice!=null)preferred=echo
                        else if(action in spiderSteps)guard=true
                        else continue
                    }
                    SmartFamily.Rescue->{
                        if(!row.has("effects") || order.any{it.optInt("unit")==row.optInt("unit")&&it.optBoolean("selectedDefense")})continue
                        val conversion=stacks(row,"TimeToListenHonglu")>=2 && threat?.optBoolean("clashing")==true &&
                            hand.none{it.optInt("tier")==3}
                        if(!conversion && (has(row,"SupportProtect")||
                            all.none{it.optInt("unit")!=row.optInt("unit")&&it.optInt("incoming")>0}))continue
                        guard=true
                        if(conversion)preferred=row.optInt("targetAction")
                    }
                    SmartFamily.Shift->{
                        choice=hand.filter{it.optInt("skill") in 1101610..1101611 &&
                            SmartAllies.safeCost(it.optInt("skill"),row,all)}.maxByOrNull{it.optInt("skill")}
                        if(choice==null){
                            val charge=effects(row).firstOrNull{it.optString("key")=="ChargeRougeAlly"}
                            if(ordinal!=1 || action in protected || charge==null || charge.optInt("turn",-1) !in 0..14 ||
                                has(row,"BuffetSinclair") || row.optJSONObject("guardCard")?.optInt("skill") !in setOf(1101604,1101613) ||
                                threat==null || hand.any{it.optInt("tier")==3})continue
                            guard=true
                        }
                    }
                    SmartFamily.Index->{
                        val mark=hand.singleOrNull{it.optBoolean("ordered")}
                        if(mark==null&&id !in setOf(10115,10214,10314))continue
                        val release=hand.firstOrNull{it.optInt("tier")==3&&it.optInt("skill")%100>=5}
                        choice=(if(r.release)release?:mark else mark?:release)?:continue
                        val chance=clashes.firstOrNull{it.first===choice}?.second
                        val best=bestClash
                        if(best!=null&&best.second<.40&&clashes.size==hand.size&&mark!=null &&
                            action !in protected && row.optJSONObject("guardCard")?.optString("kind")=="EVADE" &&
                            threat?.optBoolean("clashing")==true && ordinal==1) {
                            guard=true;preferred=threat.optInt("action")
                        } else if(chance!=null&&chance*100<r.threshold&&best!=null&&best.second*100>=r.threshold)
                            choice=best.first
                        else preferred=target(enemies,SmartTarget.Mark)
                    }
                    SmartFamily.Hunt->{
                        if(!row.has("effects")||!row.has("sanity"))continue
                        if((has(row,"WildHunt")||has(row,"NightPathfinding")) && (sp<r.threshold||hand.any{it.optInt("tier")==3}))continue
                        if(row.optJSONObject("guardCard")?.optInt("skill")==1071004 && attacks==0 && threats.isEmpty())continue
                        guard=true
                    }
                    SmartFamily.Reload->{
                        if(!row.has("effects") || has(row,"BulletPropellantSpecialAlly") ||
                            !has(row,"BulletPropellantAlly") && row.optJSONObject("guardCard")?.optInt("skill")!=1051204)continue
                        guard=true
                    }
                    SmartFamily.Clash->{
                        if(threat==null) choice=SmartEncounter.damageChoice(row,hand,picked)?:continue
                        else {
                            val best=bestClash?:continue
                            if(clashes.size!=hand.size)continue
                            val current=clashes.firstOrNull{it.first===picked}?:continue
                            if(current.second*100>=r.threshold||best.second<=current.second+.02)continue
                            choice=best.first
                        }
                    }
                }
                val t=if(r.target==SmartTarget.Game)preferred else target(enemies,r.target)
                val cover=r.family==SmartFamily.Response&&t!=0&&assists[action]?.target==t
                val why=when{
                    technique.isNotBlank()->technique
                    cover->"替队友接招"
                    r.family==SmartFamily.Personal->"规则 "+(n+1)
                    else->r.family.title
                }
                if(r.move==SmartMove.Defense||(r.move==SmartMove.Adaptive||r.move==SmartMove.Response)&&guard) {
                    if(limited && r.family!=SmartFamily.Personal)continue
                    return@mapIndexedNotNull base.copy(guard=true,source=why,target=t,requireGuard=r.move==SmartMove.Defense,
                        guardOn=r.guardOn,guardIfInHand=r.guardIfInHand)
                }
                val c=when(r.move) {
                    SmartMove.Adaptive,SmartMove.Response->choice
                    SmartMove.Keep->if(r.specificSkill==0)picked else
                        picked?.takeIf{it.optInt("skill")==r.specificSkill}?:hand.firstOrNull{it.optInt("skill")==r.specificSkill}
                    SmartMove.First,SmartMove.Second,SmartMove.Third->picked?.takeIf{it.optInt("tier")==r.move.ordinal}
                        ?:best(hand,r.move,r.color,sp)
                    SmartMove.Clash->bestClash?.first
                    else->best(hand,r.move,r.color,sp)
                }?:continue
                if(CruiseSmartClash.forbidden(c))continue
                if(r.family!=SmartFamily.Personal&&c!==picked&&c.optInt("skill")/100==id&&
                    !SmartAllies.safeCost(c.optInt("skill"),row,all))continue
                val pick=base.copy(skill=c.getInt("skill"),target=t,source=why,control=c.getInt("id"),cover=cover)
                // A satisfied explicit order also owns this slot when a neighbouring
                // edit breaks the chain. It is an invariant, not another gesture.
                if(action !in held && r.explicitAttack) {
                    free.remove(action)
                    orders?.put(action,pick)
                }
                if(c===picked&&(t==0||t==row.optInt("targetAction")))return@mapIndexedNotNull null
                return@mapIndexedNotNull pick
            }
            null
        }
        return if(joint==null||free.isEmpty()||one)planned
            else SmartAllies.coordinate(order,planned,free,held,joint)
    }
}
