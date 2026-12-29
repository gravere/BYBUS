package com.example.limbuszhcn

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.layout.LayoutCoordinates
import kotlin.math.abs
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

/** The clock is local to navigation. Neither game frames nor scrolling a list reset it. */
@Stable
internal class RailMotion {
    private val shift=Animatable(0f)
    private var pulse by mutableIntStateOf(0)
    private var holding by mutableStateOf(false)
    private var track:LayoutCoordinates?=null
    private var selected:LayoutCoordinates?=null
    private var takeoff=0f
    fun track(coords:LayoutCoordinates) {track=coords}
    fun select(coords:LayoutCoordinates) {selected=coords}
    fun anchor()=takeoff
    private fun freezeAnchor() {
        val root=track
        val tab=selected
        takeoff=if(root?.isAttached==true && tab?.isAttached==true) {
            val box=root.localBoundingBoxOf(tab,clipBounds=true)
            if(!box.isEmpty) box.center.x-root.size.width*.5f else 0f
        } else 0f
    }
    var resting by mutableStateOf(false)
        private set
    val dismissesOnly by derivedStateOf { resting || shift.value > .45f }
    fun amount()=shift.value.coerceIn(0f,1f)
    fun wake() { resting=false; pulse++ }

    @Composable fun Run(fx:HomeFx,blocked:Boolean,moving:Boolean) {
        val manager=LocalContext.current.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        var reading by remember(manager) {mutableStateOf(manager.isTouchExplorationEnabled)}
        DisposableEffect(manager) {
            val listener=AccessibilityManager.TouchExplorationStateChangeListener { reading=it }
            manager.addTouchExplorationStateChangeListener(listener)
            onDispose { manager.removeTouchExplorationStateChangeListener(listener) }
        }
        val ready by remember(fx) { derivedStateOf { fx.progress()>=1f } }
        val pin=blocked || reading || fx.tour>=0 || fx.style==BrandStyle.Still || !ready
        // Window focus can stay false in a split window or while the system
        // finishes a handoff. Only the rail's own interactions suspend its clock.
        LaunchedEffect(pin,holding,pulse,moving,fx.replay) {
            if(pin || moving)resting=false
            if(pin || holding || moving)return@LaunchedEffect
            delay(IDLE_MILLIS)
            if(shift.value<.001f)freezeAnchor()
            resting=true
        }
        LaunchedEffect(resting,fx.replay,ready,reading,fx.tour) {
            if(!ready || reading || fx.tour>=0)shift.snapTo(0f)
            else {
                val goal=if(resting)1f else 0f
                val duration=if(resting)540 else 360
                shift.animateTo(goal,tween((duration*abs(goal-shift.value)).toInt().coerceAtLeast(1),easing=LinearEasing))
            }
        }
    }

    // Observe rail taps before selectable consumes them. A held finger never loses its tab.
    fun observe():Modifier=Modifier.pointerInput(this) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
            holding=true
            try {
                do {
                    val event=awaitPointerEvent(PointerEventPass.Initial)
                } while(event.changes.any {it.pressed})
            } finally {
                holding=false
                pulse++
            }
        }
    }

    companion object {
        const val IDLE_MILLIS=3800L
        fun ramp(x:Float):Float { val t=x.coerceIn(0f,1f); return t*t*(3f-2f*t) }
        fun tabs(t:Float)=1f-ramp((t-.02f)/.36f)
        fun ink(t:Float)=ramp((t-.36f)/.39f)
        fun paper(t:Float)=1f-ramp((t-.43f)/.34f)
        fun travel(t:Float)=ramp((t-.12f)/.49f)
        fun gathering(t:Float)=ramp(t/.28f)*(1f-travel(t))
    }
}
