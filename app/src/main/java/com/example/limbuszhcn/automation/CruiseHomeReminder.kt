package com.example.limbuszhcn.automation

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.BybusDialog
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import org.json.JSONObject

@Composable internal fun CruiseHomeReminder(task: JSONObject?, opening: Int, launching: String?, visible: Boolean,
    gameRunning:Boolean?=null):Boolean {
    var dismissed by rememberSaveable(opening) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val token=task?.let(CruiseShelf::token)
    val revision=token?:task?.optString("id")
    if (!visible || revision==dismissed || !CruiseRecovery.shouldRemind(task,null,launching)) return false
    val current = requireNotNull(task)
    if(current.has(CruiseTeamChanges.TASK))return false
    val drawer=LocalPendingCruise.current
    if(drawer!=null){
        androidx.compose.runtime.LaunchedEffect(opening,revision) {
            drawer.open(context,current)
            dismissed=revision
        }
        // Reserve the automatic presentation in this composition. Otherwise
        // the previously deferred side tab is drawn once before open() runs.
        return true
    }
    if(token!=null && token in rememberDeferred())return false
    fun dismiss() { dismissed = revision }
    if(current.has("teamDuplicate")){
        PendingTeamChoice(current,null,{dismiss()},{
            context.startActivity(CruiseLaunch.gameIntent(context,current.getString("id")))
        },{android.widget.Toast.makeText(context,it,android.widget.Toast.LENGTH_SHORT).show()})
        return false
    }
    CruiseReminderDialog(current, gameRunning, ::dismiss, {
        dismiss();context.startActivity(Intent(context,AutomationActivity::class.java).putExtra("tab",2)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }, {
            dismiss()
            context.startActivity(CruiseLaunch.gameIntent(context,current.getString("id")))
    }, later={ CruiseShelf.keep(context,token);dismiss() })
    return false
}

internal fun resumeCruise(context:android.content.Context,current:JSONObject,inGame:Boolean) {
    val id=current.optString("id")
    if(!CruiseNotificationResume.eligible(current,id)||current.has(CruiseNotificationResume.KEY))return
    if(inGame) {
        if(!CruiseService.resume(context,id))android.widget.Toast.makeText(
            context,"暂时无法继续，请先核对当前任务",android.widget.Toast.LENGTH_SHORT).show()
    } else context.startActivity(CruiseLaunch.continueIntent(context,id))
}

/** Opening the game alone must remain usable without authorizing any task. */
@Composable internal fun CruiseContinueButton(task:JSONObject?,onOpening:()->Unit={}) {
    val current=task?:return
    val id=current.optString("id")
    if(!CruiseNotificationResume.eligible(current,id))return
    val context=LocalContext.current
    val inGame=com.example.limbuszhcn.LocalGamePanel.current!=null
    val waiting=current.has(CruiseNotificationResume.KEY)
    Button(onClick={
        resumeCruise(context,current,inGame)
        onOpening()
    },enabled=!waiting,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)) {
        Text(when {
            waiting->"正在返回游戏"
            current.has(CruiseTeamRestoration.KEY)->"继续恢复编队"
            else->"继续巡航"
        },maxLines=1)
    }
}

@Composable internal fun CruiseReminderDialog(task: JSONObject, gameRunning: Boolean?, dismiss: () -> Unit,
    details: () -> Unit, openGame: () -> Unit, later:()->Unit=dismiss) {
    val paused = task.optString("status") == "paused"
    val tasks = CruiseProgress.tasks(task)
    val current = tasks.firstOrNull { it.state in setOf("current", "paused", "waiting", "finished") }
    val completed = tasks.count { it.state == "done" }
    val chevronColor = C.Muted
    BybusDialog(guide="run", onDismissRequest = later,
        title = { Text(if (paused) "巡航已暂停" else if(CruiseProgress.navigatorWaiting(task)) "领航待命" else "巡航正在进行") },
        text = {
            Surface(onClick = details, shape = RoundedCornerShape(18.dp), color = C.AccentSoft,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "查看任务" }) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CruiseGlyph(if (paused) CruiseIcon.Pause else CruiseIcon.Compass, modifier = Modifier.size(24.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(current?.title ?: "当前任务", style = MaterialTheme.typography.titleSmall)
                            Text(if(CruiseProgress.navigatorWaiting(task)) task.optString("label") else CruiseProgress.location(task) ?: "已完成 $completed / ${tasks.size} 项",
                                color = C.Muted, style = MaterialTheme.typography.bodySmall)
                        }
                        Canvas(Modifier.size(12.dp, 20.dp)) {
                            val p = Path().apply { moveTo(size.width * .3f, size.height * .3f)
                                lineTo(size.width * .7f, size.height * .5f); lineTo(size.width * .3f, size.height * .7f) }
                            drawPath(p, chevronColor, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                    }
                    LinearProgressIndicator(progress = { completed.toFloat() / tasks.size.coerceAtLeast(1) },
                        modifier = Modifier.fillMaxWidth().height(3.dp), color = C.Accent, trackColor = C.Accent.copy(alpha = .10f))
                    Text("查看任务", style = MaterialTheme.typography.labelMedium, color = C.Accent,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if(CruiseNotificationResume.eligible(task,task.optString("id"))) {
                Spacer(Modifier.height(12.dp))
                CruiseContinueButton(task,dismiss)
            }
        },
        confirmButton = { FilledTonalButton(enabled = gameRunning != null, onClick = openGame, modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)) {
            Text(CruiseRecovery.gameAction(gameRunning), style = MaterialTheme.typography.labelLarge)
        } },
        dismissButton = { TextButton(onClick = later, modifier = Modifier.fillMaxWidth()) { Text("稍后") } })
}
