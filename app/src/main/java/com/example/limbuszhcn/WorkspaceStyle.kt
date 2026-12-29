package com.example.limbuszhcn

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import com.example.limbuszhcn.ui.theme.craftPress
import com.example.limbuszhcn.ui.theme.PressKind
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

internal val LocalQuickWorkspace = staticCompositionLocalOf { false }

/** A quick page uses the launcher's own paper. A detail sheet is already one level higher. */
@Composable internal fun WorkspaceSheet(
    modifier: Modifier = Modifier, highlighted: Boolean = false, content: @Composable () -> Unit
) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
        color = when {
            highlighted -> C.AccentSoft
            LocalQuickWorkspace.current -> C.Panel
            else -> C.Background
        }, contentColor = if (highlighted) C.OnAccentSoft else C.Ink,
        border = BorderStroke(.75.dp, if (highlighted) C.Accent.copy(.12f) else C.Line.copy(.46f)),
        content = content)
}

@Composable internal fun WorkspaceTitle(
    icon: Glyph, title: String, modifier: Modifier = Modifier, guide:String=GuideBook.workspace(title), trailing: @Composable () -> Unit = {}
) {
    Row(modifier.fillMaxWidth().heightIn(min=54.dp).padding(horizontal=2.dp,vertical=4.dp),
        horizontalArrangement=Arrangement.spacedBy(12.dp), verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(C.AccentSoft),contentAlignment=Alignment.Center) {
            LauncherGlyph(icon,C.OnAccentSoft,Modifier.size(22.dp))
        }
        ControlText(title,Modifier.weight(1f).semantics{ heading() },color=C.Ink,
            style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.SemiBold)
        GuideButton(guide)
        trailing()
    }
}

@Composable internal fun WorkspaceLabel(title:String, action:(@Composable () -> Unit)?=null) {
    Row(Modifier.fillMaxWidth().heightIn(min=30.dp).guideTarget(title).padding(horizontal=4.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
        Box(Modifier.width(4.dp).height(14.dp).background(C.Accent.copy(.72f),CircleShape))
        ControlText(title, Modifier.weight(1f).semantics{ heading() }, color=C.Ink,
            style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Medium)
        action?.invoke()
    }
}

/** Equal-height choices with a full-row fallback at large accessibility sizes. */
@Composable internal fun <T> WorkspaceChoices(
    entries:List<T>, selected:T, maxColumns:Int, title:(T)->String, pick:(T)->Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if(entries.isEmpty())return@BoxWithConstraints
        val capacity=(maxWidth.value/(88f*LocalDensity.current.fontScale.coerceAtLeast(1f))).toInt().coerceIn(1,maxColumns)
        val columns=maxOf(minOf(entries.size,capacity),(entries.size+1)/2)
        val scroll=rememberScrollState()
        val overflow=columns>capacity
        val cell=if(overflow)(maxWidth-8.dp*capacity)/(capacity+.22f)
            else (maxWidth-8.dp*(columns-1))/columns
        val shape=RoundedCornerShape(15.dp)
        val stride=with(LocalDensity.current){(cell+8.dp).roundToPx()}
        val selectedColumn=entries.indexOf(selected).coerceAtLeast(0)%columns
        LaunchedEffect(selectedColumn,columns,stride,scroll.maxValue) {
            if(overflow&&scroll.maxValue<Int.MAX_VALUE){
                val start=selectedColumn*stride
                val view=constraints.maxWidth
                if(start<scroll.value||start+stride>scroll.value+view)
                    scroll.animateScrollTo((start-(view-stride)/2).coerceIn(0,scroll.maxValue))
            }
        }
        Column(Modifier.fillMaxWidth().selectableGroup().then(if(overflow)Modifier.horizontalScroll(scroll) else Modifier),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            entries.chunked(columns).forEach { chunk->
                Row(Modifier.height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    chunk.forEach { value ->
                        val active=selected==value
                        val fill by androidx.compose.animation.animateColorAsState(
                            if(active)C.Accent else if(LocalQuickWorkspace.current)C.Background else C.Panel,
                            androidx.compose.animation.core.tween(162),label="choice")
                        Box(Modifier.width(cell).fillMaxHeight().guideTarget(title(value)).heightIn(min=48.dp)
                            .craftPress(PressKind.Chip,shape=shape).background(fill,shape).clip(shape)
                            .selectable(active,role=Role.RadioButton){ if(!active)pick(value) }
                            .padding(6.dp),contentAlignment=Alignment.Center) {
                            ControlText(title(value),style=MaterialTheme.typography.titleSmall,textAlign=TextAlign.Center,
                                color=if(active)MaterialTheme.colorScheme.onSecondary else C.Ink)
                        }
                    }
                }
            }
        }
    }
}
