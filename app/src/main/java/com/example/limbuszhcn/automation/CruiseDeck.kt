package com.example.limbuszhcn.automation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ControlText
import com.example.limbuszhcn.guideTarget
import com.example.limbuszhcn.Glyph
import com.example.limbuszhcn.LauncherGlyph
import com.example.limbuszhcn.ui.theme.CraftEase
import com.example.limbuszhcn.ui.theme.LocalPanelInset
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import com.example.limbuszhcn.ui.theme.rowPress
import kotlin.math.abs

internal val LocalDeckFront=compositionLocalOf { true }

/** One page per stroke, including when the stroke starts on the tab strip. */
internal object CruisePaging {
    fun fromRoute(tab:Int)=when(tab){2->3;3->2;else->tab.coerceIn(0,3)}
    fun adjacent(current:Int,dx:Float,width:Float,count:Int):Int {
        if(width<=0f || !dx.isFinite() || count<=1 || abs(dx)<width*.12f)return current
        return (current+if(dx<0)1 else -1).coerceIn(0,count-1)
    }
    fun ownsPage(id:String)=id=="cruise"||id=="helm"
}

@Composable internal fun DeckTabs(labels:List<String>,selected:Int,position:(()->Float)?=null,select:(Int)->Unit) {
    val active by rememberUpdatedState(selected)
    val navigate by rememberUpdatedState(select)
    val destination=animateFloatAsState(selected.toFloat(),tween(210,easing=CraftEase),label="页签")
    Box(Modifier.fillMaxWidth().pointerInput(labels.size) {
        var delta=0f
        detectHorizontalDragGestures(onDragStart={delta=0f},onDragEnd={
            val next=CruisePaging.adjacent(active,delta,size.width.toFloat(),labels.size)
            if(next!=active)navigate(next)
        }){change,distance->change.consume();delta+=distance}
    }){
        HorizontalDivider(Modifier.align(Alignment.BottomCenter),color=C.Line)
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            labels.forEachIndexed { i,title->
                val here=selected==i
                val color by animateColorAsState(if(here)C.Accent else C.Muted,tween(175),label="选中")
                Box(Modifier.guideTarget(title).weight(1f).rowPress(role=Role.Tab,checked=here){if(!here)select(i)}
                    .heightIn(min=50.dp).padding(vertical=9.dp),contentAlignment=Alignment.Center) {
                    ControlText(title,style=MaterialTheme.typography.titleMedium,fontWeight=if(here)FontWeight.Bold else FontWeight.Medium,
                        color=color,textAlign=TextAlign.Center)
                }
            }
        }
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(1f/labels.size).graphicsLayer {
            translationX=size.width*(position?.invoke()?:destination.value).coerceIn(0f,labels.lastIndex.toFloat())
        },contentAlignment=Alignment.Center) {
            Spacer(Modifier.width(34.dp).height(3.dp).background(C.Accent,RoundedCornerShape(2.dp)))
        }
    }
}

@Composable internal fun DeckGroup(modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit) {
    Surface(modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp),color=C.Panel,contentColor=C.Ink) {
        CompositionLocalProvider(LocalPanelInset provides 16.dp) {
            Column(Modifier.padding(horizontal=16.dp,vertical=5.dp),content=content)
        }
    }
}

@Composable internal fun DeckLine()=HorizontalDivider(color=C.Line.copy(.72f))

