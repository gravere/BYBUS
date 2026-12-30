package com.example.limbuszhcn

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import androidx.core.view.doOnPreDraw
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import com.example.limbuszhcn.ui.theme.CraftEase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Both tablet layouts share one landscape window. Keep just one temporary
 * frame of this activity while its new TextureView obtains a live buffer. */
internal object TabletLayoutSwap {
    suspend fun show(owner:MainActivity,player:HomeGame,wide:Boolean,valid:()->Boolean):Boolean =
        withContext(androidx.compose.ui.platform.AndroidUiDispatcher.Main) {
            val window=owner.window
            val root=window.decorView as? ViewGroup ?: return@withContext false
            val w=root.width
            val h=root.height
            fun current()=valid() && root.isAttachedToWindow && root.isShown && owner.hasWindowFocus() &&
                root.width==w && root.height==h && !owner.isInMultiWindowMode &&
                window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE==0
            if(!current() || !player.entered || !player.firstFrameReady ||
                !PassModel.tablet(owner.resources.configuration.smallestScreenWidthDp) ||
                w<=h || h<=0)return@withContext false
            // The bitmap never leaves this window. Do not cache it or capture
            // other windows such as the keyboard or a sign-in activity.
            val width=minOf(w,1536)
            val height=(h.toLong()*width/w).coerceAtLeast(1).toInt()
            val result=CompletableDeferred<Boolean>()
            val image=runCatching {
                Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888).also { target->
                    PixelCopy.request(window,target,{code->result.complete(code==PixelCopy.SUCCESS)},
                        Handler(Looper.getMainLooper()))
                }
            }.getOrNull() ?: return@withContext false
            if(withTimeoutOrNull(240){ result.await() }!=true || !current() ||
                !player.firstFrameReady)return@withContext false
            val veil=ImageView(owner).apply {
                setImageBitmap(image)
                scaleType=ImageView.ScaleType.FIT_XY
                isClickable=true
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            root.addView(veil,ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT)
            try {
                // addView schedules layout. Detaching in the same frame lets
                // TextureView lose its old buffer before the cover is painted.
                val ready=CompletableDeferred<Unit>()
                val listener=veil.doOnPreDraw {ready.complete(Unit)}
                val covered=try {
                    withTimeoutOrNull(420) {
                        ready.await()
                        repeat(2){withFrameNanos{}}
                        veil.width>0 && veil.height>0 && veil.isShown
                    }==true
                } finally { listener.removeListener() }
                if(!covered || !current() || !player.firstFrameReady)return@withContext false
                player.changeLayout(wide,inPlace=true)
                val live=withTimeoutOrNull(1900) {
                    snapshotFlow{player.firstFrameReady}.first{it}
                    repeat(2){withFrameNanos{}}
                    true
                }==true
                if(live && current() && android.animation.ValueAnimator.areAnimatorsEnabled()) {
                    withTimeoutOrNull(580) {
                        Animatable(1f).animateTo(0f,tween(235,easing=CraftEase)) {
                            if(current())veil.alpha=value else veil.visibility=View.INVISIBLE
                        }
                    }
                }
                android.util.Log.i("BybusPreview","tablet layout wide=$wide live=$live")
                true
            } finally {
                player.finishLayoutChange()
                root.removeView(veil)
                veil.setImageDrawable(null)
            }
        }
}
