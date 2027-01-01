package com.example.limbuszhcn

import android.animation.ValueAnimator
import android.graphics.BitmapFactory
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.limbuszhcn.ui.theme.CraftEase
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import com.example.limbuszhcn.ui.theme.PressKind
import com.example.limbuszhcn.ui.theme.craftPress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

internal val LocalPartnerPage = compositionLocalOf<() -> Unit> { {} }
private val Violet = Color(0xff8950ff)
private val KeyShape = RoundedCornerShape(26)

// Decode the supplied PNG once at display resolution. No network image loader,
// extra SDK, or second copy of the full-size bitmap on an adjacent pager tab.
private object PartnerArt {
    @Volatile var bitmap: ImageBitmap? = null
    fun load(res: android.content.res.Resources) = synchronized(this) {
        bitmap ?: BitmapFactory.decodeResource(res, R.drawable.partner_et, BitmapFactory.Options().apply {
            inSampleSize = 4
            inScaled = false
        }).asImageBitmap().also { bitmap = it }
    }
}

@Composable private fun PartnerEmblem(size: Dp, modifier: Modifier = Modifier, gleam: State<Float>? = null) {
    val resources = LocalContext.current.resources
    val art by produceState(PartnerArt.bitmap, resources) {
        if (value == null) value = withContext(Dispatchers.Default) { PartnerArt.load(resources) }
    }
    val night = C.Background.luminance() < .5f
    val edge = remember(night) { Brush.linearGradient(
        listOf(Color.White.copy(if (night) .48f else .3f), Violet.copy(.21f), Color(0xffceb6ff).copy(.56f))
    ) }
    Box(modifier.size(size).shadow(if (size > 40.dp) 8.dp else 3.dp, KeyShape, clip=false,
        ambientColor=Violet.copy(.34f), spotColor=Violet.copy(.45f))
        .clip(KeyShape).background(Color(0xff160d29)).border(.75.dp,edge,KeyShape)) {
        art?.let { Image(it, contentDescription=null, modifier=Modifier.fillMaxSize(),
            filterQuality=FilterQuality.High) }
        if (gleam != null) Canvas(Modifier.matchParentSize().drawWithCache {
            val band = Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(.22f), Color.Transparent),
                startX = 0f, endX = this.size.width * .56f)
            onDrawBehind {
                val t = gleam.value
                if (t>0f && t<1f) rotate(24f) {
                    drawContext.canvas.save()
                    try {
                        drawContext.canvas.translate(this.size.width * (2.1f*t-.81f), 0f)
                        drawRect(band, topLeft=Offset(0f,-this.size.height/2f),
                            size=androidx.compose.ui.geometry.Size(this.size.width*.58f,this.size.height*2f))
                    } finally { drawContext.canvas.restore() }
                }
            }
        }) {}
    }
}

@Composable private fun JointMark(size:Dp,color:Color) {
    Canvas(Modifier.size(size)) {
        val r = this.size.minDimension * .34f
        val stroke = this.size.minDimension * .128f
        drawLine(color,center-Offset(r,r),center+Offset(r,r),stroke,StrokeCap.Round)
        drawLine(color,center-Offset(r,-r),center+Offset(r,-r),stroke,StrokeCap.Round)
    }
}

