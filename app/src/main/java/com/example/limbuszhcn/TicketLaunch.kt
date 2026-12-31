package com.example.limbuszhcn

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.limbuszhcn.automation.*
import com.example.limbuszhcn.container.GameWindowStore
import com.example.limbuszhcn.mods.ExtensionControl
import com.example.limbuszhcn.mods.ExtensionGate
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import java.io.File
import kotlinx.coroutines.*
import org.json.JSONObject

internal data class TicketReview(val request:CruiseOverlayStart, val team:AutomationProfile,
    val inventory:JSONObject?,val warning:String?,val portrait:Boolean)

internal fun prepareTicket(context:Context,portrait:Boolean,allowSolo:Boolean=false):TicketReview {
    val draft=CruisePresetSelection.load(context)
    val team=AutomationStore(File(context.filesDir,"automation")).profiles().singleOrNull{it.id==draft.profile}
    val request=CruiseOverlayStart.prepare(draft,team,CruiseService.snapshot(context),allowSolo)
    val plan=request.settings
    val warning=if(plan.mirror && !plan.strategy.spendStartStarlight) {
        val raw=AutomationStore(File(context.filesDir,"automation-runtime")).read("snapshot.json")
        CruiseStartBuffs.startupWarning(CruiseFrame.read(raw,SystemClock.elapsedRealtime()),plan.strategy)
    } else null
    return TicketReview(request,requireNotNull(team),CruiseInventory.load(context),warning,portrait)
}

internal class TicketEntry(val preparing:Boolean,val covering:Boolean,private val request:()->Unit) {
    operator fun invoke()=request()
}

@Composable internal fun rememberTicketLaunch(fx:HomeFx,state:LauncherUiState,launch:()->Unit,
    returnHome:suspend (Boolean)->Boolean):TicketEntry {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val app=context.applicationContext
    val active by rememberUpdatedState(state)
    val currentLaunch by rememberUpdatedState(launch)
    var preparing by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<TicketReview?>(null) }
    var pending by remember { mutableStateOf<Pair<TicketReview,Boolean>?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    val cruiseEnabled=rememberCruiseEnabled()
    val drawer=LocalPendingCruise.current
    LaunchedEffect(cruiseEnabled) { if(!cruiseEnabled)fx.chooseCruise(false) }
    fun depart(portrait:Boolean,checked:TicketReview?=null,exit:Boolean=false) {
        if(fx.locked||active.busy)return
        fx.locked=true
        scope.launch {
            val store=GameWindowStore(app.filesDir.toPath())
            var armed=false
            try {
                ensureActive()
                if(active.busy || active.rootImportOffer) return@launch
                // A collapsed preview is still the same player. Moving its task to front
                // would expose landscape for a frame before the window-mode observer runs.
                if(checked==null && returnHome(portrait))return@launch
                // A reviewed plan is armed only after MainActivity claims its exact task.
                if(checked==null) {
                    store.prepareLaunch(portrait)
                    armed=portrait
                }
                if(checked!=null) {
                    val request=checked.request
                    val id=withContext(Dispatchers.IO) {
                        CruiseService.begin(app,request.policy,request.plan,exitAfter=exit,ticketStart=request)
                        requireNotNull(CruiseService.snapshot(app)?.optString("id")?.takeIf { it.isNotBlank() })
                    }
                    context.startActivity(CruiseLaunch.intent(context,id))
                }else currentLaunch()
                armed=false
            }catch(e:CancellationException){throw e}
            catch(e:Exception){failure=e.message?:"未能启动，请检查任务设置"}
            finally {
                if(armed)runCatching {store.write(1)}
                fx.locked=false
            }
        }
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){ granted ->
        val item=pending;pending=null
        if(granted && item!=null)depart(item.first.portrait,item.first,item.second)
        else failure="允许通知后才可开始巡航。"
    }
    review?.let { item ->
        val request=item.request
        CruiseStartDialog(request.settings,item.team,item.inventory,dismiss={review=null},start={ exit->
            review=null
            if(Build.VERSION.SDK_INT>=33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) {
                pending=item to exit
                permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }else depart(item.portrait,item,exit)
        },gameOnly={review=null;depart(item.portrait)},
            editTasks={review=null;context.startActivity(Intent(context,AutomationActivity::class.java))},
            openingWarning=item.warning,settlementLimit=request.settlementLimit,onLimit={limit->
            review=item.copy(request=request.withSettlementLimit(limit))
        })
    }
    failure?.let { message ->
        BybusDialog(guide="start", onDismissRequest={failure=null}, title={Text("启动前检查")}, text={
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text(message)
                OutlinedButton({failure=null;depart(fx.portrait)},Modifier.fillMaxWidth().heightIn(min=48.dp)){
                    Text("只进游戏，本次不巡航")
                }
            }
        },
            confirmButton={ TextButton({
                failure=null
                context.startActivity(Intent(context,AutomationActivity::class.java))
            }){ Text("任务设置") } },
            dismissButton={TextButton({failure=null}){Text("取消")}})
    }
    return TicketEntry(preparing,preparing || review!=null || pending!=null || failure!=null || drawer?.requested!=null) {
        if(!preparing && !fx.locked && !active.busy && review==null && pending==null && failure==null) {
            if(!cruiseEnabled || !fx.cruise) depart(fx.portrait)
            else {
                preparing=true
                val portrait=fx.portrait
                scope.launch {
                    try {
                        val previous=withContext(Dispatchers.IO){CruiseService.snapshot(app)}
                        if(drawer!=null && previous!=null && CruiseRecovery.unfinished(previous))
                            drawer.open(app,previous) { depart(portrait) }
                        else review=withContext(Dispatchers.IO){ prepareTicket(app,portrait) }
                    }
                    catch(e:CancellationException){throw e}
                    catch(e:Exception){failure=e.message?:"请检查编队与任务设置"}
                    finally {preparing=false}
                }
            }
        }
    }
}

