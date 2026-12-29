package com.example.limbuszhcn

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.view.Choreographer
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** The light is always drawn with the same curves, in the same coordinate system.
 * A non-opaque or moving ticket stays on the ordinary Compose path. */
internal val LocalTicketPaper=compositionLocalOf { Color.Unspecified }

internal class LightPhase {
    private var last=-1L
    private var origin=-1L
    private var bucket=-1L
    private var millis=0.0
    val value get()=millis.toFloat()
    fun clear() {
        last=-1L
        origin=-1L
        bucket=-1L
        millis=0.0
    }
    /** One monotonic phase even if both renderers see the handoff frame. */
    fun sample(now:Long, scale:Float, busy:Boolean=false):Boolean {
        if(scale<=0f || !scale.isFinite()){clear();return false}
        if(now<0L || now<=last)return false
        if(origin<0)origin=now
        val next=(now-origin+500_000L)*60L/1_000_000_000L
        if(!busy && next==bucket)return false
        if(last>=0L)millis=(millis+(now-last)/1_000_000.0/scale)%348_000.0
        last=now
        bucket=next
        return true
    }
}

internal class TicketWaves(
    size:Size, val base:Rect, val spread:Float, private val accent:Color,private val dark:Boolean
) {
    private val high=if(dark)Color(0xffdcebe0) else Color(0xff407462)
    private val glow=Brush.radialGradient(0f to accent.copy(alpha=if(dark).06f else .038f),
        .56f to accent.copy(alpha=if(dark).018f else .012f),1f to Color.Transparent,
        center=size.center,radius=base.width/2+spread)
    private val ink=android.graphics.LinearGradient(1f,0f,-1f,0f,intArrayOf(
        accent.copy(.05f).toArgb(),high.copy(if(dark).40f else .26f).toArgb(),
        accent.copy(if(dark).16f else .10f).toArgb(),high.copy(if(dark).28f else .19f).toArgb(),
        accent.copy(.04f).toArgb()),floatArrayOf(0f,.32f,.52f,.78f,1f),android.graphics.Shader.TileMode.CLAMP)
    private val wave=ShaderBrush(ink)
    private val matrix=android.graphics.Matrix()
    private val coefficients=floatArrayOf(1f,0f,size.width/2f,0f,1f,size.height/2f,0f,0f,1f)
    private val halo=base.inflate(spread)

    fun draw(scope:DrawScope,ms:Float,busy:Boolean)=with(scope) {
        val phase=(ms%5800f)/5800f
        val drift=2*PI*(ms%12000f)/12000
        val vx=cos(drift).toFloat()*halo.width*.44f
        val vy=sin(drift).toFloat()*halo.height*.44f
        coefficients[0]=vx;coefficients[1]= -vy;coefficients[3]=vy;coefficients[4]=vx
        matrix.setValues(coefficients)
        ink.setLocalMatrix(matrix)
        drawRoundRect(glow,halo.topLeft,halo.size,CornerRadius(halo.height/2))
        repeat(3) { layer ->
            val p=(phase+layer/3f)%1f
            val eased=1f-(1f-p).pow(2.25f)
            val alpha=PassModel.ripple(p,.18f,1.8f)*(if(busy).34f else .68f)
            if(alpha>.008f) {
                val r=base.inflate(spread*eased)
                val curve=CornerRadius(r.height/2)
                drawRoundRect(accent,r.topLeft,r.size,curve,alpha=alpha*if(dark).14f else .09f,
                    style=Stroke((2.4f-1.1f*eased).dp.toPx()))
                drawRoundRect(wave,r.topLeft,r.size,curve,alpha=alpha,
                    style=Stroke((1.15f-.65f*eased).dp.toPx()))
            }
        }
    }
}

private class LightOutput {
    var ready by mutableStateOf(false)
    var failed by mutableStateOf(false)
}
private data class LightShape(val density:Density,val direction:LayoutDirection,val area:IntSize,
    val button:IntSize,val accent:Color,val paper:Color,val dark:Boolean) {
    fun waves():TicketWaves {
        val size=area.toSize()
        val extent=button.toSize()
        val origin=Offset((size.width-extent.width)/2,(size.height-extent.height)/2)
        val spread=with(density){(minOf(origin.x,origin.y)-4.dp.toPx()).coerceIn(0f,22.dp.toPx())}
        return TicketWaves(size,Rect(origin,extent),spread,accent,dark)
    }
}

/** One small surface behind the existing button. No separate window, touch
 * handler, activity or game callback. Only its buffer is presented each tick. */
