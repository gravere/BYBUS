package com.example.limbuszhcn.automation

import com.example.limbuszhcn.bybusTrailingAction

import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
    val context=androidx.compose.ui.platform.LocalContext.current
    var rows by remember(presets,appliedDraft.presetId){mutableStateOf(presets.list())}
    val teams=profiles.filter(CruiseTeamBinding::real)
    var binding by remember{mutableStateOf<CruisePreset?>(null)}
    var bindError by remember{mutableStateOf<String?>(null)}
    var saving by remember{mutableStateOf(false)}
    var name by remember{mutableStateOf("")}
    var deleting by remember{mutableStateOf<CruisePreset?>(null)}
    var error by remember{mutableStateOf<String?>(null)}
    BybusDialog(guide="preset", onDismissRequest=onDismiss,title={Text(if(saving)"保存任务配置" else "我的任务配置")},text={
        if(saving)OutlinedTextField(name,{name=it.take(40);error=null},Modifier.fillMaxWidth(),singleLine=true,label={Text("配置名称")},placeholder={Text("例如：每日采光、五层速通")},isError=error!=null,supportingText={error?.let{Text(it)}})
        else if(rows.isEmpty())Text("还没有保存的配置",style=MaterialTheme.typography.bodyLarge)
        else LazyColumn(Modifier.fillMaxWidth().heightIn(max=420.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            items(rows,key={it.id}){p->
                val team=teams.firstOrNull{it.id==p.profile}
                val current=team!=null&&CruisePresetSelection.isApplied(appliedDraft,p,team)
                PresetCard(p,team,current,!active,teams.isNotEmpty(),{onChoose(p)},
                    {binding=p;bindError=null},{deleting=p})
            }
        }
    },confirmButton={TextButton({if(saving)error=onSave(name) else saving=true},enabled=!active&&(!saving||name.isNotBlank())){Text(if(saving)"保存" else "保存当前配置")}},
        dismissButton={TextButton({if(saving)saving=false else onDismiss()}){Text(if(saving)"返回" else "关闭")}})
    binding?.let { p ->
        BybusDialog(guide="team-task", onDismissRequest={binding=null},title={Text("为「${p.name}」绑定队伍")},text={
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
        confirmButton={TextButton({
            presets.delete(p.id)
            CruisePresetSelection.forgetDeleted(CruiseSettings(context).preferences,p.id)
            rows=presets.list()
            deleting=null
        }){Text("删除",color=C.Error)}},
        dismissButton={TextButton({deleting=null}){Text("取消")}})}
}

@Composable private fun PresetCard(p:CruisePreset,team:AutomationProfile?,current:Boolean,enabled:Boolean,
    canBind:Boolean,choose:()->Unit,bind:()->Unit,delete:()->Unit) {
    var menu by remember{mutableStateOf(false)}
    val plan=p.plan
    val summary=remember(plan){plan.summary()}
    val icon=when {plan.mirror->CruiseIcon.Maze;plan.daily->CruiseIcon.Daily;else->CruiseIcon.Plans}
    Surface(shape=RoundedCornerShape(18.dp),color=if(current)C.AccentSoft.copy(alpha=.56f) else C.Background,
        border=BorderStroke(1.dp,if(current)C.Accent.copy(alpha=.42f) else C.Line.copy(alpha=.35f))) {
        Column(Modifier.fillMaxWidth().padding(start=14.dp,end=10.dp,top=10.dp,bottom=10.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Surface(color=if(current)C.Panel else C.AccentSoft,shape=RoundedCornerShape(12.dp)) {
                    Box(Modifier.size(38.dp),contentAlignment=Alignment.Center){CruiseGlyph(icon,C.Accent,Modifier.size(22.dp))}
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                    Text(p.name,style=MaterialTheme.typography.titleSmall,maxLines=2,overflow=TextOverflow.Ellipsis)
                    Text(team?.displayName?:"待绑定队伍",style=MaterialTheme.typography.bodyMedium,
                        color=if(team==null)C.Error else C.Muted,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                Box {
                    IconButton({menu=true},Modifier.semantics{contentDescription="管理配置"},enabled=enabled){
                        CruiseGlyph(CruiseIcon.More,C.Muted,Modifier.size(21.dp))
                    }
                    DropdownMenu(menu,{menu=false}) {
                        DropdownMenuItem(text={Text("更换队伍")},leadingIcon={CruiseGlyph(CruiseIcon.Crew)},
                            enabled=canBind,onClick={menu=false;bind()})
                        DropdownMenuItem(text={Text("删除配置",color=C.Error)},leadingIcon={CruiseGlyph(CruiseIcon.Trash,C.Error)},
                            onClick={menu=false;delete()})
                    }
                }
            }
            HorizontalDivider(Modifier.padding(top=10.dp,bottom=6.dp,end=4.dp),color=C.Line.copy(alpha=.5f))
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Text(summary,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,color=C.Ink,
                    maxLines=3,overflow=TextOverflow.Ellipsis)
                if(current)Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    CruiseGlyph(CruiseIcon.Check,C.Accent,Modifier.size(17.dp))
                    Text("已载入",style=MaterialTheme.typography.labelLarge,color=C.Accent)
                } else FilledTonalButton(if(team==null)bind else choose,enabled=enabled&&(team!=null||canBind),
                    contentPadding=PaddingValues(horizontal=14.dp,vertical=7.dp)){
                    Text(if(team==null)"绑定队伍" else "载入",maxLines=1,softWrap=false)
                }
            }
        }
    }
}
