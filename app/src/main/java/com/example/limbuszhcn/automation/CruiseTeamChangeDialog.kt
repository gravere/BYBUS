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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

internal data class CruiseTeamChangePrompt(val id:String,val task:Boolean,val name:String,val change:JSONObject) {
    val key get()="$task:$id:${change.optString("current")}:${change.optJSONObject("savedTeam")?.optString("team_code")}"
}

/** One reminder per observed revision, shared by the home and cruise screens. */
@Composable internal fun CruiseTeamChangeReminder(visible:Boolean,opening:Int,onChanged:()->Unit={}):Boolean {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val foreground=rememberLifecycleAtLeast(androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle,
        androidx.lifecycle.Lifecycle.State.RESUMED).value
    var prompt by remember { mutableStateOf<CruiseTeamChangePrompt?>(null) }
    var dismissed by rememberSaveable(opening) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(visible,opening,foreground) {
        if(!visible||!foreground)return@LaunchedEffect
        while(true) {
            val next=withContext(Dispatchers.IO) {runCatching {
                if(!CruiseSettings(context).enabled)return@runCatching null
                val task=CruiseService.snapshot(context)
                val change=task?.optJSONObject(CruiseTeamChanges.TASK)
                when {
                    change!=null->CruiseTeamChangePrompt(task.getString("id"),true,task.optJSONObject("teamSnapshot")?.optString("profileName").orEmpty(),change)
                    CruiseRecovery.unfinished(task)->null
                    else->AutomationStore(File(context.filesDir,"automation")).profiles().firstOrNull{it.configuration.has(CruiseTeamChanges.SAVED)}
                        ?.let {CruiseTeamChangePrompt(it.id,false,it.displayName,it.configuration.getJSONObject(CruiseTeamChanges.SAVED))}
                }
            }.getOrNull()}
            if(!busy&&next?.key!=prompt?.key){prompt=next;error=null}
            delay(1200)
        }
    }
    val current=prompt?.takeIf{visible&&foreground&&it.key!=dismissed}?:return false
    fun choose(restore:Boolean) {if(!busy)scope.launch {
        busy=true;error=null
        runCatching {withContext(Dispatchers.IO) {
            if(current.task)CruiseService.chooseTeamChange(context,current.id,current.change.getString("current"),restore)
            else AutomationStore(File(context.filesDir,"automation")).chooseGameChange(current.id,current.change.getString("current"),restore)
        }}.onSuccess {
            dismissed=current.key;prompt=null;onChanged()
            if(!current.task&&restore) {
                runCatching {
                    CruiseService.prepareTeamsOnLaunch(context)
                    CruiseService.snapshot(context)?.optString("id")?.takeIf{it.isNotBlank()}?.let {
                        context.startActivity(CruiseLaunch.intent(context,it))
                    }
                }.onFailure {
                    android.widget.Toast.makeText(context,"编队已保存，请从首页启动游戏完成恢复",android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }.onFailure {error=it.message?:"保存失败，请重试"}
        busy=false
    }}
    CruiseTeamChangeDialog(current,busy,error,{dismissed=current.key},{choose(false)},{choose(true)})
    return true
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun CruiseTeamChangeDialog(prompt:CruiseTeamChangePrompt,busy:Boolean,error:String?,
    dismiss:()->Unit,useGame:()->Unit,restore:()->Unit) {
    val changes=CruiseTeamChanges.differences(prompt.change.getJSONObject("savedTeam"),prompt.change.getString("current"))
    val display=LocalConfiguration.current
    val compactLandscape=display.screenHeightDp<480&&display.screenWidthDp>=520
    BybusDialog(onDismissRequest={if(!busy)dismiss()},title={Text("游戏编队有变动")},text={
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
