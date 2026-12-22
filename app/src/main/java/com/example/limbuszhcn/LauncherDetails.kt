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
    if (BuildConfig.CRUISE_AVAILABLE) AutomationGuide()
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
private fun AutomationGuide() {
    DetailSection("巡航和领航怎么选") {
        Column(Modifier.padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GuideFeature(Glyph.Cruise, "巡航", "从选关、编队到战后奖励，按任务连续执行。想刷采光或跑镜牢，从这里开始。")
            HorizontalDivider(color = C.Line)
            GuideFeature(Glyph.Gamepad, "领航", "负责战斗选招。单独开启时会在战后待命，手动进入下一场就能接着用。随巡航开启时只接管任务内的战斗。")
        }
    }
    GuideSteps("第一次巡航 · 以采光为例",
        "选队伍" to "进入「任务与队伍」启用巡航，在「队伍与策略」同步游戏编队，或从「发现队伍」导入。核对人格、E.G.O 和出战顺序。",
        "设一次任务" to "选择要打的采光和关卡。首次可设战斗 1 次、跳过 0 次，先关闭不需要的补给。按关卡人数上限从前往后出战，完整队伍仍会保留。",
        "核对消耗" to "点「开始巡航」，确认队伍、次数和模块用量，再点「确认开始」。游戏里也能从待命的悬浮窗开始。",
        "留作下次使用" to "在「队伍与策略」点「保存到队伍」。切换队伍后，点「载入任务」才会替换当前任务。导入时只保存的任务也可以这样载入。")
    GuideSteps("镜像迷宫 · 路线、商店与结算",
        "定目标" to "选难度、结束层数和轮次。保留已有探索时，先核对当前层数和队伍。星光替补轮换只在新开镜牢时更换未出战队员。",
        "选卡包和事件" to "逐层排好候选卡包，设置刷新次数和没有候选时的通用顺序。在「卡包事件选项」按名称或楼层找事件，保存选项后点「完成」返回并保存队伍。",
        "分配资源" to "开局和途中分别设饰品优先级。分层商店可逐层安排购买、出售、强化和合成。不想花星芒时，检查饰品观测、卡包观测和合成加成。",
        "检查结算" to "开始前看清领取方式、模块上限和每周加成。「本次收益」汇总结算页已发放的奖励，库存变化会另标为净增。")
    GuideSteps("领航 · 全局和本队的区别",
        "只接管战斗" to "在游戏里展开悬浮窗，点「领航」。只需自动选招时，不必启动整套巡航任务。要自行连线，先关闭领航并暂停正在接管的巡航。",
        "单独开领航" to "在「战斗策略」编辑全局规则。没有巡航任务时，点悬浮窗「领航」就用这套规则，不带上次队伍的固定守备和指定 E.G.O。",
        "用导入的打法" to "编队码带有领航规则时，巡航默认用它。进入「编辑队伍 → 战斗策略」，可在「导入规则」和「跟随全局」间切换。改过的版本显示为「本队自定」，点「恢复导入规则」可还原。",
        "只改一队" to "选「本队微调」，改过的内置策略、守备计划和楼层会单独保留，自定义规则按列表保存。选「独立配置」后，全局改动不会影响本队。",
        "按楼层切换" to "在需要调整的楼层单独设打法，带点的楼层已单独配置。固定防御和指定 E.G.O 仍读取本队设置。")
    GuideSteps("领航实战 · 缺牌守备与首战五回合",
        "第一回合没三技能就守备" to "先切到「智能选招」，检查固定防御是否已关闭。在「常用打法」套用缺牌守备，点「换人格」指定队员，再核对回合和缺少的技能。",
        "按条件选技能" to "点「新规则」，先选人格和触发条件，再选动作。需要限定目标或状态时进「高级编辑」。把更具体的规则排在前面，指定技能不在手牌时会继续判断。",
        "只在第一场守备" to "在「守备计划」选「回合守备」，选全队或指定人格，打开「仅镜像迷宫首战」，点「设为首战前 5 回合」。商店和非战斗事件不算首战。",
        "避免规则冲突" to "启用守备计划后，不再执行下方选招规则，计划外按游戏默认方式选招。需要恢复按手牌判断时，切回「智能选招」。")
    GuideSteps("指定 E.G.O · 释放与资源不足",
        "设释放条件" to "选已装备该 E.G.O 的人格、招式、使用回合和适用关卡。守备回合不会释放，检查队伍里有没有重叠的固定防御。",
        "设备用动作" to "资源不足可选「跳过本回合」或「资源足够后补放」。补放只在本场生效，可以超过截止回合。稳定超频还可改用觉醒。",
        "检查风险" to "不稳定超频可能让资源变成负数。「仅单人」会核对助战和友军。允许多人还需打开友伤风险选项。跳过理智检查仍要满足游戏的释放条件。")
    GuideSteps("暂停、后台运行与排查",
        "临时接手" to "展开悬浮窗点暂停，手动操作完再点继续。收起悬浮窗不会暂停任务。任务结束后可点「更换或调整任务」设置下一次巡航。",
        "切到后台" to "先开始任务，再切出游戏。到「后台运行」看巡航状态和电池限制。不要划掉最近任务。开启后台降分辨率后，回游戏会恢复前台档位。",
        "遇到暂停" to "先看任务详情。确认网络和模块余量，处理需要本人决定的账号或消费提示，再点继续。若重复停在同一处，到「导出诊断」保留现场。")
}

@Composable
private fun GuideFeature(icon: Glyph, title: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(shape = RoundedCornerShape(12.dp), color = C.AccentSoft) {
            LauncherGlyph(icon, C.OnAccentSoft, Modifier.padding(9.dp).size(20.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = C.Ink, style = MaterialTheme.typography.titleSmall)
            Text(text, color = C.Muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun GuideSteps(title: String, vararg steps: Pair<String, String>) {
    DetailDisclosure(title) {
        steps.forEachIndexed { index, (action, text) ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(shape = androidx.compose.foundation.shape.CircleShape, color = C.AccentSoft) {
                    Box(Modifier.sizeIn(minWidth = 24.dp, minHeight = 24.dp), contentAlignment = Alignment.Center) {
                        Text((index + 1).toString(), color = C.OnAccentSoft, style = MaterialTheme.typography.labelMedium)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(action, color = C.Ink, style = MaterialTheme.typography.titleSmall)
                    Text(text, color = C.Muted, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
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
