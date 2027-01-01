package com.example.limbuszhcn.automation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.guideTarget
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable internal fun CruiseLastResultCard(result: CruiseLastRun) {
    val clock = remember(java.util.TimeZone.getDefault().id) { SimpleDateFormat("yyyy年M月d日 HH:mm:ss", Locale.CHINA) }
    fun time(at: Long) = if (at > 0L) clock.format(Date(at)) else "未记录"
    CruisePanel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CruiseIconTile(CruiseIcon.Rewards)
            Text("上一轮结果", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            HistoryStatus(result.status)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("总耗时", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(CruiseRoundTimes.duration(result.elapsedMs), color = C.Accent,
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ResultRow("开始时间", time(result.startedAt))
            ResultRow("结束时间", time(result.finishedAt))
        }
        if (result.battles.isNotEmpty()) Text(
            result.battles.joinToString("　") { (job, n) -> "$job $n" },
            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium
        )
        if (result.laps.isNotEmpty()) RoundDurations(result.laps)
        else if (result.battles.isNotEmpty()) Text("这轮未记录分段用时", style = MaterialTheme.typography.bodyMedium, color = C.Muted)
        Column(Modifier.fillMaxWidth().background(C.AccentSoft, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("实际消耗", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (result.spent.isEmpty()) Text("这轮没有留下消耗记录", style = MaterialTheme.typography.bodyMedium, color = C.Muted)
            result.spent.forEach { (name, amount) -> ResultRow(name, amount) }
        }
        if (result.gains.isNotEmpty()) {
            Text("本次收益", Modifier.guideTarget("本次收益"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            result.gains.forEach { (name, amount) -> ResultRow(name, amount) }
        }
    }
}

@Composable private fun ResultRow(name: String, amount: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = C.Muted)
        Text(amount, style = MaterialTheme.typography.titleSmall, color = C.Accent, fontWeight = FontWeight.SemiBold)
    }
}

@Composable private fun RoundDurations(laps: List<CruiseRoundTimes.Lap>) {
    var visible by remember { mutableIntStateOf(3) }
    Column(Modifier.fillMaxWidth().background(C.Background.copy(alpha=.68f),RoundedCornerShape(14.dp))
        .padding(horizontal=14.dp,vertical=12.dp), verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(if (laps.any { it.wall }) "每轮耗时 · 旧记录含暂停" else "每轮耗时",
            style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold)
        for (lap in laps.takeLast(visible)) ResultRow(lap.label, CruiseRoundTimes.duration(lap.ms))
        if (laps.size > 3) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            if (visible < laps.size) TextButton({ visible = minOf(visible+12, laps.size) }) {
                Text("更早记录（剩余 ${laps.size-visible}）")
            }
            if (visible > 3) TextButton({ visible=3 }) { Text("收起") }
        }
    }
}

@Composable internal fun CruiseHistoryCard(page: CruiseHistory.Page) {
    val entries = page.today
    var limit by remember {mutableIntStateOf(6)}
    var now by remember {mutableLongStateOf(System.currentTimeMillis())}
    val clock=remember{SimpleDateFormat("HH:mm",Locale.CHINA)}
    val runs=remember(entries){CruiseHistory.runs(entries)}
    LaunchedEffect(entries) {while(entries.any{it.timed}){now=System.currentTimeMillis();kotlinx.coroutines.delay(1000)}}
    CruisePanel {
        SectionTitle(CruiseIcon.Plans,"今日任务")
        if(runs.isEmpty())Text("今天还没有运行任务",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
        runs.take(limit).forEachIndexed {index,run->
            if(index>0)HorizontalDivider(Modifier.padding(vertical=6.dp),color=C.Line.copy(alpha=.45f))
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Text("任务 ${run.number.toString().padStart(2,'0')}",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
                    HistoryStatus(run.state)
                }
                val time=run.steps.minOf{it.startedAt.takeIf{t->t>0}?:it.at}
                val elapsed=run.elapsed(now)
                val seconds=(elapsed/1000).coerceAtLeast(0)
                val duration=if(elapsed<0)"—" else if(seconds>=3600)"${seconds/3600}小时 ${seconds/60%60}分" else "${seconds/60}分 ${seconds%60}秒"
                Text("${clock.format(Date(time))} 开始 · 总用时 $duration",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                if (page.laps.isNotEmpty() && run.steps.first().key.substringBeforeLast(':') == page.liveId)
                    RoundDurations(page.laps)
                Column(Modifier.fillMaxWidth().background(C.Background.copy(alpha=.65f),RoundedCornerShape(16.dp)).padding(horizontal=14.dp,vertical=4.dp)) {
                    run.steps.forEachIndexed {stepIndex,entry->
                        if(stepIndex>0)HorizontalDivider(color=C.Line.copy(alpha=.3f))
                        Column(Modifier.fillMaxWidth().padding(vertical=12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                val icon=when(entry.status){"success"->CruiseIcon.Check;"paused"->CruiseIcon.Pause;"failed","stopped"->CruiseIcon.End;"pending"->CruiseIcon.Plans;else->CruiseIcon.Signal}
                                CruiseGlyph(icon,if(entry.status=="failed")C.Error else if(entry.status=="pending")C.Muted else C.Accent,Modifier.size(19.dp))
                                Text(entry.title,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.Medium)
                                Text(when {entry.status=="pending"->"待执行";entry.target==0->"已完成 ${entry.completed} 轮";entry.status=="paused"->"暂停";entry.status=="failed"->"失败"
                                    entry.status=="stopped"->"已结束";entry.status=="success"&&entry.title=="制作模块"->"完成"
                                    entry.target>1->"${entry.completed} / ${entry.target}";entry.status=="success"->"完成";else->"进行中"},
                                    style=MaterialTheme.typography.labelLarge,color=if(entry.status=="failed")C.Error else C.Muted)
                            }
                            if(entry.reason.isNotBlank())Text(entry.reason,Modifier.padding(start=29.dp),style=MaterialTheme.typography.bodyMedium,color=if(entry.status=="failed")C.Error else C.Muted)
                        }
                    }
                }
            }
        }
        if(runs.size>limit)TextButton({limit+=6},Modifier.fillMaxWidth()){Text("查看更多")}
    }
}

@Composable private fun HistoryStatus(status:String) {
    val color=when(status){"failed"->C.Error;"done","running","waiting","recovering"->C.Accent;else->C.Muted}
    val label=when(status){"done"->"已完成";"failed"->"失败";"paused"->"已暂停";"ended"->"已结束";"waiting"->"准备中";else->"进行中"}
    Text(label,Modifier.background(color.copy(alpha=.09f),RoundedCornerShape(8.dp)).padding(horizontal=10.dp,vertical=6.dp),style=MaterialTheme.typography.labelLarge,color=color)
}
