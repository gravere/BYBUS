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
    RuleExchange(draft,ShortShareKind.Helm,true,
        "包含规则顺序、守备对象和回合。队伍和任务设置留在本机。",
        SmartRuleShare::prepareClipboardSource,SmartRuleShare::preview,{RuleSummary(it)},{
            if(it.rules.isEmpty()&&it.guardTurns==0)"将清空当前草稿的全部选招规则。"
            else "替换选招规则和守备回合，保留领航开关、固定防御和 E.G.O 设置。"
        },applyRules)
}

@Composable internal fun EventRuleExchange(draft:List<CruisePackEventChoice>,apply:(List<CruisePackEventChoice>)->Unit) {
    RuleExchange(draft,ShortShareKind.Events,draft.isNotEmpty(),
        "包含通用规则和单包例外，按事件阶段匹配。",CruiseEventShare::export,{text,_->CruiseEventShare.preview(text)},{
            val shared=it.count { r->r.pack==CruisePackEventChoices.SHARED }
            Text("通用 $shared 条 · 单包 ${it.size-shared} 条",style=MaterialTheme.typography.titleSmall)
        },{"将替换当前草稿的事件选项，保留路线与卡包优先级。"},apply)
}

@Composable private fun <T:Any> RuleExchange(draft:T,kind:ShortShareKind,canExport:Boolean,
    hint:String,encode:(T)->String,decode:(String,T)->T,summary:@Composable (T)->Unit,
    impact:(T)->String,applyRules:(T)->Unit) {
    var importing by remember { mutableStateOf<Boolean?>(null) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CruiseAction("导入规则",CruiseIcon.Import,Modifier.weight(1f),primary=true) { importing=true }
        CruiseAction("导出规则",CruiseIcon.Export,Modifier.weight(1f),enabled=canExport) { importing=false }
    }
    when (importing) {
        null -> Unit
        true -> ImportRuleDialog(draft,kind,decode,summary,impact,{ importing = null }) {
            applyRules(it)
            importing = null
        }
        false -> ExportRuleDialog(draft,kind,hint,encode,summary) { importing = null }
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

@Composable private fun <T:Any> ExportRuleDialog(policy:T,kind:ShortShareKind,hint:String,encode:(T)->String,summary:@Composable (T)->Unit,dismiss:()->Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val name=kind.title
    val limit=kind.limit
    var online by remember{mutableStateOf(false)}
    var uploaded by remember(policy){mutableStateOf<String?>(null)}
    var result by remember(policy) { mutableStateOf<Result<String>?>(null) }
    var source by remember(policy) { mutableStateOf<Result<String>?>(null) }
    LaunchedEffect(policy) { source=withContext(Dispatchers.Default){ runCatching { encode(policy) } } }
    LaunchedEffect(source) {
        result=null
        val ready=source ?: return@LaunchedEffect
        result=withContext(Dispatchers.Default){ ready.mapCatching { CruiseShareCode.forClipboard(it).also { code -> require(code.length<=limit) } } }
    }
    val code = result?.getOrNull()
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
    uploaded?.let { ShortCodeReady(it,dismiss);return }
    BybusDialog(guide="rule-share", onDismissRequest = { if (!writing) dismiss() }, title = { Text("导出${name}") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            summary(policy)
            if(!online)Text(hint, color = C.Muted)
            ShareMethod(online,!writing){online=it;error=null}
            if(online){
                val ascii=source?.getOrNull()
                if(source!=null && (ascii==null || ascii.length>limit))
                    Text("规则太长或无法读取，请尝试离线导出。",color=C.Error)
                error?.let { Text(it,color=C.Error) }
                CruiseDialogChoice(if(writing)"正在生成短码…" else "上传并复制短码",CruiseIcon.Signal,
                    ascii!=null && ascii.length<=limit && !writing,primary=true){
                    if(ascii!=null && !writing){
                        writing=true;error=null
                        scope.launch {
                            try { uploaded=withContext(Dispatchers.IO){CruiseOnlineShare.local(context).publish(kind,ascii)} }
                            catch(cancelled:kotlinx.coroutines.CancellationException){throw cancelled}
                            catch(e:Exception){error=e.message?:"生成短码失败"}
                            finally { writing=false }
                        }
                    }
                }
                return@Column
            }
            if (result == null) Text("正在生成规则码…", color = C.Muted)
            else if (code == null) Text("无法生成规则码，请检查设置。", color = C.Error)
            error?.let { Text(it, color = C.Error) }
            CruiseDialogChoice("复制规则码", CruiseIcon.Export, code != null && !writing, primary = true) {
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

@Composable private fun <T:Any> ImportRuleDialog(current:T,kind:ShortShareKind,decode:(String,T)->T,
    summary:@Composable (T)->Unit,impact:(T)->String,dismiss:()->Unit,confirm:(T)->Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val name=kind.title
    val limit=kind.limit
    var code by remember { mutableStateOf("") }
    var request by remember(code) { mutableIntStateOf(0) }
    val online=CruiseOnlineShare.isOnline(code)
    var error by remember { mutableStateOf<String?>(null) }
    var reading by remember { mutableStateOf(false) }
    var preview by remember(code, current) { mutableStateOf<T?>(null) }
    LaunchedEffect(code,current,request) {
        if(code.isBlank() || online && request==0)return@LaunchedEffect
        val pasted=code
        if(!online)delay(150)
        try {
            if(online)reading=true
            val resolved=if(online)withContext(Dispatchers.IO){CruiseOnlineShare().resolve(pasted,kind)} else pasted
            preview=withContext(Dispatchers.Default){decode(resolved,current)}
            error=null
        } catch(cancelled:kotlinx.coroutines.CancellationException){throw cancelled}
        catch(e:Exception){
            preview=null
            error=if(online)e.message?:"读取短码失败" else "请粘贴完整的 BYBUS ${name}码"
        } finally { if(online)reading=false }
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
    BybusDialog(guide="rule-share", onDismissRequest = dismiss, title = { Text("导入${name}") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(code, { value ->
                val oversized = value.length > limit
                code = if (oversized) "" else value
                error = if (oversized) "规则码过长" else null
            }, Modifier.fillMaxWidth(), enabled = !reading, minLines = 2, maxLines = 3,
                placeholder = { Text("粘贴${name}码或 BB- 短码") }, isError = error != null)
            if(online && preview==null)CruiseAction("从主站读取短码",CruiseIcon.Signal,
                Modifier.fillMaxWidth(),!reading,busy=reading) { error=null;request++ }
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
        CruiseActionPair("取消", "替换规则", dismiss, { preview?.let(confirm) },
            enabled = preview != null && !reading && error == null)
    })
}
