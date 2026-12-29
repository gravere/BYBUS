package com.example.limbuszhcn

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.container.*
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable internal fun GameAccountsPane(state:LauncherUiState,change:(ProfileAction)->Unit) {
    val data=state.accounts
    var editing by remember {mutableStateOf(false)}
    var creating by remember {mutableStateOf(false)}
    var label by remember {mutableStateOf("")}
    var channel by remember {mutableStateOf(LoginChannel.Google)}
    var pending by remember {mutableStateOf<GameProfile?>(null)}
    var removal by remember(data?.active) { mutableStateOf<GameProfile?>(null) }
    val active=data?.all?.firstOrNull{it.id==data.active}
    val ready=active!=null && !state.busy && !state.canResumeGame && !state.gameInstallPending
    WorkspaceSheet(highlighted=true) {
        Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                IconTile(Glyph.Account,true)
                Column(Modifier.weight(1f).guideTarget("当前账号")) {
                    Text(active?.name?:"读取中",style=MaterialTheme.typography.titleMedium)
                    Text((if(active?.name=="当前账号")"" else "当前账号 · ")+(active?.channel?.title?:"本机"),color=C.OnAccentSoft,style=MaterialTheme.typography.bodyMedium)
                }
                TextButton({
                    creating=false;label=active?.name.orEmpty();channel=active?.channel?:LoginChannel.Original;editing=true
                },enabled=ready){Text("编辑",Modifier.guideTarget("编辑"))}
            }
            Text("登录、编队和任务相互独立，游戏资源、汉化和 Mod 共用。",color=C.OnAccentSoft,style=MaterialTheme.typography.bodyMedium)
            if(state.canResumeGame)Text("请先结束游戏再切换。收起画面仍会保留游戏进程。",color=C.Accent)
            if(state.failed)Text(state.stage,color=C.Error)
            Button({label="";channel=LoginChannel.Google;creating=true;editing=true},Modifier.fillMaxWidth(),enabled=ready) {
                Text("添加游戏账号",Modifier.guideTarget("添加游戏账号"))
            }
        }
    }
    val others=data?.all.orEmpty().filter {it.id!=active?.id}
    if(others.isNotEmpty())DetailActionSection("切换账号") {
        others.forEachIndexed {i,row->
            if(i>0)DetailActionDivider()
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    SheetAction(Glyph.Account,row.name,enabled=ready,subtitle=row.channel.title,navigation=true){pending=row}
                }
                IconButton({removal=row},enabled=ready,modifier=Modifier.padding(end=6.dp)) {
                    LauncherGlyph(Glyph.Delete,if(ready)C.Error else C.Muted,Modifier.size(19.dp),"删除本机档案 · ${row.name}")
                }
            }
        }
    }
    removal?.takeIf { data?.all?.contains(it)==true && active!=null && it.id!=active.id }?.let { row ->
        var understood by remember(row.id) { mutableStateOf(false) }
        BybusDialog(onDismissRequest={removal=null},title={Text("删除「${row.name}」的本机档案？")},
            text={Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text("将永久移除此档案的登录状态、编队和任务记录。共用资源和其他档案保留，游戏账号不会被注销。")
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(understood,{understood=it})
                    Text("我已确认此账号可重新登录，或接受未绑定的游客进度丢失。",color=C.Error,style=MaterialTheme.typography.bodyMedium)
                }
            }},
            confirmButton={TextButton({
                removal=null
                change(ProfileAction(requireNotNull(active).id,row.id,remove=row))
            },enabled=ready&&understood){Text("删除本机档案",Modifier.guideTarget("删除本机档案"),color=if(ready&&understood)C.Error else C.Muted)}},
            dismissButton={TextButton({removal=null}){Text("取消")}})
    }
    DetailDisclosure("登录和删除账号") {
        Text("新账号首次进入游戏时，请选择对应渠道登录。登录过期后需重新验证。Google 账号由系统管理。",style=MaterialTheme.typography.bodyMedium)
        Text("切换到其他账号后才能删除当前档案。游客进度仅保存在本机，删除或卸载前请先绑定。",
            style=MaterialTheme.typography.bodyMedium,color=C.Muted)
    }
    if(editing && active!=null) {
        val ok=label.isNotBlank() && data.all.none { (creating || it.id!=active.id) && it.name.equals(label.trim(),true) }
        BybusDialog(guide="game-accounts", onDismissRequest={editing=false},title={Text(if(creating)"添加游戏账号" else "编辑本机名称")},
            text={Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(label,{label=it.take(24)},Modifier.fillMaxWidth(),label={Text("本机名称")},singleLine=true,shape=RoundedCornerShape(16.dp))
                SourceTabs(LoginChannel.entries.filterNot{it==LoginChannel.Original},channel,{it.title},"登录渠道",{channel=it})
                if(!ok&&label.isNotBlank())Text("已有同名档案",color=C.Error)
                Text(if(creating)"创建后切到新档案。原账号保留在此设备，下次可切回。" else "修改标签不会绑定或更改游戏登录。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
            }},confirmButton={TextButton({
                editing=false;change(ProfileAction(active.id,if(creating)null else active.id,label.trim(),channel))
            },enabled=ok&&ready){Text(if(creating)"创建并切换" else "保存")}},
            dismissButton={TextButton({editing=false}){Text("取消")}})
    }
    pending?.let { row->
        BybusDialog(guide="game-accounts", onDismissRequest={pending=null},title={Text("切换到「${row.name}」？")},
            text={Text("当前档案将保留。下次启动游戏时使用所选档案，首次登录请在游戏内完成。")},
            confirmButton={TextButton({pending=null;change(ProfileAction(requireNotNull(active).id,row.id))},enabled=ready){Text("切换")}},
            dismissButton={TextButton({pending=null}){Text("取消")}})
    }
}