@Composable internal fun TicketOptions(fx:HomeFx,busy:Boolean,modifier:Modifier=Modifier,side:Boolean=false) {
    val ctx=LocalContext.current
    val settings=remember(ctx){CruiseSettings(ctx)}
    val enabled=rememberCruiseEnabled()
    var risk by remember {mutableStateOf(false)}
    val available=!busy && !fx.locked
    val tabs:@Composable ()->Unit={
        @Composable fun strip(key:String,title:String,description:String,glyph:Glyph,on:Boolean,change:(Boolean)->Unit) {
            PullTicket(key,title,description,glyph,on,available,side,change)
        }
        strip("portrait",if(side)"内嵌" else "竖屏",if(side)"横屏内嵌启动" else "竖屏启动",Glyph.Rotate,fx.portrait) { fx.choosePortrait(it) }
        if(BuildConfig.CRUISE_AVAILABLE)strip("cruise","巡航","巡航启动",Glyph.Cruise,enabled&&fx.cruise) {
            if(it&&!enabled)risk=true else fx.chooseCruise(it)
        }
        if(BuildConfig.MODS_AVAILABLE) {
            ExtensionControl(ExtensionGate.MODS){ on,change->strip("mods","Mod","启用 Mod",Glyph.Apps,on,change) }
            ExtensionControl(ExtensionGate.MUSIC){ on,change->strip("music","音乐","启用背景音乐",Glyph.Music,on,change) }
        }
    }
    if(side)Column(modifier.spot("options"),verticalArrangement=Arrangement.spacedBy(12.dp)){tabs()}
    else Row(modifier.fillMaxWidth().spot("options").padding(horizontal=10.dp),
        horizontalArrangement=Arrangement.SpaceEvenly){tabs()}
    if(risk)CruiseRiskDialog({risk=false}) {
        settings.acknowledged=true;settings.enabled=true;fx.chooseCruise(true);risk=false
    }
}

