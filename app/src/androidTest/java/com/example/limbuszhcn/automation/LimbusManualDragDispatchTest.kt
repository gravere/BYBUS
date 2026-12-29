package com.example.limbuszhcn.automation

import android.os.SystemClock
import android.view.MotionEvent
import android.view.Window
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.limbuszhcn.MainActivity
import com.lody.virtual.client.automation.LimbusAutomationGuest
import com.lody.virtual.client.automation.LimbusGameResolution
import com.lody.virtual.client.automation.LimbusGestureOwnership
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LimbusManualDragDispatchTest {
    @Test fun physicalDragIsForwardedThroughWindowObserverAfterCruiseYields() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val type = LimbusAutomationGuest::class.java
                val ownership = type.getDeclaredField("gestures").run {
                    isAccessible = true
                    get(null) as LimbusGestureOwnership
                }
                val injectingField = type.getDeclaredField("injecting").apply { isAccessible = true }
                val window = activity.window
                val original = window.callback
                val events = mutableListOf<Pair<Int, Float>>()
                val syntheticDown = SystemClock.uptimeMillis()
                val cancel = Runnable {
                    injectingField.setBoolean(null,true)
                    try { send(window,syntheticDown,MotionEvent.ACTION_CANCEL,40f) }
                    finally { injectingField.setBoolean(null,false) }
                }
                try {
                    window.callback = Proxy.newProxyInstance(
                        Window.Callback::class.java.classLoader, arrayOf(Window.Callback::class.java)
                    ) { _, method, args ->
                        if (method.name == "dispatchTouchEvent") {
                            val event = args!![0] as MotionEvent
                            events.add(event.actionMasked to event.x)
                            true
                        } else method.invoke(original, *(args ?: emptyArray()))
                    } as Window.Callback
                    LimbusGameResolution::class.java.getDeclaredMethod("installInput",android.app.Activity::class.java)
                        .apply { isAccessible = true }.invoke(null,activity)
                    type.getDeclaredMethod("installTouchObserver",android.app.Activity::class.java)
                        .apply { isAccessible = true }.invoke(null,activity)
                    ownership.beginAutomatic(cancel)
                    val manualDown = SystemClock.uptimeMillis()
                    send(window,manualDown,MotionEvent.ACTION_DOWN,120f)
                    send(window,manualDown,MotionEvent.ACTION_MOVE,240f)
                    send(window,manualDown,MotionEvent.ACTION_UP,350f)

                    assertEquals(listOf(
                        MotionEvent.ACTION_CANCEL to 40f,
                        MotionEvent.ACTION_DOWN to 120f,
                        MotionEvent.ACTION_MOVE to 240f,
                        MotionEvent.ACTION_UP to 350f,
                    ),events)
                    assertFalse(ownership.manualActive())
                    // A cancelled, older stream cannot release the new gesture. Both UP
                    // and CANCEL must still release while the game observer is detached.
                    val next=manualDown+1
                    send(window,next,MotionEvent.ACTION_DOWN,140f)
                    send(window,manualDown,MotionEvent.ACTION_CANCEL,120f)
                    org.junit.Assert.assertTrue(ownership.manualActive())
                    send(window,next,MotionEvent.ACTION_CANCEL,140f)
                    assertFalse(ownership.manualActive())
                    send(window,next+1,MotionEvent.ACTION_DOWN,170f)
                    LimbusAutomationGuest.paused(activity)
                    assertFalse(ownership.manualActive())
                } finally {
                    ownership.endAutomatic(cancel)
                    ownership.endManual()
                    LimbusGameResolution::class.java.getDeclaredMethod("detach")
                        .apply { isAccessible = true }.invoke(null)
                    window.callback = original
                }
            }
        }
    }

    private fun send(window: Window, downAt: Long, action: Int, x: Float) {
        val event = MotionEvent.obtain(downAt,SystemClock.uptimeMillis(),action,x,100f,0)
        event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
        try { window.callback.dispatchTouchEvent(event) }
        finally { event.recycle() }
    }
}