@Composable internal fun DeckRow(icon:CruiseIcon,title:String,value:String="",enabled:Boolean=true,
    expanded:Boolean?=null,action:()->Unit) {
    val angle by animateFloatAsState(when(expanded){true->270f;false->90f;null->0f},tween(180,easing=CraftEase),label="展开")
    val ink=if(enabled)C.Ink else C.Muted
    Row(Modifier.guideTarget(title).fillMaxWidth().rowPress(enabled,panelRow=true,onClick=action).heightIn(min=48.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        CruiseGlyph(icon,if(enabled)C.Accent else C.Muted,Modifier.size(21.dp))
        if(value.isEmpty())ControlText(title,Modifier.weight(1f),color=ink,style=MaterialTheme.typography.titleMedium)
        else BoxWithConstraints(Modifier.weight(1f)) {
            val scale=androidx.compose.ui.platform.LocalDensity.current.fontScale
            if(maxWidth<206.dp*scale || value.length>13 || title.length>8) {
                Column(Modifier.padding(vertical=7.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    ControlText(title,color=ink,style=MaterialTheme.typography.titleMedium)
                    ControlText(value,color=C.Muted,style=MaterialTheme.typography.bodyMedium)
                }
            } else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                ControlText(title,Modifier.weight(1f),color=ink,style=MaterialTheme.typography.titleMedium)
                ControlText(value,Modifier.weight(.94f),color=C.Muted,style=MaterialTheme.typography.bodyMedium,textAlign=TextAlign.End)
            }
        }
        LauncherGlyph(Glyph.Chevron,C.Muted,Modifier.size(15.dp).graphicsLayer{rotationZ=angle})
    }
}

@Composable internal fun DeckSwitch(
    icon:CruiseIcon, title:String, checked:Boolean, enabled:Boolean,
    wholeRow:Boolean=true, change:(Boolean)->Unit
) {
    val target = if(wholeRow) Modifier.rowPress(enabled,panelRow=true,role=Role.Switch,checked=checked) {
        change(!checked)
    } else Modifier
    Row(Modifier.guideTarget(title).fillMaxWidth().then(target).heightIn(min=48.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        CruiseGlyph(icon,if(enabled)C.Accent else C.Muted,Modifier.size(21.dp))
        ControlText(title,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
        if(wholeRow)Switch(checked,null,enabled=enabled)
        else Switch(checked,onCheckedChange=change,enabled=enabled,
            modifier=Modifier.semantics {contentDescription=title})
    }
}

/** Equal flex widths, with labels below the icons to preserve a full 48dp touch target. */
@Composable internal fun RowScope.DeckTool(icon:CruiseIcon,title:String,enabled:Boolean=true,action:()->Unit) {
    Column(Modifier.guideTarget(title).weight(1f).rowPress(enabled,onClick=action).heightIn(min=64.dp).padding(vertical=8.dp),
        verticalArrangement=Arrangement.spacedBy(6.dp,Alignment.CenterVertically),
        horizontalAlignment=Alignment.CenterHorizontally) {
        CruiseGlyph(icon,if(enabled)C.Accent else C.Muted,Modifier.size(22.dp))
        ControlText(title,style=MaterialTheme.typography.titleSmall,textAlign=TextAlign.Center,color=if(enabled)C.Ink else C.Muted)
    }
}

/** Keep an icon and its action together. Four columns only when the
 * longest caption fits, even at a larger system font setting. */
@Composable internal fun GameDeckActions(cruise:Boolean,mods:Boolean,vertical:Boolean,
    tasks:()->Unit,helm:()->Unit,status:()->Unit,library:()->Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val font=androidx.compose.ui.platform.LocalDensity.current.fontScale
        val columns=when {
            !cruise->1
            !mods && maxWidth>=234.dp*font->3
            maxWidth>=352.dp*font->4
            maxWidth>=246.dp*font->2
            else->1
        }
        @Composable fun RowScope.entry(icon:CruiseIcon,title:String,click:()->Unit) {
            if(columns>=3)DeckTool(icon,title,action=click)
            else Row(Modifier.guideTarget(title).weight(1f).rowPress(onClick=click).heightIn(min=48.dp).padding(horizontal=6.dp),
                horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.CenterVertically) {
                CruiseGlyph(icon,C.Accent,Modifier.size(21.dp))
                ControlText(title,style=MaterialTheme.typography.titleSmall,color=C.Ink)
            }
        }
        val options=buildList {
            if(cruise){
                add(Triple(CruiseIcon.Plans,"快捷任务",tasks))
                add(Triple(CruiseIcon.Compass,"领航规则",helm))
                add(Triple(CruiseIcon.Rewards,"状态与收益",status))
            }
            if(mods)add(Triple(CruiseIcon.Music,"Mod 与音乐",library))
        }
        Column(Modifier.fillMaxWidth()) {
            if(vertical)options.forEachIndexed { index,(icon,title,click)->
                if(index!=0)DeckLine()
                DeckRow(icon,title,action=click)
            } else options.chunked(columns).forEachIndexed { index,line->
                if(index!=0)DeckLine()
                DeckActions {
                    line.forEach { (icon,title,action)->entry(icon,title,action) }
                }
            }
        }
    }
}

@Composable internal fun DeckActions(content:@Composable RowScope.()->Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(4.dp),
        verticalAlignment=Alignment.CenterVertically,content=content)
}

@Composable internal fun DeckDetail(visible:Boolean,content:@Composable ColumnScope.()->Unit) {
    androidx.compose.animation.AnimatedVisibility(visible) {
        Column(Modifier.fillMaxWidth().padding(top=4.dp,bottom=14.dp),verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
    }
}
