package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import com.example.limbuszhcn.ui.theme.rowPress
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

internal fun CruisePlanSettings.routeSummary()=listOfNotNull(
    if(daily && dailyAttempts>0)"采光 $dailyAttempts 次" else null,
    if(mirror)"${difficultyLabel()} $endFloor 层 · "+if(unlimitedMirror())"不限轮次" else "$mirrorRuns 轮" else null,
    if(modules||refill||boxes)"补给" else null,if(missions||pass||mail)"领奖" else null,
    if(isBattleOnly())"当前战斗" else null
).joinToString("  ·  ").ifBlank { "还没选择任务" }

@Composable internal fun TaskTeamStrip(team:AutomationProfile?,editable:Boolean,choose:()->Unit,
    configure:()->Unit,presets:()->Unit,edit:()->Unit,save:()->Unit,load:()->Unit) {
    var more by rememberSaveable(team?.id){mutableStateOf(false)}
    val portrait=remember(team){team?.let{profileRoster(it).activeIds.firstOrNull()}}
    DeckGroup {
        Row(Modifier.fillMaxWidth().heightIn(min=68.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(Modifier.weight(1f).rowPress(enabled=editable){if(team==null)choose() else edit()}
                .heightIn(min=54.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                if(portrait!=null) TeamPortrait(portrait,Modifier.size(46.dp),trainingOverlay=false)
                else CruiseGlyph(CruiseIcon.Crew,C.Accent,Modifier.size(28.dp))
                Text(team?.displayName?:"我的队伍",
                    style=MaterialTheme.typography.titleMedium,fontWeight=androidx.compose.ui.text.font.FontWeight.SemiBold,
                    maxLines=2,overflow=TextOverflow.Ellipsis)
            }
            TextButton(choose,Modifier.guideTarget("选择队伍"),enabled=editable,contentPadding=PaddingValues(horizontal=6.dp)) {
                Text(if(team==null)"选队伍" else "换队")
                Spacer(Modifier.width(4.dp));CruiseGlyph(CruiseIcon.Sync,C.Accent,Modifier.size(16.dp))
            }
        }
        DeckLine()
        DeckActions {
            DeckTool(CruiseIcon.Plans,"套用模板",editable,configure)
            DeckTool(CruiseIcon.Library,"我的任务",editable,presets)
            DeckTool(CruiseIcon.Crew,"随队配置",editable && team!=null){more=true}
        }
    }
    if(more && team!=null) com.example.limbuszhcn.BybusDialog(guide="teams", onDismissRequest={more=false},
        title={Text(team.displayName)},text={
            TeamArtStrip(team)
            CruiseTeamHeading(team)
            CruiseTeamActions(team,editable,{more=false;edit()},{more=false;choose()},{more=false;save()},{more=false;load()})
        },confirmButton={TextButton({more=false}){Text("关闭")}})
}

@Composable internal fun CruiseDestinations(enabled:Boolean,open:(MirrorPage)->Unit,observe:()->Unit) {
    DeckActions {
        DeckTool(CruiseIcon.Library,"卡包",enabled){open(MirrorPage.Packs)}
        DeckTool(CruiseIcon.Search,"观测",enabled,observe)
        DeckTool(CruiseIcon.Shop,"商店",enabled){open(MirrorPage.Shop)}
        DeckTool(CruiseIcon.Plans,"事件",enabled){open(MirrorPage.Events)}
    }
}
