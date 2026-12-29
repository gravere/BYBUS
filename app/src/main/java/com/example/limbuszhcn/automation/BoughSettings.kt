package com.example.limbuszhcn.automation

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ControlText
import com.example.limbuszhcn.GuideButton
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import com.example.limbuszhcn.guideTarget

/** A separate, scalable illustration for each power. No network image loading
 * or dependency on the game's asset cache when editing a plan offline. */
@Composable internal fun BoughSeal(power:Bough,modifier:Modifier=Modifier) {
    val base=when(power) {
        Bough.Speed->Color(0xFF496275)
        Bough.Free->Color(0xFF244C43)
        Bough.Level->Color(0xFF285585)
        Bough.Power->Color(0xFF903635)
        Bough.Side->Color(0xFF90612C)
    }
    Canvas(modifier.semantics{contentDescription=power.inscription}){
        scale(size.minDimension/64f,Offset.Zero){
            val c=Offset(32f,32f)
            val paper=Color(0xFFFFF1CD)
            val gold=Color(0xFFF6CB78)
            val night=Color(0xFF141D23)
            val trace=Stroke(width=2.2f,cap=StrokeCap.Round,join=StrokeJoin.Round)
            fun line(x:Float,y:Float,u:Float,v:Float,w:Float=2f,ink:Color=paper){
                drawLine(ink,Offset(x,y),Offset(u,v),w,cap=StrokeCap.Round)
            }
            drawRoundRect(Brush.radialGradient(listOf(base,lerp(base,night,.76f)),Offset(24f,20f),56f),
                size=Size(64f,64f),cornerRadius=CornerRadius(16f))
            drawCircle(gold.copy(.5f),26f,c,style=Stroke(.8f))
            for(i in 0..11)rotate(i*30f,c){line(32f,6f,32f,if(i%3==0)10f else 8f,1f,gold)}
            when(power){
                Bough.Speed->{
                    drawArc(gold,-124f,252f,false,Offset(14f,14f),Size(36f,36f),style=trace)
                    line(32f,19f,32f,32f);line(32f,32f,42f,37f)
                    drawCircle(paper,2.6f,c)
                    line(11f,27f,23f,27f,1.7f);line(9f,33f,19f,33f);line(13f,39f,23f,39f,1.7f)
                }
                Bough.Free->{
                    val star=Path().apply{
                        moveTo(32f,11f);quadraticBezierTo(35f,29f,51f,32f)
                        quadraticBezierTo(35f,35f,32f,53f);quadraticBezierTo(29f,35f,13f,32f)
                        quadraticBezierTo(29f,29f,32f,11f);close()
                    }
                    drawPath(star,gold)
                    drawCircle(night,4.5f,c);drawCircle(paper,2.5f,c)
                    repeat(4){rotate(45f+90f*it,c){line(32f,14f,32f,19f,1.6f)}}
                }
                Bough.Level->{
                    line(32f,15f,32f,47f,2.5f,gold);line(24f,47f,40f,47f);line(16f,23f,48f,23f)
                    for(x in listOf(20f,44f)){
                        line(x,23f,x-7f,36f,1.4f);line(x,23f,x+7f,36f,1.4f)
                        drawArc(gold,0f,180f,true,Offset(x-8f,30f),Size(16f,12f))
                    }
                    drawCircle(paper,3f,Offset(32f,20f))
                }
                Bough.Power->{
                    val shield=Path().apply{
                        moveTo(32f,13f);lineTo(48f,21f);lineTo(45f,38f)
                        quadraticBezierTo(42f,45f,32f,51f);quadraticBezierTo(22f,45f,19f,38f);lineTo(16f,21f);close()
                    }
                    drawPath(shield,gold,style=trace)
                    val blade=Path().apply{moveTo(35f,18f);lineTo(23f,34f);lineTo(31f,34f)
                        lineTo(28f,45f);lineTo(41f,29f);lineTo(33f,29f);close()}
                    drawPath(blade,paper)
                }
                Bough.Side->{
                    drawCircle(gold,18f,c,style=trace)
                    drawArc(gold,-90f,180f,true,Offset(18f,18f),Size(28f,28f))
                    line(32f,15f,32f,49f,1.5f)
                    drawCircle(paper,3f,Offset(25f,32f));drawCircle(night,3f,Offset(39f,32f))
                    for(y in listOf(26f,38f))drawCircle(night,1.3f,Offset(39f,y))
                }
            }
        }
    }
}