/** The icon has its own touch target. The ticket signature still replays independently. */
@Composable internal fun PartnerSignature(
    width: Dp, height: Dp, modifier: Modifier = Modifier,
    still: Boolean = false, waitForTicket: Boolean = false
) {
    val open = LocalPartnerPage.current
    val entry = LocalHomeFx.current
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val focused by touch.collectIsFocusedAsState()
    val squeeze by animateFloatAsState(if (pressed) .916f else 1f, spring(.68f,510f), label="联动图标按压")
    val flash = remember { Animatable(0f) }
    val focusColor = C.Accent
    var replay by remember { mutableIntStateOf(0) }
    val skipped=waitForTicket && replay==0 && entry?.introSkipped==true
    LaunchedEffect(still,replay,waitForTicket,skipped) {
        flash.snapTo(0f)
        if (still || skipped || !ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        if (waitForTicket && entry!=null && replay==0) snapshotFlow { entry.progress() }.first { it>=.76f }
        delay(790)
        flash.animateTo(1f, tween(565,easing=LinearEasing))
    }
    BoxWithConstraints(modifier.heightIn(min=48.dp),contentAlignment=Alignment.CenterStart) {
        val compact=maxWidth < 144.dp
        val emblem = when { compact -> 23.dp; height >= 38.dp -> 33.dp; else -> 27.dp }
        val zone = if (compact) 48.dp else if (height >= 38.dp) 64.dp else 54.dp
        val wordWidth = minOf(width,(maxWidth-zone).coerceAtLeast(1.dp))
        Row(verticalAlignment=Alignment.CenterVertically) {
            BybusSignature(Modifier.width(wordWidth).height(height),still=still,waitForTicket=waitForTicket,
                onReplay={replay++})
            Row(Modifier.width(zone).height(48.dp).testTag("partner-badge")
                .then(if(focused) Modifier.border(1.dp,focusColor,RoundedCornerShape(13.dp)) else Modifier)
                .clickable(interactionSource=touch,indication=null,enabled=!still,role=Role.Button,
                    onClickLabel="查看外星仔加速器介绍",onClick=open)
                .semantics { contentDescription="外星仔加速器，查看介绍" },
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceEvenly) {
                JointMark(if(compact)10.dp else 12.dp,C.Muted.copy(.76f))
                PartnerEmblem(emblem,Modifier.graphicsLayer {
                    scaleX=squeeze;scaleY=squeeze;rotationZ=(1-squeeze)*-32f
                },flash.asState())
            }
        }
    }
}

@Composable internal fun PartnerHelp(tip:PartnerTip, open:()->Unit=LocalPartnerPage.current) {
    val night=C.Background.luminance()<.5f
    val capsule=RoundedCornerShape(17.dp)
    val wash=Brush.linearGradient(listOf(
        if(night) Color(0xff30293f) else Color(0xfff3effb),
        if(night) Color(0xff25262e) else Color(0xfff4f4f5)))
    Row(Modifier.fillMaxWidth().testTag("partner-tip-"+tip.name)
        .craftPress(PressKind.Row,shape=capsule).clip(capsule).background(wash)
        .clickable(role=Role.Button,onClickLabel="查看外星仔加速器介绍",onClick=open)
        .padding(horizontal=13.dp,vertical=10.dp).heightIn(min=30.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(11.dp)) {
        PartnerEmblem(29.dp)
        Text(tip.text,Modifier.weight(1f),color=C.Ink,style=MaterialTheme.typography.bodyMedium)
        LauncherGlyph(Glyph.Chevron,C.Muted,Modifier.size(16.dp))
    }
}

@Composable private fun PartnerTicket() {
    val motion=remember { Animatable(if(ValueAnimator.areAnimatorsEnabled())0f else 1f) }
    LaunchedEffect(Unit) {
        if (motion.value < 1f) motion.animateTo(1f,tween(680,easing=CraftEase))
    }
    val gold=Color(0xfff6dcaa)
    val plate=RoundedCornerShape(25.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().clip(plate)
        .background(Brush.linearGradient(listOf(Color(0xff122a29),Color(0xff1b1832),Color(0xff39246c))))
        .border(1.dp,Brush.linearGradient(listOf(Color.White.copy(.33f),Color.White.copy(.04f),Violet.copy(.7f))),plate)
        .guideTarget("联动标识")) {
        val tablet=PassModel.tablet(androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp)
        val compact=maxWidth<302.dp
        val side=tablet && maxWidth>=354.dp
        val fontScale=androidx.compose.ui.platform.LocalDensity.current.fontScale
        val largeCaption=side && maxWidth>=440.dp && (maxWidth-76.dp)/2>=140.dp*fontScale
        val inset=if(compact)12.dp else 18.dp
        val wordWidth=if(side)minOf(184.dp,(maxWidth-inset*2-40.dp)/2)
            else minOf(if(compact)144.dp else 166.dp,(maxWidth-inset*2).coerceAtLeast(1.dp))
        val logo=when{side->76.dp;compact->40.dp;else->44.dp}
        val labelStyle=when {
            largeCaption -> MaterialTheme.typography.titleLarge
            side || compact || fontScale>1.4f -> MaterialTheme.typography.titleMedium
            else -> MaterialTheme.typography.titleMedium.copy(fontSize=18.sp)
        }
        Canvas(Modifier.matchParentSize().drawWithCache {
            val glow=Brush.radialGradient(listOf(Color(0xff8555ef).copy(.57f),Color.Transparent),
                Offset(this.size.width*(if(side).755f else .37f),this.size.height*(if(side).47f else .74f)),
                this.size.width*(if(side).44f else .58f))
            val lines=Path().apply {
                val w=this@drawWithCache.size.width
                val h=this@drawWithCache.size.height
                for(i in 0..5) {
                    moveTo(-.08f*w,h*(.79f+i*.056f))
                    cubicTo(w*.32f,h*(1.32f+i*.01f),w*.73f,h*(.95f-i*.014f),w*1.05f,h*(.17f-i*.08f))
                }
            }
            val ink=Brush.horizontalGradient(listOf(gold.copy(.31f),Color.White.copy(.05f),Color(0xffd3bdff).copy(.32f)))
            onDrawBehind {
                drawRect(glow)
                drawPath(lines,ink,alpha=motion.value,style=Stroke(.75.dp.toPx()))
            }
        }) {}
        val word:@Composable ()->Unit={
            BybusSignature(Modifier.width(wordWidth).height(wordWidth*.27f).testTag("partner-word"),reverse=true)
        }
        // Keep the partner name attached to its icon throughout the reveal.
        val emblem:@Composable ()->Unit={
            PartnerEmblem(logo,Modifier.testTag("partner-logo").graphicsLayer {
                val scale=.88f+.12f*motion.value
                scaleX=scale;scaleY=scale;rotationZ=-7f*(1-motion.value)
            },motion.asState())
        }
        val caption:@Composable ()->Unit={
            Text(NetworkPartner.NAME,Modifier.testTag("partner-caption"),style=labelStyle,
                textAlign=androidx.compose.ui.text.style.TextAlign.Center,
                color=Color.White,fontWeight=FontWeight.SemiBold,letterSpacing=.6.sp)
        }
        val partner=Modifier.graphicsLayer {
            translationY=8.dp.toPx()*(1-motion.value)
            alpha=.6f+.4f*motion.value
        }.semantics(mergeDescendants=true){}
        if(side) {
            Row(Modifier.fillMaxWidth().padding(horizontal=inset,vertical=28.dp).testTag("partner-horizontal"),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f),contentAlignment=Alignment.Center){word()}
                JointMark(20.dp,gold)
                Column(Modifier.weight(1f).then(partner),horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    emblem()
                    caption()
                }
            }
        } else {
            Column(Modifier.fillMaxWidth().padding(horizontal=inset,vertical=if(compact)12.dp else 14.dp)
                .testTag("partner-vertical"),horizontalAlignment=Alignment.CenterHorizontally,
                verticalArrangement=Arrangement.spacedBy(6.dp)) {
                word()
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                    val glint=gold.copy(.54f)
                    Spacer(Modifier.size(34.dp,1.dp).background(Brush.horizontalGradient(listOf(Color.Transparent,glint))))
                    JointMark(11.dp,gold)
                    Spacer(Modifier.size(34.dp,1.dp).background(Brush.horizontalGradient(listOf(glint,Color.Transparent))))
                }
                Row(partner,verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(11.dp)) {
                    emblem()
                    caption()
                }
            }
        }
    }
}

