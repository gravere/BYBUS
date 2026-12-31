package com.example.limbuszhcn

import com.example.limbuszhcn.ui.theme.PressKind
import com.example.limbuszhcn.ui.theme.craftPress

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.animation.slideInVertically
import androidx.compose.ui.graphics.drawscope.translate
import com.example.limbuszhcn.ui.theme.CraftEase
import androidx.compose.ui.geometry.center
import kotlin.math.pow
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

internal enum class LaunchAction(val title: String, val symbol: LaunchSymbol, val busy: Boolean = false) {
    GetGame("获取游戏", LaunchSymbol.Prepare), Detect("检测游戏", LaunchSymbol.Scan), Detecting("正在检测", LaunchSymbol.Scan, busy = true),
    Prepare("准备游戏", LaunchSymbol.Prepare, busy = true), Translate("检查汉化", LaunchSymbol.Translate, busy = true),
    Starting("正在启动", LaunchSymbol.Depart, busy = true), Working("正在处理", LaunchSymbol.Working, busy = true),
    DeviceStatus("查看设备兼容性", LaunchSymbol.Attention), NativeStatus("查看兼容状态", LaunchSymbol.Attention),
    Status("查看运行状态", LaunchSymbol.Info), Resources("准备资源", LaunchSymbol.Prepare),
    Retry("重新启动", LaunchSymbol.Retry), Launch("启动游戏", LaunchSymbol.Ready), Resume("返回游戏", LaunchSymbol.Resume)
}

private data class LaunchContent(val title: String, val symbol: LaunchSymbol, val busy: Boolean)

/** Only the 5.8 s ambient ripples share samples on high-refresh screens.
 * Their phase and the 12 s light sweep use elapsed time. Busy progress, taps,
 * the game renderer and transitions keep the display's frame cadence. */
