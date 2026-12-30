package com.example.limbuszhcn

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import com.example.limbuszhcn.automation.*
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Review the same frozen ticket as a cold start, but keep the existing game,
 * render surface and host. No launch intent is required to start the service. */
@Composable internal fun GameCruiseStart(
    modifier:Modifier,ready:Boolean,enabled:Boolean,settings:CruiseSettings,
    canConfirm:Boolean,openTasks:()->Unit,started:(JSONObject)->Unit,compact:Boolean=false,
    control:(@Composable (Modifier,Boolean,Boolean,()->Unit)->Unit)?=null
) {
    val app=LocalContext.current.applicationContext
    val life=LocalLifecycleOwner.current.lifecycle
    val live by rememberUpdatedState(canConfirm)
    val scope=rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var risk by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<TicketReview?>(null) }
    var pending by remember { mutableStateOf<Pair<TicketReview,Boolean>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    fun prepare() {
        if(busy || !ready || review!=null || pending!=null)return
        busy=true
        scope.launch {
            try { review=withContext(Dispatchers.IO) { prepareTicket(app,true,allowSolo=true) } }
            catch(e:CancellationException){throw e}
            catch(e:Exception){error=e.message?:"请先选好编队与任务"}
            finally{busy=false}
        }
    }
    fun start(item:TicketReview,exit:Boolean) {
        if(busy)return
        busy=true
        scope.launch {
            try {
                life.withResumed { check(live){"游戏画面正在重新连接，请稍后再试"} }
                val run=withContext(Dispatchers.IO) {
                    val req=item.request
                    check(settings.enabled){"请先启用巡航"}
                    CruiseService.begin(app,req.policy,req.plan,exitAfter=exit,ticketStart=req)
                    requireNotNull(CruiseService.snapshot(app))
                }
                started(run)
            } catch(e:CancellationException){throw e}
            catch(e:Exception){error=e.message?:"请先核对任务设置"}
            finally{busy=false}
        }
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){ granted ->
        val next=pending
        pending=null
        if(granted && next!=null)start(next.first,next.second)
        else if(next!=null)error="请允许 BYBUS 发送巡航通知"
    }
    val click:()->Unit={
        if(!enabled&&!settings.acknowledged)risk=true
        else { if(!enabled)settings.enabled=true;prepare() }
    }
    val action=modifier.guideTarget("开始巡航")
    if(control!=null)control(action,ready&&!busy&&pending==null,busy,click)
    else DriveAction(action,"开始巡航",CruiseIcon.Start,ready&&!busy&&pending==null,
        tap=click,compact=compact,busy=busy)
    if(risk)CruiseRiskDialog({risk=false}) {
        risk=false
        settings.acknowledged=true
        settings.enabled=true
        prepare()
    }
    review?.let { item->
        val req=item.request
        CruiseStartDialog(req.settings,item.team,item.inventory,dismiss={review=null},start={exit->
            if(review!=null && !busy && pending==null) {
                review=null
                if(Build.VERSION.SDK_INT>=33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) {
                    pending=item to exit
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else start(item,exit)
            }
        },editTasks={review=null;openTasks()},openingWarning=item.warning,settlementLimit=req.settlementLimit,
          onLimit={review=item.copy(request=req.withSettlementLimit(it))},replacesSolo=req.replacesSolo)
    }
    error?.let{message->
        BybusDialog(guide="start",onDismissRequest={error=null},title={Text("启动前检查")},text={Text(message)},
            confirmButton={Button({error=null;openTasks()}){Text("任务设置")}},
            dismissButton={TextButton({error=null}){Text("取消")}})
    }
}
