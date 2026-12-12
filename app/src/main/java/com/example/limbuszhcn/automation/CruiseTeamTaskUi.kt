package com.example.limbuszhcn.automation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.BybusDialog
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable internal fun CruiseTeamActions(team:AutomationProfile,editable:Boolean,edit:()->Unit,manage:()->Unit,
    save:()->Unit,load:()->Unit) {
    val task=remember(team){runCatching{CruiseTeams.attachedTask(team,"winrate")?.plan?.summary()}.getOrNull()}
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        @Composable fun RowScope.action(title:String,icon:CruiseIcon,enabled:Boolean,click:()->Unit) {
            Surface(onClick=click,enabled=enabled,modifier=Modifier.weight(1f).heightIn(min=48.dp),
                shape=RoundedCornerShape(14.dp),color=C.AccentSoft) {
                Row(Modifier.padding(8.dp),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
                    CruiseGlyph(icon,C.Accent,Modifier.size(18.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(title,style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.Medium)
                }
            }
        }
        action("编辑队伍",CruiseIcon.Edit,editable,edit)
        action("管理队伍",CruiseIcon.Crew,true,manage)
    }
    Surface(shape=RoundedCornerShape(16.dp),color=C.Line.copy(alpha=.18f)) {
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                CruiseGlyph(CruiseIcon.Plans,C.Accent,Modifier.size(20.dp))
                Text("队伍任务",style=MaterialTheme.typography.titleSmall)
            }
            Text(task?:"此队伍还未保存任务",style=MaterialTheme.typography.bodyMedium,color=if(task==null)C.Muted else C.Ink,
                maxLines=2,overflow=TextOverflow.Ellipsis)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                OutlinedButton(save,Modifier.weight(1f),enabled=editable,contentPadding=PaddingValues(8.dp)){Text("保存到队伍")}
                Button(load,Modifier.weight(1f),enabled=editable&&task!=null,contentPadding=PaddingValues(8.dp)){Text("载入任务")}
            }
        }
    }
}

@Composable internal fun SaveTeamTaskDialog(teams:List<AutomationProfile>,draft:CruisePresetSelection.Draft,
    dismiss:()->Unit,save:(String)->Unit) {
    val choices=remember(teams,draft.profile){teams.filter(CruiseTeamBinding::real).sortedByDescending{it.id==draft.profile}}
    var id by remember{mutableStateOf(draft.profile)}
    val target=choices.firstOrNull{it.id==id}
    BybusDialog(onDismissRequest=dismiss,title={Text("保存任务到队伍")},text={
        Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(remember(draft){draft.plan.summary()},maxLines=3,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodyMedium)
            LazyColumn(Modifier.heightIn(max=280.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                items(choices,key={it.id}) { team->
                    val selected=id==team.id
                    Surface(onClick={id=team.id},color=if(selected)C.AccentSoft else C.Panel,shape=RoundedCornerShape(14.dp)) {
                        Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Text(team.displayName,Modifier.weight(1f),maxLines=2,overflow=TextOverflow.Ellipsis)
                            if(CruiseTeams.hasTask(team))Text("已保存",color=C.Muted,style=MaterialTheme.typography.labelMedium)
                            if(selected)CruiseGlyph(CruiseIcon.Check,C.Accent,Modifier.size(18.dp))
                        }
                    }
                }
            }
            if(id!=draft.profile)Text("保留目标队伍的策略和 E.G.O 规则。",style=MaterialTheme.typography.bodyMedium)
        }
    },confirmButton={Button({target?.let{save(it.id)}},enabled=target!=null) {
        Text(if(target!=null&&CruiseTeams.hasTask(target))"覆盖已存任务" else "保存任务")
    }},dismissButton={TextButton(dismiss){Text("取消")}})
}