@Composable private fun launchClock(active:Boolean,busy:Boolean,phase:LightPhase,separate:Boolean):State<Float> {
    val clock=remember(phase){mutableFloatStateOf(0f)}
    LaunchedEffect(active,busy,separate) {
        val scale=kotlinx.coroutines.currentCoroutineContext()[androidx.compose.ui.MotionDurationScale]?.scaleFactor?:1f
        if(!active || scale<=0f) {
            phase.clear()
            clock.floatValue=0f
            return@LaunchedEffect
        }
        if(separate)return@LaunchedEffect
        clock.floatValue=phase.value
        while(true)withInfiniteAnimationFrameNanos { frame->
            if(phase.sample(frame,scale,busy))clock.floatValue=phase.value
        }
    }
    return clock
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun LaunchButton(action: LaunchAction, enabled: Boolean, step: Int,
    animated: Boolean, feedback: OperationFeedback? = null, status: String = "", progressText: String = "", progressFraction: Float? = null, attached:Boolean=false, onClick: () -> Unit) {
    val busy = action.busy
    val confirmed = feedback != null
    val interaction = remember { MutableInteractionSource() }
    val touch=remember { Animatable(1f) }
    val done=remember { Animatable(1f) }
    LaunchedEffect(feedback?.symbol) {
        if(feedback?.symbol==LaunchSymbol.Complete && animated) {
            done.snapTo(0f)
            done.animateTo(1f,tween(680,easing=LinearEasing))
        }
    }
    var slow by remember {mutableStateOf(false)}
    LaunchedEffect(busy,step,status,progressFraction) {
        slow=false
        if(busy){kotlinx.coroutines.delay(15000);slow=true}
    }
    val phase=remember {LightPhase()}
    var area by remember {mutableStateOf(IntSize.Zero)}
    var inView by remember {mutableStateOf(false)}
    val active=animated && (enabled || busy) && !attached
    var buttonSize by remember { mutableStateOf(IntSize.Zero) }
    val width = launchButtonWidth(LocalDensity.current.fontScale).dp
    val activeStep = if (busy && step in 0..2) step else -1
    val accent = C.Accent
    val dark=C.Background.luminance()<.5f
    val haptic=LocalHapticFeedback.current
    var reached by remember(busy,activeStep>=0) { mutableFloatStateOf(0f) }
    LaunchedEffect(busy,activeStep,progressFraction,attached) {
        if(busy)reached=PassModel.progress(reached,activeStep,progressFraction,attached)
    }
    val rail=animateFloatAsState(reached,tween(if(animated)320 else 0,easing=CraftEase),label="启动阶段")
    val mint=if(dark)Color(0xffcaf4da) else Color(0xff69af8d)
    Box(Modifier.widthIn(max=maxOf(288.dp,width+56.dp)).fillMaxWidth().heightIn(min = 108.dp), contentAlignment = Alignment.Center) {
        val separate=IdleTicketLight(active && !busy && !confirmed && inView,area,buttonSize,accent,dark,phase)
        val clock=launchClock(active,busy,phase,separate)
        // Only the ambient waves can use the isolated layer. Input, the icon,
        // operation progress and transitions belong to the original button.
        Box(Modifier.matchParentSize().onGloballyPositioned { coordinates->
            val bounds=coordinates.boundsInWindow()
            area=coordinates.size
            inView=bounds.width+1f>=area.width && bounds.height+1f>=area.height
        }.graphicsLayer().semantics {
            if (activeStep >= 0) {
                contentDescription = "启动进度"
                progressBarRangeInfo = ProgressBarRangeInfo(reached, 0f..1f)
                stateDescription = if(attached)"已连接游戏画面" else "已完成 $activeStep 个阶段，正在${listOf("准备游戏", "检查汉化", "启动游戏")[activeStep]}，共 3 个阶段"
            }
        }.drawWithCache {
            val measured = Size(buttonSize.width.toFloat(), buttonSize.height.toFloat())
            val origin = Offset((size.width - measured.width) / 2, (size.height - measured.height) / 2)
            val base = Rect(origin, measured)
            val spread = (minOf((size.width - measured.width) / 2,
                (size.height - measured.height) / 2) - 4.dp.toPx()).coerceIn(0f,22.dp.toPx())
            val stroke = Stroke(1.85.dp.toPx(), cap = StrokeCap.Round)
            val track=capsulePath(base.inflate(5.5.dp.toPx()))
            val measure=PathMeasure().apply{setPath(track,false)}
            val length=measure.length
            val trace=Path()
            val guide=Stroke(1.35.dp.toPx(),cap=StrokeCap.Round)
            val strand=Stroke(2.05.dp.toPx(),cap=StrokeCap.Round)
            val railGlow=Stroke(4.8.dp.toPx(),cap=StrokeCap.Round)
            val enamel=Brush.linearGradient(listOf(accent,mint,accent),start=base.topLeft,end=base.bottomRight)
            val high=if(dark)Color(0xffdcebe0) else Color(0xff407462)
            val waves=if(measured.width>0 && measured.height>0 && !separate)
                TicketWaves(size,base,spread,accent,dark) else null
            onDrawBehind {
                if(measured.width<=0 || measured.height<=0)return@onDrawBehind
                waves?.draw(this,clock.value,busy)
                if(touch.value<1f) {
                    val p=touch.value
                    val eased=1f-(1-p).pow(2.8f)
                    val r=base.inflate(spread*1.15f*eased)
                    val alpha=PassModel.ripple(p,.08f,1.85f)
                    drawRoundRect(accent,r.topLeft,r.size,CornerRadius(r.height/2),alpha=alpha*.14f,
                        style=Stroke((3.2f-1.4f*eased).dp.toPx()))
                    drawRoundRect(high,r.topLeft,r.size,CornerRadius(r.height/2),alpha=alpha*.44f,
                        style=Stroke((1.6f-.9f*eased).dp.toPx()))
                }
                if(busy) {
                    drawPath(track,accent,style=guide,alpha=if(dark).23f else .15f)
                    val filled=rail.value.coerceIn(0f,1f)
                    if(filled>0) {
                        trace.reset()
                        measure.getSegment(0f,length*filled,trace)
                        drawPath(trace,enamel,style=railGlow,alpha=.13f)
                        drawPath(trace,enamel,style=strand)
                    }
                    // A soft tracer means the host is still working. It never advances the solid rail.
                    if(!attached && progressFraction==null && animated) {
                        val head=clock.value%2400f/2400f
                        repeat(5) { i ->
                            val part=.026f*(5-i)
                            trace.reset()
                            wrappedProgressArc(measure,head-part,part,trace)
                            drawPath(trace,accent,alpha=.12f+.04f*i,style=strand)
                        }
                        val tip=measure.getPosition(length*head)
                        if(tip.isSpecified) {
                            drawCircle(mint,4.dp.toPx(),tip,alpha=.22f)
                            drawCircle(accent,2.25.dp.toPx(),tip)
                            drawCircle(Color(0xffeef7da),1.dp.toPx(),tip)
                        }
                    }
                } else if(done.value<1f) {
                    val p=done.value
                    val r=base.inflate((6f+11f*(1f-(1f-p).pow(2.4f))).dp.toPx())
                    drawRoundRect(accent,r.topLeft,r.size,CornerRadius(r.height/2),alpha=(1-p)*.55f,style=stroke)
                }
            }
        })
        Box(modifier=Modifier.padding(horizontal=12.dp,vertical=16.dp).widthIn(max=width).fillMaxWidth()
            .heightIn(min=56.dp).onSizeChanged { buttonSize=it }.spot("launch").guideTarget("车票启动键").guideTarget(action.title)
            .craftPress(PressKind.Launch,enabled && animated,splash=touch,busy=busy,shape=CircleShape)
            .clip(CircleShape).drawWithCache {
                val porcelain=Brush.verticalGradient(when {
                    busy && dark -> listOf(Color(0xff1e2621),Color(0xff19201c))
                    busy -> listOf(Color(0xfff8faf7),Color(0xfff3f6f2))
                    dark -> listOf(Color(0xff252e28),Color(0xff1f2722))
                    else -> listOf(Color.White,Color(0xfff8faf7))
                })
                // Move the reflection, not the capsule or its text. Use the same porcelain at rest
                // and the original paper tint during launch, including in dark mode.
                val silk=Brush.linearGradient(
                    0f to Color.Transparent,.24f to accent.copy(.055f),.43f to mint.copy(if(dark).15f else .13f),
                    .57f to Color.White.copy(if(dark).085f else .65f),.82f to accent.copy(.04f),1f to Color.Transparent,
                    start=Offset.Zero,end=Offset(size.width*.76f,size.height*.64f))
                val sheen=Brush.verticalGradient(listOf(accent.copy(.045f),Color.Transparent,accent.copy(.02f)))
                onDrawBehind {
                    drawRect(porcelain)
                    drawLine(Color.White.copy(if(dark).08f else .72f),Offset.Zero,Offset(size.width,0f),2.dp.toPx())
                    if(busy) {
                        drawRect(sheen)
                        if(animated && !attached) {
                            val sweep=(clock.value%2400f)/2400f
                            translate(left=size.width*(sweep*2f-1f)) { drawRect(silk) }
                        }
                    }
                }
            }.border(1.dp,accent.copy(alpha=if(!enabled).10f else if(busy || dark).20f else .16f),CircleShape)
            .clickable(interactionSource=interaction,indication=null,enabled=enabled,role=Role.Button) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }.semantics {
                if(busy || confirmed)liveRegion=LiveRegionMode.Polite
                if(status.isNotBlank())stateDescription=listOf(status,progressText).filter{ it.isNotBlank() }.joinToString("，")
            }.padding(horizontal=20.dp,vertical=10.dp),contentAlignment=Alignment.Center) {
            val content = LaunchContent(when {
                slow -> "进度未变化 · 查看详情"
                busy && activeStep>=0 -> action.title
                busy -> status.ifBlank{action.title}
                else -> feedback?.title ?: action.title
            }, feedback?.symbol ?: action.symbol, busy)
            AnimatedContent(content, Modifier.fillMaxWidth(), contentAlignment = Alignment.Center,
                transitionSpec = {
                ((fadeIn(tween(240,easing=CraftEase),initialAlpha=.25f)+
                    slideInVertically(tween(210,easing=CraftEase)){it/7}) togetherWith fadeOut(tween(110)))
                    .using(null)
            }, label = "launch action") { item ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically) {
                    LaunchPhaseGlyph(item.symbol, clock, animated && item.busy,
                        if (item.symbol != LaunchSymbol.Cancelled && (enabled || busy)) accent else C.Muted, Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(item.title, Modifier.weight(1f, fill = false).basicMarquee(iterations = Int.MAX_VALUE), textAlign = TextAlign.Center,
                        color=if(enabled || busy)C.Ink else C.Muted, style=MaterialTheme.typography.titleMedium,maxLines=1,
                        softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Clip)
                }
            }
        }
    }
}

