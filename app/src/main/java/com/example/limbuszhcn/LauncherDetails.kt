package com.example.limbuszhcn

import com.example.limbuszhcn.ui.theme.rowPress
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable
internal fun LauncherDetails(page: String, state: LauncherUiState,
    appUpdateAvailable: Boolean = false,
    onGameStore: () -> Unit,
    onAppUpdate: () -> Unit, onTranslation: () -> Unit,
    onExport: () -> Unit, onSettings: () -> Unit,
    onMigration: () -> Unit, onRepair: () -> Unit, onClearData: () -> Unit,
    onGoogleSettings: () -> Unit,
    onRefresh: () -> Unit, onAbout: () -> Unit, onAi: () -> Unit = {}, onCoverage: () -> Unit = {}, onProject: () -> Unit = {},
    onDesktopIcon: () -> Unit = {}, onGameOrientation: () -> Unit = {}, onSection: (String) -> Unit = {}, onLink: (String) -> Unit = {}) {
    val enabled = !state.busy
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        when (page) {
            "tools" -> {
                DetailActionSection("核心功能") {
                    if (BuildConfig.CRUISE_AVAILABLE) {
                        com.example.limbuszhcn.automation.CruiseEntryRow("巡航与领航")
                        DetailActionDivider()
                    }
                    SheetAction(Glyph.Translation, "汉化中心", navigation = true, onClick = onTranslation)
                }
                DetailActionSection("BYBUS 社区") {
                    SheetAction(Glyph.Community,"社区消息",navigation=true){onSection("community")}
                    DetailActionDivider()
                    SheetAction(Glyph.Account,"BYBUS 账号",navigation=true){onSection("portal")}
                    DetailActionDivider()
                    SheetAction(Glyph.Edit,"问题反馈",navigation=true){onSection("feedback")}
                }
                DetailActionSection("游戏与账号") {
                    SheetAction(Glyph.Gamepad, "游戏更新与副本", navigation = true, onClick = onGameStore)
                    DetailActionDivider()
                    SheetAction(Glyph.Rotate, "画面与性能", navigation = true, onClick = onGameOrientation)
                    DetailActionDivider()
                    SheetAction(Glyph.Account, "账号与后台", navigation = true) { onSection("accounts") }
                }
                DetailActionSection("扩展与维护") {
                    if (BuildConfig.MODS_AVAILABLE) {
                        SheetAction(Glyph.Apps, "Mod 与音乐", navigation = true) { onSection("mods") }
                        DetailActionDivider()
                    }
                    SheetAction(Glyph.Image, "桌面图标", navigation = true, onClick = onDesktopIcon)
                    DetailActionDivider()
                    SheetAction(Glyph.Repair, "维护与关于", showUpdate = appUpdateAvailable, navigation = true) { onSection("maintenance") }
                }
            }
            "accounts" -> DetailActionSection("账号与权限") {
                SheetAction(Glyph.Team,"切换游戏账号",enabled,subtitle=state.accounts?.let {account->
                    account.all.firstOrNull {it.id==account.active}?.let {"当前 · "+it.name}
                },navigation=true){onSection("game-accounts")}
                DetailActionDivider()
                SheetAction(Glyph.Account, "Google 账号与付款", enabled, navigation = true, onClick = onGoogleSettings)
                DetailActionDivider()
                SheetAction(Glyph.Battery, "后台运行", navigation = true, onClick = onSettings)
            }
            "maintenance" -> {
                DetailActionSection("应用") {
                    SheetAction(Glyph.Upgrade, "应用更新", showUpdate = appUpdateAvailable, navigation = true, onClick = onAppUpdate)
                    DetailActionDivider()
                    SheetAction(Glyph.Import, "数据迁移", enabled, navigation = true, onClick = onMigration)
                }
                DetailActionSection("维护") {
                    SheetAction(Glyph.Repair, "修复", navigation = true, onClick = onRepair)
                    DetailActionDivider()
                    SheetAction(Glyph.Delete, "清除数据", navigation = true, onClick = onClearData)
                    DetailActionDivider()
                    SheetAction(Glyph.File, "导出诊断", enabled, onClick = onExport)
                    DetailActionDivider()
                    SheetAction(Glyph.Info, "使用说明与版本", navigation = true, onClick = onAbout)
                }
            }
            "status" -> RuntimeStatusPane(state, onGameStore, onTranslation, onRefresh)
            "error" -> {
                Text(state.message, modifier=Modifier.guideTarget("错误详情"), color = C.Muted, style = MaterialTheme.typography.bodyMedium)
                if (state.failed && state.networkFailure) PartnerHelp(PartnerTip.Connection)
                DetailActionSection("操作") {
                    SheetAction(Glyph.Refresh, "重新检测", enabled, onClick = onRefresh)
                    DetailActionDivider()
                    SheetAction(Glyph.Repair, "修复", enabled, navigation = true, onClick = onRepair)
                    DetailActionDivider()
                    SheetAction(Glyph.File, "导出诊断", enabled, onClick = onExport)
                }
            }
            else -> UseManual(onLink)
        }
    }
}

