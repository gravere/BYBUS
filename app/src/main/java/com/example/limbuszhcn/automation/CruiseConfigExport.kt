package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.yaml.snakeyaml.DumperOptions
import org.yaml.snakeyaml.Yaml
import java.io.File

internal data class CruiseExport(val name:String,val text:String,val warnings:List<String>)
/** Keep the selected document across activity recreation while Android's picker is open. */
internal class CruiseExportDraft(private val file:File) {
    fun save(value:CruiseExport) {
        require(value.text.toByteArray(Charsets.UTF_8).size<=AalcImport.MAX_BYTES)
        file.parentFile?.mkdirs()
        val pending=File(file.parentFile,file.name+".pending")
        try {
            pending.writeText(JSONObject().put("name",value.name).put("text",value.text).toString(),Charsets.UTF_8)
            check(pending.renameTo(file)){"无法准备导出文件"}
        } finally { pending.delete() }
    }
    fun read():CruiseExport?=runCatching {
        if(!file.isFile||file.length()>AalcImport.MAX_BYTES*6L+1024)return null
        val json=JSONObject(file.readText(Charsets.UTF_8))
        val name=json.getString("name");val text=json.getString("text")
        require(name in setOf("BYBUS-巡航配置.json","BYBUS-AALC队伍.yaml","BYBUS-主题权重.json","BYBUS-AALC主题权重.yaml"))
        require(text.toByteArray(Charsets.UTF_8).size<=AalcImport.MAX_BYTES)
        CruiseExport(name,text,emptyList())
    }.getOrNull()
    fun clear(){file.delete()}
}
internal object CruiseConfigExport {
    fun build(profile:AutomationProfile,plan:CruisePlanSettings,policy:String,aalc:Boolean):CruiseExport {
        require(policy in setOf("winrate","damage"))
        val frozen=CruiseTeams.resolve(profile)
        val team=portableTeam(frozen)
        // Synced formations keep their code in _gameCode. Export the complete requested
        // formation, never a device-local slot or a temporary unowned-personality fallback.
        val code=CruiseTeams.displayCode(frozen)
        require((FormationCode.read(code) as? FormationRead.Known)?.formation?.usable==true){"请先同步完整编队再导出"}
        team.put("team_code",code).put("use_team_code",true)
        val warnings=mutableListOf<String>()
        val bench=CruiseBench.validate(frozen)
        if(bench.isNotEmpty())warnings+="星光替补轮换仅保存在 BYBUS 格式中。"
        if(plan.strategy.possibilityGifts.isNotEmpty())warnings+="全面的可能性饰品顺序仅保存在 BYBUS 格式中。"
        if(plan.strategy.picks!=MirrorPicks())warnings+="分层商店、饰品与苦难顺序、通用卡包和重开规则仅保存在 BYBUS 格式中。"
        if(!aalc) {
            // Older importers clamp adversity to 15. Schema 3 prevents silently weakening a full run.
            val version=if(plan.battleOptions.needsSceneFormat()||plan.strategy.shop.skillOverrides.isNotEmpty())20 else if(bench.isNotEmpty())19 else if(plan.strategy.picks.skipPackFloors.isNotEmpty()||plan.strategy.shop.buyFusionMaterials)18
                else if(plan.strategy.fusionTriplesOnly||plan.strategy.fusionStars>0||plan.battleOptions.smart.usesOpeningBattle)17 else if(plan.strategy.possibilityGifts.isNotEmpty()||plan.strategy.picks.needsSplitShopFormat)16 else if(plan.strategy.picks!=MirrorPicks())15 else if(plan.strategy.guide!=null||plan.battleOptions.smart.floors.isNotEmpty()||plan.battleOptions.helmMode!=HelmMode.Legacy)14 else if(plan.battleOptions.smart.guardTurns!=0||plan.strategy.preferShop)13 else if(plan.hardFromFloor>0||plan.battleOptions.hasSoloUnstable())12 else if(plan.battleOptions.smart!=SmartPolicy())11 else if(plan.battleOptions.egoRules.any{it.allowUnstableOverclock||it.shortage!=CruiseEgoShortage.Skip})10 else if(plan.strategy.hasAdvancedStartBuffs)9 else if(plan.battleOptions.egoRules.any{it.ignoreSanityThreshold})8 else if(plan.battleOptions.egoRules.isNotEmpty()||plan.battleOptions.accelerateEgo||plan.strategy.fusionGoals.isNotEmpty())7 else if(plan.expSkip>0||plan.threadSkip>0||plan.strategy.selectedSystems.size>1)6 else if(plan.strategy.shop.skillPersonalities!=null)5 else if(plan.floorConstraints!=null)4 else if(plan.constraintTarget()>15||plan.strategy.manualStartBuffs)3 else if(plan.strategy.shop.usesSpecificRules())2 else 1
            val root=JSONObject().put("format","bybus-cruise").put("version",version).put("name",profile.name)
                .put("team",team).put("plan",plan.json()).put("policy",policy)
            if(bench.isNotEmpty())root.put(CruiseBench.KEY,JSONArray(bench))
            if(profile.remark.isNotEmpty())root.put("remark",CruiseTeamLabels.normalize(profile.remark))
            val parts=profile.configuration.optJSONArray("_pendingGameNameParts")
                ?:profile.configuration.optJSONArray("_gameNameParts")
                ?:profile.configuration.optJSONArray("_bybus_name_parts")
            parts?.let{root.put("nameParts",nameParts(it))}
            return CruiseExport("BYBUS-巡航配置.json",bounded(root.toString(2)),emptyList())
        }
        // Whitelist exported fields. A profile can contain unknown upstream keys: never export
        // arbitrary imported secrets, local paths, runtime state or automatic desktop schedules.
        val exportTeam=JSONObject()
        allowedTeamKeys.forEach{key->if(team.has(key))exportTeam.put(key,team.get(key))}
        val edited=CruiseTeams.writeOptions(exportTeam,plan).put("remark_name",profile.displayName)
        edited.keys().forEach {key->exportTeam.put(key,edited.get(key))}
        if(plan.strategy.hasAdvancedStartBuffs) {
            exportTeam.put("opening_bonus",false)
            warnings+="开局恩惠等级和库存补差上限仅保存在 BYBUS 格式中；AALC 导出已关闭开局恩惠自动选择。"
        }
        if(plan.strategy.manualStartBuffs) {
            exportTeam.put("opening_bonus",false)
            warnings+="手动开局暂停仅保存在 BYBUS 格式中；AALC 导出已关闭开局恩惠自动选择，请手动设置。"
        }
        if(plan.strategy.shop.enhancements.isNotEmpty()||plan.strategy.shop.onlySelectedEnhancements) {
            exportTeam.put("do_not_enhance",true)
            warnings+="逐件强化规则仅保存在 BYBUS 格式中；AALC 导出已关闭自动强化，请在 AALC 中重新设置。"
        }
        if(plan.strategy.shop.customSale()&&plan.strategy.shop.sellSpare) {
            exportTeam.put("do_not_sell",true)
            warnings+="出售范围保存在 BYBUS 配置中，AALC 导出已关闭自动出售。"
        }
        if(plan.strategy.shop.freeRefreshOnly) {
            exportTeam.put("max_normal_refresh",0).put("max_keyword_refresh",0)
            warnings+="仅免费刷新仅保存在 BYBUS 格式中；AALC 导出已关闭刷新，避免转成付费刷新。"
        }
        if(plan.strategy.shop.skillPersonalities!=null) {
            exportTeam.put("skill_replacement",false)
            warnings+="指定人格替换技能保存在 BYBUS 格式中；AALC 导出已关闭技能替换，请在 AALC 重新设置。"
        }
        if(plan.strategy.themeRules.isNotEmpty())exportTeam.put("use_custom_theme_pack_weight",true)
        if(plan.strategy.themeWeights.isNotEmpty())warnings+="按游戏编号设置的主题权重仅用于 BYBUS，未转成 AALC 的名称规则。"
        if(plan.strategy.floorThemes.isNotEmpty())warnings+="逐层卡包顺序保存在 BYBUS 配置中；AALC 队伍格式只支持全程卡包权重。"
        if(plan.strategy.useAvailableSubstitutes)warnings+="队内替补设置保存在 BYBUS 配置中，使用 AALC 时请另行设置参战队员。"
        if(plan.strategy.observedGifts.isNotEmpty()) {
            exportTeam.put("observe_ego_gift",false).remove("observe_ego_gift_selected")
            warnings+="指定观测饰品与星芒预算保存在 BYBUS 配置中；AALC 使用图片位置编号，请在 AALC 重新选择观测饰品。"
        }
        warnings+="此文件用于 AALC 的“导入队伍”；任务次数与消费上限请在 AALC 中设置。"
        if(plan.mirror)warnings+="已包含队伍、防御、商店偏好与主题权重；制约目标、路线和保护饰品需在 AALC 内确认。"
        if(plan.hardFromFloor>0) {
            exportTeam.put("normal_to_hard_floor",plan.hardFromFloor)
            warnings+="转困难楼层已写入，请在 AALC 中核对难度与每周加成。"
        }
        if(plan.floorConstraints!=null)warnings+="逐层制约选择仅保存在 BYBUS 格式中。"
        if(plan.battleOptions.smart!=SmartPolicy())warnings+="战斗领航和自定义选招规则仅保存在 BYBUS 格式中。"
        if(plan.strategy.guide!=null)warnings+="速刷路线的出战、战斗和合成偏好仅保存在 BYBUS 格式中。"
        if(plan.strategy.eventChoices.isNotEmpty())warnings+="卡包事件选项仅保存在 BYBUS 格式或独立事件码中。"
        if(plan.battleOptions.requireEvade)warnings+="AALC 格式不能保留“必须使用闪避”检查。"
        if(plan.battleOptions.egoRules.isNotEmpty()||plan.battleOptions.accelerateEgo)warnings+="指定 E.G.O 与长按加速仅保存在 BYBUS 格式中。"
        if(plan.strategy.fusionGoals.isNotEmpty()) {
            exportTeam.put("do_not_fuse",true)
            warnings+="目标合成及尝试上限仅保存在 BYBUS 格式中；AALC 导出已关闭合成，请在 AALC 中重新设置。"
        }
        if(plan.strategy.system==MirrorSystem.Any)warnings+="未选体系时 AALC 以烧伤为占位，请改为实际队伍体系。"
        warnings+="原配置中的高级设置保留；请在 AALC 运行前核对消费设置。"
        fun plain(value:Any?):Any?=when(value){is JSONObject->value.keys().asSequence().associateWith{plain(value.get(it))}
            is JSONArray->(0 until value.length()).map{plain(value.get(it))};JSONObject.NULL->null;else->value}
        val options=DumperOptions().apply{defaultFlowStyle=DumperOptions.FlowStyle.BLOCK;isAllowUnicode=true;indent=2}
        @Suppress("UNCHECKED_CAST") val output=(plain(exportTeam) as Map<String,Any?>).toMutableMap()
        if(plan.strategy.themeRules.isNotEmpty())output["custom_theme_pack_weight"]=CruiseThemeRules.export(plan.strategy.themeRules)+("preferred_thresholds" to plan.strategy.themeThreshold)
        else if(exportTeam.optJSONObject("custom_theme_pack_weight")?.has(CruiseThemeRules.ORDER)==true)
            output["custom_theme_pack_weight"]=CruiseThemeRules.export(CruiseThemeRules.read(exportTeam.getJSONObject("custom_theme_pack_weight")))
        return CruiseExport("BYBUS-AALC队伍.yaml",bounded(Yaml(options).dump(output)),warnings)
    }
    private fun bounded(text:String)=text.also{require(it.toByteArray(Charsets.UTF_8).size<=AalcImport.MAX_BYTES)}
    // Imported/synced profiles may retain arbitrary upstream metadata. Only portable
    // options cross the export boundary: simple scalars/lists plus the known weights grammar.
    // An unexpected container must not quietly leak a local credential inside an allowed key.
    private fun portableTeam(source:JSONObject):JSONObject = JSONObject().also { out ->
        fun scalar(v:Any):Boolean = v===JSONObject.NULL || v is Boolean || v is String || v is Number
        fun weightTree(node:JSONObject,depth:Int):JSONObject {
            require(depth<=8){"主题权重分组层级过多"}
            val clean=JSONObject()
            node.keys().forEach { key ->
                val norm=key.lowercase(java.util.Locale.ROOT).filter { it.isLetterOrDigit() }
                require(norm !in setOf("apikey","apitoken","accesstoken","refreshtoken","password","passwd","clientsecret","authorization","authorizationtoken","bearertoken","privatekey","token","secret","passwordhash")) { "主题权重中含有私密字段，无法分享" }
                val value=node.get(key)
                when {
                    key==CruiseThemeRules.ORDER -> clean.put(key,JSONArray(CruiseThemeRules.parse(node.getJSONArray(key)).map { it.json() }))
                    value is JSONObject -> clean.put(key,weightTree(value,depth+1))
                    value is Number && value.toDouble().isFinite() -> clean.put(key,value)
                    else -> throw IllegalArgumentException("主题权重含有非数字选项，无法分享")
                }
            }
            return clean
        }
        for(key in allowedTeamKeys) if(source.has(key)) {
            val v=source.get(key)
            val safe=when {
                key=="custom_theme_pack_weight" -> weightTree(source.getJSONObject(key),0)
                scalar(v) -> v
                v is JSONArray && (0 until v.length()).all { scalar(v.get(it)) } -> v
                else -> throw IllegalArgumentException("队伍配置字段结构不受支持，无法分享")
            }
            out.put(key,safe)
        }
    }
    internal val allowedTeamKeys=("team_system team_number shop_strategy sinners_be_select chosen_sinners sinner_order "+
        "system_burn system_bleed system_tremor system_rupture system_poise system_sinking system_charge system_slash system_pierce system_blunt "+
        "do_not_heal do_not_buy do_not_fuse do_not_sell do_not_enhance only_aggressive_fuse do_not_system_fuse only_system_fuse "+
        "avoid_skill_3 prioritize_skill_3 re_formation_each_floor normal_to_hard_floor use_starlight aggressive_also_enhance aggressive_save_systems "+
        "defense_first_round defense_for_solo defense_for_solo_turns fixed_team_use fixed_team_use_select reward_cards reward_cards_select "+
        "opening_bonus after_level_IV after_level_IV_select shopping_strategy shopping_strategy_select opening_items opening_items_select "+
        "opening_items_system second_system second_system_select second_system_setting second_system_action observe_ego_gift observe_ego_gift_selected "+
        "skill_replacement skill_replacement_select skill_replacement_mode ignore_shop max_keyword_refresh max_normal_refresh remark_name "+
        "use_custom_theme_pack_weight custom_theme_pack_weight use_team_code team_code").split(' ').toSet()
    fun read(root:JSONObject):AalcImportResult {
        require(root.optString("format")=="bybus-cruise"&&root.optInt("version") in 1..20){"巡航配置版本不支持，请更新 BYBUS"}
        val plan=CruisePlanSettings.parse(root.getJSONObject("plan"));plan.plan()
        require(root.getInt("version")>=20||(!plan.battleOptions.needsSceneFormat()&&plan.strategy.shop.skillOverrides.isEmpty())){"该策略需要新版巡航格式"}
        require(root.getInt("version")>=18||plan.strategy.picks.skipPackFloors.isEmpty()&&!plan.strategy.shop.buyFusionMaterials){"分层观测和素材优先需要新版巡航格式"}
        require(root.getInt("version")>=17||!plan.strategy.fusionTriplesOnly&&plan.strategy.fusionStars==0&&!plan.battleOptions.smart.usesOpeningBattle){"首战守备或合成星芒需要新版巡航格式"}
        require(root.getInt("version")>=16||plan.strategy.possibilityGifts.isEmpty()){"随机饰品顺序需要新版巡航格式"}
        require(root.getInt("version")>=16||!plan.strategy.picks.needsSplitShopFormat){"分层商店独立操作需要新版巡航格式"}
        require(root.getInt("version")>=15||plan.strategy.picks==MirrorPicks()){"分层商店和选取规则需要新版巡航格式"}
        require(root.getInt("version")>=14 || (plan.strategy.guide==null && plan.battleOptions.smart.floors.isEmpty() && plan.battleOptions.helmMode==HelmMode.Legacy)){"分层与全局领航需要新版巡航格式"}
        require(root.getInt("version")>=13||plan.battleOptions.smart.guardTurns==0&&!plan.strategy.preferShop){"守备回合或路线组合需要新版巡航格式"}
        require(root.getInt("version")>=12||plan.hardFromFloor==0&&!plan.battleOptions.hasSoloUnstable()){"转困难或单人超频需要新版巡航格式"}
        require(root.getInt("version")>=11||plan.battleOptions.smart==SmartPolicy()){"战斗领航需要新版巡航格式"}
        val policy=root.optString("policy","winrate");require(policy in setOf("winrate","damage"))
        val incoming=root.getJSONObject("team")
        val team=JSONObject().apply{allowedTeamKeys.forEach{key->if(incoming.has(key))put(key,incoming.get(key))}}
            .put("remark_name",root.optString("name","导入的巡航配置").take(160))
        require(root.getInt("version")!=19 || (root.optJSONArray(CruiseBench.KEY)?.length()?:0)>0){"配置缺少星光替补，请重新导出"}
        if(root.has(CruiseBench.KEY)) {
            require(root.getInt("version")>=19){"星光替补需要新版巡航格式"}
            team.put(CruiseBench.KEY,root.get(CruiseBench.KEY))
            CruiseBench.validate(team)
        }
        if(root.has("nameParts"))team.put("_bybus_name_parts",nameParts(root.getJSONArray("nameParts")))
        if(root.has("remark"))CruiseTeamLabels.set(team,root.getString("remark"))
        CruiseTeams.resolve(AutomationProfile("import","import",AalcImportKind.Team,0,team,emptyList()))
        return AalcImportResult(AalcImportKind.Team,team.put("_bybus_plan",plan.json()).put("_bybus_policy",policy),emptyList(),1)
    }
    internal fun nameParts(value:JSONArray):JSONArray {
        require(value.length()<=12){"名称词条过多"}
        val parts=FormationNameCatalog.parts(value)
        require(parts.distinct()==parts&&parts.all{it.key>=0&&it.value>=0}){"名称词条无效"}
        return FormationNameCatalog.json(parts)
    }
}
