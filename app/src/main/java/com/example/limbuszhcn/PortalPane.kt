package com.example.limbuszhcn

import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable internal fun PortalPane(feedback:Boolean,state:LauncherUiState,open:(String)->Unit,link:(String)->Unit) {
    PortalContent(portalModel().session,feedback,state,open,link)
}

@Composable internal fun PortalContent(session:PortalSession,feedback:Boolean,state:LauncherUiState,
    open:(String)->Unit,link:(String)->Unit) {
    val user=session.user
    LaunchedEffect(session,feedback){session.enter(feedback)}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        if(!session.idle){
            Text(session.busy,style=MaterialTheme.typography.titleMedium,color=C.Accent)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if(session.message.isNotEmpty()){
            Surface(shape=RoundedCornerShape(16.dp),color=if(session.issue)C.Error.copy(alpha=.09f) else C.AccentSoft) {
                Text(session.message,Modifier.fillMaxWidth().padding(14.dp),color=if(session.issue)C.Error else C.OnAccentSoft)
            }
        }
        when {
            !session.ready -> Unit
            user==null -> PortalAuth(session,feedback,link)
            else -> key(user.id) {
                DetailCard {
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        IconTile(Glyph.Account,true)
                        Column(Modifier.weight(1f).guideTarget("当前社区账号")){
                            Text(user.name,style=MaterialTheme.typography.titleLarge)
                            Text(listOf(user.badge,"Lv. "+user.level,user.code).filter(String::isNotBlank).joinToString(" · "),
                                color=C.Muted,style=MaterialTheme.typography.bodyMedium)
                        }
                        if(!feedback)TextButton({session.logout()},Modifier.guideTarget("退出登录"),enabled=session.idle){Text("退出登录")}
                    }
                    if(!feedback)Text("与官网共用账号。游戏登录和编队不会随之切换。",color=C.Muted)
                }
                if(feedback)PortalFeedback(session,state,link)
                else DetailActionSection("社区") {
                    SheetAction(Glyph.Community,"社区消息",navigation=true){open("community")}
                    DetailActionDivider()
                    SheetAction(Glyph.Edit,"问题反馈",navigation=true){session.records(false);open("feedback")}
                    DetailActionDivider()
                    SheetAction(Glyph.File,"反馈记录",navigation=true){session.records(true);open("feedback")}
                    DetailActionDivider()
                    SheetAction(Glyph.Globe,"www.bybus.org",navigation=true){link(PortalHttp.SITE)}
                }
            }
        }
    }
}

@Composable private fun PortalField(text:String,label:String,enabled:Boolean,type:KeyboardType=KeyboardType.Text,
    max:Int=128,onText:(String)->Unit) {
    OutlinedTextField(text,{if(it.length<=max)onText(it)},Modifier.fillMaxWidth().guideTarget(label),enabled=enabled,label={Text(label)},
        singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=type,autoCorrect=false),
        visualTransformation=if(type==KeyboardType.Password)PasswordVisualTransformation() else VisualTransformation.None,
        shape=RoundedCornerShape(16.dp))
}