@Composable internal fun PartnerPage(onLink:(String)->Unit) {
    Column(Modifier.fillMaxWidth().testTag("partner-page"),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        PartnerTicket()
        Text("外星仔是一款免费加速器，支持 BYBUS。",
            color=C.Ink,style=MaterialTheme.typography.bodyLarge)
        DetailCard(Modifier.guideTarget("加速步骤")) {
            NetworkPartner.steps.forEachIndexed { i,line ->
                val target = when (i) { 0 -> "选择游戏"; 1 -> "加速入口"; else -> "汉化包启动" }
                Row(Modifier.fillMaxWidth().guideTarget(target), verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(28.dp).background(C.AccentSoft,RoundedCornerShape(10.dp)),contentAlignment=Alignment.Center) {
                        Text((i+1).toString(),style=MaterialTheme.typography.labelLarge,color=C.OnAccentSoft)
                    }
                    Text(line,Modifier.weight(1f),color=C.Ink,style=MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Button(onClick={onLink(NetworkPartner.URL)}, modifier=Modifier.fillMaxWidth()
            .heightIn(min=56.dp).guideTarget("外星仔官网").testTag("partner-site"),
            shape=RoundedCornerShape(18.dp),contentPadding=PaddingValues(horizontal=18.dp,vertical=12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("访问外星仔官网",style=MaterialTheme.typography.titleMedium)
                Text("www.et001.com",style=MaterialTheme.typography.labelMedium,
                    color=LocalContentColor.current.copy(alpha=.82f))
            }
            LauncherGlyph(Glyph.External,LocalContentColor.current,Modifier.size(20.dp))
        }
        Text("免费时长可通过观看广告领取，具体规则以外星仔为准。",
            style=MaterialTheme.typography.bodyMedium,color=C.Muted)
    }
}
