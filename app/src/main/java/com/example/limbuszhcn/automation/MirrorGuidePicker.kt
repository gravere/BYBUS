package com.example.limbuszhcn.automation

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable internal fun ImportedGuideSettings(plan:CruisePlanSettings, members:List<FormationMember>, editable:Boolean, followGlobal:Boolean,
                                          change:(CruisePlanSettings)->Unit) {
    val guide=plan.strategy.guide?:return
    var expanded by remember(guide){mutableStateOf(false)}
    Surface(color=C.AccentSoft,shape=MaterialTheme.shapes.large,modifier=Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                CruiseGlyph(CruiseIcon.Compass,C.Accent,Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(guide.title+" · 战斗设置",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,color=C.Accent)
                TextButton({
                    change(plan.copy(strategy=plan.strategy.copy(guide=null,guideBattle=null,rabbitReserve=false)))
                },enabled=editable){Text("改用队伍打法")}
            }
            guide.warning(members)?.let{Text(it,color=MaterialTheme.colorScheme.error)}
            if(guide==MirrorGuide.Rabbit) ToggleOption("连续战增援",plan.strategy.rabbitReserve,editable){
                change(plan.copy(strategy=plan.strategy.copy(rabbitReserve=it)))
            }
            if(!followGlobal||guide==MirrorGuide.Rabbit)Text(if(guide==MirrorGuide.Rabbit){
                if(plan.strategy.rabbitReserve)"平时兔浮单人。遇到强敌或有大批后备的普通连续战时，队友一起上场。"
                else "只派兔浮，其他人格留在后备。"
            } else
                "快感到手后全队守备。遇精灵提灯或单体久攻不下时改用胜率。",color=C.Ink,style=MaterialTheme.typography.bodyMedium)
            val local=plan.strategy.guideBattle?:guide.battle()
            val status=if(followGlobal)"跟随全局 · 可在编辑队伍中切换" else if(local.smart.enabled)"已启用 · 仅应用于本轮镜牢" else "已关闭 · 本轮沿用游戏选招"
            RuleDisclosure(CruiseIcon.Maze,"本轮战斗领航",status,expanded){expanded=!expanded}
            if(expanded) {
                fun apply(next:CruiseBattleOptions)=change(plan.copy(strategy=plan.strategy.copy(guideBattle=next)))
                if(followGlobal)Text("已使用全局领航。下方指定 E.G.O 和加速设置仍用于本轮。",style=MaterialTheme.typography.bodyMedium)
                else SmartOptions(local,members,editable,teamEditor=true,onChange=::apply)
                if(editable) {
                    ToggleOption("长按加速 E.G.O",local.accelerateEgo,true){apply(local.copy(accelerateEgo=it))}
                    CruiseEgoOptions(local,members,::apply)
                }
            }
        }
    }
}
