package com.example.limbuszhcn

import android.content.Context
import android.graphics.Matrix
import android.view.Gravity
import android.view.MotionEvent
import android.view.TextureView
import android.widget.FrameLayout

/** Keep the producer at its real stream size through window resizes and
 * SurfaceTexture recreation. Fit the viewport and invert touch exactly once. */
internal class GameStreamView(
    context: Context,
    private val streamWidth: Int,
    private val streamHeight: Int,
    listener: TextureView.SurfaceTextureListener,
    private val interactive: (TextureView) -> Boolean,
    private val send: (MotionEvent) -> Unit
) : FrameLayout(context) {
    val texture = TextureView(context).apply {
        isOpaque=true
        pivotX=0f
        pivotY=0f
        surfaceTextureListener=listener
    }
    private var projection:VideoProjection?=null
    private val transform=Matrix()

    init {
        contentDescription="实时游戏画面"
        @Suppress("RtlHardcoded")
        addView(texture, LayoutParams(streamWidth,streamHeight,Gravity.TOP or Gravity.LEFT))
    }

    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        super.onSizeChanged(w,h,oldw,oldh)
        projection=if(w>0&&h>0) VideoProjection(streamWidth,streamHeight,w,h) else null
        val fit=projection ?: return
        texture.scaleX=fit.scale
        texture.scaleY=fit.scale
        texture.translationX=fit.left
        texture.translationY=fit.top
        transform.setTranslate(-fit.left,-fit.top)
        transform.postScale(1f/fit.scale,1f/fit.scale)
        android.util.Log.i("BybusPreview","viewport="+w+"x"+h+" stream="+streamWidth+"x"+streamHeight)
    }

    override fun onInterceptTouchEvent(event:MotionEvent)=true
    override fun onTouchEvent(event:MotionEvent):Boolean {
        val fit=projection?:return false
        if(!interactive(texture))return false
        if(event.actionMasked==MotionEvent.ACTION_DOWN) {
            if(!fit.contains(event.x,event.y))return false
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        val mapped=MotionEvent.obtain(event)
        try {
            mapped.transform(transform)
            send(mapped)
        } finally {mapped.recycle()}
        return true
    }
}
