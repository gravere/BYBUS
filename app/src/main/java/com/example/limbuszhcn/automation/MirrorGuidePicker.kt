package com.example.limbuszhcn.automation

import androidx.compose.foundation.layout.*
import com.example.limbuszhcn.BybusDialog
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable internal fun MirrorGuidePicker(plan:CruisePlanSettings, members:List<FormationMember>, editable:Boolean,
                                          change:(CruisePlanSettings)->Unit) {
    val guide=plan.strategy.guide
    var preview by remember{mutableStateOf<MirrorGuide?>(null)}
    var expanded by remember(guide){mutableStateOf(false)}
    val quote=CruiseStarlight.cost(LocalCruiseInventory.current,2)
    Surface(color=C.AccentSoft,shape=MaterialTheme.shapes.large,modifier=Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                CruiseGlyph(CruiseIcon.Compass,C.Accent,Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("速刷方案",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,color=C.Accent)
                if(guide!=null)TextButton({
                    change(plan.copy(strategy=plan.strategy.copy(guide=null,guideBattle=null,rabbitReserve=false)))
                },enabled=editable){Text("改用队伍打法")}
            }
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                MirrorGuide.entries.forEach{variant->
                    Surface(onClick={preview=variant},enabled=editable,modifier=Modifier.weight(1f),
                        color=if(variant==guide)C.Accent else C.Background,shape=MaterialTheme.shapes.medium) {
                        val ink=if(variant==guide) MaterialTheme.colorScheme.onPrimary else C.Ink
                        Column(Modifier.padding(horizontal=10.dp,vertical=12.dp)) {
                            Text(variant.title,style=MaterialTheme.typography.titleSmall,color=ink)
                            Text(if(variant==MirrorGuide.Rabbit)"兔浮 · 空洞" else "全队 · 三层停",
                                style=MaterialTheme.typography.bodySmall,color=ink)
                        }
                    }
                }
            }
            if(guide==null)Text("点开预览，确认后填入一轮镜像迷宫。",style=MaterialTheme.typography.bodySmall,color=C.Muted)
            else {
                guide.warning(members)?.let{Text(it,color=MaterialTheme.colorScheme.error)}
                if(guide==MirrorGuide.Rabbit) ToggleOption("连续战增援",plan.strategy.rabbitReserve,editable){
                    change(plan.copy(strategy=plan.strategy.copy(rabbitReserve=it)))
                }
                Text(if(guide==MirrorGuide.Rabbit){
                    if(plan.strategy.rabbitReserve)"平时兔浮单人。遇到强敌或有大批后备的普通连续战时，队友一起上场。"
                    else "只派兔浮，其他人格留在后备。"
                } else
                    "快感到手后全队守备。遇精灵提灯或单体久攻不下时改用胜率。",color=C.Ink,style=MaterialTheme.typography.bodyMedium)
                val local=plan.strategy.guideBattle?:guide.battle()
                val status=if(local.smart.enabled)"已启用 · 仅应用于本轮镜牢" else "已关闭 · 本轮沿用游戏选招"
                RuleDisclosure(CruiseIcon.Maze,"本轮战斗领航",status,expanded){expanded=!expanded}
                if(expanded) {
                    fun apply(next:CruiseBattleOptions)=change(plan.copy(strategy=plan.strategy.copy(guideBattle=next)))
                    SmartOptions(local,members,editable,teamEditor=true,onChange=::apply)
                    if(editable) {
                        ToggleOption("长按加速 E.G.O",local.accelerateEgo,true){apply(local.copy(accelerateEgo=it))}
                        CruiseEgoOptions(local,members,::apply)
                    }
                }
            }
        }
    }
    preview?.let { variant->
        val rabbit=variant==MirrorGuide.Rabbit
        var observe by remember(variant){mutableStateOf(rabbit&&quote!=null)}
        var observePacks by remember(variant){mutableStateOf(rabbit)}
        val budget=if(observe)quote?:0 else 0
        BybusDialog(onDismissRequest={preview=null},title={Text(variant.title+" · 一轮预设")},
            text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                @Composable fun note(title:String,body:String) {
                    Text(title,color=C.Accent,style=MaterialTheme.typography.titleSmall)
                    Text(body,style=MaterialTheme.typography.bodyMedium)
                }
                if(rabbit){
                    note("兔浮 · 空洞","建议解析 IV。清杂优先左槽超频，单人可透支。多人优先稳定超频，缺资源或有友伤风险时尝试觉醒。前九回合最多三次。")
                    note("单体首领","对绝望骑士和末层集中战首领先觉醒装弹，次回合再用觉醒打出「填补空洞」。后两层进店先恢复理智。")
                    note("资源准备","前两层先拿必得饰品。三、四层争取攒够忧郁 6、傲慢 12、嫉妒 6，供连续超频备用。")
                    note("连续战增援","优先绕开强敌。遇到强敌连续战，或普通战有后备且敌人超过 7 名时，派队友支援。下一关重新判断。")
                    note("突刺开局 · 撕裂的弹带","起始之星、星际旅行。剩余免费点数换经费，不额外购买点数。")
                    ToggleOption("观测两件饰品",observe&&quote!=null,quote!=null){observe=it}
                    Text(when {
                        quote==null -> "暂未读到饰品报价，本轮不观测饰品。"
                        observe -> "盛情款待、锐利的针与线，最多消耗 $budget 星芒。"
                        else -> "不观测开局饰品。资源不够时先普通选招，有资源后补放。"
                    },style=MaterialTheme.typography.bodyMedium)
                    note("逐层选包 · 末层转困难","每层按顺序找首选和两个备选。都没出现时最多免费刷新 3 次，再按通用顺序找。")
                    RabbitPackSwitch(observePacks,budget){observePacks=it}
                    note("一层强化 · 二层起合成","留 180 经费把弹带升到 ++。缺材料时可花局内经费刷新，每店最多刷新三次。二层起合成明镜止水、蚕食残片、美感和骄慢残片。")
                    note("缺材料时","优先直合四级。能接着合出四级时，可先用低阶饰品垫料。经费不足时每店最多卖 6 件未强化的备用饰品，保留锁定和目标饰品。")
                    note("最后一次进店","优先治疗。核心未齐会继续采购、合成，齐了就收尾强化。")
                }else{
                    note("破裂开局 · 零观测","建议编队免费星芒达到 90。选起始之星、倾落的流星雨和全面的可能性，优先荆棘套索。")
                    note("拿到快感再守备","合成前按游戏胜率选招。第二层优先地狱鸡。商店凑齐两件三级、一件二级，预留 480 经费强化套索和快感。集中战遇精灵提灯直接进攻，其他单体敌人三回合掉血不足 3% 时改用两回合胜率。")
                    note("普通三层 · 提前结束","打完第三层，在第四层入口停下。要像教程一样提前结算，请关闭「保留奖励，不结算」。")
                }
                variant.warning(members)?.let{ Text(it,color=MaterialTheme.colorScheme.error) }
                Text("将替换当前任务草稿。只执行一轮，保留奖励，不用周常加成，不改游戏编队。已有探索会沿用原进度，请核对结束层。",color=C.Muted)
            }},confirmButton={TextButton({change(variant.task(budget,observePacks));preview=null}){Text("载入任务")}},
            dismissButton={TextButton({preview=null}){Text("取消")}})
    }
}

