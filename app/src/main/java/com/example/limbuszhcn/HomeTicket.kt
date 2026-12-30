package com.example.limbuszhcn

import com.example.limbuszhcn.ui.theme.PressKind
import com.example.limbuszhcn.ui.theme.craftPress

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.limbuszhcn.tracking.ProjectSource
import com.example.limbuszhcn.tracking.ProjectTrackingState
import com.example.limbuszhcn.ui.theme.LauncherColors as C

// Measure the actual device glyphs (including OEM tabular numerals) once.
// Both date columns must fit without changing the baseline or the arc width.
private fun Modifier.fitVersion()=layout { measurable,space ->
    val text=measurable.measure(space.copy(minWidth=0,maxWidth=Constraints.Infinity))
    val width=space.constrainWidth(text.width)
    val height=space.constrainHeight(text.height)
    val factor=(width.toFloat()/text.width.coerceAtLeast(1)).coerceAtMost(1f)
    layout(width,height) {
        text.placeWithLayer(0,0) {
            transformOrigin=TransformOrigin(0f,.5f)
            scaleX=factor;scaleY=factor
        }
    }
}

@Composable
internal fun VersionRoute(local: String, channel: String, remote: String, status: String,
                          modifier: Modifier = Modifier) {
    val fx=LocalHomeFx.current
    val signal = when(status) {
        "校验中" -> if(C.Background.luminance()<.5f)Color(0xffe2be84) else Color(0xff9a6721)
        "可更新" -> if(C.Background.luminance()<.5f) Color(0xFFFFCC87) else Color(0xFF935C14)
        "已同步","本地补译","翻译进度" -> C.Ready
        else -> C.Muted
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val valueSize=(maxWidth.value/9.25f).coerceIn(25f,32f).sp
        val compact = maxWidth.value / LocalDensity.current.fontScale < 258
        Row(Modifier.fillMaxWidth().padding(start=2.dp,end=2.dp,top=6.dp,bottom=4.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            @Composable fun RowScope.stop(label:String,value:String,end:Boolean) {
                Column(Modifier.weight(1f), horizontalAlignment=if(end)Alignment.End else Alignment.Start) {
                    Text(label,color=C.Muted,fontSize=14.sp,lineHeight=19.sp,fontWeight=FontWeight.Medium,maxLines=1)
                    Spacer(Modifier.height(4.dp))
                    val numeric=value.length<=6 && value.firstOrNull()?.isDigit()==true
                    Text(value,modifier=if(numeric)Modifier.fitVersion() else Modifier,
                        color=if(value=="—")C.Muted else C.Ink, maxLines=if(numeric||value=="校验中")1 else 2,
                        textAlign=if(end)TextAlign.End else TextAlign.Start, overflow=if(numeric)TextOverflow.Clip else TextOverflow.Ellipsis,
                        style=MaterialTheme.typography.titleLarge.copy(fontFeatureSettings="tnum",
                            fontSize=when{value=="—" || value=="校验中"->24.sp;!numeric->16.sp;compact && value.length>5 ->16.sp;value.length>5->21.sp;compact->22.sp;else->valueSize},
                            lineHeight=if(compact || !numeric)26.sp else 33.sp,
                            letterSpacing=if(numeric)(-1.28).sp else 0.sp,fontWeight=if(numeric)FontWeight.SemiBold else FontWeight.Medium))
                }
            }
            stop("本地",local,false)
            Column(Modifier.weight(if(compact).78f else 1.17f),horizontalAlignment=Alignment.CenterHorizontally) {
                Canvas(Modifier.widthIn(max=92.dp).fillMaxWidth().height(24.dp).drawWithCache {
                    val unit=minOf(size.width/88f,size.height/26f)
                    val origin=Offset(size.width/2-44*unit,size.height/2-13*unit)
                    val from=origin+Offset(6*unit,21*unit)
                    val to=origin+Offset(82*unit,21*unit)
                    val curve=Path().apply {
                        moveTo(from.x,from.y)
                        quadraticBezierTo(size.width/2,origin.y+2*unit,to.x,to.y)
                    }
                    val trace=PathMeasure().apply {setPath(curve,false)}
                    val arc=Path()
                    val track=Stroke(1.3f*unit,cap=StrokeCap.Round,pathEffect=if(status=="已同步")null else
                        PathEffect.dashPathEffect(floatArrayOf(3*unit,3.5f*unit)))
                    val stroke=Stroke(1.6f*unit,cap=StrokeCap.Round)
                    onDrawBehind {
                        drawPath(curve,signal,.24f,style=track)
                        val u=(((fx?.progress()?:1f)-.18f)/.56f).coerceIn(0f,1f)
                        val distance=when(status){"已同步","本地补译","翻译进度"->1f;"校验中"->.54f;else->0f}
                        arc.reset()
                        trace.getSegment(0f,trace.length*distance*com.example.limbuszhcn.ui.theme.CraftEase.transform(u),arc)
                        drawPath(arc,signal,.85f,style=stroke)
                        drawCircle(signal,2.1f*unit,from)
                        drawCircle(signal,2.6f*unit,to)
                    }
                }){}
                Spacer(Modifier.height(2.dp))
                Text(status,color=signal,fontSize=14.sp,lineHeight=18.sp,letterSpacing=.2.sp,fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.labelMedium,textAlign=TextAlign.Center)
            }
            stop(channel,remote,true)
        }
    }
}

@Composable
internal fun RowScope.PassMetric(label:String, value:String, align:Alignment.Horizontal,
                                click:(()->Unit)?=null, updated:Boolean=false) {
    val target=if(click!=null) Modifier.clip(RoundedCornerShape(10.dp)).clickable(role=Role.Button,onClick=click) else Modifier
    Column(Modifier.weight(1f).then(target).heightIn(min=38.dp),
        horizontalAlignment=align,verticalArrangement=Arrangement.Center) {
        Text(label,fontSize=14.sp,lineHeight=19.sp,color=C.Muted)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment=Alignment.CenterVertically) {
            ControlText(value,modifier=Modifier.weight(1f,fill=false),
                style=MaterialTheme.typography.labelLarge.copy(fontFeatureSettings="tnum",fontSize=14.sp,lineHeight=18.sp),
                color=C.Ink,fontWeight=FontWeight.SemiBold,
                textAlign=when(align){Alignment.End->androidx.compose.ui.text.style.TextAlign.End
                    Alignment.CenterHorizontally->androidx.compose.ui.text.style.TextAlign.Center
                    else->androidx.compose.ui.text.style.TextAlign.Start})
            if(updated)Box(Modifier.padding(start=4.dp).size(6.dp).background(C.Ready,CircleShape)
                .semantics { contentDescription="游戏有新版本" })
        }
    }
}

