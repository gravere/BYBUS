package com.example.limbuszhcn.automation

import com.example.limbuszhcn.bybusTrailingAction

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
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

@Composable internal fun CruiseDuplicateDialog(name:String,game:Boolean=false,choices:List<Pair<Int,String>> = emptyList(),
    busy:Boolean=false,dismiss:()->Unit,reuse:(Int?)->Unit,create:()->Unit) {
    var selected by remember(choices){mutableStateOf(choices.firstOrNull()?.first)}
    BybusDialog(onDismissRequest={if(!busy)dismiss()},title={Text(if(game)"游戏已有相同编队" else "发现相同编队")},text={
        Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom=4.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                CruiseGlyph(CruiseIcon.Crew,C.Accent,Modifier.size(22.dp))
                Text(name,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
            }
            if(choices.size>1)LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                items(choices,key={it.first}){(slot,title)->
                    FilterChip(selected==slot,{selected=slot},enabled=!busy,label={Text("编队 ${slot+1} · $title")})
                }
            } else if(choices.isNotEmpty())Surface(shape=RoundedCornerShape(8.dp),color=C.AccentSoft){
                Text("编队 ${choices.first().first+1}",Modifier.padding(horizontal=10.dp,vertical=6.dp),
                    style=MaterialTheme.typography.bodyMedium,color=C.OnAccentSoft)
            }
            CruiseDialogChoice("沿用已有",CruiseIcon.Check,!busy,primary=true){reuse(selected)}
            CruiseDialogChoice("新建一份",CruiseIcon.Plans,!busy,onClick=create)
        }
    },confirmButton={TextButton(dismiss,Modifier.bybusTrailingAction(),enabled=!busy){Text(if(game)"稍后选择" else "取消",style=MaterialTheme.typography.bodyMedium)}})
}

/** Same compact hit area and text baseline for each prompt action. */
@Composable internal fun CruiseDialogChoice(title:String,icon:CruiseIcon,enabled:Boolean=true,
    primary:Boolean=false,onClick:()->Unit) {
    val tint by animateColorAsState(if(enabled)C.Accent else C.Muted,label="choice-tint")
    Surface(onClick=onClick,enabled=enabled,shape=RoundedCornerShape(16.dp),
        color=if(primary)C.AccentSoft else C.Background,contentColor=tint) {
        Row(Modifier.fillMaxWidth().heightIn(min=56.dp).padding(horizontal=16.dp,vertical=12.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
            CruiseGlyph(icon,tint,Modifier.size(22.dp))
            Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
        }
    }
}
