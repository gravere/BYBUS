package com.example.limbuszhcn.ui.theme

import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal val CraftEase=CubicBezierEasing(.22f,1f,.36f,1f)
private val keyReturn=CubicBezierEasing(.34f,1.44f,.64f,1f)

internal enum class PressKind(val scale:Float,val down:Int=65,val ink:Boolean=true) {
    Launch(.972f,70), Chip(.962f), Row(.992f), Tab(.95f,70,false),
    Add(.90f,120,false), Icon(.90f,65,false)
}

/** Observe the press, leave taps, cancellation and scrolling to the real control.
 * Nested rows use the owning clickable's interactions so a child switch never presses its parent. */
internal fun Modifier.craftPress(kind:PressKind, enabled:Boolean=true,
    source:MutableInteractionSource?=null, splash:Animatable<Float,AnimationVector1D>?=null,
    busy:Boolean=false, shape:Shape=RectangleShape):Modifier=composed {
    if(!enabled)return@composed this
    val compression=remember { Animatable(0f) }
    val wave=splash ?: remember { Animatable(1f) }
    val touchPoint=remember { mutableStateOf(Offset.Unspecified) }
    val key=kind==PressKind.Launch
    val seated=if(key)animateFloatAsState(if(busy)1f else 0f,tween(180),label="key seat") else null
    val color=LauncherColors.Accent
    val dark=LauncherColors.Background.luminance()<.5f
    val down=remember(kind){tween<Float>(kind.down,easing=if(key)keyReturn else CraftEase)}
    val up=remember(kind){tween<Float>(if(key)240 else 180,easing=if(key)keyReturn else CraftEase)}
    val pulse=remember(kind){tween<Float>(if(key)720 else 480,easing=LinearEasing)}
    // Never cancel the outward ring on a quick release.
    suspend fun fire(at:Offset) {
        if(!kind.ink)return
        touchPoint.value=at
        wave.snapTo(0f)
        wave.animateTo(1f,pulse)
    }
    val observer=if(source!=null) {
        LaunchedEffect(source) {
            source.interactions.collect { interaction ->
                when(interaction) {
                    is PressInteraction.Press -> {
                        launch { fire(interaction.pressPosition) }
                        compression.animateTo(1f,down)
                    }
                    is PressInteraction.Release,is PressInteraction.Cancel -> launch { compression.animateTo(0f,up) }
                }
            }
        }
        Modifier
    } else Modifier.pointerInput(kind) {
        coroutineScope {
            awaitEachGesture {
                val first=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
                val press=launch { compression.animateTo(1f,down) }
                launch { fire(first.position) }
                while(true) {
                    val c=awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull()?:break
                    if(!c.pressed || c.id!=first.id || (c.position-first.position).getDistance()>viewConfiguration.touchSlop)break
                }
                launch {
                    press.join()
                    if(press.isCompleted && !press.isCancelled)compression.animateTo(0f,up)
                }
            }
        }
    }
    then(observer).graphicsLayer {
        val t=compression.value
        val seat=seated?.value?:0f
        scaleX=1f-(1f-kind.scale)*t-.015f*seat*(1-t)
        scaleY=scaleX
        if(kind==PressKind.Add)rotationZ=90f*t
        if(key) {
            translationY=(1.5f*t+.5f*seat*(1-t)).dp.toPx()
            this.shape=shape
            shadowElevation=(5f-4f*t-2f*seat*(1-t)).coerceAtLeast(0f).dp.toPx()
            ambientShadowColor=color.copy(alpha=.19f)
            spotShadowColor=color.copy(alpha=.22f)
        }
        if(kind.ink) {this.shape=shape;clip=true}
    }.drawWithContent {
        drawContent()
        if(kind.ink && wave.value<1f) {
            val p=CraftEase.transform((wave.value*(if(key)1.5f else 1f)).coerceAtMost(1f))
            val origin=touchPoint.value.takeIf { it.isSpecified }?:center
            drawCircle(color,1.17f*size.maxDimension*p,origin,
                alpha=(if(dark).15f else .11f)*.65f*(1-p))
        }
    }
}
