package com.example.limbuszhcn

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.example.limbuszhcn.tracking.ProjectIssue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun NetworkCheckStatus(checking: Boolean, failed: Boolean, checkedAt: Long, hasPrevious: Boolean,
                                issue: ProjectIssue? = null) {
    val text = when {
        checking -> "正在连接 GitHub"
        failed -> {
            val status = when (issue) {
                ProjectIssue.InvalidData -> "发布信息校验失败"
                ProjectIssue.RateLimited -> "请求受限"
                ProjectIssue.Restricted -> "访问受限"
                ProjectIssue.Unavailable -> "发布信息暂不可用"
                else -> "连接失败"
            }
            if (hasPrevious) "$status · 显示上次结果" else "$status · 请重试"
        }
        checkedAt > 0 -> "已连接 GitHub · " + DateTimeFormatter.ofPattern("HH:mm:ss")
            .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(checkedAt)) + " 已检查"
        hasPrevious -> "上次结果 · 等待联网检查"
        else -> "尚未检查"
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        val color = if (failed) MaterialTheme.colorScheme.error else if (checkedAt > 0) C.Accent else C.Muted
        if (checking) LauncherSpinner(Modifier.size(10.dp), color = C.Muted, strokeWidth = 1.dp)
        else Box(Modifier.size(5.dp).background(color, CircleShape))
        Text(text, color = C.Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
    }
}
