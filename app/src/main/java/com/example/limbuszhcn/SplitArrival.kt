package com.example.limbuszhcn

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import java.lang.ref.WeakReference

/** One private, display-only bridge from the departing game to the first real
 * frame on the split deck. Intents carry only the short-lived request id.
 * Everything here runs on the host main thread. */
internal object SplitArrival {
    const val ID="splitArrival"
    private val main=Handler(Looper.getMainLooper())
    private var launcher=WeakReference<MainActivity>(null)
    private var id=0L
    private var still:Bitmap?=null
    private var remove:(()->Unit)?=null

    fun register(owner:MainActivity){launcher=WeakReference(owner)}
    fun forget(owner:MainActivity){if(launcher.get()===owner)launcher.clear()}

    fun start(context:Context,data:Bundle,frame:Bitmap?) {
        release(id)
        val next=SystemClock.elapsedRealtimeNanos().coerceAtLeast(1L)
        id=next
        data.putLong(ID,next)
        still=frame?.takeIf{!it.isRecycled && it.width in 2..1024 && it.height in 1..it.width}
        val home=launcher.get()
        // The first resumed draw may precede delivery of the new intent.
        // Stage the old frame on this app's own decor before moving the task.
        if(home!=null)cover(home,next)
        val previous=home?.prepareSplitDirection()
        val rollback=Runnable {
            if(id!=next)return@Runnable
            release(next)
            if(previous!=null && home===launcher.get())home.restoreUnusedDirection(previous)
        }
        try {
            context.startActivity(HomeDisplay.intent(context.packageName,data))
            main.postDelayed(rollback,1800)
        }catch(failure:RuntimeException) {
            rollback.run()
            throw failure
        }
    }

    fun waiting(token:Long)=token>0 && id==token && still!=null

    fun cover(owner:MainActivity,token:Long) {
        if(token==0L || id!=token || owner.isFinishing || owner.isDestroyed)return
        val image=still ?: return
        remove?.invoke()
        val root=owner.window.decorView
        if((owner.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE)!=0)return
        val layer=BitmapDrawable(root.resources,image).also{it.gravity=Gravity.FILL}
        fun size(){
            val w=root.width
            val h=root.height
            if(w>0 && h>0) {
                val drawHeight=(w.toLong()*image.height/image.width).toInt().coerceAtMost(h)
                val offset=(h-drawHeight)/2
                layer.setBounds(0,offset,w,offset+drawHeight)
            }
        }
        val listener=View.OnLayoutChangeListener { _,_,_,_,_,_,_,_,_->size()}
        size()
        root.addOnLayoutChangeListener(listener)
        val previous=root.background
        val background=BitmapDrawable(root.resources,image).also{it.gravity=Gravity.FILL}
        root.background=background
        root.overlay.add(layer)
        remove={
            root.removeOnLayoutChangeListener(listener)
            root.overlay.remove(layer)
            if(root.background===background)root.background=previous
        }
    }

    fun release(token:Long) {
        if(id==0L || id!=token)return
        remove?.invoke()
        remove=null
        still=null
        id=0
    }
}
