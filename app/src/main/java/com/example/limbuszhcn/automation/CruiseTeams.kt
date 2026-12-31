package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Resolve and freeze a real team. A theme/strategy alone never authorizes starting a run. */
internal object CruiseTeams {
    /** Display the requested import; never substitute another identity of the same sinner. */
    fun displayCode(team:JSONObject):String = team.optString("_requestedCode").takeIf{it.isNotBlank()}
        ?:team.optString("team_code").takeIf{it.isNotBlank()}?:team.optString("_gameCode")
    /** Exactly the roster that duplicate detection compares. Flight plans, local
     * slot numbers and inventory fallbacks must never enter a native game code. */
    fun gameCode(profile:AutomationProfile):String {
        val raw=displayCode(resolve(profile)).trim()
        require(CruiseTeamChanges.known(raw)?.usable==true){"请先同步完整编队再复制"}
        return raw
    }

    // Only the imported policy is retained, never the sender's live global link.
    // Keep it separate from edited team options and from replacement task presets.
    const val IMPORT_HELM="_importHelm"
    private fun sourceHelm(config:JSONObject):SmartPolicy? {
        val raw=config.optJSONObject("_bybus_plan")?.optJSONObject("battleOptions")?:return null
        if(!raw.has("smart")&&!raw.has("helmMode") &&
            config.optJSONObject("_bybus_plan")?.optJSONObject("strategy")?.has("guide")!=true)return null
        return CruiseBattleOptions.parse(raw).smart
    }
    fun importedHelm(profile:AutomationProfile):SmartPolicy? {
        val config=profile.configuration
        config.optJSONObject(IMPORT_HELM)?.let{return SmartPolicy.parse(it)}
        // A previously imported profile, before the backup field existed.
        return if(config.has("_importFingerprint") && config.has("_importTitle"))sourceHelm(config) else null
    }
    fun rememberImport(config:JSONObject) {
        config.remove(IMPORT_HELM)
        sourceHelm(config)?.let{config.put(IMPORT_HELM,it.json())}
    }
    fun useImported(options:CruiseBattleOptions,policy:SmartPolicy)=
        options.copy(smart=policy,helmMode=HelmMode.Local,adjustedFrom=null)
    // Presets can predate a change in the team's helm. Resolve only explicitly saved
    // team tactics here. Never bring over another itinerary, reward or spending option.
    fun teamHelm(profile:AutomationProfile?):CruiseBattleOptions? {
        val config=profile?.configuration?:return null
        config.optJSONObject("_bybus_team_plan")?.optJSONObject("battleOptions")?.let{raw->
            val saved=CruiseBattleOptions.parse(raw)
            if(saved.helmMode!=HelmMode.Legacy || saved.smart!=SmartPolicy())return saved
        }
        val policy=importedHelm(profile)?:return null
        return useImported(CruiseBattleOptions.parse(config.optJSONObject("_bybus_plan")?.optJSONObject("battleOptions")),policy)
    }
    fun effective(profile:AutomationProfile?,plan:CruisePlanSettings):CruisePlanSettings {
        val options=teamHelm(profile)?:return plan
        return if(options==plan.battleOptions)plan else plan.copy(battleOptions=options)
    }
    /** Selecting a team never changes tasks, spending limits, difficulty or reward choices. */
    fun selectPlan(profile: AutomationProfile, current: CruisePlanSettings): CruisePlanSettings {
        val saved = profile.configuration.optJSONObject("_bybus_team_plan")
            ?: profile.configuration.optJSONObject("_bybus_plan")
        val team = resolve(profile)
        return current.copy(
            strategy = saved?.optJSONObject("strategy")?.let(MirrorStrategy::parse) ?: MirrorStrategy.fromAalc(team),
            battleOptions = teamHelm(profile) ?: saved?.optJSONObject("battleOptions")?.let(CruiseBattleOptions::parse) ?: CruiseBattleOptions.fromAalc(team))
    }

    fun hasTask(profile:AutomationProfile)=profile.kind==AalcImportKind.Configuration||
        profile.configuration.optJSONObject("_bybus_plan")!=null

    fun attachedTask(profile:AutomationProfile,defaultPolicy:String):CruisePresetSelection.Draft? {
        if(!hasTask(profile))return null
        val saved=profile.configuration.optJSONObject("_bybus_plan")?.let(CruisePlanSettings::parse)
            ?:CruisePlanSettings.fromAalc(profile)
        val policy=profile.configuration.optString("_bybus_policy").takeIf{it in setOf("winrate","damage")}?:defaultPolicy
        return CruisePresetSelection.Draft(profile.id,policy,selectPlan(profile,saved))
    }

    /** A shared code is a proposal only. Reusing a saved formation must preview
     * the incoming plan, without replacing that team's existing attachment. */
    fun importOffer(saved:AutomationProfile,result:AalcImportResult):CruisePresetSelection.Draft? {
        if(result.kind==AalcImportKind.ThemeWeights)return null
        val incoming=JSONObject(result.data.toString())
        rememberImport(incoming)
        return attachedTask(saved.copy(kind=result.kind,configuration=incoming),"winrate")
    }