@Composable internal fun PortalAuth(s:PortalSession,feedback:Boolean,link:(String)->Unit) {
    var signup by rememberSaveable {mutableStateOf(false)}
    // Never put credentials or codes into Android's saved-instance bundle.
    var email by remember {mutableStateOf("")}
    var name by remember {mutableStateOf("")}
    var password by remember {mutableStateOf("")}
    var code by remember {mutableStateOf("")}
    val focus=LocalFocusManager.current
    val resend=s.codeUntil
    var remaining by remember(resend){mutableLongStateOf(0L)}
    LaunchedEffect(resend){
        do {
            remaining=(resend-SystemClock.elapsedRealtime()+999).coerceAtLeast(0)/1000
            if(remaining>0)delay(1000)
        }while(remaining>0)
    }
    DetailCard {
        Text(if(feedback)"登录后提交和查看反馈" else "登录 BYBUS 官网账号",style=MaterialTheme.typography.titleMedium)
        SourceTabs(listOf(false,true),signup,{if(it)"注册" else "登录"},"账号操作",{
            if(s.idle && it!=signup){signup=it;password="";code="";s.notice("")}
        })
        if(signup)PortalField(name,"昵称",s.idle,max=20){name=it}
        PortalField(email,if(signup)"邮箱" else "昵称或邮箱",s.idle,KeyboardType.Email,254){email=it}
        if(signup){
            PortalField(code,"6 位邮箱验证码",s.idle,KeyboardType.NumberPassword,6){code=it.filter(Char::isDigit)}
            FilledTonalButton({focus.clearFocus();s.sendCode(email)},Modifier.fillMaxWidth().heightIn(min=48.dp),
                enabled=s.idle && remaining==0L && email.isNotBlank()){
                Text(if(remaining>0)"$remaining 秒后重发" else "发送验证码")
            }
        }
        PortalField(password,if(signup)"密码 · 6–128 位" else "密码",s.idle,KeyboardType.Password){password=it}
        Button({
            focus.clearFocus()
            s.login(email,password,if(signup)name else null,code,feedback)
        },Modifier.fillMaxWidth().guideTarget(if(signup)"注册并登录" else "登录账号").heightIn(min=52.dp),
            enabled=s.idle&&email.isNotBlank()&&password.isNotBlank()&&(!signup||name.isNotBlank()&&code.length==6)){
            Text(if(signup)"注册并登录" else "登录")
        }
        TextButton({link(PortalHttp.SITE+"/privacy")},Modifier.fillMaxWidth()){Text("查看隐私政策")}
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun PortalFeedback(s:PortalSession,state:LauncherUiState,link:(String)->Unit) {
    val app=LocalContext.current.applicationContext
    val focus=LocalFocusManager.current
    val version=remember(app){
        val info=app.packageManager.getPackageInfo(app.packageName,0)
        (info.versionName.orEmpty()+" · b"+(if(Build.VERSION.SDK_INT>=28)info.longVersionCode else @Suppress("DEPRECATION") info.versionCode)).take(40)
    }
    var bug by rememberSaveable{mutableStateOf(true)}
    var category by rememberSaveable{mutableStateOf("cruise")}
    var description by remember(s.sent){mutableStateOf("")}
    var device by rememberSaveable{mutableStateOf("${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}".take(80))}
    SourceTabs(listOf(false,true),s.showHistory,{if(it)"我的记录" else "提交反馈"},"反馈页面",{
        if(s.idle&&it!=s.showHistory){focus.clearFocus();s.records(it)}
    })
    if(s.showHistory) {
        PortalRecords(s)
        return
    }
    DetailCard {
        SourceTabs(listOf(true,false),bug,{if(it)"故障" else "功能建议"},"反馈类型",{if(s.idle)bug=it})
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            for((key,name) in portalCategories) FilterChip(category==key,{category=key},{Text(name)},enabled=s.idle)
        }
        PortalField(device,"机型与系统",s.idle,max=80){device=it}
        OutlinedTextField(description,{if(it.length<=3000)description=it},Modifier.fillMaxWidth().guideTarget("问题描述"),
            label={Text(if(bug)"问题描述" else "你希望怎样改进")},enabled=s.idle,minLines=4,maxLines=9,
            placeholder={Text(if(bug)"在哪一步遇到了什么问题？请至少写 6 个字。" else "说说具体使用场景和希望的效果。")},
            shape=RoundedCornerShape(16.dp))
        Text("BYBUS $version",color=C.Muted)
    }
    DetailCard {
        Text(if(bug)"附带诊断包" else "仅发送建议",style=MaterialTheme.typography.titleMedium)
        Text(if(bug)"点击下方按钮后，生成并上传设备信息、运行记录和异常日志，仅维护人员可见。" else "不收集诊断日志。",color=C.Muted)
        Text("反馈关联当前账号，24 小时内可以撤回。",color=C.Muted)
        Button({
            focus.clearFocus()
            s.submit(category,device,version,description,if(bug)({PortalDiagnostics.capture(app,state)}) else null)
        },Modifier.fillMaxWidth().heightIn(min=52.dp).guideTarget("提交并上传诊断包"),enabled=s.idle&&device.isNotBlank()&&description.trim().length>=6) {
            ControlText(if(bug)"提交并上传诊断包" else "提交建议")
        }
        TextButton({link(PortalHttp.SITE+"/privacy")},Modifier.align(Alignment.CenterHorizontally)){Text("诊断与隐私")}
    }
}

@Composable private fun PortalRecords(s:PortalSession) {
    var confirm by remember{mutableStateOf<Long?>(null)}
    val fmt=remember{DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())}
    var tick by remember{mutableLongStateOf(SystemClock.elapsedRealtime())}
    LaunchedEffect(s.history) {
        while(true) {
            tick=SystemClock.elapsedRealtime()
            val left=s.history.map{it.remainingMs-tick}.filter{it>0}.minOrNull()?:break
            delay(left.coerceAtMost(60_000))
        }
    }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("应用和官网共用记录",Modifier.weight(1f),color=C.Muted)
        TextButton({s.records(true)},enabled=s.idle){Text("刷新")}
    }
    if(s.history.isEmpty()&&s.idle&&!s.issue)DetailCard {Text("还没有反馈记录")}
    for(item in s.history)key(item.id) {
        if(item.id==s.focusedTicket)Text("来自社区提醒 · #"+item.id,color=C.Accent,
            style=MaterialTheme.typography.titleMedium)
        DetailCard {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                Text("#${item.id} · "+(portalCategories[item.category]?:"其他"),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                Text(portalLabels[item.status]?:"处理中",color=if(item.status=="withdrawn")C.Muted else C.Accent)
            }
            val date=runCatching{fmt.format(Instant.parse(item.created))}.getOrDefault(item.created)
            Text(date,color=C.Muted)
            if(item.status=="withdrawn")Text("正文和诊断包已删除。",color=C.Muted)
            else {
                Text(item.message)
                if(item.size>0)Text("诊断包 · ${(item.size+1023)/1024} KB",color=C.Muted)
                if(item.reply.isNotBlank())Surface(color=C.AccentSoft,shape=RoundedCornerShape(14.dp)){
                    Text("维护者回复\n${item.reply}",Modifier.fillMaxWidth().padding(14.dp),color=C.OnAccentSoft)
                }
                if(item.remainingMs>tick)TextButton({confirm=item.id},enabled=s.idle){Text("撤回反馈",color=C.Error)}
            }
        }
    }
    if(s.next!=null)FilledTonalButton({s.records(true,true)},Modifier.fillMaxWidth(),enabled=s.idle){Text("更早的记录")}
    confirm?.let{id->
        BybusDialog(onDismissRequest={confirm=null},title={Text("撤回反馈 #$id？")},
            text={Text("正文和诊断包将从官网删除，已下载的副本无法收回。")},
            confirmButton={TextButton({confirm=null;s.withdraw(id)}){Text("确认撤回",color=C.Error)}},
            dismissButton={TextButton({confirm=null}){Text("取消")}},destructive=true)
    }
}
