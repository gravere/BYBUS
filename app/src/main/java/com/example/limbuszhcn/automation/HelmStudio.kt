package com.example.limbuszhcn.automation

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.example.limbuszhcn.ui.theme.craftPress
import com.example.limbuszhcn.ui.theme.PressKind
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlin.math.roundToInt
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ControlText
import com.example.limbuszhcn.guideTarget
import com.example.limbuszhcn.ui.theme.CraftEase
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlin.math.cos
import kotlin.math.sin

/** Previewing a scene is read-only. Persist only a real edit and never copy
 * other scenes or floor overrides into the selected scope. */
internal object HelmStudioModel {
    val scenes=listOf(SmartVenue.Any,SmartVenue.Mirror,SmartVenue.Daily,SmartVenue.Story,
        SmartVenue.Railway,SmartVenue.Mapping,SmartVenue.Event)
    val titles=listOf("通用","镜牢","采光","主线","轨道","映射","活动")
    fun includes(context:SmartVenue?,filter:SmartVenue):Boolean =
        context==null || context==SmartVenue.Any || filter==SmartVenue.Any || filter==context ||
            filter==SmartVenue.Outside && context!=SmartVenue.Mirror

    fun threats(scene:SmartVenue?):List<SmartThreat> {
        val priority=when(scene) {
            SmartVenue.Mapping->listOf(SmartThreat.Shielded,SmartThreat.Staggered,SmartThreat.Guarding)
            SmartVenue.Railway->listOf(SmartThreat.Red,SmartThreat.Green,SmartThreat.Unclashable)
            SmartVenue.Event->listOf(SmartThreat.Counter,SmartThreat.Fixed,SmartThreat.Area)
            SmartVenue.Mirror->listOf(SmartThreat.Outnumbered,SmartThreat.Free)
            else->emptyList()
        }
        return (listOf(SmartThreat.Any)+priority+SmartThreat.entries).distinct()
    }
    fun group(family:SmartFamily):Int=when(family) {
        SmartFamily.Response,SmartFamily.Clash,SmartFamily.Color,SmartFamily.Power->0
        SmartFamily.Middle,SmartFamily.Allies,SmartFamily.Spider,SmartFamily.Index,SmartFamily.Rescue,SmartFamily.Shift->1
        SmartFamily.Personal->3
        else->2
    }
    fun resolve(root:SmartPolicy,venue:SmartVenue):SmartPolicy {
        require(venue in scenes)
        return if(venue==SmartVenue.Any)root else root.scenes[venue]?:root.plain().copy(enabled=true)
    }
    fun save(root:SmartPolicy,venue:SmartVenue,change:SmartPolicy):SmartPolicy {
        if(resolve(root,venue)==change)return root
        if(venue==SmartVenue.Any)return change
        return root.copy(scenes=root.scenes+(venue to change.plain().copy(enabled=true)))
    }
    fun reset(root:SmartPolicy,venue:SmartVenue):SmartPolicy {
        require(venue in HelmScene.choices)
        return root.copy(scenes=root.scenes-venue)
    }
    fun scopeTitle(p:SmartPolicy,venue:SmartVenue)=when {
        venue==SmartVenue.Any->"未单独设置的战斗都用这套"
        venue==SmartVenue.Mirror && p.floors.isNotEmpty()->"已设置的 ${p.floors.size} 层优先"
        venue in p.scenes->"仅在${venue.title}生效"
        else->"跟随通用 · 修改后单独生效"
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun HelmRail(labels:List<String>,selected:Int,anchor:String,
                                 markers:Set<Int> = emptySet(),select:(Int)->Unit) {
    val ink=C.Accent
    val line=C.Line
    val density=LocalDensity.current
    val text=rememberTextMeasurer()
    val style=MaterialTheme.typography.titleSmall.copy(fontWeight=FontWeight.SemiBold)
    val measure=remember(labels,style,density,text){
        maxOf(with(density){48.dp.roundToPx()},
            labels.maxOf{text.measure(it,style,softWrap=false).size.width}+with(density){16.dp.roundToPx()})
    }
    val state=rememberScrollState()
    val coroutine=rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxWidth().guideTarget(anchor)) {
        val room=constraints.maxWidth.coerceAtLeast(1)
        val next=if(room<measure*labels.size)with(density){38.dp.roundToPx()} else 0
        val count=((room-next)/measure).coerceIn(1,labels.size)
        val span=((room-next)/count).coerceAtLeast(1)
        val pageWidth=span*count
        fun target(px:Int)=(px.toFloat()/span).roundToInt().coerceIn(0,labels.size-count)*span
        val progress=animateFloatAsState(selected.coerceAtLeast(0).toFloat(),
            tween(220,easing=CraftEase),label="scene position")
        LaunchedEffect(selected,span,count){
            if(selected !in labels.indices)return@LaunchedEffect
            withFrameNanos{}
            val first=target(state.value)/span
            val start=when {
                selected<first->selected
                selected>=first+count->selected-count+1
                else->first
            }
            if(start*span!=state.value)state.animateScrollTo(start*span,tween(174,easing=CraftEase))
        }
        LaunchedEffect(span,count) {
            snapshotFlow{state.isScrollInProgress}.collect { moving->
                if(!moving && state.value!=target(state.value))state.animateScrollTo(target(state.value),tween(145,easing=CraftEase))
            }
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Row(Modifier.width(with(density){pageWidth.toDp()}).horizontalScroll(state)
                .selectableGroup().drawBehind{
                    val bottom=size.height-1.5.dp.toPx()
                    val start=progress.value*span
                    drawLine(line,Offset(0f,bottom),Offset(size.width,bottom),1.dp.toPx())
                    drawLine(ink,Offset(start+span*.18f,bottom),Offset(start+span*.82f,bottom),
                        2.5.dp.toPx(),StrokeCap.Round)
                },verticalAlignment=Alignment.CenterVertically) {
                labels.forEachIndexed { i,label->
                    val active=i==selected
                    val press=remember{MutableInteractionSource()}
                    val color by animateColorAsState(if(active)ink else C.Muted,tween(168),label="scene text")
                    Box(Modifier.width(with(density){span.toDp()}).heightIn(min=48.dp).guideTarget(label)
                        .craftPress(PressKind.Chip,source=press,shape=RoundedCornerShape(12.dp))
                        .selectable(active,press,null,role=Role.Tab){select(i)}
                        .padding(horizontal=5.dp,vertical=6.dp),contentAlignment=Alignment.Center) {
                        ControlText(label,style=style,color=color)
                        if(i in markers)Box(Modifier.align(Alignment.TopEnd).size(5.dp)
                            .background(ink,CircleShape).semantics{contentDescription="已自定义"})
                    }
                }
            }
            if(next>0) {
                val more by remember(state){derivedStateOf{state.canScrollForward}}
                Box(Modifier.weight(1f).height(48.dp).clip(CircleShape)
                    .semantics{contentDescription=if(more)"更多$anchor" else "返回前面的$anchor"}
                    .clickable(role=Role.Button){
                        val start=if(more)target(state.value+pageWidth) else 0
                        coroutine.launch {state.animateScrollTo(start,tween(240,easing=CraftEase))}
                    },contentAlignment=Alignment.Center){
                    com.example.limbuszhcn.LauncherGlyph(com.example.limbuszhcn.Glyph.Chevron,ink,
                        Modifier.size(16.dp).graphicsLayer{rotationZ=if(more)0f else 180f})
                }
            }
        }
    }
}

private val paper=Color(0xfff4f6e9)
private val celadon=Color(0xffc2e6c7)

/** Small, static journey illustrations. Paths are built only for a new scene or size. */
@Composable private fun JourneyInk(scene:SmartVenue,modifier:Modifier) {
    Box(modifier.drawWithCache {
        val path=Path()
        val secondary=Path()
        val n=size.minDimension/100f
        fun Path.pt(x:Int,y:Int,move:Boolean=false) {
            if(move)moveTo(x*n,y*n) else lineTo(x*n,y*n)
        }
        fun Path.trace(vararg at:Int) {
            for(i in at.indices step 2)pt(at[i],at[i+1],i==0)
        }
        fun Path.ring(x:Int,y:Int,radius:Int)=addOval(Rect(Offset(x*n,y*n),radius*n))
        when(scene) {
            SmartVenue.Any -> {
                path.ring(50,50,33);secondary.ring(50,50,42)
                for(i in 0 until 24) {
                    val a=Math.PI*i/12;val co=cos(a);val si=sin(a)
                    val r=if(i%3==0)27 else 30
                    secondary.trace((50+r*co).toInt(),(50+r*si).toInt(),(50+33*co).toInt(),(50+33*si).toInt())
                }
                path.trace(67,26,55,56,31,74,44,44,67,26);path.trace(44,44,55,56)
            }
            SmartVenue.Mirror -> {
                for(i in 0..2) {
                    val r=40-i*8
                    secondary.trace(50,50-r,50+r,50,50,50+r,50-r,50,50,50-r)
                }
                path.trace(10,50,50,10,90,50,50,90,50,62,62,50,50,38,38,50,50,62)
                path.trace(12,62,25,75,36,64)
            }
            SmartVenue.Railway -> {
                path.trace(15,91,43,37,43,18);path.trace(75,91,56,37,56,18)
                for(i in 0..4)secondary.trace(36-6*i,42+i*10,61+5*i,42+i*10)
                secondary.trace(9,91,9,34,32,10,68,10,91,34,91,91)
                path.ring(76,32,7);path.trace(76,39,76,68)
            }
            SmartVenue.Mapping -> {
                secondary.ring(50,50,40);secondary.ring(50,50,26)
                path.trace(9,50,92,50);path.trace(50,9,50,91)
                path.trace(19,75,36,55,29,36,62,20,73,38,64,61,80,79)
                path.ring(50,50,12)
            }
            SmartVenue.Story -> {
                path.trace(50,29,18,19,18,73,50,83,82,73,82,19,50,29,50,83)
                secondary.trace(10,28,10,79,50,90,90,79,90,28)
                for(i in 0..3)secondary.trace(25,35+i*8,43,41+i*8)
                path.trace(60,26,60,56,67,48,73,51,73,22)
            }
            SmartVenue.Daily -> {
                secondary.ring(50,50,36);path.ring(50,50,23)
                for(i in 0..11) {
                    val a=Math.PI*i/6;val co=cos(a);val si=sin(a)
                    path.trace((50+29*co).toInt(),(50+29*si).toInt(),(50+42*co).toInt(),(50+42*si).toInt())
                }
                path.trace(37,51,47,61,64,40)
            }
            else -> {
                secondary.ring(50,50,34)
                path.trace(50,6,59,40,94,50,59,59,50,94,41,59,6,50,41,40,50,6)
                secondary.trace(21,22,50,39,79,22,62,50,79,79,50,61,21,79,37,50,21,22)
            }
        }
        val fine=Stroke(n*1.15f,cap=StrokeCap.Round)
        val bold=Stroke(n*2.25f,cap=StrokeCap.Round,join=StrokeJoin.Round)
        onDrawBehind {
            drawPath(secondary,celadon,alpha=.34f,style=fine)
            drawPath(path,paper,alpha=.85f,style=bold)
        }
    })
}

private enum class StudioIcon { Guard,Branch,Layers,Ego,More,Less }

@Composable private fun StudioMark(symbol:StudioIcon,enabled:Boolean) {
    val ink=if(enabled)C.Accent else C.Muted
    val glint=if(enabled)Color(0xffb1863c) else C.Muted
    Spacer(Modifier.size(25.dp).drawWithCache {
        val shape=Path()
        val detail=Path()
        val sizeUnit=size.minDimension/24f
        val outline=Stroke(1.65f,cap=StrokeCap.Round,join=StrokeJoin.Round)
        val accent=Stroke(1.85f,cap=StrokeCap.Round,join=StrokeJoin.Round)
        fun Path.line(x:Float,y:Float,u:Float,v:Float){moveTo(x,y);lineTo(u,v)}
        when(symbol){
            StudioIcon.Guard->{
                shape.moveTo(12f,2.5f);shape.lineTo(20f,5.8f);shape.lineTo(20f,11f)
                shape.cubicTo(20f,16.1f,16.8f,19.6f,12f,21.6f)
                shape.cubicTo(7.2f,19.6f,4f,16.1f,4f,11f);shape.lineTo(4f,5.8f);shape.close()
                detail.line(8f,10f,12f,8f);detail.lineTo(16f,10f)
                detail.line(12f,8f,12f,15.8f)
            }
            StudioIcon.Branch->{
                shape.moveTo(8.5f,21f);shape.cubicTo(9f,16f,13f,13f,13f,6f)
                shape.line(10.7f,15f,6.5f,11f);shape.lineTo(6.5f,8.5f)
                shape.line(11.6f,13f,17.6f,13f);shape.lineTo(20f,10f)
                shape.line(12.6f,9.5f,17.7f,5.9f)
                detail.line(4f,8f,6.5f,5.6f);detail.lineTo(9f,8f)
                detail.line(11f,4.4f,13f,2.3f);detail.lineTo(15f,4.4f)
                detail.line(15.5f,16.5f,19.4f,16.5f);detail.line(17.45f,14.5f,17.45f,18.5f)
            }
            StudioIcon.Layers->{
                shape.moveTo(12f,3f);shape.lineTo(22f,8f);shape.lineTo(12f,13f)
                shape.lineTo(2f,8f);shape.close()
                detail.line(3f,12f,12f,16.6f);detail.lineTo(21f,12f)
                shape.line(3f,16.4f,12f,21f);shape.lineTo(21f,16.4f)
            }
            StudioIcon.Ego->{
                shape.moveTo(2f,12f);shape.cubicTo(6.9f,3.6f,17.2f,3.6f,22f,12f)
                shape.cubicTo(17.2f,20.4f,6.9f,20.4f,2f,12f);shape.close()
                detail.moveTo(12f,8.4f);detail.lineTo(14.7f,12f)
                detail.lineTo(12f,15.6f);detail.lineTo(9.3f,12f);detail.close()
                shape.line(12f,1.7f,12f,3.6f);shape.line(12f,20.4f,12f,22.3f)
            }
            StudioIcon.More,StudioIcon.Less->{
                shape.line(3f,6f,21f,6f);shape.line(3f,12f,21f,12f);shape.line(3f,18f,21f,18f)
                val shift=if(symbol==StudioIcon.More)0f else 7f
                detail.line(8f+shift,4f,8f+shift,8f)
                detail.line(16f-shift,10f,16f-shift,14f)
                detail.line(10f+shift,16f,10f+shift,20f)
            }
        }
        onDrawBehind {
            scale(sizeUnit,Offset.Zero){
                if(symbol!=StudioIcon.Branch && symbol!=StudioIcon.More && symbol!=StudioIcon.Less)
                    drawPath(shape,ink,alpha=.075f)
                drawPath(shape,ink,style=outline)
                drawPath(detail,glint,style=accent)
            }
        }
    })
}

@Composable private fun RowScope.StudioTool(text:String,icon:StudioIcon,enabled:Boolean,activate:()->Unit) {
    val press=remember{MutableInteractionSource()}
    Column(Modifier.weight(1f).guideTarget(text)
        .craftPress(PressKind.Chip,enabled=enabled,source=press,shape=RoundedCornerShape(16.dp))
        .clickable(press,null,enabled=enabled,role=Role.Button,onClick=activate)
        .heightIn(min=68.dp).padding(horizontal=2.dp,vertical=7.dp),
        verticalArrangement=Arrangement.spacedBy(5.dp,Alignment.CenterVertically),
        horizontalAlignment=Alignment.CenterHorizontally) {
        StudioMark(icon,enabled)
        ControlText(text,style=MaterialTheme.typography.labelLarge,color=if(enabled)C.Ink else C.Muted)
    }
}

@Composable private fun SceneHeader(venue:SmartVenue,root:SmartPolicy,p:SmartPolicy,editable:Boolean,
                                   reset:()->Unit,open:()->Unit) {
    val tone=when(venue){
        SmartVenue.Mapping->Color(0xff653e33)
        SmartVenue.Railway->Color(0xff2c4253)
        SmartVenue.Mirror->Color(0xff28483c)
        SmartVenue.Daily->Color(0xff54522b)
        SmartVenue.Event->Color(0xff534061)
        SmartVenue.Story->Color(0xff354655)
        else->Color(0xff174738)
    }
    val customized=venue in root.scenes
    val main=if(venue==SmartVenue.Any)"通用打法" else venue.title
    val applicable=p.rules.count{it.enabled && HelmStudioModel.includes(venue,it.venue)}
    val line=when {
        p.guardTurns!=0->p.guardLabel()
        applicable==0->"沿用游戏选招"
        else->"智能选招 · $applicable 条"
    }
    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
        .background(Brush.linearGradient(listOf(tone,lerp(tone,Color.Black,.21f))))) {
        val art=if(maxWidth>=360.dp)107.dp else if(maxWidth>=268.dp)84.dp else 58.dp
        JourneyInk(venue,Modifier.align(Alignment.TopEnd).padding(end=9.dp,top=11.dp).size(art))
        Column(Modifier.padding(start=18.dp,end=14.dp,top=15.dp,bottom=10.dp)) {
            Column(Modifier.fillMaxWidth().padding(end=art+4.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(main,style=MaterialTheme.typography.titleLarge,color=paper,fontWeight=FontWeight.SemiBold)
                ControlText(line,color=celadon,style=MaterialTheme.typography.bodyLarge)
            }
            Spacer(Modifier.height(15.dp))
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Button(open,Modifier.guideTarget("选招规则").heightIn(min=46.dp),
                    contentPadding=PaddingValues(horizontal=16.dp,vertical=8.dp),enabled=editable,
                    colors=ButtonDefaults.buttonColors(containerColor=paper,contentColor=tone,
                        disabledContainerColor=paper.copy(.32f),disabledContentColor=paper)) {
                    Text("选招规则",fontWeight=FontWeight.SemiBold)
                    Spacer(Modifier.width(8.dp))
                    CruiseGlyph(CruiseIcon.Edit,tone,Modifier.size(16.dp))
                }
                if(customized) {
                    Spacer(Modifier.weight(1f))
                    TextButton(reset,Modifier.guideTarget("恢复跟随"),enabled=editable) {
                        ControlText("恢复跟随",color=paper)
                    }
                }
            }
        }
    }
}