@Composable internal fun BoughSettings(value:List<BoughRule>,initiallyOpen:Boolean=false,update:(List<BoughRule>)->Unit) {
    var expanded by rememberSaveable{mutableStateOf(initiallyOpen)}
    var selected by rememberSaveable{mutableIntStateOf(0)}
    val step=com.example.limbuszhcn.guideStep("branches")
    val openPage=expanded || step>=0
    val activeSelection=if(step>0 && selected==0)Bough.entries.first().key else selected
    DeckGroup(Modifier.animateContentSize()) {
        DeckRow(CruiseIcon.Energy,"金枝",if(value.isEmpty())"未启用" else "已选 ${value.size} 种",
            true,openPage){expanded=!expanded}
        if(!openPage)return@DeckGroup
        Row(verticalAlignment=Alignment.CenterVertically){
            Text("次数每日重置。未解锁、当前战斗禁用或次数用尽时自动跳过。",
                style=MaterialTheme.typography.bodyMedium,color=C.Muted,modifier=Modifier.weight(1f).padding(vertical=8.dp))
            GuideButton("branches")
        }
        for(power in Bough.entries)key(power.key){
            val configured=value.firstOrNull{it.power==power}
            val open=activeSelection==power.key
            DeckLine()
            Surface({selected=if(open)0 else power.key},Modifier.fillMaxWidth().then(if(power==Bough.entries.first())Modifier.guideTarget("金枝能力")else Modifier),color=Color.Transparent,
                shape=RoundedCornerShape(12.dp)) {
                Row(Modifier.padding(vertical=10.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    BoughSeal(power,Modifier.size(51.dp))
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                        ControlText(power.title,style=MaterialTheme.typography.titleMedium,color=C.Ink)
                        ControlText(configured?.summary?:power.inscription,style=MaterialTheme.typography.bodyMedium,
                            color=if(configured!=null)C.Accent else C.Muted)
                    }
                    CruiseGlyph(if(configured!=null)CruiseIcon.Check else if(open)CruiseIcon.More else CruiseIcon.Edit,
                        if(configured!=null)C.Accent else C.Muted,Modifier.size(20.dp))
                }
            }
            if(open)BoughForm(power,configured,value){picked->
                val next=value.filterNot{it.power==power}
                update((if(picked==null)next else next+picked).sortedBy{it.turn})
                selected=0
            }
        }
    }
}

