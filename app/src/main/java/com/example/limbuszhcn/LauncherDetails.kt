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
    onDesktopIcon: () -> Unit = {}, onGameOrientation: () -> Unit = {}) {
    val enabled = !state.busy
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        when (page) {
            "tools" -> {
                if (BuildConfig.CRUISE_AVAILABLE) {
                    com.example.limbuszhcn.automation.CruiseEntry()
                }
                DetailActionSection("汉化") {
                    SheetAction(Glyph.Translation, "汉化源与更新", navigation = true, onClick = onTranslation)
                    DetailActionDivider()
                    SheetAction(Glyph.Ai, "AI 翻译", navigation = true, onClick = onAi)
                    DetailActionDivider()
                    SheetAction(Glyph.Search, "汉化覆盖", navigation = true, onClick = onCoverage)
                    DetailActionDivider()
                    SheetAction(Glyph.Globe, "翻译项目", navigation = true, onClick = onProject)
                }
                DetailActionSection("游戏与账号") {
                    SheetAction(Glyph.Gamepad, "游戏更新", navigation = true, onClick = onGameStore)
                    DetailActionDivider()
                    SheetAction(Glyph.Rotate, "游戏画面", navigation = true, onClick = onGameOrientation)
                    DetailActionDivider()
                    SheetAction(Glyph.Account, "Google 账号与付款", enabled, navigation = true, onClick = onGoogleSettings)
                    DetailActionDivider()
                    SheetAction(Glyph.Battery, "后台运行", navigation = true, onClick = onSettings)
                    DetailActionDivider()
                    SheetAction(Glyph.Import, "数据迁移", navigation = true, onClick = onMigration)
                }
                if (BuildConfig.MODS_AVAILABLE) com.example.limbuszhcn.mods.ModsEntry()
                DetailActionSection("应用与维护") {
                    SheetAction(Glyph.Image, "桌面图标", navigation = true, onClick = onDesktopIcon)
                    DetailActionDivider()
                    SheetAction(Glyph.Upgrade, "应用更新", showUpdate = appUpdateAvailable, navigation = true, onClick = onAppUpdate)
                    DetailActionDivider()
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
                Text(state.message, color = C.Muted, style = MaterialTheme.typography.bodyMedium)
                DetailActionSection("操作") {
                    SheetAction(Glyph.Refresh, "重新检测", enabled, onClick = onRefresh)
                    DetailActionDivider()
                    SheetAction(Glyph.Repair, "修复", enabled, navigation = true, onClick = onRepair)
                    DetailActionDivider()
                    SheetAction(Glyph.File, "导出诊断", enabled, onClick = onExport)
                }
            }
            else -> AboutPane()
        }
    }
}

@Composable
internal fun SheetAction(icon: Glyph, title: String, enabled: Boolean = true, subtitle: String? = null,
    external: Boolean = false, navigation: Boolean = false, showUpdate: Boolean = false, destructive: Boolean = false, onClick: () -> Unit) {
    val opacity by androidx.compose.animation.core.animateFloatAsState(if (enabled) 1f else .4f,
        androidx.compose.animation.core.tween(140), label = "row enabled")
    // The containing group owns the rounded outline; the entire row owns its feedback.
    Row(Modifier.fillMaxWidth().rowPress(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { if (showUpdate) stateDescription = "有 BYBUS 新版本" }
        .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp).graphicsLayer { alpha = opacity },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (destructive) LauncherGlyph(icon, C.Error, Modifier.size(38.dp).padding(8.dp)) else IconTile(icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, color = if (destructive) C.Error else C.Ink, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f, fill = false))
                if (showUpdate) UpdateDot()
            }
            subtitle?.let { Text(it, color = C.Muted, style = MaterialTheme.typography.bodySmall) }
        }
        if (external || navigation) LauncherGlyph(if (external) Glyph.External else Glyph.Chevron, C.Muted, Modifier.size(17.dp))
    }
}