@Composable internal fun HelmStudio(
    value:CruiseBattleOptions,members:List<FormationMember>,editable:Boolean,
    global:Boolean,team:(@Composable ()->Unit)?=null,
    extras:(@Composable ()->Unit)?=null,ego:()->Unit,detected:SmartVenue?=null,
    change:(CruiseBattleOptions)->Unit
) {
    val root=value.smart
    var tab by rememberSaveable(detected) { mutableIntStateOf(
        detected?.let { HelmStudioModel.scenes.indexOf(it) }?.coerceAtLeast(0) ?: 0) }
    val scene=HelmStudioModel.scenes.getOrElse(tab){SmartVenue.Any}
    val local=scene!=SmartVenue.Any
    val policy=HelmStudioModel.resolve(root,scene)
    var editor by rememberSaveable{mutableIntStateOf(-1)}
    var expanded by rememberSaveable{mutableStateOf(false)}
    var resetScene by remember{mutableStateOf(false)}
    val open={index:Int-> if(editable)editor=index}
    val label=if(global)"全局领航" else "本队领航"
    val marked=HelmStudioModel.scenes.indices.filter{HelmStudioModel.scenes[it] in root.scenes}.toSet()
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            ControlText(if(detected==null)label else "$label · 当前"+detected.title,
                style=MaterialTheme.typography.titleLarge,modifier=Modifier.weight(1f),
                fontWeight=FontWeight.SemiBold,color=C.Ink)
            Switch(root.enabled,{change(value.copy(smart=root.copy(enabled=it)))},
                Modifier.guideTarget(label).semantics{contentDescription=label},enabled=editable)
        }
        HelmRail(HelmStudioModel.titles,tab,"战斗场景",marked) {index->
            if(index!=tab){tab=index;editor= -1;expanded=false}
        }
        val illustration:@Composable ()->Unit={
        AnimatedContent(scene,transitionSpec={
            val sign=if(HelmStudioModel.scenes.indexOf(targetState)>HelmStudioModel.scenes.indexOf(initialState))1 else -1
            (fadeIn(tween(200))+slideInHorizontally(tween(260,easing=CraftEase)){sign*it/15}) togetherWith
                (fadeOut(tween(118))+slideOutHorizontally(tween(165,easing=CraftEase)){-sign*it/19})
        },label="scene focus") { chosen->
            val active=HelmStudioModel.resolve(root,chosen)
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                SceneHeader(chosen,root,active,editable&&chosen==scene,{resetScene=true}){open(0)}
                ControlText(HelmStudioModel.scopeTitle(root,chosen),
                    Modifier.padding(horizontal=5.dp).guideTarget("规则来源"),color=C.Muted,style=MaterialTheme.typography.bodyMedium)
            }
        }
        }
        val commands:@Composable ()->Unit={
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(21.dp)).background(C.Panel)
            .padding(horizontal=4.dp,vertical=3.dp),verticalAlignment=Alignment.CenterVertically) {
            StudioTool("守备",StudioIcon.Guard,editable){open(1)}
            StudioTool("金枝",StudioIcon.Branch,editable){open(3)}
            if(scene==SmartVenue.Mirror) StudioTool("分层",StudioIcon.Layers,editable){open(4)}
            else StudioTool("E.G.O",StudioIcon.Ego,editable){ego()}
            StudioTool(if(expanded)"收起" else "进阶",if(expanded)StudioIcon.Less else StudioIcon.More,editable){expanded=!expanded}
        }
        if(team!=null)team()
        }
        BoxWithConstraints(Modifier.fillMaxWidth()){
            if(maxWidth>=600.dp) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(20.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.weight(1f)){illustration()}
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(10.dp)){commands()}
            }else Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                illustration()
                commands()
            }
        }
        AnimatedVisibility(expanded&&editable,enter=expandVertically(tween(228,easing=CraftEase))+fadeIn(),
            exit=shrinkVertically(tween(172,easing=CraftEase))+fadeOut()) {
            var category by rememberSaveable{ mutableIntStateOf(0) }
            val titles=if(extras!=null)listOf("跟队","编辑","分享")else listOf("编辑","分享")
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                HelmRail(titles,category,"进阶设置"){category=it}
                when(titles.getOrNull(category)) {
                    "跟队"->extras?.invoke()
                    "分享"->SmartRuleExchange(root){change(value.copy(smart=it))}
                    else-> {
                        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            OutlinedButton({open(2)},Modifier.weight(1f).heightIn(min=48.dp).guideTarget("领航设置"),
                                contentPadding=PaddingValues(8.dp)){ControlText("领航设置")}
                            OutlinedButton(ego,Modifier.weight(1f).heightIn(min=48.dp).guideTarget("指定 E.G.O"),
                                contentPadding=PaddingValues(8.dp)){ControlText("指定 E.G.O")}
                        }
                        if(scene==SmartVenue.Mapping) {
                            val index=policy.rules.indexOfFirst{it.family==SmartFamily.Response}
                            if(index>=0) {
                                val rule=policy.rules[index]
                                fun adjust(next:SmartRule) {
                                    val nextPolicy=policy.copy(rules=policy.rules.toMutableList().apply{set(index,next)})
                                    change(value.copy(smart=HelmStudioModel.save(root,scene,nextPolicy)))
                                }
                                ToggleOption("识别映射战斗机制",rule.raidMechanics,rule.enabled){adjust(rule.copy(raidMechanics=it))}
                                ToggleOption("危急时用恢复 E.G.O",rule.recoveryEgo,rule.enabled){adjust(rule.copy(recoveryEgo=it))}
                                if(!rule.enabled)Text("先在选招规则中启用「临战应对」。",color=C.Muted)
                            }
                        }
                    }
                }
            }
        }
    }
    if(resetScene) com.example.limbuszhcn.BybusDialog({resetScene=false},guide="scene",
        title={Text("恢复跟随通用打法？")},
        text={Text("只移除${scene.title}的单独设置。"+if(scene==SmartVenue.Mirror)"分层打法保留。" else "其他场景保持原样。")},
        confirmButton={TextButton({resetScene=false;change(value.copy(smart=HelmStudioModel.reset(root,scene)))}){Text("恢复跟随")}},
        dismissButton={TextButton({resetScene=false}){Text("取消")}})
    if(editor==4 && editable) {
        val close={editor= -1}
        CruiseFullScreenDialog(close) {
            Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
                Column(Modifier.safeDrawingPadding().padding(horizontal=16.dp)) {
                    CruiseHeader("分层打法",close,"scene")
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        FloorPlans(root,members,direct=true){change(value.copy(smart=it))}
                        Spacer(Modifier.height(22.dp))
                    }
                }
            }
        }
    } else if(editor in 0..3 && editable) {
        val sub=local && editor!=2
        val starting=if(sub)CruiseBattleOptions(smart=policy) else value
        HelmWorkshop(starting,members,teamEditor=!global,layer=sub,global=global,
            scene=scene.takeIf{sub},entryTitle=if(global)"全局规则" else "本队规则",
            initial=editor,close={editor= -1}) { edited->
            if(edited!=starting)change(if(sub)value.copy(smart=HelmStudioModel.save(root,scene,edited.smart)) else edited)
        }
    }
}
