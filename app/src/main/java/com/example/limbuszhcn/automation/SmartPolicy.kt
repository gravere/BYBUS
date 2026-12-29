package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

internal enum class SmartMove(val title:String) {
    Keep("原选招"), First("一技能"), Second("二技能"), Third("三技能"), Defense("守备"),
    Affinity("指定罪孽"), Weight("攻击容量"), Power("预估威力"), Coins("硬币数量"), Clash("拼点胜率"), Response("应对来招"), Adaptive("自动判断")
}
internal enum class SmartTarget(val title:String) { Game("沿用目标"), Mark("指令目标"), Weak("低生命"), Fast("高速敌人") }
internal enum class SmartVenue(val title:String) {
    Any("全部关卡"), Mirror("镜像迷宫"), Outside("迷宫外"), Story("主线"), Daily("采光"), Railway("折射轨道"),
    Mapping("映射战斗"), Event("活动战斗");
    fun accepts(b:JSONObject):Boolean {
        val type=b.optString("stageType")
        return when(this) {
            Any->true
            Mirror->type=="MIRROR_DUNGEON"
            Story->type in setOf("NORMAL_BATTLE","STORY_DUNGEON","STORY_MIRROR_DUNGEON")
            Daily->type=="EXP_DUNGEON"||type=="THREAD_DUNGEON"
            Railway->type=="RAILWAY_DUNGEON"
            Mapping->type=="BOSS_RAID"
            Event->type=="EVENT_DAWN_OF_GREEN"||type=="PROJECT_GS"
            Outside->Story.accepts(b)||Daily.accepts(b)||Railway.accepts(b)||Mapping.accepts(b)||Event.accepts(b)
        }
    }
}
internal object HelmScene {
    val choices=listOf(SmartVenue.Railway,SmartVenue.Mapping,SmartVenue.Mirror,SmartVenue.Story,SmartVenue.Daily,SmartVenue.Event)
    fun of(battle:JSONObject)=choices.firstOrNull{it.accepts(battle)}
}

internal enum class SmartWave(val title:String) {
    Any("不限"), First("首波"), Later("第二波起"), Final("最后一波");
    fun accepts(battle:JSONObject):Boolean {
        if(this==Any)return true
        val index=battle.optInt("waveIndex",-1)
        val count=battle.optInt("waves")
        if(index !in 0 until count)return false
        return when(this){First->index==0;Later->index>0;Final->index==count-1;Any->true}
    }
}

internal enum class SmartFamily(val title:String,val tip:String) {
    Personal("自定义","按下方条件选招"),
    Response("通用 · 临战应对","识别红绿硬币、群攻、不可拼点和集火。集中战开启替队友接招后，改招漏掉的拼点也会检查一次"),
    Rabbit("卯魁首 · 兔子洞","卯魁首装备空洞时，按敌人数、伤害、波次和理智决定是否清场。迷宫外更优先留资源"),
    Shield("奥提斯 · 护盾","血量较低时用低阶槽反击"),
    Middle("中指 · 嫉妒共鸣","按连续三格以上的嫉妒安排共鸣，优先用受击槽反击，保留嫉妒三技能"),
    Solo("小指良 · 单通","用低阶槽闪避开局和高风险来袭，已有闪避时不重复安排，保留空间斩·残"),
    Spider("蜘蛛巢 · 天杀","小指良使用残像步，天杀会攻击场上的蜘蛛巢队友"),
    Index("食指 · 指令","优先使用带指令的牌，兼顾接招"),
    Hunt("荒猎 · 乘骑","未乘骑时上马，乘骑后按理智和三技能决定反击"),
    Reload("拇指 · 装填","默尔索没有强化弹药和三技能时装填"),
    Rescue("黑派 · 援护","队友受击且自身没有援护时反击"),
    Shift("红派 · 变身","优先使用变身和强化技能"),
    Allies("队伍 · 协同选招","比较队友联携、阵营共鸣和同一目标上的状态接力，优先保住关键拼点"),
    Clash("通用 · 拼点与输出","逐轮估算拼点胜率，空闲时按目标抗性和手牌估算伤害"),
    Color("通用 · 罪孽","全队可选槽位达标时优先使用指定罪孽"),
    Power("通用 · 威力","用当前理智与硬币数估计基础威力")
}
internal enum class SmartThreat(val title:String) { Any("不限"), Attacked("有来袭"), Free("无来袭"), Red("红硬币"), Green("绿硬币"), Area("群攻"), Unclashable("不可拼点"),
    Fixed("不可改目标"), Counter("目标反击"), Staggered("目标混乱"), Outnumbered("来袭多于槽位"),
    Shielded("目标有护盾"), Guarding("目标格挡"), Evading("目标闪避") }
