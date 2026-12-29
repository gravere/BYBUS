package com.example.limbuszhcn.automation

import org.json.JSONObject

/** A desktop slot identifies a team on the sender's device only. */
internal class AalcTeamTemplate private constructor(
    private val result:AalcImportResult, private val source:JSONObject
) {
    val number=source.optInt("team_number").takeIf{it in 1..40}
    val order=CruiseSinners.order(source).orEmpty()
    val themeCount=source.optJSONObject("custom_theme_pack_weight")?.let { CruiseThemeRules.read(it).size }?:0
    val title=source.optString("remark_name").ifBlank{result.title}
    val giftWarning=giftNotice(source)

    fun matches(team:AutomationProfile)=number!=null&&team.configuration.optInt("_gameFormationId",-1)==number-1

    fun withCode(input:String):AalcImportResult {
        val data=JSONObject(result.data.toString())
        CruiseTeams.source(data,result.kind).put("team_code",input.trim()).put("use_team_code",true)
        return result.copy(data=data).also { validatePreview(it) }
    }

    fun applyTo(target:AutomationProfile,draft:CruisePresetSelection.Draft):AutomationProfile {
        require(CruiseTeamBinding.real(target)){"请先选择有效队伍"}
        val config=JSONObject(target.configuration.toString())
        val team=CruiseTeams.source(config,target.kind)
        // Keep local identity, game binding, pending changes and saved itinerary.
        // Neither arbitrary private keys nor a disabled stale code may cross over.
        val protected=setOf("remark_name","team_number","team_code","use_team_code")
        val incoming=JSONObject(source.toString())
        if(incoming.has("chosen_sinners"))team.remove("sinner_order")
        for(key in CruiseConfigExport.allowedTeamKeys) {
            if(key !in protected && incoming.has(key))team.put(key,incoming.get(key))
        }
        val base=CruiseTeams.editorPlan(target,draft.profile,draft.plan)
        val strategy=applyStrategy(base.strategy,incoming)
        val options=CruiseBattleOptions.fromAalc(team)
        val battle=base.battleOptions.copy(
            firstRoundDefense=if(incoming.has("defense_first_round"))options.firstRoundDefense else base.battleOptions.firstRoundDefense,
            soloDefenseTurns=if(incoming.has("defense_for_solo"))options.soloDefenseTurns else base.battleOptions.soloDefenseTurns)
        config.put("_bybus_team_plan",JSONObject().put("strategy",strategy.json())
            .put("battleOptions",battle.json()))
        config.remove("_importFingerprint")
        return target.copy(configuration=config).also{CruiseTeams.selectPlan(it,draft.plan)}
    }

    // A partial strategy must not reset BYBUS-only settings or relax the
    // player's purchase budget. Map only fields present in the source file.
    private fun applyStrategy(base:MirrorStrategy,source:JSONObject):MirrorStrategy {
        val read=MirrorStrategy.fromAalc(source)
        val shop=base.shop.copy(
            enhance=if(source.has("do_not_enhance"))read.shop.enhance else base.shop.enhance,
            sellSpare=if(source.has("do_not_sell"))read.shop.sellSpare else base.shop.sellSpare,
            heal=if(source.has("do_not_heal"))read.shop.heal else base.shop.heal,
            refreshLimit=if(source.has("max_normal_refresh"))read.shop.refreshLimit else base.shop.refreshLimit,
            keywordRefreshLimit=if(source.has("max_keyword_refresh"))read.shop.keywordRefreshLimit else base.shop.keywordRefreshLimit,
            skillExchange=if(source.has("skill_replacement"))read.shop.skillExchange else base.shop.skillExchange,
            skillSinnerCount=if(source.has("skill_replacement_select"))read.shop.skillSinnerCount else base.shop.skillSinnerCount,
            skillOverrides=if(source.optBoolean("skill_replacement"))emptyMap() else base.shop.skillOverrides,
            skillPersonalities=if(source.optBoolean("skill_replacement"))null else base.shop.skillPersonalities)
        val themes=source.has("use_custom_theme_pack_weight")
        val systems=source.has("team_system")||source.keys().asSequence().any{it.startsWith("system_")}
        return base.copy(
            system=if(source.has("team_system"))read.system else base.system,
            systems=if(systems)read.systems else base.systems,
            buy=if(source.has("do_not_buy"))read.buy else base.buy,
            fusion=if(source.has("shop_strategy")||source.has("do_not_fuse"))read.fusion else base.fusion,
            themeRules=if(themes)read.themeRules else base.themeRules,
            themeWeights=if(themes)read.themeWeights else base.themeWeights,
            skipGiftObservation=if(source.has("observe_ego_gift"))read.skipGiftObservation else base.skipGiftObservation,
            observedGifts=if(source.has("observe_ego_gift"))emptyList() else base.observedGifts,
            shop=shop)
    }

    fun taskOffer(updated:AutomationProfile):CruisePresetSelection.Draft? {
        if(result.kind!=AalcImportKind.Configuration)return null
        val plan=CruisePlanSettings.fromAalc(updated.copy(kind=result.kind,configuration=result.data))
        return CruisePresetSelection.Draft(updated.id,"winrate",CruiseTeams.selectPlan(updated,plan))
    }

    companion object {
        fun find(result:AalcImportResult):AalcTeamTemplate? {
            if(result.kind!=AalcImportKind.Team && result.kind!=AalcImportKind.Configuration)return null
            val team=CruiseTeams.source(result.data,result.kind)
            val enabled=team.optBoolean("use_team_code",team.optString("team_code").isNotBlank())
            if(enabled)return null
            return AalcTeamTemplate(result,team)
        }

        // Resolve the same profile the store will persist exactly once. A renderer must
        // never attempt a second, throwable decode after the dialog has been opened.
        data class Preview(val template:AalcTeamTemplate?=null, val team:JSONObject?=null,
            val members:List<FormationMember> = emptyList(), val plan:CruisePlanSettings?=null,
            val defaultOrder:Boolean=false)
        fun validatePreview(result:AalcImportResult)=preparePreview(result).template
        fun preparePreview(result:AalcImportResult):Preview {
            if(result.kind==AalcImportKind.ThemeWeights)return Preview()
            find(result)?.let{return Preview(template=it)}
            val config=JSONObject(result.data.toString()).put("_gameCreatePending",true)
            val source=CruiseTeams.source(config,result.kind)
            require(source.optString("team_code").isNotBlank()){"已启用编队码，但文件里没有填写编队码"}
            val profile=AutomationProfile("preview",result.title,result.kind,0L,config,result.warnings)
            val team=CruiseTeams.resolve(profile)
            val members=profileMembers(profile)
            val plan=config.optJSONObject("_bybus_plan")?.let(CruisePlanSettings::parse)
            val defaultOrder=CruiseSinners.order(team)==null && members.isNotEmpty() && members.none { it.order>0 }
            return Preview(team=team,members=members,plan=plan,defaultOrder=defaultOrder)
        }

        fun desktopObservation(team:JSONObject)=team.optBoolean("observe_ego_gift") &&
            (team.optJSONArray("observe_ego_gift_selected")?.length()?:0)>0

        fun giftNotice(team:JSONObject):String? {
            if(!desktopObservation(team))return null
            val selections=team.getJSONArray("observe_ego_gift_selected")
            val positions=(0 until minOf(3,selections.length())).mapNotNull { index->
                val parts=selections.optString(index).split('_')
                if(parts.size!=4)return@mapNotNull null
                val system=MirrorSystem.entries.firstOrNull{it.name.equals(parts[0],true)}?.title
                    ?:if(parts[0]=="general")"通用" else return@mapNotNull null
                val tier=parts[1].toIntOrNull()?.takeIf{it in 1..3}?:return@mapNotNull null
                val row=parts[2].toIntOrNull()?.takeIf{it in 1..10}?:return@mapNotNull null
                val col=parts[3].toIntOrNull()?.takeIf{it in 1..8}?:return@mapNotNull null
                "$system ${listOf("Ⅰ","Ⅱ","Ⅲ")[tier-1]} · 第${row}行第${col}列"
            }.joinToString("、")
            return "电脑端只记录了饰品位置。导入后暂不观测，请在镜像迷宫中重新选择。"+
                if(positions.isEmpty())"" else "\n$positions"
        }
    }
}