    /** Copy the itinerary, never another team's formation, position rules or E.G.O assignments. */
    fun withTask(profile:AutomationProfile,draft:CruisePresetSelection.Draft):AutomationProfile {
        require(CruiseTeamBinding.real(profile)){"请选择可用队伍"}
        require(draft.policy in setOf("winrate","damage"))
        val plan=editorPlan(profile,draft.profile,draft.plan)
        plan.plan(profile.id)
        val config=JSONObject(profile.configuration.toString())
            .put("_bybus_plan",plan.json()).put("_bybus_policy",draft.policy)
        importedHelm(profile)?.let { config.put(IMPORT_HELM,it.json()) }
        config.remove("_importFingerprint")
        if(profile.id==draft.profile)config.put("_bybus_team_plan",JSONObject()
            .put("strategy",plan.strategy.json()).put("battleOptions",plan.battleOptions.json()))
        return profile.copy(configuration=config)
    }

    fun editorPlan(profile: AutomationProfile, selected: String?, current: CruisePlanSettings): CruisePlanSettings {
        if(profile.id==selected)return effective(profile,current)
        return selectPlan(profile, current)
    }
    fun exportPlan(profile:AutomationProfile,selected:String?,current:CruisePlanSettings):CruisePlanSettings =
        attachedTask(profile,"winrate")?.plan ?: editorPlan(profile,selected,current)

    /** The recipient has a different global helm. Snapshot the sender's effective
     * rules without changing the sender's link or sending unrelated preferences. */
    fun share(profile:AutomationProfile,selected:String?,current:CruisePlanSettings,policy:String,
              global:SmartPolicy?,useCurrent:Boolean=false):CruisePresetSelection.Draft {
        val saved=if(useCurrent && profile.id==selected)null else attachedTask(profile,policy)
        val plan=saved?.plan?:editorPlan(profile,selected,current)
        val battle=plan.battleOptions.inherit(global).copy(helmMode=HelmMode.Local,adjustedFrom=null)
        val strategy=guideSource(plan.strategy,teamHelm(profile)?.helmMode==HelmMode.Follow,battle.smart)
        return CruisePresetSelection.Draft(profile.id,saved?.policy?:policy,plan.copy(battleOptions=battle,strategy=strategy))
    }

    /** A guide has its own casting rules. Only a deliberate team-level Follow changes its Helm. */
    fun guideSource(strategy:MirrorStrategy,follow:Boolean,policy:SmartPolicy):MirrorStrategy {
        val guide=strategy.guide?:return strategy
        if(!follow)return strategy
        val local=strategy.guideBattle?:guide.battle()
        return strategy.copy(guideBattle=local.copy(smart=policy,helmMode=HelmMode.Local,adjustedFrom=null))
    }

    /** Only called after the user explicitly accepts replacing an existing task.
     * The existing local formation and binding survive. Team-owned choices such as
     * deployment and ignored shops travel outside the task JSON. */
    fun acceptSharedTask(profile:AutomationProfile,draft:CruisePresetSelection.Draft,
                         imported:JSONObject?):AutomationProfile {
        require(profile.id==draft.profile)
        val config=JSONObject(profile.configuration.toString())
        if(imported!=null) {
            val target=source(config,profile.kind)
            for(key in CruiseConfigExport.allowedTeamKeys + CruiseBench.KEY) {
                if(key in setOf("remark_name","team_number","use_team_code","team_code"))continue
                target.remove(key)
                if(imported.has(key))target.put(key,imported.get(key))
            }
            CruiseSinners.order(target)
        }
        // withTask normally merges the existing local override. In this direction
        // that would silently put the previous helm back over the accepted one.
        config.remove("_bybus_team_plan")
        val incoming=imported?.let(::sourceHelm)
        if(imported!=null) {
            config.remove("_importFingerprint")
            config.remove(IMPORT_HELM)
        }
        val accepted=if(incoming==null)draft else draft.copy(plan=draft.plan.copy(
            battleOptions=useImported(draft.plan.battleOptions,incoming)))
        val saved=withTask(profile.copy(configuration=config),accepted)
        incoming?.let { saved.configuration.put(IMPORT_HELM,it.json()) }
        CruiseBench.validate(resolve(saved))
        return saved
    }
    /** Do not rewrite an imported AALC combination when an unrelated field is edited. */
    fun writeOptions(source:JSONObject, plan:CruisePlanSettings):JSONObject {
        val copy=JSONObject(source.toString())
        val before=MirrorStrategy.fromAalc(source)
        if(plan.strategy.skipGiftObservation)copy.put("observe_ego_gift",false)
        if(!copy.has("shop_strategy"))copy.put("shop_strategy",0)
        if(before.system!=plan.strategy.system || source.has("team_system"))
            copy.put("team_system",plan.strategy.system.aalc.coerceAtLeast(0))
        if(before.selectedSystems!=plan.strategy.selectedSystems)MirrorSystem.entries.filter{it!=MirrorSystem.Any}.forEach {
            copy.put("system_${it.name.lowercase()}",it in plan.strategy.selectedSystems)
        }
        copy.put("do_not_buy",!plan.strategy.buy)
        if(before.fusion!=plan.strategy.fusion) copy
            .put("shop_strategy",plan.strategy.fusion.aalcShopStrategy())
            .put("do_not_fuse",plan.strategy.fusion==FusionPolicy.Off)
            .put("only_system_fuse",plan.strategy.fusion==FusionPolicy.Fixed)
            .put("only_aggressive_fuse",plan.strategy.fusion==FusionPolicy.Aggressive)
            .put("do_not_system_fuse",plan.strategy.fusion==FusionPolicy.Spare)
        copy.put("defense_first_round",plan.battleOptions.firstRoundDefense)
            .put("defense_for_solo",plan.battleOptions.soloDefenseTurns>0)
            .put("defense_for_solo_turns",plan.battleOptions.soloDefenseTurns.coerceAtLeast(1))
        val shop=plan.strategy.shop
        copy.put("do_not_enhance",!shop.enhance).put("do_not_sell",!shop.sellSpare).put("do_not_heal",!shop.heal)
            .put("max_normal_refresh",shop.refreshLimit).put("max_keyword_refresh",shop.keywordRefreshLimit)
            .put("skill_replacement",shop.skillExchange!=SkillExchange.Off)
            .put("skill_replacement_mode",(shop.skillExchange.ordinal-1).coerceAtLeast(0))
            .put("skill_replacement_select",listOf(1,3,7,12).indexOf(shop.skillSinnerCount).coerceAtLeast(0))
        return copy
    }
    fun source(root:JSONObject,kind:AalcImportKind):JSONObject = if (kind == AalcImportKind.Configuration) {
        val teams = requireNotNull(root.optJSONObject("teams")) { "配置没有队伍" }
        val queue = root.optJSONArray("teams_active_queue")
        val key = if (queue != null && queue.length() > 0) queue.get(0).toString()
            else teams.keys().asSequence().firstOrNull()
        requireNotNull(key?.let(teams::optJSONObject)) { "请在配置中选择有效队伍" }
    } else root

