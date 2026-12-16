package com.example.limbuszhcn.automation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.BybusDialog
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import org.json.JSONObject

/** A review of the frozen next run. Resource consent stays visible and explicit. */
@Composable internal fun CruiseStartDialog(plan: CruisePlanSettings, profile: AutomationProfile?,
    inventory: JSONObject?, dismiss: () -> Unit, start: () -> Unit,
    openingWarning:String?=null, settlementLimit:Int=0) {
    BybusDialog(onDismissRequest = dismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CruiseIconTile(CruiseIcon.Compass)
                Text("开始巡航", style = MaterialTheme.typography.titleMedium)
            }
        }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                profile?.let {
                    Surface(color = C.AccentSoft, shape = RoundedCornerShape(16.dp)) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CruiseGlyph(CruiseIcon.Crew)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(it.displayName, style = MaterialTheme.typography.titleSmall, color = C.OnAccentSoft)
                            }
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    plan.plan().steps.forEach { step ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CruiseGlyph(when (step.job) {
                                AutomationJob.Mirror -> CruiseIcon.Maze
                                AutomationJob.Experience, AutomationJob.Thread -> CruiseIcon.Daily
                                AutomationJob.RefillEnergy, AutomationJob.MakeModules -> CruiseIcon.Energy
                                AutomationJob.Battle -> CruiseIcon.Start
                                else -> CruiseIcon.Rewards
                            }, modifier = Modifier.padding(top = 2.dp).size(20.dp))
                            Text(step.cruiseSummary(), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = C.Ink)
                        }
                    }
                }
                if (plan.refill || plan.boxes || plan.daily || plan.mirror) {
                    HorizontalDivider(color = C.Line)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (plan.refill) {
                            ResourceRow("狂气上限", "${plan.lunacyLimit}", warning = true)
                            ResourceRow("今日兑换上限", "${plan.refillTarget} 次")
                        }
                        if(plan.boxes)ResourceRow("启动时使用盒子","${plan.boxCount} 个",true)
                        if (plan.daily || plan.mirror) ResourceRow(if(plan.automaticModules)"预计消耗模块" else "模块使用上限",
                            if (plan.unlimitedMirror() && plan.automaticModules) "补给不足即停" else if(plan.automaticModules)"最多 ${plan.moduleBudget()} 个" else "${plan.moduleBudget()} 个")
                        if(plan.mirror&&!plan.saveRewards) {
                            val supply=plan.mirrorSupply
                            if(supply.boxes)ResourceRow("循环补给 · 盒子",if(supply.boxLimit==0)"不限" else "最多 ${supply.boxLimit} 个",true)
                            if(supply.lunacy)ResourceRow("循环补给 · 狂气",if(supply.refillLimit==0)"不限次数" else "最多 ${supply.refillLimit} 次",true)
                        }
                        if(plan.mirror) {
                            val picks=plan.strategy.picks
                            if(picks.packBudget>0)ResourceRow(if(picks.line2Only)"第五层补选 2 号线" else "卡包观测",
                                if(picks.packPerFloor>0)"每层 ≤ ${picks.packPerFloor} · 每局 ≤ ${picks.packBudget} 星芒"
                                else "最多 ${picks.packBudget} 星芒",true)
                            if(picks.restartLimit>0) {
                                ResourceRow("重试仍失败","不领奖，最多重开 ${picks.restartLimit} 次",true)
                                Text("重开会放弃本局奖励。饰品和主题观测额度按新局重新计算。",style=MaterialTheme.typography.bodyMedium)
                            }
                        }
                        if(plan.mirror)plan.strategy.guide?.let{guide->
                            ResourceRow("镜牢专用策略",guide.title)
                            if(guide==MirrorGuide.Rabbit)ResourceRow("连续战",if(plan.strategy.rabbitReserve)"后备增援" else "仅兔浮")
                            if(plan.strategy.observedGifts.isNotEmpty())
                                ResourceRow("每轮饰品观测","最多 ${plan.strategy.observationBudget} 星芒",true)
                            if((plan.strategy.guideBattle?:guide.battle()).hasSoloUnstable())
                                Text("仅单人允许不稳定超频，可能透支罪孽资源。",color=C.Muted,style=MaterialTheme.typography.bodySmall)
                        }
                        if (plan.mirror) ResourceRow("镜像迷宫奖励", if (plan.saveRewards)
                            if(plan.endFloor%5!=0)"保留探索，不结算" else "保留，不结算"
                            else if(plan.endFloor%5!=0)"第 ${plan.endFloor} 层后提前结算" else "通关后领取")
                        if (plan.mirror&&!plan.strategy.manualStartBuffs) {
                            val spend=plan.strategy.spendStartStarlight
                            ResourceRow("开局星芒补差",if(spend)"消耗库存星芒（仅补差额）" else "不消耗库存星芒",spend)
                            if(!spend)Text(openingWarning ?: "按本局编队的免费星芒选恩惠。若点数不够，BYBUS 会在开局提醒，不扣库存。",
                                style=MaterialTheme.typography.bodySmall,color=if(openingWarning==null)C.Muted else C.Error)
                        }
                        if(settlementLimit>0 && plan.mirror && (!plan.saveRewards || plan.existingMirror==ExistingMirrorAction.Claim))
                            ResourceRow("本次领奖", "最多扣 $settlementLimit 星芒",true)
                        if (plan.mirror) ResourceRow("已有探索",plan.existingMirror.title,plan.existingMirror==ExistingMirrorAction.Discard)
                        if (plan.mirror && !plan.saveRewards) ResourceRow("每周加成",
                            if (plan.weeklyBonus == 0) "不使用" else "每轮 ${plan.weeklyBonus} 次")
                    }
                }
                profile?.let {
                    val missing = CruiseInventory.missing(CruiseTeams.resolve(it), inventory)
                    if (missing.isNotEmpty()) Text("${missing.size} 个人格未拥有，游戏内将用初始人格替代。保存的队伍不变。",
                        style = MaterialTheme.typography.bodyMedium, color = C.Error)
                }
            }
        }, confirmButton = {
            Button(start, Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp)) { Text("开始巡航") }
        }, dismissButton = {
            TextButton(dismiss, Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp)) { Text("取消") }
        })
}

@Composable private fun ResourceRow(label: String, value: String, warning: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = C.Muted)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
            color = if (warning) C.Error else C.Ink, textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}