// The gesture stays on a stationary hit area. Moving the finger back above the
// detent, cancellation and a second pointer all release without toggling.
@Composable private fun PullTicket(key:String,title:String,description:String,glyph:Glyph,
                                   on:Boolean,enabled:Boolean,side:Boolean,change:(Boolean)->Unit) {
    val density=LocalDensity.current
    val view=LocalView.current
    var last by remember(key){mutableStateOf(on)}
    LaunchedEffect(on) {
        if(last!=on) {
            last=on
            ticketFeedback(view)
        }
    }
    val action by rememberUpdatedState(change)
    val threshold=with(density){PassModel.pullThreshold.dp.toPx()}
    val rest=with(density){if(on)12.dp.toPx() else 0f}
    var drag by remember(key){mutableFloatStateOf(0f)}
    var captured by remember(key){mutableStateOf(false)}
    val settle=animateFloatAsState(rest+drag,if(captured)snap() else spring(.62f,530f),label="ticket drop")
    val dark=C.Background.luminance()<.5f
    val active=if(dark)Color(0xffb7d3c0) else Color(0xff315a4c)
    val paper by androidx.compose.animation.animateColorAsState(
        if(on)active else if(dark)Color(0xff2b342f) else Color(0xfffdfefb),tween(180),label="paper")
    val ink by androidx.compose.animation.animateColorAsState(
        if(on)C.Panel else C.Ink,tween(180),label="ticket ink")
    val source=remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val height=(106f + (density.fontScale-1).coerceIn(0f,1f)*16f).dp
    val edge=C.Line
    val arrow=animateFloatAsState(if(drag>=threshold)180f else 0f,tween(140),label="pull threshold")
    val bounds=if(side)Modifier.fillMaxWidth().height(50.dp) else Modifier.width(52.dp).height(height+28.dp)
    Box(bounds.clipToBounds()) {
        val hit=if(side)Modifier.fillMaxSize() else Modifier.fillMaxWidth().height(height+12.dp)
        Box(hit
            .toggleable(value=on,interactionSource=source,indication=null,enabled=enabled,
                role=Role.Switch,onValueChange=change)
            .semantics {contentDescription=description; stateDescription=if(on)"已开启" else "已关闭"}
            .pointerInput(key,on,enabled,threshold,side) {
                if(!enabled)return@pointerInput
                try {
                    awaitEachGesture {
                        val start=awaitFirstDown(requireUnconsumed=false)
                        val slop=viewConfiguration.touchSlop
                        var notified=false
                        while(true) {
                            val c=awaitPointerEvent().changes.singleOrNull() ?: break
                            if(c.id!=start.id || c.isConsumed)break
                            val move=c.position-start.position
                            val delta=if(side)Offset(move.y,move.x) else move
                            if(!captured) {
                                if(!c.pressed)break
                                if(delta.getDistance()<=slop)continue
                                if(delta.y<=kotlin.math.abs(delta.x))break
                                captured=true
                            }
                            c.consume()
                            if(!c.pressed) {
                                if(PassModel.pullReady(delta.x,delta.y,threshold))action(!on)
                                break
                            }
                            val ready=PassModel.pullReady(delta.x,delta.y,threshold)
                            if(ready && !notified) {
                                view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                                notified=true
                            }
                            drag=if(delta.y<=kotlin.math.abs(delta.x))0f else
                                delta.y.coerceIn(0f,threshold)+(delta.y-threshold).coerceIn(0f,threshold)*.22f
                        }
                        captured=false;drag=0f
                    }
                }finally {captured=false;drag=0f}
            }) {
            // Extra paper above the slit stays clipped when the strip is pulled down.
            if(side) {
                Row(Modifier.width(108.dp).fillMaxHeight().graphicsLayer {translationX=settle.value;alpha=1f}
                    .spot(key).guideTarget(description).drawWithCache {
                        val shape=Path().apply {
                            moveTo(-50.dp.toPx(),1f)
                            for(i in 0..14)lineTo(size.width-(if(i%2==0)4.dp.toPx() else 1.dp.toPx()),1f+(size.height-2)*i/14f)
                            lineTo(-50.dp.toPx(),size.height-1f);close()
                        }
                        val dash=PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(),3.dp.toPx()))
                        onDrawBehind {
                            drawPath(shape,paper)
                            drawPath(shape,edge,style=androidx.compose.ui.graphics.drawscope.Stroke(.65.dp.toPx()))
                            val x=size.width-29.dp.toPx()
                            drawLine(ink.copy(.35f),Offset(x,5.dp.toPx()),Offset(x,size.height-5.dp.toPx()),1.dp.toPx(),pathEffect=dash)
                        }
                    }.padding(start=10.dp,end=9.dp),verticalAlignment=Alignment.CenterVertically){
                    LauncherGlyph(glyph,ink,Modifier.size(17.dp))
                    Text(title,Modifier.weight(1f),textAlign=androidx.compose.ui.text.style.TextAlign.Center,
                        color=ink,fontSize=14.sp,maxLines=1)
                    Spacer(Modifier.width(7.dp))
                    LauncherGlyph(if(on)Glyph.Check else Glyph.Chevron,ink,Modifier.size(14.dp))
                }
            } else Column(Modifier.fillMaxWidth().height(height).graphicsLayer {
                translationY=settle.value
                alpha=1f
            }.spot(key).guideTarget(description).drawWithCache {
                val tooth=3.dp.toPx()
                val paperPath=Path().apply {
                    moveTo(1.dp.toPx(),-52.dp.toPx())
                    lineTo(size.width-1.dp.toPx(),-52.dp.toPx())
                    for(i in 0..14)lineTo(size.width-1.dp.toPx()-(size.width-2.dp.toPx())*i/14f,
                        size.height-2.dp.toPx()-if(i%2==0)tooth else 0f)
                    close()
                }
                val outline=androidx.compose.ui.graphics.drawscope.Stroke(.7.dp.toPx())
                val holes=PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(),2.5.dp.toPx()))
                onDrawBehind {
                    drawPath(paperPath,paper)
                    drawPath(paperPath,if(on)active else edge,style=outline)
                    val y=size.height-31.dp.toPx()
                    drawLine(ink.copy(alpha=.3f),Offset(6.dp.toPx(),y),Offset(size.width-6.dp.toPx(),y),
                        .85.dp.toPx(),pathEffect=holes)
                }
            }.padding(top=14.dp,bottom=8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                LauncherGlyph(glyph,ink,Modifier.size(19.dp))
                Spacer(Modifier.height(6.dp))
                Text(title,color=ink,fontSize=14.sp,fontWeight=androidx.compose.ui.text.font.FontWeight.SemiBold,
                    lineHeight=16.sp,maxLines=1)
                Spacer(Modifier.weight(1f))
                Box(Modifier.height(22.dp),contentAlignment=Alignment.Center) {
                    if(on)LauncherGlyph(Glyph.Check,ink,Modifier.size(15.dp))
                    else LauncherGlyph(Glyph.Chevron,ink.copy(alpha=.72f),Modifier.size(15.dp)
                        .graphicsLayer { rotationZ=90f+arrow.value })
                }
            }
        }
        if(side)Box(Modifier.fillMaxHeight().width(8.dp).background(
            Brush.horizontalGradient(listOf(Color.Black.copy(alpha=.11f),Color.Transparent))))
        else Box(Modifier.fillMaxWidth().height(9.dp)
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha=if(dark).25f else .11f),Color.Transparent))))
    }
}


@Suppress("DEPRECATION")
private fun ticketFeedback(view:android.view.View) {
    val context=view.context
    if(!view.isHapticFeedbackEnabled ||
        android.provider.Settings.System.getInt(context.contentResolver,
            android.provider.Settings.System.HAPTIC_FEEDBACK_ENABLED,1)==0)return
    val vibrator=context.getSystemService(android.os.Vibrator::class.java)
    val sent=runCatching {
        if(vibrator?.hasVibrator()!=true)return@runCatching false
        val effect=android.os.VibrationEffect.createOneShot(22,android.os.VibrationEffect.DEFAULT_AMPLITUDE)
        val attrs=android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        vibrator.vibrate(effect,attrs)
        true
    }.getOrDefault(false)
    if(!sent)view.performHapticFeedback(if(Build.VERSION.SDK_INT>=30)android.view.HapticFeedbackConstants.CONFIRM
        else android.view.HapticFeedbackConstants.VIRTUAL_KEY)
}
