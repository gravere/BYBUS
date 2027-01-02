package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import com.example.limbuszhcn.bybusTrailingAction

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import org.json.JSONObject
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.BybusDialog
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable internal fun CruiseDuplicateDialog(name:String,game:Boolean=false,choices:List<Pair<Int,String>> = emptyList(),
    busy:Boolean=false,dismiss:()->Unit,reuse:(Int?)->Unit,create:()->Unit,full:Boolean=false,deployment:Boolean=false,conflict:String="",detail:String="",missingIdentities:Int=0) {
    var selected by remember(choices){mutableStateOf(choices.firstOrNull()?.first)}
    val notice=when(conflict) {
        CruiseTeamDuplicates.NAME -> "已有同名队伍" to "名称相同，阵容不同。可以另用空位，原队伍不变。"
        CruiseTeamDuplicates.SUBSTITUTE -> (if(missingIdentities>0)"缺少指定人格" else "缺少指定 E.G.O") to detail
        CruiseTeamDuplicates.TAKEN -> "编队与预期不一致" to detail.ifBlank {
            "游戏里的人格、E.G.O、顺序或名称有变。已保留这支队伍，可以改用其他空位。"
        }
        CruiseTeamDuplicates.RELEASE -> "使用游戏空栏？" to detail
        CruiseTeamDuplicates.FULL -> "暂无可用空栏" to "队伍已保存在本机。可以重新读取游戏编队，已有阵容不会被覆盖。"
        else -> null
    }
    BybusDialog(guide="team-edit", onDismissRequest={if(!busy)dismiss()},title={Text(notice?.first?:if(full)"游戏编队已满" else if(game)"游戏已有相同编队" else "发现相同编队")},text={
        Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom=4.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                CruiseGlyph(CruiseIcon.Crew,C.Accent,Modifier.size(22.dp))
                Text(name,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
            }
            if(notice!=null)Text(notice.second,style=MaterialTheme.typography.bodyMedium)
            else if(deployment)Text("人格和 E.G.O 一致，出战顺序不同。沿用后保留本地出战顺序。")
            else if(full)Text("可沿用相同编队，无需新建。")
            if(choices.size>1)LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                items(choices,key={it.first}){(slot,title)->
                    FilterChip(selected==slot,{selected=slot},enabled=!busy,label={Text("编队 ${slot+1} · $title")})
                }
            } else if(choices.isNotEmpty())Surface(shape=RoundedCornerShape(8.dp),color=C.AccentSoft){
                Text("编队 ${choices.first().first+1}",Modifier.padding(horizontal=10.dp,vertical=6.dp),
                    style=MaterialTheme.typography.bodyMedium,color=C.OnAccentSoft)
            }
            if(notice!=null) {
                val action=when {
                    conflict==CruiseTeamDuplicates.SUBSTITUTE -> if(missingIdentities>0)"使用初始人格继续" else "使用替代配置继续"
                    conflict==CruiseTeamDuplicates.RELEASE -> "保留旧队并使用空栏"
                    full -> "重新检查空位"
                    else -> "使用其他空位"
                }
                CruiseDialogChoice(action,CruiseIcon.Plans,!busy,primary=true,onClick=create)
            } else {
                CruiseDialogChoice("沿用已有",CruiseIcon.Check,!busy,primary=true){reuse(selected)}
                if(!full)CruiseDialogChoice("新建一份",CruiseIcon.Plans,!busy,onClick=create)
            }
        }
    },confirmButton={TextButton(dismiss,Modifier.bybusTrailingAction(),enabled=!busy){Text(if(game)"稍后选择" else "取消",style=MaterialTheme.typography.bodyMedium)}})
}

/** Same compact hit area and text baseline for each prompt action. */
@Composable internal fun CruiseDialogChoice(title:String,icon:CruiseIcon,enabled:Boolean=true,
    primary:Boolean=false,onClick:()->Unit) {
    val tint by animateColorAsState(if(enabled)C.Accent else C.Muted,label="choice-tint")
    Surface(onClick=onClick,modifier=Modifier.guideTarget(title),enabled=enabled,shape=RoundedCornerShape(16.dp),
        color=if(primary)C.AccentSoft else C.Background,contentColor=tint) {
        Row(Modifier.fillMaxWidth().heightIn(min=56.dp).padding(horizontal=16.dp,vertical=12.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
            CruiseGlyph(icon,tint,Modifier.size(22.dp))
            Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
        }
    }
}

/** Reuse the same decision in the game pane, notification and team workspace. */
@Composable internal fun PendingTeamChoice(task:JSONObject?,dismissed:String?,dismiss:(String)->Unit,
                                           onAccepted:()->Unit,onError:(String)->Unit,explicit:Boolean=false) {
    val run=task?.takeIf{it.optString("status")=="paused"}?:return
    val question=run.optJSONObject("teamDuplicate")?:return
    val request=question.optString("request",question.optString("profile"))
    val token=run.optString("id")+":"+request
    val key=CruiseShelf.token(run)
    if(dismissed==token||(!explicit && key!=null&&key in rememberDeferred()))return
    val app=LocalContext.current.applicationContext
    val owner=androidx.compose.ui.platform.LocalLifecycleOwner.current
    val scope=owner.lifecycleScope
    var busy by remember(token){mutableStateOf(false)}
    val rows=question.optJSONArray("matches")?:return
    fun choose(slot:Int?) {
        if(busy)return
        busy=true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) {
                CruiseService.chooseDuplicate(app,run.getString("id"),question.getString("profile"),slot,request)
            }}.onSuccess{
                dismiss(token)
                if(owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))onAccepted()
            }.onFailure{onError(it.message?:"请重新核对编队")}
            busy=false
        }
    }
    CruiseDuplicateDialog(question.optString("name"),true,
        (0 until rows.length()).map{ rows.getJSONObject(it).let { r->r.getInt("id") to r.optString("name") } },
        busy=busy,dismiss={if(!busy){CruiseShelf.keep(app,key);dismiss(token)}},reuse={choose(it)},create={choose(null)},
        full=question.optBoolean("full"),deployment=question.optBoolean("deployment"),conflict=question.optString("conflict"),
        detail=question.optString("detail"),missingIdentities=question.optInt("identityCount"))
}
