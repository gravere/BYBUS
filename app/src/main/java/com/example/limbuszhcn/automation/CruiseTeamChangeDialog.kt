package com.example.limbuszhcn.automation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.BybusDialog
import com.example.limbuszhcn.rememberLifecycleAtLeast
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

internal data class CruiseTeamChangePrompt(val id:String,val task:Boolean,val name:String,val change:JSONObject) {
    val key get()="$task:$id:${change.optString("current")}:${change.optJSONObject("savedTeam")?.let(CruiseTeamChanges::savedCode)}"
}

/** One reminder per observed revision, shared by the home and cruise screens. */
@Composable internal fun CruiseTeamChangeReminder(visible:Boolean,opening:Int,onChanged:()->Unit={}):Boolean {
    val context=LocalContext.current
    val deferred=rememberDeferred()
    val foreground=rememberLifecycleAtLeast(androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle,
        androidx.lifecycle.Lifecycle.State.RESUMED).value
    var prompt by remember { mutableStateOf<CruiseTeamChangePrompt?>(null) }
    var dismissed by rememberSaveable(opening) { mutableStateOf<String?>(null) }
    LaunchedEffect(visible,opening,foreground,deferred) {
        prompt=null
        if(!visible||!foreground)return@LaunchedEffect
        while(true) {
            val revision=CruiseUiSignal.revision
            val next=withContext(Dispatchers.IO) {runCatching {
                if(!CruiseSettings(context).enabled)return@runCatching null
                val task=CruiseService.snapshot(context)
                if(CruiseRecovery.unfinished(task))task?.let(CruiseShelf::taskChange)
                else AutomationStore(File(context.filesDir,"automation")).previewProfiles().asSequence()
                    .mapNotNull(CruiseShelf::savedChange).firstOrNull{CruiseShelf.token(it) !in deferred}
            }.getOrNull()}
            if(revision!=CruiseUiSignal.revision)continue
            if(next?.key!=prompt?.key)prompt=next
            CruiseUiSignal.awaitChange(revision)
        }
    }
    val current=prompt?.takeIf{visible&&foreground&&CruiseShelf.token(it) !in deferred&&it.key!=dismissed}?:return false
    key(current.key) {
        TeamChangeActions(current, {CruiseShelf.keep(context,CruiseShelf.token(current));dismissed=current.key}) {
            dismissed=current.key
            if(prompt?.key==current.key)prompt=null
            onChanged()
        }
    }
    return true
}

@Composable internal fun TeamChangeActions(current:CruiseTeamChangePrompt,later:()->Unit,gameAttached:Boolean=false,onChanged:()->Unit) {
    val context=LocalContext.current
    val owner=androidx.compose.ui.platform.LocalLifecycleOwner.current
    val scope=owner.lifecycleScope
    var busy by remember(current.key) { mutableStateOf(false) }
    var error by remember(current.key) { mutableStateOf<String?>(null) }
    val inGame=gameAttached||com.example.limbuszhcn.LocalGamePanel.current!=null
    fun choose(restore:Boolean) {if(!busy)scope.launch {
        busy=true;error=null
        runCatching {withContext(Dispatchers.IO) {
            CruiseService.chooseTeamChange(context,current.id,current.change.getString("current"),restore,current.task)
        }}.onSuccess { gameTask ->
            // The service may have left "waiting" before this coroutine runs.
            // Re-open this exact task's game, without issuing a cruise resume.
            if(gameTask!=null&&!inGame&&owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))runCatching {
                context.startActivity(CruiseLaunch.gameIntent(context,gameTask))
            }.onFailure {
                android.widget.Toast.makeText(context,"未能打开游戏，请从首页返回游戏完成恢复",android.widget.Toast.LENGTH_LONG).show()
            }
            onChanged()
        }.onFailure {error=it.message?:"保存失败，请重试"}
        busy=false
    }}
    CruiseTeamChangeDialog(current,busy,error,later,{choose(false)},{choose(true)})
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun CruiseTeamChangeDialog(prompt:CruiseTeamChangePrompt,busy:Boolean,error:String?,
    dismiss:()->Unit,useGame:()->Unit,restore:()->Unit) {
    val changes=CruiseTeamChanges.differences(prompt.change.getJSONObject("savedTeam"),prompt.change.getString("current"))
    val display=LocalConfiguration.current
    val compactLandscape=display.screenHeightDp<480&&display.screenWidthDp>=520
    BybusDialog(guide="team-edit", onDismissRequest={if(!busy)dismiss()},title={Text("游戏编队有变动")},text={
        Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
            Surface(shape=RoundedCornerShape(18.dp),color=C.AccentSoft) {
                Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        CruiseGlyph(CruiseIcon.Crew,C.Accent,Modifier.size(26.dp))
                        Text(prompt.name.ifBlank{"本次巡航编队"},Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,
                            maxLines=2,overflow=TextOverflow.Ellipsis)
                    }
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        changes.forEach {label->Surface(shape=RoundedCornerShape(8.dp),color=C.Panel) {
                            Text(label,Modifier.padding(horizontal=10.dp,vertical=7.dp),style=MaterialTheme.typography.bodyMedium,color=C.Accent)
                        }}
                    }
                }
            }
            if(compactLandscape)Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)){CruiseDialogChoice("使用游戏内编队",CruiseIcon.Check,!busy,primary=true,onClick=useGame)}
                Box(Modifier.weight(1f)){CruiseDialogChoice("恢复已保存编队",CruiseIcon.Sync,!busy,onClick=restore)}
            }else {
                CruiseDialogChoice("使用游戏内编队",CruiseIcon.Check,!busy,primary=true,onClick=useGame)
                CruiseDialogChoice("恢复已保存编队",CruiseIcon.Sync,!busy,onClick=restore)
            }
            error?.let {Text(it,style=MaterialTheme.typography.bodyMedium,color=C.Error)}
        }
    },confirmButton={TextButton(dismiss,Modifier.fillMaxWidth(),enabled=!busy){Text(if(busy)"正在保存" else "稍后决定")}})
}
