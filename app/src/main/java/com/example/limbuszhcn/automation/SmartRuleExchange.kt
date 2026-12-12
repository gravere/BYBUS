package com.example.limbuszhcn.automation

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.BybusDialog
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable internal fun SmartRuleExchange(draft: SmartPolicy, applyRules: (SmartPolicy) -> Unit) {
    var importing by remember { mutableStateOf<Boolean?>(null) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f)) { CruiseDialogChoice("导入规则", CruiseIcon.Import) { importing = true } }
        Box(Modifier.weight(1f)) { CruiseDialogChoice("导出规则", CruiseIcon.Export) { importing = false } }
    }
    when (importing) {
        null -> Unit
        true -> ImportRuleDialog(draft, { importing = null }) {
            applyRules(it)
            importing = null
        }
        false -> ExportRuleDialog(draft) { importing = null }
    }
}

@Composable private fun RuleSummary(policy: SmartPolicy) {
    val rules = policy.rules
    val personal = rules.count { it.family == SmartFamily.Personal }
    val tuned = rules.count { it.family != SmartFamily.Personal && it !in standardRules }
    Text("共 ${rules.size} 条 · 启用 ${rules.count { it.enabled }} 条", style = MaterialTheme.typography.titleSmall)
    Text("自定义 $personal 条 · 微调 $tuned 条", color = C.Muted)
}

@Composable private fun ExportRuleDialog(policy: SmartPolicy, dismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val code = remember(policy) { runCatching { SmartRuleShare.export(policy) }.getOrNull() }
    var error by remember { mutableStateOf<String?>(null) }
    var writing by remember { mutableStateOf(false) }
    fun success(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        dismiss()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null && code != null) scope.launch {
            writing = true
            runCatching { withContext(Dispatchers.IO) {
                requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(code.toByteArray()) }
            } }.onSuccess { success("领航规则已保存") }.onFailure { error = "文件写入失败，请重新选择位置" }
            writing = false
        }
    }
    BybusDialog(onDismissRequest = { if (!writing) dismiss() }, title = { Text("导出领航规则") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            RuleSummary(policy)
            Text("包含规则顺序、条件和各项开关。队伍和任务设置留在本机。", color = C.Muted)
            if (code == null) Text("无法生成规则码，请检查规则。", color = C.Error)
            error?.let { Text(it, color = C.Error) }
            CruiseDialogChoice("复制规则码", CruiseIcon.Export, code != null && !writing, primary = true) {
                runCatching {
                    val clipboard = requireNotNull(context.getSystemService(ClipboardManager::class.java))
                    clipboard.setPrimaryClip(ClipData.newPlainText("BYBUS 领航规则", requireNotNull(code)))
                }.onSuccess { success("领航规则码已复制") }.onFailure { error = "复制失败，请尝试保存文件" }
            }
            CruiseDialogChoice("保存为文件", CruiseIcon.Plans, code != null && !writing) {
                runCatching { picker.launch("BYBUS-领航规则.txt") }.onFailure { error = "无法打开文件选择器" }
            }
        }
    }, confirmButton = { TextButton(dismiss, enabled = !writing) { Text("关闭") } })
}

@Composable private fun ImportRuleDialog(current: SmartPolicy, dismiss: () -> Unit, confirm: (SmartPolicy) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var reading by remember { mutableStateOf(false) }
    var preview by remember(code, current) { mutableStateOf<SmartPolicy?>(null) }
    LaunchedEffect(code, current) {
        if (code.isBlank()) return@LaunchedEffect
        delay(150)
        val pasted = code
        val result = withContext(Dispatchers.Default) { runCatching { SmartRuleShare.preview(pasted, current) } }
        preview = result.getOrNull()
        if (result.isFailure) error = "请粘贴完整的 BYBUS 领航规则码"
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            code = ""
            error = null
            reading = true
            runCatching { withContext(Dispatchers.IO) {
                requireNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().use { input ->
                    val buffer = CharArray(SmartRuleShare.MAX_LENGTH + 1)
                    var count = 0
                    while (count < buffer.size) {
                        val n = input.read(buffer, count, buffer.size - count)
                        if (n <= 0) break
                        count += n
                    }
                    require(count in 1..SmartRuleShare.MAX_LENGTH)
                    String(buffer, 0, count).also { require(it.isNotBlank()) }
                }
            } }.onSuccess { code = it }.onFailure { error = "文件为空、过大或无法读取" }
            reading = false
        }
    }
    BybusDialog(onDismissRequest = dismiss, title = { Text("导入领航规则") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(code, { value ->
                val oversized = value.length > SmartRuleShare.MAX_LENGTH
                code = if (oversized) "" else value
                error = if (oversized) "规则码过长" else null
            }, Modifier.fillMaxWidth(), enabled = !reading, minLines = 2, maxLines = 3,
                placeholder = { Text("粘贴 BYBUS 领航规则码") }, isError = error != null)
            TextButton({
                runCatching { picker.launch(arrayOf("text/plain", "application/octet-stream")) }
                    .onFailure { error = "无法打开文件选择器" }
            }, enabled = !reading) { Text(if (reading) "正在读取…" else "从文件导入") }
            error?.let { Text(it, color = C.Error) }
            preview?.let {
                val focus = LocalFocusManager.current
                LaunchedEffect(it) { focus.clearFocus() }
                RuleSummary(it)
                Text(if (it.rules.isEmpty()) "将清空当前草稿的全部选招规则。"
                    else "将替换当前草稿的规则。领航总开关、固定防御和 E.G.O 设置保持不变。", color = C.Muted)
            }
        }
    }, confirmButton = {
        CruiseActionPair("取消", "替换规则", dismiss, { preview?.let(confirm) },
            enabled = preview != null && !reading && error == null)
    })
}
