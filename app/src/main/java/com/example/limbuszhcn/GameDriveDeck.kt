package com.example.limbuszhcn

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.automation.CruiseGlyph
import com.example.limbuszhcn.automation.CruiseIcon
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.delay

/** The two controls have stable owners and never exchange places. Their shared
 * perforation moves; neither a tap on the seam nor scrolling the label can start a task. */
@Composable internal fun GameDriveDeck(
    active:Boolean,solo:Boolean,paused:Boolean,smart:Boolean,interactive:Boolean,
    canPause:Boolean,changeHelm:(Boolean)->Unit,pause:()->Unit,
    start:@Composable (Modifier, Boolean)->Unit
) {
    val separate=active && solo
    val mix by animateFloatAsState(when{separate->-1f;active->1f;else->0f},
        tween(340,easing=CubicBezierEasing(.22f,.82f,.16f,1f)),label="联动票面")
    val tint by animateColorAsState(if(smart)C.AccentSoft else C.Background,tween(230),label="领航纸色")
    val seam=C.Line
    val scale=LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("game-drive")
        .clip(RoundedCornerShape(16.dp)).background(tint)
        .border(1.dp,seam.copy(alpha=.6f),RoundedCornerShape(16.dp))
        .padding(5.dp)) {
        val atRest=maxWidth*.5f
        val launchStub=minOf(62.dp,maxWidth*.31f)
        val helmStub=minOf(98.dp,maxWidth*.36f)
        val startWidth=atRest+(if(mix<0)atRest-launchStub else maxWidth-helmStub-atRest)*mix
        val height=if(scale>1.25f)58.dp else 48.dp
        val narrow=scale>1.18f||maxWidth<263.dp||active
        val title=if(narrow)"领航" else "战斗领航"
        val pauseLabel=if(paused)"继续" else "暂停"
        val icon=if(paused)CruiseIcon.Start else CruiseIcon.Pause
        Row(Modifier.fillMaxWidth().height(height),verticalAlignment=Alignment.CenterVertically) {
            val left=Modifier.width(startWidth-5.dp).fillMaxHeight()
            if(!active || separate)start(left,startWidth<94.dp || separate&&startWidth<127.dp)
            else DriveAction(left,pauseLabel+"巡航",icon,canPause,pause)
            Canvas(Modifier.width(10.dp).fillMaxHeight(.69f)) {
                drawLine(seam,Offset(center.x,0f),Offset(center.x,size.height),1.dp.toPx(),
                    pathEffect=PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(),3.dp.toPx())))
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                val line=maxWidth>=(if(narrow)59.dp+29.dp*scale else 59.dp+56.dp*scale)
                val space=maxWidth
                Row(Modifier.fillMaxSize(),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.Center) {
                    if(separate && space>=104.dp) {
                        DriveAction(Modifier.weight(1f).fillMaxHeight(),pauseLabel+"领航",
                            icon,canPause,pause,plain=true,compact=space<136.dp || scale>1.32f)
                    } else if(line) {
                        ControlText(title,Modifier.weight(1f,fill=false),color=C.Ink,
                            style=MaterialTheme.typography.labelLarge,fontWeight=FontWeight.SemiBold)
                        Spacer(Modifier.width(5.dp))
                    }
                    Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                        Switch(smart,changeHelm,Modifier.testTag("drive-helm")
                            .semantics{contentDescription="战斗领航"},enabled=interactive,
                            thumbContent={CruiseGlyph(CruiseIcon.Compass,if(smart)MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surface,Modifier.size(if(smart)16.dp else 12.dp))})
                    }
                }
            }
        }
    }
}

@Composable internal fun DriveAction(
    modifier:Modifier,label:String,icon:CruiseIcon,enabled:Boolean,tap:()->Unit,
    compact:Boolean=false,plain:Boolean=false,busy:Boolean=false
){
    val shape=RoundedCornerShape(11.dp)
    val scheme=MaterialTheme.colorScheme
    val bg=if(plain)Color.Transparent else scheme.primary
    val fg=if(plain)C.Ink else scheme.onPrimary
    Button(tap,modifier.then(if(compact)Modifier.semantics{contentDescription=label} else Modifier),
        shape=shape,enabled=enabled,contentPadding=PaddingValues(horizontal=4.dp,vertical=0.dp),
        colors=ButtonDefaults.buttonColors(containerColor=bg,contentColor=fg)) {
        if(busy)CircularProgressIndicator(Modifier.size(19.dp),strokeWidth=2.dp,color=fg)
        else if(compact)Column(horizontalAlignment=Alignment.CenterHorizontally) {
            CruiseGlyph(icon,LocalContentColor.current,Modifier.size(16.dp))
            ControlText(if(label=="开始巡航")"巡航" else label.take(2),style=MaterialTheme.typography.labelMedium)
        }else{
            CruiseGlyph(icon,LocalContentColor.current,Modifier.size(17.dp))
            Spacer(Modifier.width(5.dp))
            ControlText(label,Modifier.weight(1f,fill=false),style=MaterialTheme.typography.titleSmall)
        }
    }
}

internal enum class DriveEnd { Task, Feature, Game }

