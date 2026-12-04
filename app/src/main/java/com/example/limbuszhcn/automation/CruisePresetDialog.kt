package com.example.limbuszhcn.automation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.BybusDialog
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable internal fun CruisePresetDialog(presets:CruisePresets,profiles:List<AutomationProfile>,active:Boolean,
    onDismiss:()->Unit,onSave:(String)->String?,onChoose:(CruisePreset)->Unit) {
    var rows by remember{mutableStateOf(presets.list())}
    var saving by remember{mutableStateOf(false)}
    var name by remember{mutableStateOf("")}
    var deleting by remember{mutableStateOf<CruisePreset?>(null)}
    var error by remember{mutableStateOf<String?>(null)}
    BybusDialog(onDismissRequest=onDismiss,title={Text(if(saving)"保存任务配置" else "我的任务配置")},text={
        if(saving)OutlinedTextField(name,{name=it.take(40);error=null},Modifier.fillMaxWidth(),singleLine=true,label={Text("配置名称")},placeholder={Text("例如：每日采光、五层速通")},isError=error!=null,supportingText={error?.let{Text(it)}})
        else if(rows.isEmpty())Text("还没有保存的配置",style=MaterialTheme.typography.bodyLarge)
        else LazyColumn(Modifier.fillMaxWidth().heightIn(max=420.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            items(rows,key={it.id}){p->Surface(shape=RoundedCornerShape(20.dp),color=C.Panel) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable(enabled=!active){onChoose(p)}.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text(p.name,style=MaterialTheme.typography.titleMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(profiles.firstOrNull{it.id==p.profile}?.displayName?:"请重新选择队伍",style=MaterialTheme.typography.bodyMedium,color=C.Muted,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(p.plan.summary(),style=MaterialTheme.typography.bodyMedium,color=C.Accent,maxLines=2,overflow=TextOverflow.Ellipsis)
                    }
                    TextButton({deleting=p},contentPadding=PaddingValues(10.dp)){Text("删除",color=C.Error)}
                }
            }}
        }
    },confirmButton={TextButton({if(saving)error=onSave(name) else saving=true},enabled=!saving||name.isNotBlank()){Text(if(saving)"保存" else "保存当前配置")}},
        dismissButton={TextButton({if(saving)saving=false else onDismiss()}){Text(if(saving)"返回" else "关闭")}})
    deleting?.let{p->BybusDialog(onDismissRequest={deleting=null},title={Text("删除「${p.name}」？")},
        confirmButton={TextButton({presets.delete(p.id);rows=presets.list();deleting=null}){Text("删除",color=C.Error)}},
        dismissButton={TextButton({deleting=null}){Text("取消")}})}
}