@Composable
internal fun HomeTicket(state:LauncherUiState, tracking:ProjectTrackingState, pinned:String?,
    pin:(String?)->Unit, status:()->Unit, project:()->Unit, sources:()->Unit, ai:(String)->Unit,
    refresh:()->Unit, ready:Boolean, split:Boolean, game:HomeGame?=null, reviewing:Boolean=false, primary:@Composable (Modifier)->Unit) {
    val display=HomeProjectDisplay.resolve(state.sources,pinned)
    val source=display.source
    val current=source.id==state.sources.selected.id
    val github=tracking.github
    val release=github.snapshot
    val progress=tracking.paratranz.snapshot
    val local=state.translation?.version.takeIf { state.sources.selected.isOfficial }
    val para=source.isOfficial && tracking.source==ProjectSource.ParaTranz
    val action=if(source.isOfficial) project else if(source.kind=="ai") ({ ai(source.id) }) else sources
    val localValue=if(state.sources.selected.isOfficial)PassModel.date(local) else state.sources.selected.name
    val channel=when{para->"ParaTranz";source.isOfficial->"GitHub";source.kind=="ai"->"AI 译文";else->"本地包"}
    val remote=when {
        para -> PassModel.percent(progress?.translated,progress?.total)
        source.isOfficial -> PassModel.date(release?.tag)
        source.kind=="ai" -> source.aiEntryCount?.let{"$it 条"} ?: "—"
        else -> "${source.textFileCount} 份"
    }
    val route=when{
        !current -> "未启用"
        para -> if(tracking.paratranz.issue!=null)"上次记录" else "翻译进度"
        source.isOfficial -> PassModel.sync(local,release?.tag,true,github.loading || state.busy && state.launchStep==1,github.issue!=null)
        source.kind=="ai" -> "本地补译"
        else -> "已导入"
    }
    val updated=when{
        para -> PassModel.time(progress?.fetchedAtMillis)
        source.isOfficial -> PassModel.time(release?.publishedAtMillis)
        else -> state.packageTimeLabel(source)?.substringAfter("于 ") ?: "—"
    }
    val preparing=state.busy && state.launchStep in 0..2
    val label=if(preparing)"准备中" else state.readiness(ready)
    val mark=when {preparing->Color(0xffb88630);state.failed->C.Error;ready->C.Ready;else->C.Muted}
    val dark=C.Background.luminance()<.5f
    val paper=if(dark)Color(0xff1d241f) else Color.White
    val stub=if(dark)Color(0xff181e1a) else Color(0xfff9faf7)
    val bg=if(dark)C.Background else Color(0xfff5f6f2)
    val band=if(dark)Color(0xffe5ebe2).copy(.045f) else Color(0xff1f3329).copy(.035f)
    val hairline=if(dark)Color.White.copy(.085f) else Color(0xff1b2f27).copy(.085f)
    val fx=requireNotNull(LocalHomeFx.current)
    val roomy=split && androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp>=600
    var stubHeight by remember { mutableIntStateOf(0) }
    var choose by remember {mutableStateOf(false)}
    val radius=RoundedCornerShape(28.dp)
    val inset=if(LocalDensity.current.fontScale>1.2f)14.dp else 20.dp
    var tabsHeight by remember { mutableIntStateOf(0) }
    val envelope=Modifier.fillMaxWidth().border(.75.dp,hairline,radius)
        .shadow(7.dp,radius,false,ambientColor=Color.Black.copy(.11f),spotColor=Color.Black.copy(.10f))
        .clip(radius).background(paper)
    val body: @Composable (Modifier) -> Unit = { width ->
        Column(width.drawWithCache {
            val wash=Brush.radialGradient(listOf(if(dark)Color(0xffa0c6aa).copy(.11f) else Color(0xff386654).copy(.075f),
                Color.Transparent),center=Offset(size.width*.5f,-size.height*.08f),radius=size.height*.49f)
            onDrawBehind {scale(size.width*1.2f/(size.height*.72f),1f,Offset(center.x,0f)){drawRect(wash)}}
        }.padding(horizontal=inset).padding(top=if(roomy)14.dp else if(split)2.dp else 9.dp,bottom=if(split&&!roomy)10.dp else 18.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // Reserve separate space for replay, the partner action and More.
                val statusWidth=(maxWidth - 172.dp).coerceAtLeast(66.dp)
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).padding(end=8.dp)) {
                        PartnerSignature(112.dp,30.dp,Modifier.fillMaxWidth(),still=game!=null||preparing,waitForTicket=true)
                    }
                    Row(Modifier.widthIn(max=statusWidth).craftPress(PressKind.Chip,shape=CircleShape).background(mark.copy(.09f)).clickable(role=Role.Button,onClick=status)
                        .padding(horizontal=9.dp,vertical=3.5.dp),verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.size(6.dp).background(mark,CircleShape))
                        Spacer(Modifier.width(6.dp))
                        ControlText(label,Modifier.weight(1f,fill=false),color=mark,
                            style=MaterialTheme.typography.bodyMedium.copy(fontSize=14.sp,lineHeight=19.sp),fontWeight=FontWeight.Medium)
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.spot("more")) {
                        Box(Modifier.size(28.dp).craftPress(PressKind.Icon).clip(CircleShape)
                            .clickable(role=Role.Button){choose=true}.semantics {contentDescription="首页卡片显示"},
                            contentAlignment=Alignment.Center) {
                            LauncherGlyph(Glyph.More,C.Muted,Modifier.size(16.dp))
                        }
                        if(choose)HomeProjectDisplayPopup(state.sources,pinned,pin,details=action,refresh=refresh){choose=false}
                    }
                }
            }
            Spacer(Modifier.height(if(split&&!roomy)2.dp else 11.dp))
            val checking=preparing && state.launchStep==1
            VersionRoute(if(checking)"校验中" else localValue,channel,remote,if(checking)"校验中" else route,Modifier.spot("route").craftPress(PressKind.Row,shape=RoundedCornerShape(14.dp))
                .clickable(role=Role.Button,onClickLabel="查看汉化源状态",onClick=action))
            Spacer(Modifier.height(if(split&&!roomy)10.dp else 20.dp))
            HorizontalDivider(color=hairline)
            Row(Modifier.fillMaxWidth().spot("meta").padding(top=if(split&&!roomy)8.dp else 16.dp,bottom=if(split&&!roomy)10.dp else 19.dp), horizontalArrangement=Arrangement.spacedBy(8.dp)){
                PassMetric("游戏",state.installedVersionName ?: state.installedVersion?.toString() ?: if(state.container==null)"检测中" else "未安装",
                    Alignment.Start,status,state.gameUpdate.newerSources(state.installedVersionName).isNotEmpty())
                PassMetric("上次启动",if(preparing)"启动中" else PassModel.time(state.runtimeStatus.startedAtMillis,true),Alignment.CenterHorizontally,status)
                PassMetric(if(para)"同步于" else "更新于",updated,Alignment.End,action)
            }
            Row(Modifier.fillMaxWidth().spot("source").craftPress(PressKind.Row,shape=RoundedCornerShape(14.dp)).background(band)
                .clickable(role=Role.Button,onClick=action).heightIn(min=42.dp).padding(horizontal=12.dp,vertical=10.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                TranslationSourceIcon(source,Modifier.size(22.dp))
                Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    Text(source.name,Modifier.weight(1f,fill=false),fontSize=14.sp,lineHeight=19.sp,fontWeight=FontWeight.SemiBold,
                        maxLines=2,overflow=TextOverflow.Ellipsis)
                }
                if(display.pinned)LauncherGlyph(Glyph.Pin,C.Muted,Modifier.size(14.dp),"固定显示")
                Text(when{!current->"仅展示";para->"项目详情";source.isOfficial->release?.tag?:"查看详情";else->remote},
                    color=C.Muted,fontSize=14.sp,lineHeight=19.sp,fontWeight=FontWeight.Medium,maxLines=1)
                LauncherGlyph(Glyph.Chevron,C.Muted,Modifier.size(13.dp))
            }
        }
    }
    var stubPixels by remember { mutableIntStateOf(0) }
    val controls: @Composable (Modifier) -> Unit = { width ->
        Column(width.onSizeChanged{stubHeight=it.height;stubPixels=it.width}.padding(horizontal=8.dp).padding(top=14.dp,bottom=24.dp),
            horizontalAlignment=Alignment.CenterHorizontally) {
            val idlePaper=when {
                // The feed clips and translates the ticket twice. A SurfaceView hole
                // cannot follow those drawing-only transforms. Keep the light on
                // the ticket until the final paper frame, including logo replays.
                !fx.paperAtRest || game!=null || preparing || reviewing || fx.locked || fx.tour>=0 || !fx.home->Color.Unspecified
                split->bg.copy(alpha=.48f).compositeOver(paper)
                else->stub
            }
            CompositionLocalProvider(LocalTicketPaper provides idlePaper) {
                primary(Modifier.widthIn(max=340.dp).fillMaxWidth())
            }
        }
    }
    val stubWidth=if(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp<800)216.dp else 268.dp
    val moving=Modifier.padding(top=if(split)4.dp else 10.dp).fillMaxWidth()
        .graphicsLayer {
            // Both halves use the same cached child layer and never overlap.
            // Avoid an extra full-size offscreen pass clipping their travel.
            compositingStrategy=androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
            alpha=game?.let {PassModel.paperOpacity(it.motionProgress())}?:1f
        }
        .ticketMotion(fx,game,split,bg,{tabsHeight}){if(split)stubPixels else stubHeight+tabsHeight}
        .graphicsLayer()
    if(split) {
        Row(moving,verticalAlignment=Alignment.CenterVertically) {
            // Keep the launch action in the first viewport even on short landscape phones.
            Row(Modifier.weight(1f).then(envelope).heightIn(min=if(roomy)300.dp else 264.dp).drawBehind {
                val x=size.width-stubWidth.toPx()-8.dp.toPx()
                val radiusPx=7.dp.toPx()
                drawRect(bg.copy(alpha=.48f),Offset(x,0f),Size(size.width-x,size.height))
                drawCircle(bg,radiusPx,Offset(x,0f))
                drawCircle(bg,radiusPx,Offset(x,size.height))
                drawLine(hairline,Offset(x,radiusPx),Offset(x,size.height-radiusPx),1.dp.toPx(),
                    pathEffect=PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),4.dp.toPx())))
            }) {
                body(Modifier.weight(1f).align(Alignment.CenterVertically))
                Spacer(Modifier.width(16.dp))
                controls(Modifier.width(stubWidth).align(Alignment.CenterVertically))
            }
            TicketOptions(fx,state.busy,Modifier.width(134.dp).onSizeChanged{tabsHeight=it.width},side=true)
        }
    } else {
        Column(moving) {
            Column(envelope) {
                body(Modifier.fillMaxWidth())
                Canvas(Modifier.fillMaxWidth().height(16.dp)){
                    drawRect(stub,Offset(0f,center.y),Size(size.width,center.y))
                    val r=6.dp.toPx()
                    drawCircle(bg,r,Offset(0f,center.y));drawCircle(bg,r,Offset(size.width,center.y))
                    drawLine(hairline,Offset(r,center.y),Offset(size.width-r,center.y),1.dp.toPx(),
                        pathEffect=PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),4.dp.toPx())))
                }
                controls(Modifier.fillMaxWidth().background(stub))
            }
            TicketOptions(fx,state.busy,Modifier.align(Alignment.CenterHorizontally)
                .widthIn(max=314.dp).onSizeChanged{tabsHeight=it.height})
        }
    }
}