internal val smartColors=listOf("不限","暴怒","色欲","怠惰","暴食","忧郁","傲慢","嫉妒")
internal data class SmartRule(
    val identity:Int=0, val move:SmartMove=SmartMove.Third, val target:SmartTarget=SmartTarget.Game,
    val from:Int=1,val to:Int=99,val slot:Int=0,val minSanity:Int=-45,val maxSanity:Int=45,
    val hpAtMost:Int=100,val color:Int=0,val need:Int=0,val missing:Int=0,val solo:Boolean=false,
    val encounter:CruiseEgoEncounter=CruiseEgoEncounter.Any,
    val effect:String="",val minStacks:Int=0,val minCount:Int=0, val every:Int=1,
    val family:SmartFamily=SmartFamily.Personal,val enabled:Boolean=true,val threshold:Int=0,
    val limit:Int=1,val release:Boolean=false,val threat:SmartThreat=SmartThreat.Any,
    val lineup:List<Int> = emptyList(),val atLeast:Int=0,val cover:Boolean=true,
    val venue:SmartVenue=SmartVenue.Any,val soloBurst:Boolean=true,
    val offices:Boolean=true,val houses:Boolean=true,val resonance:Boolean=true,val relay:Boolean=true,
    val specificSkill:Int=0,val rabbitSprint:Boolean=false,val soloUnstable:Boolean=false,
    val wholeHand:Boolean=false,val spiderVideo:Boolean=false,
    val wave:SmartWave=SmartWave.Any,val targetEffect:String="",val targetStacks:Int=0,
    val raidMechanics:Boolean=true,val smallEvade:Int=1,val evadeOpening:Boolean=true,
    val techniques:Boolean=true,val conserveStacks:Boolean=false,
    val avoidSurge:Boolean=false,val avoidExplosion:Boolean=false,val retreat:Boolean=false,
    val recoveryEgo:Boolean=false,
    // 1..3 are skill tiers; a full skill id additionally pins an identity/variant.
    val guardOn:Int=0,val guardIfInHand:Boolean=false
) {
    init {
        require(targetEffect.matches(Regex("[A-Za-z0-9_]{0,72}"))&&targetStacks in 0..999)
        require(targetEffect.isNotEmpty()||targetStacks==0)
        require(family==SmartFamily.Personal||wave==SmartWave.Any&&targetEffect.isEmpty())
        require(smallEvade in 0..3)
        require(!wholeHand || missing>0)
        require(!guardIfInHand || guardOn!=0)
        require(guardOn==0 || (family==SmartFamily.Personal && move==SmartMove.Defense &&
            (guardOn in 1..3 || (identity!=0 && guardOn/100==identity && guardOn%100>0))))
        require(!spiderVideo || family==SmartFamily.Spider)
        require(!soloUnstable||family==SmartFamily.Rabbit&&soloBurst||family==SmartFamily.Solo)
        require(specificSkill==0||(family==SmartFamily.Personal&&identity!=0&&specificSkill/100==identity&&
            specificSkill%100>0&&move==SmartMove.Keep))
        require(lineup.size<=12&&lineup.distinct().size==lineup.size)
        require(lineup.all{CruiseSinners.index(it)!=null&&it%100>0})
        require(if(lineup.isEmpty())atLeast==0 else atLeast in 1..lineup.distinctBy{it/100}.size)
        require(threshold in 0..100&&limit in 1..12)
        require(move!=SmartMove.Adaptive||family!=SmartFamily.Personal)
        require(identity==0||CruiseSinners.index(identity)!=null&&identity%100>0)
        require(from in 1..99&&to in from..99&&every in 1..99&&slot in 0..12)
        require(minSanity in -45..45&&maxSanity in minSanity..45&&hpAtMost in 1..100)
        require(color in 0..7&&need in 0..12&&missing in 0..3)
        require(effect.matches(Regex("[A-Za-z0-9_]{0,72}"))&&minStacks in 0..999&&minCount in 0..999)
        require(color>0||move!=SmartMove.Affinity&&need==0)
    }
    val explicitAttack get()=specificSkill>0 || move==SmartMove.First || move==SmartMove.Second || move==SmartMove.Third
    fun appliesTo(deployed:Set<Int>)=atLeast==0||lineup.filter{it in deployed}.distinctBy{it/100}.size>=atLeast
    fun json()=JSONObject().apply {
        if(lineup.isNotEmpty()){put("lineup",JSONArray(lineup));put("atLeast",atLeast)}
        if(wave!=SmartWave.Any)put("wave",wave.name)
        if(targetEffect.isNotEmpty())put("targetEffect",targetEffect).put("targetStacks",targetStacks)
        if(wholeHand)put("wholeHand",true)
        if(spiderVideo)put("spiderVideo",true)
        if(specificSkill>0)put("specificSkill",specificSkill)
        if(family==SmartFamily.Rabbit)put("rabbitSprint",rabbitSprint)
        if(soloUnstable)put("soloUnstable",true)
        if(family==SmartFamily.Allies){
            put("offices",offices);put("houses",houses);put("resonance",resonance);put("relay",relay)
            put("techniques",techniques);put("conserveStacks",conserveStacks)
            put("avoidSurge",avoidSurge);put("avoidExplosion",avoidExplosion);put("retreat",retreat)
        }
        if(family==SmartFamily.Response) {
            put("raidMechanics",raidMechanics);put("smallEvade",smallEvade);put("evadeOpening",evadeOpening)
            put("recoveryEgo",recoveryEgo)
        }
        put("venue",venue.name);put("soloBurst",soloBurst)
        put("cover",cover);put("family",family.name);put("enabled",enabled);put("threshold",threshold)
        put("limit",limit);put("release",release);put("threat",threat.name)
        // Older parsers must reject this new action instead of dropping its
        // condition and converting every skill to defense.
        put("identity",identity);put("move",if(guardOn==0)move.name else "DefenseOnSkill");put("target",target.name)
        if(guardOn!=0)put("guardOn",guardOn).put("guardIfInHand",guardIfInHand)
        put("from",from);put("to",to);put("every",every);put("slot",slot);put("solo",solo)
        put("minSanity",minSanity);put("maxSanity",maxSanity);put("hpAtMost",hpAtMost)
        put("color",color);put("need",need);put("missing",missing);put("encounter",encounter.name)
        put("effect",effect);put("minStacks",minStacks);put("minCount",minCount)
    }
    companion object {
        private fun guardCondition(o:JSONObject):Int {
            if(o.getString("move")!="DefenseOnSkill"){
                require(!o.has("guardOn")&&!o.has("guardIfInHand"))
                return 0
            }
            val value=o.get("guardOn")
            require(value is Int || value is Long)
            require((value as Number).toLong() in 1L..Int.MAX_VALUE.toLong())
            require(!o.has("guardIfInHand") || o.get("guardIfInHand") is Boolean)
            return value.toInt()
        }
        fun parse(o:JSONObject)=SmartRule(o.getInt("identity"),
            if(o.getString("move")=="DefenseOnSkill")SmartMove.Defense else SmartMove.valueOf(o.getString("move")),
            SmartTarget.valueOf(o.getString("target")),o.getInt("from"),o.getInt("to"),o.getInt("slot"),
            o.getInt("minSanity"),o.getInt("maxSanity"),o.getInt("hpAtMost"),o.getInt("color"),
            o.getInt("need"),o.getInt("missing"),o.getBoolean("solo"),CruiseEgoEncounter.valueOf(o.getString("encounter")),
            o.getString("effect"),o.getInt("minStacks"),o.getInt("minCount"),o.getInt("every"),
            SmartFamily.valueOf(o.optString("family","Personal")),o.optBoolean("enabled",true),o.optInt("threshold"),
            o.optInt("limit",1),o.optBoolean("release"),SmartThreat.valueOf(o.optString("threat","Any")),
            if(o.has("lineup"))o.getJSONArray("lineup").let{ids->
                require(ids.length() in 1..12)
                List(ids.length()){ids.getInt(it)}
            } else emptyList(),o.optInt("atLeast"),o.optBoolean("cover",true),
            SmartVenue.valueOf(o.optString("venue","Any")),o.optBoolean("soloBurst",true),
            o.optBoolean("offices",true),o.optBoolean("houses",true),o.optBoolean("resonance",true),o.optBoolean("relay",true),o.optInt("specificSkill"),o.optBoolean("rabbitSprint"),o.opt("soloUnstable")==true,
            if(o.has("wholeHand"))o.getBoolean("wholeHand") else false,
            if(o.has("spiderVideo"))o.getBoolean("spiderVideo") else false,
            SmartWave.valueOf(o.optString("wave","Any")),o.optString("targetEffect"),o.optInt("targetStacks"),
            o.optBoolean("raidMechanics",true),o.optInt("smallEvade",1),o.optBoolean("evadeOpening",true),
            o.optBoolean("techniques",true),o.optBoolean("conserveStacks"),o.optBoolean("avoidSurge"),o.optBoolean("avoidExplosion"),o.optBoolean("retreat"),
            o.opt("recoveryEgo")==true,guardCondition(o),o.opt("guardIfInHand")==true)
    }
}

