package com.example.limbuszhcn.automation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ControlText
import com.example.limbuszhcn.guideTarget
import com.example.limbuszhcn.Glyph
import com.example.limbuszhcn.LauncherGlyph
import com.example.limbuszhcn.LocalGamePanel
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import com.example.limbuszhcn.ui.theme.CraftEase
import org.json.JSONObject

@Composable private fun RowScope.TaskAction(title:String,icon:Glyph,labelWidth:Dp,primary:Boolean=false,
    danger:Boolean=false,enabled:Boolean=true,compact:Boolean=false,onClick:()->Unit) {
    val shape=RoundedCornerShape(15.dp)
    val tint=when{
        !enabled->C.Muted
        primary->MaterialTheme.colorScheme.onSecondary
        danger->C.Error
        else->C.Ink
    }
    val color by animateColorAsState(when{
        !enabled->C.Line.copy(.16f)
        primary->C.Accent
        danger->C.Error.copy(.085f)
        else->C.AccentSoft
    },tween(160),label="巡航操作")
    val layout=Modifier.weight(1f).fillMaxHeight().guideTarget(title).heightIn(min=56.dp).clip(shape).background(color)
        .clickable(enabled=enabled,role=Role.Button,onClick=onClick).padding(horizontal=4.dp,vertical=10.dp)
    // Use a measured, integral text box. The natural single-line advance on
    // some density/font combinations is a fraction wider than the rounded box.
    val labelBox=if(compact)Modifier.fillMaxWidth() else Modifier.width(labelWidth)
    if(compact)Column(layout,horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(6.dp,Alignment.CenterVertically)) {
        LauncherGlyph(icon,tint,Modifier.size(20.dp))
        Text(title,modifier=labelBox,style=MaterialTheme.typography.titleSmall,color=tint,textAlign=TextAlign.Center)
    }else Row(layout,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp,Alignment.CenterHorizontally)) {
        LauncherGlyph(icon,tint,Modifier.size(19.dp))
        Text(title,modifier=labelBox,style=MaterialTheme.typography.titleSmall,color=tint,textAlign=TextAlign.Center)
    }
}

