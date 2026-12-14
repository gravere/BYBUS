package com.example.limbuszhcn.automation

import com.example.limbuszhcn.bybusTrailingAction

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.BybusDialog
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable internal fun CruisePresetDialog(presets:CruisePresets,profiles:List<AutomationProfile>,active:Boolean,
    appliedDraft:CruisePresetSelection.Draft,onDismiss:()->Unit,onSave:(String)->String?,onChoose:(CruisePreset)->Unit,
    onBind:(CruisePreset,AutomationProfile)->String?) {
    var rows by remember(presets,appliedDraft.presetId){mutableStateOf(presets.list())}
    val teams=profiles.filter(CruiseTeamBinding::real)
    var binding by remember{mutableStateOf<CruisePreset?>(null)}
    var bindError by remember{mutableStateOf<String?>(null)}
    var saving by remember{mutableStateOf(false)}
    var name by remember{mutableStateOf("")}
    var deleting by remember{mutableStateOf<CruisePreset?>(null)}
    var error by remember{mutableStateOf<String?>(null)}
    BybusDialog(onDismissRequest=onDismiss,title={Text(if(saving)"保存任务配置" else "我的任务配置")},text={
        if(saving)OutlinedTextField(name,{name=it.take(40);error=null},Modifier.fillMaxWidth(),singleLine=true,label={Text("配置名称")},placeholder={Text("例如：每日采光、五层速通")},isError=error!=null,supportingText={error?.let{Text(it)}})
        else if(rows.isEmpty())Text("还没有保存的配置",style=MaterialTheme.typography.bodyLarge)
        else LazyColumn(Modifier.fillMaxWidth().heightIn(max=420.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            items(rows,key={it.id}){p->Surface(shape=RoundedCornerShape(20.dp),color=C.Panel) {
                val bound=teams.firstOrNull{it.id==p.profile}
                Column(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().clickable(enabled=!active&&bound!=null){onChoose(p)}
                        .padding(start=16.dp,end=16.dp,top=16.dp,bottom=4.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text(p.name,style=MaterialTheme.typography.titleMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(bound?.displayName?:"未绑定可用队伍",style=MaterialTheme.typography.bodyMedium,color=C.Muted,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(p.plan.summary(),style=MaterialTheme.typography.bodyMedium,color=C.Accent,maxLines=2,overflow=TextOverflow.Ellipsis)
                        if(bound!=null&&CruisePresetSelection.isApplied(appliedDraft,p))Text("已载入下次任务",style=MaterialTheme.typography.labelMedium,color=C.Accent)
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),horizontalArrangement=Arrangement.End) {
                        TextButton({binding=p;bindError=null},enabled=!active&&teams.isNotEmpty()){Text("绑定队伍")}
                        TextButton({deleting=p},enabled=!active){Text("删除",color=C.Error)}
                    }
                }
            }}
        }
    },confirmButton={TextButton({if(saving)error=onSave(name) else saving=true},enabled=!active&&(!saving||name.isNotBlank())){Text(if(saving)"保存" else "保存当前配置")}},
        dismissButton={TextButton({if(saving)saving=false else onDismiss()}){Text(if(saving)"返回" else "关闭")}})
    binding?.let { p ->
        BybusDialog(onDismissRequest={binding=null},title={Text("为「${p.name}」绑定队伍")},text={
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("更换队伍时使用新队伍的策略，保留任务项目、次数和消耗设置。")
                bindError?.let{Text(it,color=C.Error)}
                LazyColumn(Modifier.fillMaxWidth().heightIn(max=300.dp)) {
                    items(teams,key={it.id}) { team ->
                        TextButton(onClick={
                            bindError=onBind(p,team)
                            if(bindError==null){rows=presets.list();binding=null}
                        },enabled=!active){Text(team.displayName)}
                    }
                }
            }
        },confirmButton={TextButton({binding=null},Modifier.bybusTrailingAction()){Text("取消")}})
    }
    deleting?.let{p->BybusDialog(onDismissRequest={deleting=null},title={Text("删除「${p.name}」？")},
        confirmButton={TextButton({presets.delete(p.id);rows=presets.list();deleting=null}){Text("删除",color=C.Error)}},
        dismissButton={TextButton({deleting=null}){Text("取消")}})}
}