internal val standardRules:List<SmartRule> by lazy {
    SmartFamily.values().filter{it!=SmartFamily.Personal}.map{family->
        val r=SmartRule(family=family,move=SmartMove.Adaptive)
        when(family) {
            SmartFamily.Response,SmartFamily.Allies->r.copy(threshold=65)
            SmartFamily.Rabbit->r.copy(to=2,limit=2)
            SmartFamily.Shield->r.copy(identity=11115,hpAtMost=70)
            SmartFamily.Middle->r.copy(threshold=6,limit=2)
            SmartFamily.Solo->r.copy(identity=10415,solo=true,threshold=1)
            SmartFamily.Spider->r.copy(identity=10415,threshold=0,limit=2)
            SmartFamily.Index->r.copy(threshold=55)
            SmartFamily.Hunt->r.copy(identity=10710,slot=1,threshold=15)
            SmartFamily.Reload->r.copy(identity=10512,slot=1,to=1,missing=3)
            SmartFamily.Rescue->r.copy(identity=10617,slot=1)
            SmartFamily.Shift->r.copy(identity=11016)
            SmartFamily.Clash->r.copy(threshold=55)
            SmartFamily.Color->r.copy(color=7,need=3,move=SmartMove.Affinity,enabled=false)
            SmartFamily.Power->r.copy(move=SmartMove.Power,enabled=false)
            else->r
        }
    }
}