@Composable private fun RabbitPackSwitch(enabled:Boolean,gifts:Int?,change:(Boolean)->Unit) {
    ToggleOption("启用卡包观测",enabled,true,change)
    if(enabled) {
        Text("本层和通用候选都没出现时，观测能选的最高顺位卡包。星芒或额度不足时，随机选当前卡包。",
            style=MaterialTheme.typography.bodyMedium,color=C.Muted)
        val total=if(gifts!=null)" · 含饰品最多 ${gifts+MirrorGuide.PACK_TOTAL} 星芒" else ""
        Text("每层最多 ${MirrorGuide.PACK_PER_FLOOR} 星芒 · 每局最多 ${MirrorGuide.PACK_TOTAL} 星芒$total",
            style=MaterialTheme.typography.bodyMedium,color=C.Accent)
    } else Text("只选免费卡包。没有候选时，优先选风险较低的卡包。",color=C.Muted)
}

@Composable internal fun MirrorGuideTeams(editable:Boolean,deliver:(AalcImportResult)->Unit) {
    var open by remember{mutableStateOf(false)}
    var failure by remember{mutableStateOf<String?>(null)}
    var observePacks by remember{mutableStateOf(true)}
    val inventory=LocalCruiseInventory.current
    CruisePanel {
        RuleDisclosure(CruiseIcon.Maze,"速刷建队","兔子洞 · 破裂快感",open) { open=!open }
        if(open){
            Text("先预览编队和任务，确认后再保存。已有队伍不会被直接替换。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
            if(editable)RabbitPackSwitch(observePacks,CruiseStarlight.cost(inventory,2)?:0){observePacks=it}
            for(guide in MirrorGuide.entries){
                val rabbit=guide==MirrorGuide.Rabbit
                Surface(onClick={
                    val result=runCatching{MirrorGuideRoster.proposal(guide,inventory,rabbit&&observePacks)}.getOrNull()
                    if(result==null)failure="未能生成编队，请同步队伍后再试"
                    else {failure=null;deliver(result)}
                },enabled=editable,color=C.AccentSoft,shape=MaterialTheme.shapes.medium) {
                    Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(12.dp)){
                        CruiseGlyph(if(rabbit)CruiseIcon.Compass else CruiseIcon.Crew,C.Accent,Modifier.size(22.dp))
                        Column(Modifier.weight(1f)){
                            Text(guide.title,color=C.Accent,style=MaterialTheme.typography.titleSmall)
                            Text(if(rabbit)"兔浮与空洞 · 按免费星芒选后备" else "初始人格 · 快感到手后全员守备",
                                color=C.Ink,style=MaterialTheme.typography.bodySmall)
                        }
                        Text("预览",color=C.Accent,style=MaterialTheme.typography.labelLarge)
                    }
                }
            }
            failure?.let{ Text(it,color=MaterialTheme.colorScheme.error) }
        }
    }
}
