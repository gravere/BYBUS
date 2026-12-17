package com.example.limbuszhcn

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.example.limbuszhcn.ui.theme.LauncherColors as C

internal enum class ConfirmedOperation(val title: String, val message: String, val action: String,
                                      val destructive: Boolean = false) {
    Repair("开始修复？", "将关闭游戏，重新同步安装文件并重建汉化。账号和已下载的游戏资源会保留。", "开始修复"),
    Translation("校验汉化资源？", "将关闭游戏并校验当前汉化源；在线来源会同时检查更新。账号和游戏资源会保留。", "继续"),
    ClearResources("清除游戏资源？", "将关闭游戏并删除 BYBUS 内下载的游戏资源与缓存。此操作无法撤销，下次进入游戏需要重新下载。账号、Google 服务和系统原版游戏会保留。", "确认清除", true),
    Migrate("导入旧版数据？", "将关闭容器内的游戏与服务，用旧版数据替换新版的同名数据和账号配置。旧版中的数据会保留。", "确认迁移", true),
    ImportResources("导入游戏资源？", "将关闭容器内的游戏与服务，校验并导入所选资源包。已有文件和账号会保留。", "确认导入"),
    ImportRootResources("从原版导入资源？", "将申请 Root 权限，关闭原版和容器内游戏，复制原版已下载的资源。需要额外存储空间；原版文件、BYBUS 已有资源和账号均会保留。", "授权并导入"),
    ImportGame("导入完整游戏？", "关闭游戏并启用独立副本。校验原版程序和资源，只补充本机缺少的资源，保留已有账号与桌面原版。请预留足够空间。", "确认导入"),
    ExportGame("保存完整游戏？", "关闭游戏，把原版安装包、分包和已下载的资源放入同一份 ZIP，不包含账号、汉化、Mod 或任务设置。请仅用于个人备份。", "选择保存位置"),
    ExportResources("迁出游戏资源？", "选好保存位置后，将关闭游戏并生成资源 ZIP。本机数据会保留；迁出包不包含账号、汉化源或应用设置。", "选择保存位置")
}

@Composable
internal fun OperationConfirmation(operation: ConfirmedOperation, enabled: Boolean,
                                   onDismiss: () -> Unit, onConfirm: () -> Unit) {
    BybusDialog(onDismissRequest = onDismiss, shape = RoundedCornerShape(24.dp), containerColor = C.Panel,
        title = { Text(operation.title) }, text = { Text(operation.message) },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = enabled,
                colors = ButtonDefaults.textButtonColors(contentColor = if (operation.destructive) C.Error else C.Accent)) {
                Text(operation.action)
            }
        }, dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