@Composable internal fun CruiseTicketCard(task:JSONObject,gameRunning:Boolean?,busy:Boolean=false,
    onPause:()->Unit,onGame:()->Unit,onEnd:()->Unit,review:()->Unit,
    onExit:((Boolean)->Unit)?=null,onObserve:(()->Unit)?=null) {
    val context=LocalContext.current
    val embedded=LocalGamePanel.current!=null
    val paused=task.optString("status")=="paused"
    val waiting=task.has(CruiseNotificationResume.KEY)
    val blocked=task.has("teamDuplicate")||task.has(CruiseTeamChanges.TASK)
    val token=remember(task){CruiseShelf.token(task)}
    val stored=paused&&token!=null&&token in rememberDeferred()
    val prepared=task.optBoolean("smartOnly")&&CruiseProgress.navigatorWaiting(task)
    val status=when {
        blocked->"待核对"
        waiting->"正在返回"
        prepared->"领航待命"
        paused->"已暂停"
        task.optString("status")=="recovering"->"正在定位"
        else->"进行中"
    }
    val progress=remember(task){CruiseProgress.notificationProgress(task)}
    val fraction by animateFloatAsState((progress.second.toFloat()/progress.first.coerceAtLeast(1)).coerceIn(0f,1f),
        tween(260,easing=CraftEase),label="当前任务进度")
    val location=remember(task){CruiseProgress.location(task)?:CruisePlanRunner.progress(task)
        ?:if(task.optBoolean("smartOnly"))"独立领航" else "战斗 · 第 ${task.optInt("turns")} 回合"}
    val label=task.optString("label")
    val note=if(paused && task.optBoolean("popupPaused"))
        task.optJSONObject("popupLast")?.optString("description").orEmpty().replace(Regex("<[^>]*>"),"") else ""
    val cut=C.Background
    Surface(modifier=Modifier.fillMaxWidth().testTag("current-task"),color=C.Panel,contentColor=C.Ink,
        shape=RoundedCornerShape(24.dp),border=BorderStroke(.8.dp,C.Line.copy(.5f))) {
        Column(Modifier.fillMaxWidth().animateContentSize(tween(215,easing=CraftEase))) {
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(C.AccentSoft.copy(.58f),C.Panel)))
                .padding(start=18.dp,end=18.dp,top=17.dp,bottom=6.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                    CruiseGlyph(if(paused)CruiseIcon.Pause else CruiseIcon.Compass,C.Accent,Modifier.size(21.dp))
                    ControlText("当前任务",Modifier.weight(1f).guideTarget("当前任务"),style=MaterialTheme.typography.titleSmall,color=C.Accent)
                    if(paused&&!stored&&!waiting)IconButton({CruiseShelf.keep(context,token)},Modifier.size(44.dp).guideTarget("收至侧边")
                        .semantics {contentDescription="收至侧边"}){LauncherGlyph(Glyph.Pin,C.Accent,Modifier.size(20.dp))}
                    Row(Modifier.clip(CircleShape).background(C.Panel.copy(.85f)).padding(horizontal=11.dp,vertical=6.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(7.dp).background(if(paused)Color(0xffc78636) else C.Ready,CircleShape))
                        Text(status,style=MaterialTheme.typography.labelLarge,color=C.Ink)
                    }
                }
                ControlText(location,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.SemiBold)
                if(label.isNotBlank()&&label!=location&&label!=status)
                    ControlText(label,style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                if(note.isNotBlank()&&note!=label)Text(note,style=MaterialTheme.typography.bodyMedium)
                if(task.has("plan")){
                    LinearProgressIndicator(progress={fraction},modifier=Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                        color=C.Accent,trackColor=C.Line.copy(.5f))
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Text("模块  ${task.optInt("modulesUsed")}",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                        Text("狂气  ${task.optInt("lunacyUsed")}",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                        if(task.has("mirrorFloor"))Text("第 ${task.optInt("completedInStep")+1} 轮",style=MaterialTheme.typography.labelLarge,color=C.Accent)
                    }
                }
            }
            val line=C.Line
            Canvas(Modifier.fillMaxWidth().height(19.dp)){
                val r=6.dp.toPx()
                drawCircle(cut,r,Offset(0f,center.y));drawCircle(cut,r,Offset(size.width,center.y))
                drawLine(line,Offset(r*2,center.y),Offset(size.width-r*2,center.y),1.dp.toPx(),
                    pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),4.dp.toPx())))
            }
            BoxWithConstraints(Modifier.fillMaxWidth().padding(start=14.dp,end=14.dp,bottom=14.dp,top=4.dp)) {
                val solo=task.optBoolean("smartOnly")
                val primary=when {
                    blocked->"核对编队"
                    waiting->"正在返回"
                    paused&&task.optBoolean("teamRestoreOnly")->"继续恢复"
                    paused->if(solo)"继续领航" else "继续巡航"
                    else->if(solo)"暂停领航" else "暂停巡航"
                }
                // Intrinsic row height can round the final baseline down on vendor
                // fonts. Measure the three real labels at the narrowest column.
                val secondary=if(embedded)"返回画面" else CruiseRecovery.gameAction(gameRunning)
                val finish=if(solo)"结束领航" else "结束巡航"
                val titles=listOf(primary,secondary,finish)
                val measurer=rememberTextMeasurer()
                val style=MaterialTheme.typography.titleSmall
                val density=LocalDensity.current
                val (compact,buttonHeight,labelWidth)=with(density){
                    val budget=((constraints.maxWidth-2*8.dp.roundToPx())/3-2*4.dp.roundToPx()-2).coerceAtLeast(1)
                    val textBox=titles.maxOf{measurer.measure(it,style).size.width}+6.dp.roundToPx()
                    val stacked=textBox+28.dp.roundToPx()>budget
                    val limit=Constraints.fixedWidth(if(stacked)budget else textBox)
                    val textHeight=titles.maxOf{measurer.measure(it,style,constraints=limit).size.height}.toDp()
                    Triple(stacked,if(stacked)textHeight+52.dp else maxOf(56.dp,textHeight+24.dp),textBox.toDp())
                }
                Row(Modifier.fillMaxWidth().height(buttonHeight),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    TaskAction(primary,when{blocked->Glyph.Team;paused->Glyph.Play;else->Glyph.Pause},
                        labelWidth,primary=true,enabled=!busy&&!waiting,compact=compact){
                        when {
                            blocked->review()
                            paused->resumeCruise(context,task,embedded)
                            else->onPause()
                        }
                    }
                    TaskAction(secondary,Glyph.Gamepad,labelWidth,
                        enabled=!busy&&(embedded||gameRunning!=null),compact=compact,onClick=onGame)
                    TaskAction(finish,Glyph.Stop,labelWidth,danger=true,enabled=!busy,compact=compact,onClick=onEnd)
                }
            }
            if(onExit!=null||onObserve!=null)Column(Modifier.fillMaxWidth().padding(horizontal=18.dp).padding(bottom=10.dp)){
                HorizontalDivider(color=C.Line.copy(.5f))
                onExit?.let {ToggleOption("完成后关闭 BYBUS",task.optBoolean(CruiseCompletion.EXIT),!busy,it)}
                onObserve?.let{ DeckRow(CruiseIcon.Search,"调整饰品观测",enabled=!busy,action=it) }
            }
        }
    }
}
