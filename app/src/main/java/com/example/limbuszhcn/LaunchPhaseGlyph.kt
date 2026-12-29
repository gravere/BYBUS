package com.example.limbuszhcn

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.cos

internal enum class LaunchSymbol { Ready, Resume, Scan, Prepare, Translate, Depart, Working, Attention, Info, Retry, Complete, Cancelled }

@Composable
internal fun LaunchPhaseGlyph(symbol: LaunchSymbol, clock: State<Float>, moving: Boolean,
    color: Color, modifier: Modifier = Modifier) {
    val icon = when(symbol) {
        LaunchSymbol.Ready -> CraftIcon.Ready
        LaunchSymbol.Resume -> CraftIcon.Gamepad
        LaunchSymbol.Scan -> CraftIcon.Scan
        LaunchSymbol.Prepare -> CraftIcon.Prepare
        LaunchSymbol.Translate -> CraftIcon.Translation
        LaunchSymbol.Depart -> CraftIcon.Depart
        LaunchSymbol.Working -> CraftIcon.Progress
        LaunchSymbol.Attention -> CraftIcon.Attention
        LaunchSymbol.Info -> CraftIcon.Info
        LaunchSymbol.Retry -> CraftIcon.Retry
        LaunchSymbol.Complete -> CraftIcon.Check
        LaunchSymbol.Cancelled -> CraftIcon.Close
    }
    CraftGlyph(icon,color,modifier.graphicsLayer {
        val pulse=if(moving) .5f-.5f*cos(clock.value%1500f/1500f*2*PI).toFloat() else 0f
        scaleX=1f-.08f*pulse;scaleY=scaleX;alpha=1f-.4f*pulse
    })
}
