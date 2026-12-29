package com.example.limbuszhcn.mods

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.*
import com.example.limbuszhcn.ui.theme.LauncherColors as C

/** Measure the label before allocating optional decoration. In particular, never
 * give the import button and the switch their intrinsic widths before the heading. */
@Composable internal fun QuickModHeader(
    music:Boolean, allowImport:Boolean, busy:Boolean, guideReady:Boolean,
    importFile:()->Unit, toggle:@Composable ()->Unit
) {
    val title=if(music)"背景音乐" else "我的模组"
    val style=MaterialTheme.typography.titleLarge.copy(fontWeight=FontWeight.SemiBold)
    val measure=rememberTextMeasurer()
    val density=LocalDensity.current
    val needed=remember(title,style,measure,density){
        with(density){measure.measure(title,style,softWrap=false).size.width.toDp()}+4.dp
    }
    val sizeForActions=if(allowImport)110.dp else 56.dp
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top=8.dp,bottom=4.dp)) {
        val stacked=maxWidth<needed+sizeForActions+56.dp
        val showLabel=allowImport && maxWidth>=needed+208.dp && density.fontScale<=1.20f
        val emblem=maxWidth>=needed+sizeForActions+(if(showLabel)136.dp else 104.dp)
        val actions:@Composable RowScope.()->Unit={
            if(showLabel) {
                FilledTonalButton(importFile,Modifier.heightIn(min=48.dp).guideTarget("快速导入"),
                    contentPadding=PaddingValues(horizontal=11.dp,vertical=6.dp),enabled=!busy) {
                    LauncherGlyph(Glyph.Import,C.OnAccentSoft,Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp));Text("导入",maxLines=1)
                }
            }else if(allowImport) {
                FilledTonalIconButton(importFile,Modifier.size(48.dp).guideTarget("快速导入")
                    .semantics{contentDescription="导入 Mod"},enabled=!busy,shape=CircleShape) {
                    LauncherGlyph(Glyph.Import,C.OnAccentSoft,Modifier.size(21.dp))
                }
            }
            toggle()
        }
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().heightIn(min=52.dp),horizontalArrangement=Arrangement.spacedBy(5.dp),
                verticalAlignment=Alignment.CenterVertically) {
                if(emblem)LauncherGlyph(if(music)Glyph.Music else Glyph.Apps,C.Accent,Modifier.size(27.dp))
                Text(title,Modifier.weight(1f).testTag("quick-mod-title").semantics{heading()},
                    style=style,color=C.Ink, maxLines=if(stacked)2 else 1)
                GuideButton(if(music)"music" else "mods",automatic=guideReady)
                if(!stacked)actions()
            }
            if(stacked)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(5.dp,Alignment.End),content=actions)
        }
    }
}
