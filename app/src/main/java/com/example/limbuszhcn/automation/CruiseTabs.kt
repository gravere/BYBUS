package com.example.limbuszhcn.automation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

/** Shared top-level navigation style used by Cruise and other swipeable pages. */
@Composable internal fun CruiseTabs(tabs: List<Pair<String, CruiseIcon>>, selected: Int, onSelect: (Int) -> Unit) {
    BoxWithConstraints {
        val largeText=maxWidth < (tabs.size * 70 * LocalDensity.current.fontScale).dp
        Surface(color=C.Panel,shape=RoundedCornerShape(24.dp)) {
            Row(Modifier.fillMaxWidth().padding(5.dp).selectableGroup()) {
                tabs.forEachIndexed { i,(title,icon)->
                    val active=i==selected
                    val tint by animateColorAsState(if(active)C.AccentSoft else C.Panel,tween(200),label="分页选中状态")
                    Row(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(tint)
                        .selectable(selected=active,role=Role.Tab,onClick={onSelect(i)})
                        .heightIn(min=48.dp).padding(horizontal=6.dp,vertical=10.dp),
                        horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
                        if(!largeText){CruiseGlyph(icon,if(active)C.Accent else C.Muted,Modifier.size(16.dp));Spacer(Modifier.width(5.dp))}
                        Text(title,style=MaterialTheme.typography.labelLarge,color=if(active)C.Ink else C.Muted,maxLines=1)
                    }
                }
            }
        }
    }
}
