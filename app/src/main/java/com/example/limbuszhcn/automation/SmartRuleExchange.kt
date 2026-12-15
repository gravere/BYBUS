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

@Composable internal fun SmartRuleExchange(draft:SmartPolicy,applyRules:(SmartPolicy)->Unit) {
    RuleExchange(draft,"领航规则","规则",SmartRuleShare.MAX_LENGTH,true,
        "包含规则顺序、守备对象和回合。队伍和任务设置留在本机。",
        SmartRuleShare::export,SmartRuleShare::preview,{RuleSummary(it)},{
            if(it.rules.isEmpty()&&it.guardTurns==0)"将清空当前草稿的全部选招规则。"
            else "替换选招规则和守备回合，保留领航开关、固定防御和 E.G.O 设置。"
        },applyRules)
}

@Composable internal fun EventRuleExchange(draft:List<CruisePackEventChoice>,apply:(List<CruisePackEventChoice>)->Unit) {
    RuleExchange(draft,"卡包事件","事件",CruiseEventShare.MAX_LENGTH,draft.isNotEmpty(),
        "仅包含卡包、事件阶段和所选选项。",CruiseEventShare::export,{text,_->CruiseEventShare.preview(text)},{
            Text("${it.distinctBy{r->r.pack}.size} 个卡包 · ${it.size} 个选项",style=MaterialTheme.typography.titleSmall)
        },{"将替换当前草稿的事件选项，保留路线与卡包优先级。"},apply)
}

@Composable private fun <T:Any> RuleExchange(draft:T,name:String,kind:String,limit:Int,canExport:Boolean,
    hint:String,encode:(T)->String,decode:(String,T)->T,summary:@Composable (T)->Unit,
    impact:(T)->String,applyRules:(T)->Unit) {
    var importing by remember { mutableStateOf<Boolean?>(null) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f)) { CruiseDialogChoice("导入$kind", CruiseIcon.Import) { importing = true } }
        Box(Modifier.weight(1f)) { CruiseDialogChoice("导出$kind", CruiseIcon.Export,canExport) { importing = false } }
    }
    when (importing) {
        null -> Unit
        true -> ImportRuleDialog(draft,name,kind,limit,decode,summary,impact,{ importing = null }) {
            applyRules(it)
            importing = null
        }
        false -> ExportRuleDialog(draft,name,kind,hint,encode,summary) { importing = null }
    }
}

@Composable private fun RuleSummary(policy: SmartPolicy) {
    Text(policy.guardLabel(),color=C.Accent)
    val rules = policy.rules
    val personal = rules.count { it.family == SmartFamily.Personal }
    val tuned = rules.count { it.family != SmartFamily.Personal && it !in standardRules }
    Text("共 ${rules.size} 条 · 启用 ${rules.count { it.enabled }} 条", style = MaterialTheme.typography.titleSmall)
    Text("自定义 $personal 条 · 微调 $tuned 条", color = C.Muted)
}

@Composable private fun <T:Any> ExportRuleDialog(policy:T,name:String,kind:String,hint:String,encode:(T)->String,summary:@Composable (T)->Unit,dismiss:()->Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val code = remember(policy) { runCatching { encode(policy) }.getOrNull() }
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
            } }.onSuccess { success("${name}已保存") }.onFailure { error = "文件写入失败，请重新选择位置" }
            writing = false
        }
    }
    BybusDialog(onDismissRequest = { if (!writing) dismiss() }, title = { Text("导出${name}") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            summary(policy)
            Text(hint, color = C.Muted)
            if (code == null) Text("无法生成${kind}码，请检查设置。", color = C.Error)
            error?.let { Text(it, color = C.Error) }
            CruiseDialogChoice("复制${kind}码", CruiseIcon.Export, code != null && !writing, primary = true) {
                runCatching {
                    val clipboard = requireNotNull(context.getSystemService(ClipboardManager::class.java))
                    clipboard.setPrimaryClip(ClipData.newPlainText("BYBUS ${name}", requireNotNull(code)))
                }.onSuccess { success("${name}码已复制") }.onFailure { error = "复制失败，请尝试保存文件" }
            }
            CruiseDialogChoice("保存为文件", CruiseIcon.Plans, code != null && !writing) {
                runCatching { picker.launch("BYBUS-${name}.txt") }.onFailure { error = "无法打开文件选择器" }
            }
        }
    }, confirmButton = { TextButton(dismiss, enabled = !writing) { Text("关闭") } })
}

@Composable private fun <T:Any> ImportRuleDialog(current:T,name:String,kind:String,limit:Int,decode:(String,T)->T,
    summary:@Composable (T)->Unit,impact:(T)->String,dismiss:()->Unit,confirm:(T)->Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var reading by remember { mutableStateOf(false) }
    var preview by remember(code, current) { mutableStateOf<T?>(null) }
    LaunchedEffect(code, current) {
        if (code.isBlank()) return@LaunchedEffect
        delay(150)
        val pasted = code
        val result = withContext(Dispatchers.Default) { runCatching { decode(pasted,current) } }
        preview = result.getOrNull()
        if (result.isFailure) error = "请粘贴完整的 BYBUS ${name}码"
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            code = ""
            error = null
            reading = true
            runCatching { withContext(Dispatchers.IO) {
                requireNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().use { input ->
                    val buffer = CharArray(limit + 1)
                    var count = 0
                    while (count < buffer.size) {
                        val n = input.read(buffer, count, buffer.size - count)
                        if (n <= 0) break
                        count += n
                    }
                    require(count in 1..limit)
                    String(buffer, 0, count).also { require(it.isNotBlank()) }
                }
            } }.onSuccess { code = it }.onFailure { error = "文件为空、过大或无法读取" }
            reading = false
        }
    }
    BybusDialog(onDismissRequest = dismiss, title = { Text("导入${name}") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(code, { value ->
                val oversized = value.length > limit
                code = if (oversized) "" else value
                error = if (oversized) "${kind}码过长" else null
            }, Modifier.fillMaxWidth(), enabled = !reading, minLines = 2, maxLines = 3,
                placeholder = { Text("粘贴 BYBUS ${name}码") }, isError = error != null)
            TextButton({
                runCatching { picker.launch(arrayOf("text/plain", "application/octet-stream")) }
                    .onFailure { error = "无法打开文件选择器" }
            }, enabled = !reading) { Text(if (reading) "正在读取…" else "从文件导入") }
            error?.let { Text(it, color = C.Error) }
            preview?.let {
                val focus = LocalFocusManager.current
                LaunchedEffect(it) { focus.clearFocus() }
                summary(it)
                Text(impact(it),color=C.Muted)
            }
        }
    }, confirmButton = {
        CruiseActionPair("取消", "替换$kind", dismiss, { preview?.let(confirm) },
            enabled = preview != null && !reading && error == null)
    })
}