@Composable private fun BoughForm(power:Bough,prior:BoughRule?,rules:List<BoughRule>,save:(BoughRule?)->Unit){
    val occupied=rules.filter{it.power!=power}.map{it.turn}
    var turn by rememberSaveable(power.key,prior){mutableIntStateOf(prior?.turn?:(1..99).first{it !in occupied})}
    var who by rememberSaveable(power.key,prior){mutableIntStateOf(prior?.sinner?:0)}
    var direct by rememberSaveable(power.key,prior){mutableIntStateOf(prior?.freeEgo?:0)}
    var tails by rememberSaveable(power.key,prior){mutableStateOf(prior?.tails==true)}
    Column(Modifier.fillMaxWidth().padding(bottom=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        Text(power.benefit,style=MaterialTheme.typography.bodyLarge,color=C.Ink)
        Text(power.note,style=MaterialTheme.typography.bodyMedium,color=C.Muted)
        Row(Modifier.fillMaxWidth().guideTarget("使用回合"),verticalAlignment=Alignment.CenterVertically){
            ControlText("第 $turn 回合",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            OutlinedButton({turn--},Modifier.size(48.dp),enabled=turn>1,contentPadding=PaddingValues(0.dp)){Text("−")}
            Spacer(Modifier.width(10.dp))
            OutlinedButton({turn++},Modifier.size(48.dp),enabled=turn<99,contentPadding=PaddingValues(0.dp)){Text("＋")}
        }
        if(turn in occupied)Text("这一回合已选其他金枝，请换一个回合。",color=C.Error)
        if(power==Bough.Free)BoughEgoPicker(direct){direct=it}
        if(power.target){
            Text("选择出战罪人",Modifier.guideTarget("选择出战罪人"),style=MaterialTheme.typography.titleSmall)
            val columns=if(LocalDensity.current.fontScale>1.15f)2 else 3
            (1..12).chunked(columns).forEach{ids->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    for(id in ids)Choice(CruiseSinners.names[id-1],who==id){who=id}
                }
            }
        }
        if(power==Bough.Side)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Choice("正面",!tails){tails=false};Choice("反面",tails){tails=true}
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Button({save(BoughRule(power,turn,who,tails,direct))},Modifier.weight(1f).guideTarget("启用").heightIn(min=48.dp),
                enabled=turn !in occupied&&(!power.target||who>0),contentPadding=PaddingValues(6.dp)){
                ControlText(if(prior==null)"启用" else "保存")
            }
            if(prior!=null)OutlinedButton({save(null)},Modifier.weight(1f).heightIn(min=48.dp),
                contentPadding=PaddingValues(6.dp)){ControlText("停用")}
        }
    }
}

@Composable private fun RowScope.Choice(title:String,selected:Boolean,tap:()->Unit){
    val tint by animateColorAsState(if(selected)C.AccentSoft else C.Background,label="金枝目标")
    Surface(tap,Modifier.weight(1f).heightIn(min=48.dp),color=tint,shape=RoundedCornerShape(12.dp),
        border=if(selected)BorderStroke(1.dp,C.Accent)else null) {
        Box(Modifier.padding(horizontal=4.dp),contentAlignment=Alignment.Center){
            ControlText(title,color=if(selected)C.OnAccentSoft else C.Ink,fontWeight=FontWeight.Medium)
        }
    }
}

@Composable private fun BoughEgoPicker(ego:Int,change:(Int)->Unit){
    val context=androidx.compose.ui.platform.LocalContext.current.applicationContext
    val gear by produceState<GearCatalogue?>(null,context) {
        value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching{ GearCatalogue.load(context) }.getOrNull()
        }
    }
    var choosing by rememberSaveable{mutableStateOf(false)}
    var member by rememberSaveable{mutableIntStateOf((ego/100-200).coerceIn(1,12))}
    DeckRow(CruiseIcon.Energy,"释放",if(ego==0)"沿用指定 E.G.O" else gear?.ego(ego)?:"读取中",true,choosing){choosing=!choosing}
    if(!choosing)return
    Text("独立领航请指定一件已装备的 E.G.O。仅在游戏确认免耗时使用觉醒。",color=C.Muted)
    OutlinedButton({change(0);choosing=false},Modifier.fillMaxWidth().heightIn(min=48.dp)){ControlText("沿用本回合指定 E.G.O")}
    (1..12).chunked(if(LocalDensity.current.fontScale>1.18f)2 else 3).forEach{group->
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
            for(i in group)Choice(CruiseSinners.names[i-1],member==i){member=i}
        }
    }
    val g=gear?:return
    val choices=g.egoNames.keys.filter{it/100==200+member}.sortedBy{g.ranks[it]?:5}
    choices.forEach {id->
        DeckRow(if(id==ego)CruiseIcon.Check else CruiseIcon.Energy,g.ego(id),enabled=true){change(id);choosing=false}
    }
}
