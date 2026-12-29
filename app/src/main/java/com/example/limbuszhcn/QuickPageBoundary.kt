package com.example.limbuszhcn

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs

internal val LocalQuickEdge=compositionLocalOf<((Int)->Unit)?>{null}

/** An inner horizontal strip owns the gesture from down to up. Do not
 * switch the whole workspace as its finger crosses the end of a row. */
internal class StripOwner { var down=Long.MIN_VALUE }
internal val LocalStripOwner=compositionLocalOf<StripOwner?>{null}
@Composable internal fun Modifier.ownStripStroke():Modifier {
    val owner=LocalStripOwner.current?:return this
    return pointerInput(owner) {
        awaitEachGesture {
            owner.down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial).uptimeMillis
        }
    }
}

internal fun outwardPage(start:Int,end:Int,count:Int,dx:Float,dy:Float,threshold:Float):Int {
    if(start!=end || count<2 || start !in 0 until count ||
        !dx.isFinite() || !dy.isFinite() || abs(dx)<threshold || abs(dx)<abs(dy)*1.65f)return 0
    return when {
        start==count-1 && dx<0 -> 1
        start==0 && dx>0 -> -1
        else -> 0
    }
}

/** Observe a complete fresh stroke. A gesture starting on an interior tab
 * may reach the last tab but can never also change the launcher's page. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable internal fun Modifier.quickPageBoundary(pager:PagerState,enabled:Boolean):Modifier {
    val callback=LocalQuickEdge.current
    val move=rememberUpdatedState(callback)
    val strip=LocalStripOwner.current
    val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
    if(!enabled || callback==null)return this
    return pointerInput(pager,rtl,strip) {
        awaitEachGesture {
            val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
            val start=pager.settledPage
            if(pager.isScrollInProgress || start!=0 && start!=pager.pageCount-1)return@awaitEachGesture
            val threshold=minOf(68.dp.toPx(),size.width*.22f).coerceAtLeast(viewConfiguration.touchSlop*2f)
            var direction=0
            while(true) {
                val event=awaitPointerEvent(PointerEventPass.Initial)
                val finger=event.changes.singleOrNull()?.takeIf{it.id==down.id}?:break
                val delta=finger.position-down.position
                val x=if(rtl)-delta.x else delta.x
                if(direction==0 && (abs(x)>viewConfiguration.touchSlop || abs(delta.y)>viewConfiguration.touchSlop)){
                    if(abs(x)<abs(delta.y)*1.35f)break
                    direction=if(x<0)1 else -1
                    if(start==0 && direction==1 || start==pager.pageCount-1 && direction== -1)break
                }
                if(!finger.pressed) {
                    val edge=outwardPage(start,pager.currentPage,pager.pageCount,x,delta.y,threshold)
                    if(edge!=0 && edge==direction && strip?.down!=down.uptimeMillis)move.value?.invoke(edge)
                    break
                }
            }
        }
    }
}