@Composable
internal fun DetailCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), color = C.Background, shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
internal fun DetailDisclosure(title: String, content: @Composable ColumnScope.() -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val angle by androidx.compose.animation.core.animateFloatAsState(if (expanded) 270f else 90f,
        androidx.compose.animation.core.tween(160), label = "disclosure direction")
    Surface(color = C.Background, shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth()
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
private fun AboutPane() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        LauncherGlyph(Glyph.Mark, C.Accent, Modifier.size(32.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(androidx.compose.ui.res.stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
        }
        Text(androidx.compose.ui.res.stringResource(R.string.app_version_name), color = C.Ink,
            style = MaterialTheme.typography.labelMedium)
    }
    GuideSection("开始使用", listOf(
        "已安装原版可直接点「启动游戏」。想单独管理版本，可到「游戏更新」创建独立副本，也可以在「数据迁移」导入完整游戏。",
        "BYBUS 准备汉化后会打开游戏。在游戏里登录、下载资源，汉化随资源加载生效。",
        "以后从 BYBUS 启动即可。需要自行具备能连接游戏、GitHub 或所用 AI 服务的网络。",
        "使用加速器时，请选择加速 BYBUS，或使用全局模式。只加速官方游戏不会覆盖 BYBUS 内的游戏连接。"))
    GuideSection("返回游戏与管理", listOf(
        "游戏运行时，点桌面 BYBUS 图标会返回游戏。",
        "想调整设置：长按桌面图标，选择「管理 BYBUS」。它打开启动器首页，方便换汉化、查看任务和更新。",
        "首页正在处理的按钮可打开当前任务。AI 翻译可暂停、继续；取消会删除本次尚未发布的译文。"))
    GuideSection("汉化与 AI 翻译", listOf(
        "「汉化源与更新」可更新零协资源、导入本地包，以及切换、改名或删除汉化包。",
        "导入后检查已下载文本，可选零协补齐、AI 补译或保持原样。零协只补空缺；「导入包设置」可恢复原包或添加更新链接。",
        "拼点只看到技能名时，检查战斗右上角的信息档位。MIN 会隐藏技能效果，MID 显示效果，MAX 还会显示关键词。",
        "「汉化覆盖」检查当前游戏语言：未覆盖是没有匹配译文，待核对是译文仍含日文或韩文。可按剧情、战斗等分类，勾选需要翻译的条目。",
        "「AI 翻译」可补充当前包，也可从零翻译。先填写服务地址、密钥和模型，再选范围、数量与提示词；费用由你的 API 服务商收取。",
        "生成的 AI 包可查看、删除或重译条目，也能检查原包更新，采用原包的新译文。汉化包或游戏文本变动后再检查覆盖。"))
    if(BuildConfig.CRUISE_AVAILABLE) {
        GuideSection("巡航入门",listOf(
            "在「任务与队伍」启用巡航，同步游戏编队或导入编队码。分享码附带任务时可以现在载入，也可以仅保存。",
            "在「队伍与策略」点「保存到队伍」，选一支队伍保存当前任务。切换队伍后点「载入任务」才会替换任务，确认后仍需手动开始。",
            "采光可分别设置战斗次数和跳过次数；镜像迷宫可选普通或困难、结束层数、轮次与每周加成。模块和补给按任务上限使用。",
            "游戏中展开悬浮窗，待命时点「开始巡航」核对队伍和消耗。点「更换或调整任务」可切换快捷任务或修改下一次任务，点「确认开始」才会执行。",
            "「卡包事件选项」支持按名称、编号、难度和楼层找卡包。保存后可继续选同包事件。点「完成」逐级返回，再保存队伍。用「导入规则」和「导出规则」单独分享选项。"))
        GuideSection("战斗与结算",listOf(
            "采光按关卡人数上限从队伍前排依次选人。排在后面的队员会保留，下次进入镜像迷宫仍能按原顺序出战。",
            "队伍已开启的战斗领航优先于任务。想让某个人格首回合没抽到三技能就守备，打开「常用打法」套用，点「换人格」可改对象。",
            "「新规则」按人格、回合、手牌和动作搭配。「高级编辑」可限制阵容、目标和状态。「内置策略与排序」按编号从小到大执行。",
            "守备计划可以按回合、楼层或饰品触发。按手牌选招前请先关闭守备计划和固定防御。",
            "E.G.O 资源不足时默认跳过本回合，也可选本场稍后补放。稳定超频可改用觉醒。允许友伤后，才可另外开启不稳定超频。",
            "「本次收益」按结算页实际发放的奖励汇总。没有对应明细时，库存变化单独标记为净增。"))
        GuideSection("巡航控制",listOf(
            "悬浮窗只在游戏内显示，可拖动、收起，点按查看任务与配置。结束一轮任务后仍可选择新的配置。隐藏悬浮窗不会关闭巡航；关闭巡航才会停止接管。",
            "手动切换游戏页面后，巡航会重新寻找任务入口。想自己操作一段时间，请先点暂停；继续时会核对进度后接管。",
            "切到后台后可继续巡航，游戏声音会静音，返回游戏恢复原声音设置。系统仍需允许 BYBUS 后台运行；退出游戏、模块不足或无法核对消费时会保留进度并提示。",
            "网络报错会自动重连；连续失败超过 10 次会暂停。未识别的消费或账号确认不会擅自提交，可在任务详情查看提示。"))
    }
    GuideSection("应用与游戏更新", listOf(
        "「游戏画面」可调整游戏方向和分辨率。分辨率支持运行中切换，也可在巡航悬浮窗中调整；后台自动降分辨率开启后，返回游戏会恢复前台档位。BYBUS 首页遵循手机的方向锁定。",
        "「应用更新」更新 BYBUS。「游戏更新」中选择「独立副本」，点「检查本体更新」可从 QooApp 和 AndroidPot 自动选择完整的 ARM64 版本。下载并校验后确认导入，也可从桌面同步或选择安装包。",
        "独立副本可以脱离桌面原版运行。重装同版或更高版本的原版后，退出游戏，切回「跟随系统」即可继续使用 BYBUS 内的数据。桌面原版的账号和下载资源仍由原版保管。",
        "独立副本保留 BYBUS 已下载的资源和已有账号。测试期间请保留桌面原版。切回跟随系统时，桌面原版版本不能更旧。"))
    GuideSection("账号、后台与翻译项目", listOf(
        "可在游戏登录页添加 Google 账号，也可从「Google 账号与付款」管理容器内账号。商店服务默认开启。",
        "切到后台容易被系统关闭时，查看「后台运行」中的系统设置入口。",
        "首页翻译项目可跟随当前汉化源，也可固定显示；都市零协会可查看 GitHub 更新和翻译进度。"))
    GuideSection("数据与维护", listOf(
        "「数据迁移」可选「完整游戏」或「仅资源」。完整 ZIP 含原版安装包与资源，在另一台设备的 BYBUS 中导入。两种包均不含账号、汉化、Mod 和任务配置。",
        "已 Root 且原版下载过资源时，可选「从原版导入（Root）」。复制需要额外空间，原版和已有文件都会保留。",
        "「桌面图标」可切换内置样式，也可用自己的图片添加桌面入口。自选图片不会替换应用列表中的原图标。",
        "汉化或安装文件异常时用「修复」，会保留账号和已下载资源。仍有问题可「导出诊断」反馈。",
        "「清除数据」会删除游戏下载资源，下次需重新下载。覆盖更新 BYBUS 会保留数据，卸载或系统清除应用数据会删除它们。"))
}

@Composable
private fun GuideSection(title: String, items: List<String>) {
    DetailSection(title) {
        Column(Modifier.padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items.forEach { Text(it, color = C.Ink, style = MaterialTheme.typography.bodyMedium) }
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
        Row(Modifier.fillMaxWidth().heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = C.Muted, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            action?.invoke()
        }
        Surface(color = C.Background, shape = RoundedCornerShape(20.dp)) {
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
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (maxWidth < 232.dp * scale) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(label, color = C.Muted, style = MaterialTheme.typography.bodySmall)
                Text(value, color = C.Ink, style = MaterialTheme.typography.bodyMedium)
            }
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
            Text(label, color = C.Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(72.dp * scale))
            Text(value, color = C.Ink, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        }
    }
}
