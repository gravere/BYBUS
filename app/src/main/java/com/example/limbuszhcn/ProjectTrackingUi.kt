package com.example.limbuszhcn

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.tracking.ProjectIssue
import com.example.limbuszhcn.tracking.ProjectTrackerState
import com.example.limbuszhcn.tracking.ProjectTrackingState
import com.example.limbuszhcn.tracking.ProjectSource
import com.example.limbuszhcn.tracking.GitHubTrackerState
import com.example.limbuszhcn.tracking.ZeroGitHub
import com.example.limbuszhcn.tracking.ZeroProject
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
internal fun ZeroProjectSummary(tracking: ProjectTrackingState) {
    val state = tracking.paratranz
    Column {
        Text(tracking.source.title, color = C.Muted, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(6.dp))
        val snapshot = state.snapshot
        if (tracking.source == ProjectSource.GitHub) {
            val github = tracking.github
            github.snapshot?.let { release ->
                Text(release.tag, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
                HorizontalDivider(Modifier.padding(vertical = 12.dp), color = C.Line)
                Text("发布于 ${time(release.publishedAtMillis, full = true)}",
                    color = C.Muted, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(8.dp))
            NetworkCheckStatus(github.loading, github.issue != null, github.checkedAtMillis, github.snapshot != null, github.issue)
        } else if (snapshot != null) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(PassModel.percent(snapshot.translated,snapshot.total), style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Medium)
                Text("已翻译", color = C.Muted, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 10.dp, bottom = 5.dp))
            }
            snapshot.translatedFraction?.let { progress ->
                val animated by animateFloatAsState(progress, tween(350), label = "project progress")
                LinearProgressIndicator(progress = { animated }, modifier = Modifier.fillMaxWidth()
                    .padding(top = 12.dp).height(5.dp).clip(RoundedCornerShape(4.dp)),
                    color = C.Accent, trackColor = C.AccentSoft)
            }
            Spacer(Modifier.height(12.dp))
            Text(if (state.loading) "正在刷新…" else
                "${if (state.issue != null) "上次记录" else "同步于"} ${time(snapshot.fetchedAtMillis)}",
                color = C.Muted, style = MaterialTheme.typography.bodySmall)
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (state.loading) {
                    LauncherSpinner(Modifier.size(14.dp), color = C.Muted, strokeWidth = 1.5.dp)
                    Spacer(Modifier.width(10.dp))
                }
                Text(if (state.loading) "正在读取项目进度" else "暂时无法获取进度",
                    color = C.Muted, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f).padding(end = 12.dp))
                Text("ParaTranz", color = C.Muted, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
internal fun ProjectDetails(tracking: ProjectTrackingState, onRefresh: () -> Unit,
                           onSelectSource: (ProjectSource) -> Unit, onOpenLink: (String) -> Unit,
                           launcher:LauncherUiState?=null,onUpdate:()->Unit={},onManage:()->Unit={},onCoverage:()->Unit={}) {
    val retryAt = if (tracking.source == ProjectSource.GitHub) tracking.github.retryAtMillis
        else tracking.paratranz.retryAtMillis
    // One UI wake-up to re-enable the control; this does not schedule any network request.
    val waiting by produceState(retryAt != null && retryAt > System.currentTimeMillis(), retryAt) {
        value = retryAt != null && retryAt > System.currentTimeMillis()
        if (value) delay((retryAt!! - System.currentTimeMillis()).coerceAtLeast(0))
        value = false
    }
    val initialLoading = if (tracking.source == ProjectSource.GitHub)
        tracking.github.loading && tracking.github.snapshot == null
    else tracking.paratranz.loading && tracking.paratranz.snapshot == null
    if (initialLoading) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SourceTabs(ProjectSource.entries, tracking.source, { if(it==ProjectSource.GitHub)"GitHub" else "ParaTranz" }, "项目来源", onSelectSource)
            Text(if (tracking.source == ProjectSource.GitHub) "正在读取发布记录" else "正在读取翻译进度",
                style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = C.Accent, trackColor = C.AccentSoft)
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ZeroAssociationIcon()
            Column(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("都市零协会", style = MaterialTheme.typography.titleMedium)
            }
            ActionIconButton(Glyph.Refresh, "刷新项目状态", onRefresh, enabled = !waiting, busy = tracking.loading)
        }
        SourceTabs(ProjectSource.entries, tracking.source, { if(it==ProjectSource.GitHub)"GitHub" else "ParaTranz" }, "项目来源", onSelectSource)
        Crossfade(tracking.source, animationSpec = tween(180), label = "project source") { source ->
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (source == ProjectSource.GitHub) GitHubDetails(tracking.github, onOpenLink,launcher,onUpdate,!waiting)
                else ParaTranzDetails(tracking.paratranz, onOpenLink)
                if (launcher!=null) DetailActionSection("管理") {
                    SheetAction(Glyph.Sync,"切换汉化源",navigation=true,onClick=onManage)
                    DetailActionDivider()
                    SheetAction(Glyph.Search,"汉化覆盖明细",navigation=true,onClick=onCoverage)
                }
            }
        }
    }
}