internal data class SmartPolicy(val enabled:Boolean=false,val rules:List<SmartRule> = standardRules,
    // The counter is the actual turn of this encounter, never the count of automation ticks.
    val guardTurns:Int=0, val guardIdentity:Int=0,
    val guardFloor:Int=0,val guardLastFloor:Int=0,val guardGift:Int=0,val guardFirstTurn:Int=1,
    val floors:Map<Int,SmartPolicy> = emptyMap(), val guardOpeningBattle:Boolean=false,
    val scenes:Map<SmartVenue,SmartPolicy> = emptyMap(),
    val boughs:List<BoughRule> = emptyList()) {
    fun needsSceneFormat():Boolean=boughs.isNotEmpty()||scenes.isNotEmpty() || floors.values.any{it.needsSceneFormat()} ||
        rules.any{it.venue==SmartVenue.Mapping || it.venue==SmartVenue.Event || it.wave!=SmartWave.Any ||
            it.targetEffect.isNotEmpty() || it.threat==SmartThreat.Shielded || it.threat==SmartThreat.Guarding || it.threat==SmartThreat.Evading}
    val usesOpeningBattle get()=guardOpeningBattle||floors.values.any{it.guardOpeningBattle}||
        scenes[SmartVenue.Mirror]?.guardOpeningBattle==true
    fun onFloor(number:Int) = if(enabled && number in 1..15) floors[number] ?: scenes[SmartVenue.Mirror] ?: this else this
    fun plain()=if(floors.isEmpty()&&scenes.isEmpty())this else copy(floors=emptyMap(),scenes=emptyMap())
    val scripted get()=enabled && guardTurns!=0
    fun guarding(round:Int)=scripted && round>=guardFirstTurn && (guardTurns<0 || round<=guardTurns)

    // null means that the current hand cannot yet prove whether to defend.
    fun guardThisTurn(b:JSONObject):Boolean? {
        if(!scripted)return false
        if(!b.optBoolean("turnKnown")||b.optInt("round")<1)return null
        if(!guarding(b.getInt("round")))return false
        if(!guardOpeningBattle&&guardFloor==0&&guardGift==0)return true
        val stage=b.optString("stageType")
        if(stage.isBlank())return null
        if(stage!="MIRROR_DUNGEON")return false
        if(guardFloor>0) {
            val floor=b.optInt("guardFloorIndex",-1)
            if(floor !in 0..14)return null
            if(floor+1 !in guardFloor..guardLastFloor)return false
        }
        if(guardOpeningBattle) {
            val floor=b.optInt("guardFloorIndex",-1)
            if(floor !in 0..14)return null
            if(floor!=0)return false
            when(b.opt("openingBattle")) {true->Unit; false->return false; else->return null}
        }
        if(guardGift==0)return true
        val ids=b.optJSONArray("guardGifts")?:return null
        if(ids.length()>300||(0 until ids.length()).any{ids.optInt(it)<=0})return null
        return (0 until ids.length()).any{ids.optInt(it)==guardGift}
    }
    fun guardLabel():String {
        val who=if(guardIdentity==0)"全队" else CruiseSinners.names[guardIdentity/100-101]
        val mode=when {
            guardTurns==0->return "智能选招"
            guardTurns<0->"全程守备"
            guardFirstTurn==guardTurns->if(guardTurns==1)"首回合守备" else "第 $guardTurns 回合守备"
            guardFirstTurn==1->"前 ${guardTurns} 回合守备"
            else->"第 $guardFirstTurn–$guardTurns 回合守备"
        }
        return listOfNotNull(if(guardOpeningBattle)"仅迷宫首战" else if(guardFloor==0)null else if(guardFloor==guardLastFloor)"第 $guardFloor 层" else "第 $guardFloor–$guardLastFloor 层",
            if(guardGift==0)null else "持有饰品后", "$who $mode").joinToString(" · ")
    }
    fun writeGuard(o:JSONObject):JSONObject = o.apply {
        if(boughs.isNotEmpty())put("boughs",JSONArray(boughs.map{it.json()}))
        if(scenes.isNotEmpty())put("scenes",JSONObject().also{out->
            for(venue in HelmScene.choices)scenes[venue]?.let{out.put(venue.name,it.json())}
        })
        if(floors.isNotEmpty())put("floors",JSONArray().also{rows->
            for((policy,numbers) in floors.keys.sorted().groupBy { floors.getValue(it) })
                rows.put(JSONObject().put("on",JSONArray(numbers)).put("use",policy.json()))
        })
        if(guardOpeningBattle)put("guardOpeningBattle",true)
        if(guardTurns!=0)put("guardTurns",guardTurns)
        if(guardIdentity!=0)put("guardIdentity",guardIdentity)
        if(guardFloor>0)put("guardFloor",guardFloor).put("guardLastFloor",guardLastFloor)
        if(guardGift>0)put("guardGift",guardGift)
        if(guardFirstTurn>1)put("guardFirstTurn",guardFirstTurn)
    }
    init {
        BoughRule.valid(boughs)
        require(floors.keys.all{it in 1..15} && scenes.keys.all{it in HelmScene.choices})
        require((floors.values+scenes.values).all{it.enabled && it.floors.isEmpty() && it.scenes.isEmpty()})
        require(!guardOpeningBattle || guardTurns!=0 && guardFloor==0)
        require(guardTurns in -1..30)
        require(guardFloor==0&&guardLastFloor==0 || guardTurns!=0&&guardFloor in 1..15&&guardLastFloor in guardFloor..15)
        require(guardGift in 0..9999999 && (guardGift==0 || guardTurns!=0))
        require(guardFirstTurn==1 || guardFirstTurn in 2..guardTurns)
        require(guardIdentity==0 || guardTurns!=0 && guardIdentity/100 in 101..112 && guardIdentity%100>0)
        require(rules.size<=64)
        val builtIn=rules.filter{it.family!=SmartFamily.Personal}
        require(builtIn.distinctBy{it.family}.size==builtIn.size)
    }
    fun json()=writeGuard(JSONObject().put("enabled",enabled)).apply {
        if(rules!=standardRules)put("rules",ruleRows())
    }
    fun ruleRows() = JSONArray(rules.map{r->
            val base=standardRules.firstOrNull{it.family==r.family}
            if(base==null)r.json() else JSONObject().put("default",r.family.name).apply {
                // Keep only the overrides. Improvements to untouched defaults should also
                // reach a saved team that changed just one condition or priority.
                if(base!=r) {
                    val defaults=base.json()
                    val diff=r.json()
                    for(key in defaults.keys())if(defaults.get(key)==diff.opt(key))diff.remove(key)
                    put("tuning",diff)
                }
            }
        })
    companion object {
        fun readSchedule(o:JSONObject,rules:List<SmartRule>,enabled:Boolean=o.optBoolean("enabled"),includeFloors:Boolean=true)=
            SmartPolicy(enabled,rules,o.optInt("guardTurns"),o.optInt("guardIdentity"),
                o.optInt("guardFloor"),o.optInt("guardLastFloor"),o.optInt("guardGift"),o.optInt("guardFirstTurn",1),if(includeFloors)readFloors(o) else emptyMap(),o.opt("guardOpeningBattle")==true,
                if(includeFloors)readScenes(o) else emptyMap(),BoughRule.decode(o))
        private fun readScenes(o:JSONObject):Map<SmartVenue,SmartPolicy> {
            if(!o.has("scenes"))return emptyMap()
            val entries=o.getJSONObject("scenes")
            require(entries.length() in 1..HelmScene.choices.size)
            return entries.keys().asSequence().associate{key->
                val venue=SmartVenue.valueOf(key)
                val child=entries.getJSONObject(key)
                require(venue in HelmScene.choices && !child.has("scenes") && !child.has("floors"))
                venue to parse(child)
            }
        }
        private fun readFloors(o:JSONObject):Map<Int,SmartPolicy> {
            if(!o.has("floors"))return emptyMap()
            val rows=o.getJSONArray("floors")
            require(rows.length() in 1..15)
            val result=mutableMapOf<Int,SmartPolicy>()
            repeat(rows.length()){idx->
                val row=rows.getJSONObject(idx)
                val numbers=row.getJSONArray("on")
                val raw=row.getJSONObject("use")
                require(!raw.has("floors") && !raw.has("scenes") && numbers.length() in 1..15)
                val child=parse(raw)
                require(child.enabled)
                repeat(numbers.length()){
                    // The JSON importer represents integers as Long, JSONObject as Int.
                    val rawNumber=numbers.get(it)
                    require(rawNumber is Int || rawNumber is Long)
                    val number=(rawNumber as Number).toLong()
                    require(number in 1L..15L && result.put(number.toInt(),child)==null)
                }
            }
            return result
        }
        fun parse(o:JSONObject?):SmartPolicy {
            if(o==null)return SmartPolicy()
            val rules=if(o.has("rules"))readRows(o.getJSONArray("rules"),legacyDefaults=true) else standardRules
            return readSchedule(o,rules)
        }

        fun readRows(rows: JSONArray, legacyDefaults: Boolean): List<SmartRule> {
            require(rows.length()<=64)
            val parsed=(0 until rows.length()).map{
                val row=rows.getJSONObject(it)
                if(!row.has("default"))SmartRule.parse(row) else {
                    val base=requireNotNull(standardRules.firstOrNull{r->r.family.name==row.getString("default")}){"战斗领航规则版本不支持"}
                    if(!row.has("tuning"))base else {
                        val tuned=base.json()
                        val diff=row.getJSONObject("tuning")
                        for(key in diff.keys()) {
                            require(key!="family"&&(tuned.has(key)||key=="lineup"||key=="atLeast"||key=="soloUnstable"||key=="wholeHand"||key=="spiderVideo")){"无法识别的领航调整项"}
                            tuned.put(key,diff.get(key))
                        }
                        SmartRule.parse(tuned)
                    }
                }
            }.toMutableList()
            if (!legacyDefaults) return parsed
            // Rebase a complete, previously tuned policy. Do not turn a custom
            // subset into the default policy, or displace the user's first rules.
            val present=parsed.map{it.family}.filterNot{it==SmartFamily.Personal}.toMutableSet()
            val legacy=standardRules.map{it.family}.toSet()-SmartFamily.Allies-SmartFamily.Response
            if(present.containsAll(legacy)) {
                if(parsed.size<64&&present.add(SmartFamily.Response))
                    parsed.add(parsed.indexOfFirst{it.family!=SmartFamily.Personal},
                        standardRules.single{it.family==SmartFamily.Response})
                if(parsed.size<64&&present.add(SmartFamily.Allies))
                    parsed.add(parsed.indexOfFirst{it.family==SmartFamily.Clash},
                        standardRules.single{it.family==SmartFamily.Allies})
            }
            return parsed
        }
    }
}
