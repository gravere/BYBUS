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
                            Text(if(variant==MirrorGuide.Rabbit)"兔浮 · 五层转难" else "全队 · 三层停",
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
                RuleDisclosure(CruiseIcon.Maze,"调整本轮选招","仅覆盖本轮镜牢，其他任务沿用队伍领航",expanded){expanded=!expanded}
                if(expanded) {
                    val local=plan.strategy.guideBattle?:guide.battle()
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
        val budget=if(observe)quote?:0 else 0
        BybusDialog(onDismissRequest={preview=null},title={Text(variant.title+" · 一轮预设")},
            text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                @Composable fun note(title:String,body:String) {
                    Text(title,color=C.Accent,style=MaterialTheme.typography.titleSmall)
                    Text(body,style=MaterialTheme.typography.bodyMedium)
                }
                if(rabbit){
                    note("兔浮 · 空洞","建议解析 IV。优先在左侧槽位超频，单人可透支。后续有多个敌人时或遇绝望骑士会复查，助战入场后优先安全觉醒。前九回合最多放三次。")
                    note("连放两次的准备","为超频接觉醒预留忧郁 5、傲慢 10、嫉妒 5。缺资源时选能补到缺口的奖励，前两层仍优先必得饰品。")
                    note("连续战增援","优先绕开强敌。遇到强敌连续战，或普通战有后备且敌人超过 7 名时，派队友支援。下一关重新判断。")
                    note("突刺开局 · 撕裂的弹带","起始之星、星际旅行。剩余免费点数换经费，不额外购买点数。")
                    ToggleOption("观测两件饰品",observe&&quote!=null,quote!=null){observe=it}
                    Text(when {
                        quote==null -> "暂未读到报价，本轮不观测。"
                        observe -> "盛情款待、锐利的针与线，最多消耗 $budget 星芒。"
                        else -> "不消耗观测星芒。缺少开局资源时先普通选招，有资源后补放。"
                    },style=MaterialTheme.typography.bodyMedium)
                    note("前四层普通 · 第五层困难","赌徒 → 地狱鸡 → 因情感困惑者 → 憎恶与绝望 → 2 号线。没刷到首选时，同分优先少波次、少增援的卡包。")
                    note("一层强化 · 二层起合成","留 180 经费把弹带升到 ++。优先拿三级材料，二层起合成明镜止水、蚕食残片、美感和骄慢残片。保留瓶中婴孩、银色的钥匙串和打火机补资源。")
                    note("四层留强化费","四件齐后优先把明镜止水和美感升满。钱不够时，若能补齐差额，最多卖一件未强化的一、二级残影或残响。")
                }else{
                    note("破裂开局 · 零观测","建议编队免费星芒达到 90。选起始之星、倾落的流星雨和全面的可能性，优先荆棘套索。")
                    note("拿到快感再守备","合成前按游戏胜率选招。第二层优先地狱鸡。商店凑齐两件三级、一件二级，预留 480 经费强化套索和快感。集中战遇精灵提灯直接进攻，其他单体敌人三回合掉血不足 3% 时改用两回合胜率。")
                    note("普通三层 · 提前结束","打完第三层，在第四层入口停下。要像教程一样提前结算，请关闭「保留奖励，不结算」。")
                }
                variant.warning(members)?.let{ Text(it,color=MaterialTheme.colorScheme.error) }
                Text("将替换当前任务草稿。只执行一轮，保留奖励，不用周常加成，不改游戏编队。已有探索会沿用原进度，请核对结束层。",color=C.Muted)
            }},confirmButton={TextButton({change(variant.task(budget));preview=null}){Text("载入任务")}},
            dismissButton={TextButton({preview=null}){Text("取消")}})
    }
}

@Composable internal fun MirrorGuideTeams(editable:Boolean,deliver:(AalcImportResult)->Unit) {
    var open by remember{mutableStateOf(false)}
    var failure by remember{mutableStateOf<String?>(null)}
    val inventory=LocalCruiseInventory.current
    CruisePanel {
        RuleDisclosure(CruiseIcon.Maze,"速刷建队","兔子洞 · 破裂快感",open) { open=!open }
        if(open){
            Text("先预览编队和任务，确认后再保存。已有队伍不会被直接替换。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
            for(guide in MirrorGuide.entries){
                val rabbit=guide==MirrorGuide.Rabbit
                Surface(onClick={
                    val result=runCatching{MirrorGuideRoster.proposal(guide,inventory)}.getOrNull()
                    if(result==null)failure="未能生成编队，请同步队伍后再试"
                    else {failure=null;deliver(result)}
                },enabled=editable,color=C.AccentSoft,shape=MaterialTheme.shapes.medium) {
                    Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(12.dp)){
                        CruiseGlyph(if(rabbit)CruiseIcon.Compass else CruiseIcon.Crew,C.Accent,Modifier.size(22.dp))
                        Column(Modifier.weight(1f)){
                            Text(guide.title,color=C.Accent,style=MaterialTheme.typography.titleSmall)
                            Text(if(rabbit)"兔浮与空洞 · 按已同步的免费星芒选后备" else "初始人格 · 快感到手后全员守备",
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