@Composable
private fun ParaTranzDetails(state: ProjectTrackerState, onOpenLink: (String) -> Unit) {
    if (state.loading && state.snapshot == null) {
        DetailCard { Text("正在读取翻译进度", style = MaterialTheme.typography.titleSmall); LinearProgressIndicator(Modifier.fillMaxWidth()) }
        return
    }
    state.snapshot?.let { snapshot ->
        DetailCard {
            Text(PassModel.percent(snapshot.translated,snapshot.total), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Medium)
            Text("已翻译 ${snapshot.translated ?: "—"} / ${snapshot.total ?: "—"}",color=C.Accent,
                style=MaterialTheme.typography.labelMedium,modifier=Modifier.padding(top=8.dp)
                    .background(C.AccentSoft,RoundedCornerShape(20.dp)).padding(horizontal=10.dp,vertical=5.dp))
            val total=snapshot.total?:0L
            if(total>0L) Box(Modifier.padding(vertical=14.dp).fillMaxWidth().height(10.dp)
                .clip(RoundedCornerShape(5.dp)).background(C.Line)){
                listOf(snapshot.translated to .34f,snapshot.checked to .64f,snapshot.reviewed to 1f).forEach { (count,alpha) ->
                    val scale=((count?:0L).toFloat()/total).coerceIn(0f,1f)
                    val width by animateFloatAsState(scale,tween(340),label="project coverage")
                    Box(Modifier.fillMaxHeight().fillMaxWidth(width).background(C.Accent.copy(alpha)))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                ProjectMetric("总词条", snapshot.total, Modifier.weight(1f))
                ProjectMetric("已翻译", snapshot.translated, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                ProjectMetric("已校对", snapshot.checked, Modifier.weight(1f))
                ProjectMetric("已审核", snapshot.reviewed, Modifier.weight(1f))
            }
        }
        DetailRow("同步时间", time(snapshot.fetchedAtMillis, full = true))
        snapshot.modifiedAt?.let { DetailRow("词条更新", time(Instant.parse(it).toEpochMilli(), full = true)) }
    }
    if (state.issue != null || state.snapshot == null) {
        DetailCard(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(if (state.loading) "正在读取进度" else if (state.snapshot != null) "本次未能刷新" else "进度暂不可用",
                style = MaterialTheme.typography.titleSmall)
            Text(if (state.loading) "正在连接 ParaTranz。" else when (state.issue) {
                ProjectIssue.Restricted -> "暂未开放访问，可前往项目网页查看。"
                ProjectIssue.Unavailable -> "暂时无法查询，可前往项目网页查看。"
                ProjectIssue.RateLimited -> "ParaTranz 暂时限制了请求。" +
                    if (state.retryAtMillis != null && state.retryAtMillis > System.currentTimeMillis())
                        "可在 ${time(state.retryAtMillis)} 后刷新。" else "请稍后刷新。"
                ProjectIssue.InvalidData -> "暂时无法解析项目统计，请稍后再试。"
                else -> "暂时无法连接 ParaTranz，请稍后再试。"
            }, color = C.Muted, style = MaterialTheme.typography.bodyMedium)
            if (state.snapshot != null && !state.loading) {
                Text("当前显示的是上次同步记录。", color = C.Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    DetailActionSection("项目链接") {
        SheetAction(Glyph.Globe, "打开 ParaTranz", external = true) { onOpenLink(ZeroProject.URL) }
        DetailActionDivider()
        SheetAction(Glyph.BookOpen, "原文对照记录", external = true) {
            onOpenLink(ZeroProject.SNAPSHOT_URL)
        }
    }

}

@Composable
private fun GitHubDetails(state: GitHubTrackerState, onOpenLink: (String) -> Unit, launcher:LauncherUiState?, update:()->Unit, canCheck:Boolean) {
    if (state.loading && state.snapshot == null) {
        DetailCard { Text("正在读取发布记录", style = MaterialTheme.typography.titleSmall); LinearProgressIndicator(Modifier.fillMaxWidth()) }
        return
    }
    state.snapshot?.let { release ->
        DetailCard {
            val current=launcher?.sources?.selected?.isOfficial==true
            val local=launcher?.translation?.version?.takeIf{current}
            VersionRoute(PassModel.date(local),"远端",PassModel.date(release.tag),
                PassModel.sync(local,release.tag,current,state.loading,state.issue!=null))
            HorizontalDivider(color=C.Line)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                PassMetric("版本号",release.tag,Alignment.Start)
                PassMetric("通道","正式版",Alignment.CenterHorizontally)
                PassMetric("发布于",PassModel.time(release.publishedAtMillis),Alignment.End)
            }
        }
    }
    NetworkCheckStatus(state.loading, state.issue != null, state.checkedAtMillis, state.snapshot != null, state.issue)
    if (state.issue != null || state.snapshot == null) {
        DetailCard(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(if (state.loading) "正在读取发布记录" else if (state.snapshot == null) "暂时无法获取更新" else "本次未能刷新",
                style = MaterialTheme.typography.titleSmall)
            Text(if (state.loading) "正在连接零协会 GitHub。" else when (state.issue) {
                ProjectIssue.RateLimited -> "GitHub 暂时限制了请求。" +
                    if (state.retryAtMillis != null && state.retryAtMillis > System.currentTimeMillis())
                        "可在 ${time(state.retryAtMillis)} 后刷新。" else "请稍后刷新。"
                ProjectIssue.Unavailable -> "尚未获取到正式发布，可打开 GitHub 查看。"
                ProjectIssue.Restricted -> "GitHub 暂未允许本次访问，请稍后再试。"
                ProjectIssue.InvalidData -> "发布信息未通过校验，请稍后刷新。"
                else -> "暂时无法连接 GitHub，请稍后刷新。"
            }, color = C.Muted, style = MaterialTheme.typography.bodyMedium)
            if (state.snapshot != null) Text("当前显示上次同步记录。", color = C.Muted,
                style = MaterialTheme.typography.bodySmall)
        }
    }
    if (!state.loading && state.issue == ProjectIssue.Network) PartnerHelp(PartnerTip.Connection)
    val newer=(state.snapshot?.tag?.toLongOrNull() ?: 0L) > (launcher?.translation?.version?.toLongOrNull() ?: Long.MAX_VALUE)
    com.example.limbuszhcn.automation.CruiseActionPair({m->
        OutlinedButton({ onOpenLink(ZeroGitHub.RELEASES) },m){Text("前往 GitHub")}
    },{m->
        Button(update,m,enabled=canCheck && !state.loading && launcher?.busy==false){
            Text(when{launcher?.sources?.selected?.isOfficial==false->"管理汉化源";newer&&state.issue==null->"立即更新";else->"检查更新"})
        }
    })

}

@Composable
private fun ProjectMetric(label: String, count: Long?, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(count?.let { NumberFormat.getIntegerInstance(Locale.CHINA).format(it) } ?: "—",
            style = MaterialTheme.typography.titleLarge)
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            val alpha=when(label){"已翻译"->.34f;"已校对"->.64f;"已审核"->1f;else->0f}
            if (alpha>0) Box(Modifier.size(7.dp).background(C.Accent.copy(alpha),RoundedCornerShape(10.dp)))
            Text(label, color = C.Muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun time(millis: Long, full: Boolean = false): String =
    DateTimeFormatter.ofPattern(if (full) "yyyy/MM/dd HH:mm" else "MM/dd HH:mm")
        .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(millis))