@Composable
internal fun SheetAction(icon: Glyph, title: String, enabled: Boolean = true, subtitle: String? = null,
    external: Boolean = false, navigation: Boolean = false, showUpdate: Boolean = false, destructive: Boolean = false, onClick: () -> Unit) {
    val opacity by androidx.compose.animation.core.animateFloatAsState(if (enabled) 1f else .4f,
        androidx.compose.animation.core.tween(140), label = "row enabled")
    // The containing group owns the rounded outline; the entire row owns its feedback.
    Row(Modifier.fillMaxWidth().guideTarget(title).rowPress(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { if (showUpdate) stateDescription = "有 BYBUS 新版本" }
        .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp).graphicsLayer { alpha = opacity },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (destructive) LauncherGlyph(icon, C.Error, Modifier.size(38.dp).padding(8.dp)) else IconTile(icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ControlText(title, color = if (destructive) C.Error else C.Ink, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f, fill = false))
                if (showUpdate) UpdateDot()
            }
            subtitle?.let { Text(it, color = C.Muted, style = MaterialTheme.typography.bodyMedium) }
        }
        if (external || navigation) LauncherGlyph(if (external) Glyph.External else Glyph.Chevron, C.Muted, Modifier.size(17.dp))
    }
}

@Composable
internal fun DetailCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    WorkspaceSheet(modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
internal fun DetailDisclosure(title: String, content: @Composable ColumnScope.() -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val angle by androidx.compose.animation.core.animateFloatAsState(if (expanded) 270f else 90f,
        androidx.compose.animation.core.tween(160), label = "disclosure direction")
    WorkspaceSheet {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().guideTarget(title)
                .rowPress(role = Role.Button) { expanded = !expanded }
                .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
                .heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                LauncherGlyph(Glyph.Chevron, C.Muted, Modifier.size(16.dp).rotate(angle))
            }
            ExpandableDetails(expanded, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
            }
        }
    }
}

@Composable
internal fun UpdateDot(modifier: Modifier = Modifier) {
    Box(modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(C.Error))
}

@Composable
internal fun DetailSection(title: String, action: (@Composable () -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp), content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WorkspaceLabel(title,action)
        WorkspaceSheet {
            Column(Modifier.fillMaxWidth().padding(contentPadding), content = content)
        }
    }
}

/** Navigation/action groups keep feedback edge-to-edge and inset only their content. */
@Composable
internal fun DetailActionSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    DetailSection(title, contentPadding = PaddingValues(0.dp), content = content)
}

@Composable
internal fun DetailActionDivider() {
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = C.Line)
}

@Composable
internal fun DetailRow(label: String, value: String, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth().guideTarget(label)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (maxWidth < 232.dp * scale) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(label, color = C.Muted, style = MaterialTheme.typography.bodyMedium)
                Text(value, color = C.Ink, style = MaterialTheme.typography.bodyMedium)
            }
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
            Text(label, color = C.Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(72.dp * scale))
            Text(value, color = C.Ink, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        }
    }
}