/** Keep one continuous arc when its tail passes the closed path's origin. */
internal fun wrappedProgressArc(measure: PathMeasure, phase: Float, fraction: Float, output: Path) {
    output.reset()
    val length = measure.length
    if (length <= 0f) return
    val start = ((phase % 1f + 1f) % 1f) * length
    val end = start + length * fraction.coerceIn(0f, 1f)
    measure.getSegment(start, minOf(end, length), output, true)
    if (end > length) measure.getSegment(0f, end - length, output, false)
}

/** Clockwise from the top centre; the same measured capsule defines all three stages. */
private fun capsulePath(bounds: Rect): Path = Path().apply {
    val r = minOf(bounds.width, bounds.height) / 2
    moveTo(bounds.center.x, bounds.top)
    lineTo(bounds.right - r, bounds.top)
    arcTo(Rect(bounds.right - 2 * r, bounds.top, bounds.right, bounds.top + 2 * r), -90f, 90f, false)
    lineTo(bounds.right, bounds.bottom - r)
    arcTo(Rect(bounds.right - 2 * r, bounds.bottom - 2 * r, bounds.right, bounds.bottom), 0f, 90f, false)
    lineTo(bounds.left + r, bounds.bottom)
    arcTo(Rect(bounds.left, bounds.bottom - 2 * r, bounds.left + 2 * r, bounds.bottom), 90f, 90f, false)
    lineTo(bounds.left, bounds.top + r)
    arcTo(Rect(bounds.left, bounds.top, bounds.left + 2 * r, bounds.top + 2 * r), 180f, 90f, false)
    lineTo(bounds.center.x, bounds.top)
    close()
}
