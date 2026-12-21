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
    openingWarning:String?=null, settlementLimit:Int=0,onLimit:((Int)->Unit)?=null) {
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
                if(onLimit!=null && CruiseSettlementConsent.available(plan)) {
                    HorizontalDivider(color=C.Line)
                    NumberOption("本次领奖最多扣除（星芒）",settlementLimit,0..CruiseSettlementConsent.MAX,true,onLimit)
                    Text(if(settlementLimit==0)"仅接受已核实的开局和观测费用。"
                        else "所有轮次合计，仅本次有效。",style=MaterialTheme.typography.bodySmall,color=C.Muted)
                }
                val review = remember(plan,openingWarning,settlementLimit) {
                    cruiseResourceReview(plan,openingWarning,settlementLimit)
                }
                if (review.isNotEmpty()) {
                    HorizontalDivider(color = C.Line)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
