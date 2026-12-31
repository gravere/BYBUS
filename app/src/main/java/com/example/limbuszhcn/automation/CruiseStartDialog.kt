package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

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
    inventory: JSONObject?, dismiss: () -> Unit, start: (Boolean) -> Unit,
    openingWarning:String?=null, settlementLimit:Int=0,onLimit:((Int)->Unit)?=null,replacesSolo:Boolean=false,editTasks:(()->Unit)?=null,
    gameOnly:(()->Unit)?=null) {
    var exit by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    BybusDialog(guide="start", onDismissRequest = dismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CruiseIconTile(CruiseIcon.Compass)
                Text("核对巡航任务",Modifier.guideTarget("核对巡航任务"), style = MaterialTheme.typography.titleMedium)
            }
        }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if(gameOnly!=null) OutlinedButton(gameOnly, Modifier.fillMaxWidth().heightIn(min=48.dp),
                    shape=RoundedCornerShape(14.dp)) { Text("只进游戏，本次不巡航") }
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
                if(plan.isBattleOnly()) {
                Text("请手动进入关卡，BYBUS 只负责选招。要自动进关，请先设置采光或镜像迷宫。",
                    style=MaterialTheme.typography.bodyMedium,color=C.Ink)
                if(editTasks!=null)OutlinedButton(editTasks,Modifier.fillMaxWidth().heightIn(min=48.dp)){
                    Text("选择队伍与任务")
                }
            }
            if(replacesSolo)Text("确认后将结束独立领航，按这支队伍的规则巡航。",color=C.Accent)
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
                Surface(shape=RoundedCornerShape(16.dp),color=C.Panel) {
                    Column(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=8.dp)) {
                        ToggleOption("完成后关闭 BYBUS",exit,true){exit=it}
                        Text("仅本次生效。全部任务完成并统计收益后，退出游戏和启动器。",style=MaterialTheme.typography.bodySmall,color=C.Muted)
                    }
                }
                if(onLimit!=null && CruiseSettlementConsent.available(plan)) {
                    HorizontalDivider(color=C.Line)
                    NumberOption("本次领奖最多扣除（星芒）",settlementLimit,0..CruiseSettlementConsent.MAX,true,onLimit)
                    Text(CruiseSettlementConsent.reviewHint(plan,settlementLimit),
                        style=MaterialTheme.typography.bodySmall,color=C.Muted)
                }
                val review = remember(plan,openingWarning,settlementLimit) {
                    cruiseResourceReview(plan,openingWarning,settlementLimit)
                }
                if (review.isNotEmpty()) {
                    HorizontalDivider(color = C.Line)
                    Column(Modifier.guideTarget("资源预算"),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        review.forEach { line ->
                            if(line.value!=null)ResourceRow(line.label,line.value,line.warning)
                            else Text(line.label,style=MaterialTheme.typography.bodySmall,
                                color=if(line.warning)C.Error else C.Muted)
                        }
                    }
                }
                profile?.let {
                    val missing = CruiseInventory.missing(CruiseTeams.resolve(it), inventory)
                    if (missing.isNotEmpty()) Text("${missing.size} 个人格未拥有，游戏内将用初始人格替代。保存的队伍不变。",
                        style = MaterialTheme.typography.bodyMedium, color = C.Error)
                }
            }
        }, confirmButton = {
            Button({start(exit)}, Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp)) { Text("确认开始",Modifier.guideTarget("确认开始")) }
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