    private data class ValidTeam(val source:JSONObject,val code:String,val useCode:Boolean)
    private fun validated(profile: AutomationProfile?):ValidTeam {
        requireNotNull(profile) { "请先选择本次使用的队伍" }
        require(profile.kind != AalcImportKind.ThemeWeights) { "主题包不是队伍，请先选择队伍" }
        val root = profile.configuration
        val team = source(root,profile.kind)
        val code = team.optString("team_code").trim()
        val useCode = profile.kind==AalcImportKind.TeamCode || (root.optBoolean("_gameCreatePending")&&code.isNotBlank()) ||
            if(team.has("use_team_code"))team.optBoolean("use_team_code") else code.isNotEmpty()
        if (useCode) {
            val formation = (FormationCode.read(code) as? FormationRead.Known)?.formation
            requireNotNull(formation) { "无法读取编队码，请检查是否复制完整" }
            require(formation.usable) { "编队缺少人格或出战顺序无效" }
        } else require(root.has("_gameFormationId")&&root.optInt("_gameFormationId") in 0..39) { "请先从游戏同步，或导入编队码" }
        CruiseSinners.order(team)
        return ValidTeam(team,code,useCode)
    }

    // The list only needs roster data. Never serialize the embedded task, theme
    // weights and E.G.O rules for every recycled card or for eligibility checks.
    fun isRealTeam(profile:AutomationProfile):Boolean=runCatching {
        val team=validated(profile)
        profile.configuration.has("_gameFormationId")||team.useCode&&team.code.isNotEmpty()
    }.getOrDefault(false)

    fun rosterPreview(profile:AutomationProfile):Pair<String,List<Int>?> {
        val (team,code,useCode)=validated(profile)
        val requested=team.optString("_requestedCode").takeIf{it.isNotBlank()}
        val display=requested?:if(useCode)code else profile.configuration.optString("_gameCode")
        return display to CruiseSinners.order(team)
    }

    fun resolve(profile: AutomationProfile?): JSONObject {
        val (team,code,useCode)=validated(profile)
        val root=requireNotNull(profile).configuration
        return JSONObject(team.toString()).apply {
            // Only the profile root owns the remark. A nested imported team must
            // not resurrect an older value after the user clears it.
            remove(CruiseTeamLabels.KEY)
            remove(IMPORT_HELM)
            listOf("_gameFormationId","_gameCreatePending","_gameNameParts","_pendingGameNameParts","_gameCode",CruiseTeamLabels.KEY).forEach {key->if(root.has(key))put(key,root.get(key))}
        }.put("team_code",if(useCode)code else "").put("use_team_code",useCode)
            .put("profileId", profile.id).put("profileName", profile.displayName)
    }

    fun slot(number: Int): AalcImportResult {
        require(number in 1..40)
        return AalcImportResult(AalcImportKind.Team, JSONObject().put("remark_name", "游戏内第 $number 队")
            .put("team_number", number).put("use_team_code", false), emptyList(), 1)
    }
}