private class LightView(
    context:Context,private val shape:LightShape,private val phase:LightPhase,
    private val scale:Float,private val output:LightOutput
) : SurfaceView(context), SurfaceHolder.Callback2, Choreographer.FrameCallback {
    private val choreographer=Choreographer.getInstance()
    private val canvasScope=CanvasDrawScope()
    private val waves=shape.waves()
    private var live=false
    private var queued=false
    private var closed=false
    private var slow=0
    init {
        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        isFocusable=false
        isClickable=false
        holder.addCallback(this)
    }
    private fun stopFrames() {
        if(queued)choreographer.removeFrameCallback(this)
        queued=false
    }
    private fun postFrame() {
        if(!queued && !closed && !output.failed && live && hasWindowFocus() && isShown) {
            queued=true
            choreographer.postFrameCallback(this)
        }
    }
    fun release() {
        closed=true
        stopFrames()
        holder.removeCallback(this)
        output.ready=false
    }
    override fun onDetachedFromWindow() {
        stopFrames()
        super.onDetachedFromWindow()
    }
    override fun onWindowFocusChanged(focus:Boolean) {
        super.onWindowFocusChanged(focus)
        if(focus)postFrame() else stopFrames()
    }
    override fun surfaceCreated(holder:SurfaceHolder) { live=true }
    override fun surfaceChanged(holder:SurfaceHolder,format:Int,width:Int,height:Int) {
        if(closed || !live)return
        if(width!=shape.area.width || height!=shape.area.height || !isHardwareAccelerated) {
            if(BuildConfig.DEBUG)android.util.Log.d("BybusLight","Host fallback: layout")
            output.failed=true
            stopFrames()
            return
        }
        paint()
        postFrame()
    }
    override fun surfaceRedrawNeeded(holder:SurfaceHolder) {if(live && !closed)paint()}
    override fun surfaceDestroyed(holder:SurfaceHolder) {
        live=false
        stopFrames()
        output.ready=false
    }
    override fun doFrame(frameTimeNanos:Long) {
        queued=false
        if(!live || closed || output.failed || !hasWindowFocus() || !isShown)return
        if(phase.sample(frameTimeNanos,scale))paint()
        postFrame()
    }
    private fun paint() {
        if(output.failed)return
        val start=System.nanoTime()
        try {
            val frame=holder.lockHardwareCanvas() ?: error("No surface buffer")
            try {
                frame.drawColor(shape.paper.toArgb())
                canvasScope.draw(shape.density,shape.direction,Canvas(frame),shape.area.toSize()){
                    waves.draw(this,phase.value,false)
                }
            } finally { holder.unlockCanvasAndPost(frame) }
            // Do not keep an extra producer on devices with a stalled buffer queue.
            slow=if(System.nanoTime()-start>28_000_000L)slow+1 else 0
            if(slow>=3) {
                if(BuildConfig.DEBUG)android.util.Log.d("BybusLight","Host fallback: buffer queue")
                output.failed=true
            } else if(!output.ready)output.ready=true
        } catch(_:RuntimeException) {
            if(BuildConfig.DEBUG)android.util.Log.d("BybusLight","Host fallback: unavailable")
            output.failed=true
        } catch(_:OutOfMemoryError) {
            output.failed=true
        }
    }
}

@Composable internal fun BoxScope.IdleTicketLight(
    eligible:Boolean,area:IntSize,button:IntSize,accent:Color,dark:Boolean,phase:LightPhase
):Boolean {
    val paper=LocalTicketPaper.current
    val view=LocalView.current
    if(Build.VERSION.SDK_INT<31 || !paper.isSpecified || paper.alpha!=1f ||
        !view.isHardwareAccelerated || area.width !in 1..2048 || area.height !in 1..1024 ||
        area.width.toLong()*area.height>768_000 || button.width<=0 || button.height<=0)return false
    val supported=remember(view) {
        view.context.getSystemService(ActivityManager::class.java)?.isLowRamDevice==false
    }
    // A dialog owns focus. A SurfaceView left under it would stop posting while
    // still cutting a hole in the ticket. Draw in the host for the entire modal.
    if(!supported || !eligible || !LocalVisitVisible.current || !LocalWindowInfo.current.isWindowFocused)return false
    // Back off for this visible interval only. A stalled buffer queue must
    // not disable the optimization after the user leaves and returns.
    val state=remember(view,area,button,paper,accent,dark){ LightOutput() }
    if(state.failed)return false
    val density=LocalDensity.current
    val direction=LocalLayoutDirection.current
    var scale by remember {mutableFloatStateOf(0f)}
    LaunchedEffect(view,area,button) {
        val speed=kotlinx.coroutines.currentCoroutineContext()[androidx.compose.ui.MotionDurationScale]?.scaleFactor?:1f
        if(speed>0f && speed.isFinite()) {
            delay(1350)
            scale=speed
        }
    }
    if(scale<=0f)return false
    val shape=remember(density,direction,area,button,accent,paper,dark){
        LightShape(density,direction,area,button,accent,paper,dark)
    }
    key(shape) {
        AndroidView(factory={LightView(it,shape,phase,scale,state)},
            modifier=Modifier.matchParentSize().clearAndSetSemantics { },
            onReset=null,onRelease={it.release()})
    }
    return state.ready
}