/** Local two-step confirmation. The review is bound to the task that opened it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun GameEndRail(
    session:String?,solo:Boolean,enabled:Boolean,finish:(DriveEnd)->Unit
) {
    val active=session!=null
    var armed by remember(session,solo,enabled){mutableStateOf<DriveEnd?>(null)}
    var ready by remember(armed){mutableStateOf(false)}
    val access=LocalAccessibilityManager.current
    val duration=access?.calculateRecommendedTimeoutMillis(7000,containsText=true,containsControls=true)?:7000L
    val review=armed
    val opacity=remember{Animatable(1f)}
    val expose=remember{BringIntoViewRequester()}
    LaunchedEffect(review){
        if(review!=null){
            opacity.snapTo(.66f)
            opacity.animateTo(1f,tween(165))
            delay(100)
            expose.bringIntoView()
            delay(100)
            ready=true
            delay(duration)
            armed=null
        }else opacity.animateTo(1f,tween(120))
    }
    BackHandler(review!=null){armed=null}
    val color by animateColorAsState(if(review==null)C.Panel else C.Error.copy(alpha=.08f),tween(200),label="结束确认底色")
    val task=if(solo)"领航" else "巡航"
    val big=LocalDensity.current.fontScale>1.22f
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("game-end").bringIntoViewRequester(expose).animateContentSize(tween(230))
        .clip(RoundedCornerShape(16.dp)).background(color).padding(horizontal=5.dp,vertical=4.dp)){
        val ask=when(review){
            DriveEnd.Feature->"关闭巡航功能？"
            DriveEnd.Task->"结束"+task+"？"
            DriveEnd.Game->if(active)"暂停"+task+"并退出游戏？" else "结束游戏？"
            null->""
        }
        val row=Modifier.fillMaxWidth().heightIn(min=if(big)56.dp else 50.dp)
            .graphicsLayer{alpha=opacity.value;translationY=(1f-opacity.value)*8.dp.toPx()}
        if(review!=null){
            val confirm:@Composable RowScope.()->Unit={
                Button({if(ready&&armed==review){armed=null;finish(review)}},Modifier.weight(1f).heightIn(min=48.dp),
                    enabled=ready,shape=RoundedCornerShape(12.dp),contentPadding=PaddingValues(horizontal=6.dp),
                    colors=ButtonDefaults.buttonColors(containerColor=C.Error)){
                    ControlText(if(review==DriveEnd.Feature)"确认关闭" else "确认结束")
                }
                TextButton({armed=null},Modifier.weight(1f).heightIn(min=48.dp),
                    contentPadding=PaddingValues(horizontal=4.dp)){ControlText("取消")}
            }
            Column(Modifier.fillMaxWidth()){
                Text(ask,style=MaterialTheme.typography.titleSmall,
                    modifier=Modifier.padding(horizontal=10.dp,vertical=6.dp),color=C.Ink)
                Row(row,horizontalArrangement=Arrangement.spacedBy(12.dp),
                    verticalAlignment=Alignment.CenterVertically,content=confirm)
            }
        }else Column(verticalArrangement=Arrangement.spacedBy(7.dp)){
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                if(active)EndButton(Modifier.weight(1f),DriveEnd.Task,"结束"+task){armed=it}
                EndButton(Modifier.weight(1f),DriveEnd.Game,"结束游戏"){armed=it}
            }
            if(active)EndButton(Modifier.fillMaxWidth(),DriveEnd.Feature,"关闭巡航功能"){armed=it}
        }
    }
}

@Composable private fun EndButton(modifier:Modifier,which:DriveEnd,title:String,arm:(DriveEnd)->Unit) {
    val ink=when(which) {
        DriveEnd.Task->C.OnAccentSoft
        DriveEnd.Game->C.Error
        DriveEnd.Feature->C.Muted
    }
    val fill=when(which){
        DriveEnd.Task->C.AccentSoft.copy(alpha=.78f)
        DriveEnd.Game->C.Error.copy(alpha=.085f)
        DriveEnd.Feature->C.Background
    }
    val stroke=if(which==DriveEnd.Feature)C.Line else ink.copy(.23f)
    Surface(onClick={arm(which)},modifier=modifier.heightIn(min=48.dp).testTag("end-"+which.name),
        shape=RoundedCornerShape(12.dp),border=BorderStroke(1.dp,stroke),color=fill,contentColor=ink) {
        Row(Modifier.padding(horizontal=6.dp,vertical=8.dp),horizontalArrangement=Arrangement.Center,
            verticalAlignment=Alignment.CenterVertically) {
            if(which==DriveEnd.Feature)Canvas(Modifier.size(16.dp)){
                val w=size.minDimension
                drawArc(ink,-53f,286f,false,Offset(w*.11f,w*.12f),androidx.compose.ui.geometry.Size(w*.78f,w*.78f),
                    style=androidx.compose.ui.graphics.drawscope.Stroke(w*.092f,cap=androidx.compose.ui.graphics.StrokeCap.Round))
                drawLine(ink,Offset(w*.5f,w*.04f),Offset(w*.5f,w*.47f),w*.096f,androidx.compose.ui.graphics.StrokeCap.Round)
            } else LauncherGlyph(if(which==DriveEnd.Game)Glyph.Gamepad else Glyph.Stop,ink,Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
            ControlText(title,Modifier.weight(1f,fill=false),style=MaterialTheme.typography.labelLarge,
                fontWeight=FontWeight.SemiBold,color=ink)
        }
    }
}
