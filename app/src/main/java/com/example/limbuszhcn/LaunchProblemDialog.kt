package com.example.limbuszhcn

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable internal fun LaunchProblemDialog(
    issue:LaunchProblem, close:()->Unit, retry:()->Unit, repair:()->Unit, feedback:()->Unit,
    openPartner:()->Unit=LocalPartnerPage.current
) {
    var consumed by remember(issue.id){mutableStateOf(false)}
    fun choose(next:()->Unit={}) {
        if(consumed)return
        consumed=true
        close()
        next()
    }
    BybusDialog(onDismissRequest={choose()},title={
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            IconTile(Glyph.Repair,true)
            Text(issue.title,Modifier.weight(1f).testTag("launch-issue"))
        }
    },text={
        Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(issue.reason,style=MaterialTheme.typography.bodyLarge,color=C.Ink)
            Text(issue.hint,style=MaterialTheme.typography.bodyMedium,color=C.Muted)
            if (issue.networkHelp) PartnerHelp(PartnerTip.Connection, openPartner)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                FilledTonalButton({choose(repair)},Modifier.weight(1f).heightIn(min=48.dp),
                    contentPadding=PaddingValues(6.dp),shape=RoundedCornerShape(14.dp)){
                    LauncherGlyph(if(issue.translationImport)Glyph.Import else Glyph.Repair,C.Accent,Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    ControlText(if(issue.translationImport)"导入汉化包" else "修复")
                }
                FilledTonalButton({choose(feedback)},Modifier.weight(1f).heightIn(min=48.dp),
                    contentPadding=PaddingValues(6.dp),shape=RoundedCornerShape(14.dp)){
                    LauncherGlyph(Glyph.Edit,C.Accent,Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    ControlText("反馈")
                }
            }
        }
    },confirmButton={
        Button({choose(retry)},Modifier.fillMaxWidth().heightIn(min=48.dp),contentPadding=PaddingValues(6.dp)){
            ControlText(issue.action.title)
        }
    },dismissButton={
        TextButton({choose()},Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("关闭")}
    })
}
