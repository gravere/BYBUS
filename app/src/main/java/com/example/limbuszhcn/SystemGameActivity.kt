package com.example.limbuszhcn

import android.app.ActivityOptions
import android.app.AppOpsManager
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.ResultReceiver
import android.os.SystemClock
import android.util.Log
import android.util.Rational
import android.view.Surface
import android.view.TextureView
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.example.limbuszhcn.container.AndroidContainerRuntimeFactory
import com.lody.virtual.client.automation.LimbusEmbedded as Link
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference

/** A private host surface only. Android owns placement, resizing and the
 * picture-in-picture controls. No screen capture or second game process. */
class SystemGameActivity : ComponentActivity(), TextureView.SurfaceTextureListener {
    companion object {
        private var current=WeakReference<SystemGameActivity>(null)
        internal fun running()=current.get()?.let { it.started && !it.restoring && !it.isFinishing && !it.isDestroyed }==true
        internal fun fullScreen(){current.get()?.restore()}

        @Suppress("DEPRECATION")
        internal fun pipAllowed(context:Context):Boolean {
            if(!context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE))return false
            return runCatching {
                val manager=context.getSystemService(AppOpsManager::class.java)
                val op=manager.checkOpNoThrow(AppOpsManager.OPSTR_PICTURE_IN_PICTURE,Process.myUid(),context.packageName)
                op==AppOpsManager.MODE_ALLOWED || op==AppOpsManager.MODE_DEFAULT
            }.getOrDefault(false)
        }
        internal fun freeform(context:Context)=context.packageManager.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT)
        internal fun supported(context:Context)=freeform(context)||pipAllowed(context)
        internal fun open(app:Context,data:Bundle) {
            check(!running() && supported(app))
            val intent=Intent(app,SystemGameActivity::class.java).putExtras(data)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            val metrics=app.resources.displayMetrics
            val w=(minOf(metrics.widthPixels,metrics.heightPixels)*.86f).toInt().coerceAtLeast(1)
            val h=(w.toLong()*data.getInt("height")/data.getInt("width")).toInt().coerceAtLeast(1)
            val left=(metrics.widthPixels-w)/2
            val top=(metrics.heightPixels-h)/3
            val options=ActivityOptions.makeBasic().setLaunchBounds(Rect(left,top,left+w,top+h))
            // Entering PiP reveals the previous task. Put Home behind the
            // viewer first, otherwise Android resumes the full-size player
            // and it reclaims the producer from under the new window.
            val home=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            app.startActivity(home)
            app.startActivity(intent,options.toBundle())
        }
    }

    private var endpoint:ResultReceiver?=null
    private val closed=object:ResultReceiver(Handler(Looper.getMainLooper())) {
        override fun onReceiveResult(code:Int,data:Bundle?) {
            if(code==Link.FINISH && data?.getLong(Link.TICKET)==ticket && !isDestroyed)finish()
        }
    }
    private var ticket=0L
    private var attached:SurfaceTexture?=null
    private var width=0
    private var height=0
    private var started=false
    private var launched=false
    private var restoring=false
    private var minimized=false
    private var tick=0L
    private lateinit var viewport:GameStreamView

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        endpoint=intent.getParcelableExtra(Link.EXTRA)
        width=intent.getIntExtra("width",0)
        height=intent.getIntExtra("height",0)
        if(endpoint==null || width !in 1..1280 || height !in 1..1280 || savedInstanceState!=null){
            finish();return
        }
        current=WeakReference(this)
        viewport=GameStreamView(this,width,height,this,
            { started && !restoring && isInMultiWindowMode && !isInPictureInPictureMode && attached!=null },
            { event->send(Link.TOUCH){putParcelable(Link.INPUT,event)} })
        // The launcher can turn portrait before the first frame is ready for
        // PiP. Keep that frame at its own aspect ratio, and animate the exact
        // content rectangle into the system window instead of the whole phone.
        setContentView(object:android.widget.FrameLayout(this) {
            init {
                setBackgroundColor(android.graphics.Color.BLACK)
                addView(viewport,LayoutParams(-1,-1,android.view.Gravity.CENTER))
            }
            override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int) {
                super.onMeasure(widthMeasureSpec,heightMeasureSpec)
                if(measuredWidth>0 && measuredHeight>measuredWidth &&
                    !isInMultiWindowMode && !isInPictureInPictureMode) {
                    val contentH=(measuredWidth.toLong()*this@SystemGameActivity.height /
                        this@SystemGameActivity.width).toInt().coerceIn(1,measuredHeight)
                    viewport.measure(MeasureSpec.makeMeasureSpec(measuredWidth,MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(contentH,MeasureSpec.EXACTLY))
                }
            }
        })
        viewport.postDelayed({
            if(started && !launched && !restoring && !isFinishing)fail()
        },8000)
    }
    override fun onStart(){super.onStart();started=true}
    override fun onResume(){
        super.onResume()
        if(minimized && !isInMultiWindowMode && !isInPictureInPictureMode)restore()
    }
    override fun onStop(){
        started=false
        super.onStop()
        if(!isChangingConfigurations && !restoring && !isFinishing)finish()
    }
    override fun onDestroy(){
        if(current.get()===this)current.clear()
        send(Link.FINISH)
        endpoint=null
        super.onDestroy()
    }

    override fun onPictureInPictureModeChanged(inside:Boolean,config:Configuration) {
        super.onPictureInPictureModeChanged(inside,config)
        if(inside)minimized=true
        else if(minimized && started && hasWindowFocus())restore()
    }
    override fun onWindowFocusChanged(focus:Boolean) {
        super.onWindowFocusChanged(focus)
        if(focus && started && minimized && !isInPictureInPictureMode && !isInMultiWindowMode)restore()
    }

    private fun fail() {
        Toast.makeText(this,"系统未打开小窗，正在返回游戏",Toast.LENGTH_SHORT).show()
        restore()
    }

    private fun restore() {
        if(restoring||isDestroyed||isFinishing)return
        restoring=true
        lifecycleScope.launch {
            val moved=withContext(Dispatchers.IO) {
                runCatching {
                    AndroidContainerRuntimeFactory.create(applicationContext,filesDir.toPath().resolve("container-workspace"))
                        .resumeGameIfRunning { !isFinishing && !isDestroyed }
                }.getOrDefault(false)
            }
            if(!moved)Toast.makeText(this@SystemGameActivity,"请在 BYBUS 首页返回游戏",Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun shrink(){
        if(!started || restoring || launched || isFinishing || isDestroyed || !hasWindowFocus())return
        launched=true
        if(isInMultiWindowMode) {
            minimized=true
            Log.i("BybusPreview","system window: freeform")
            return
        }
        val accepted=runCatching {
            if(!pipAllowed(this))return@runCatching false
            val params=PictureInPictureParams.Builder()
                .setAspectRatio(Rational(width,height.coerceAtLeast((width+1)*100/238+1)))
            val source=Rect()
            if(viewport.getGlobalVisibleRect(source) && !source.isEmpty)params.setSourceRectHint(source)
            if(Build.VERSION.SDK_INT>=31)params.setSeamlessResizeEnabled(true)
            enterPictureInPictureMode(params.build())
        }.getOrDefault(false)
        Log.i("BybusPreview","system window: pip requested="+accepted)
        if(!accepted)fail()
        else viewport.postDelayed({
            if(started && !restoring && !isFinishing && !isInPictureInPictureMode)fail()
        },2000)
    }

    private fun send(code:Int,body:Bundle.()->Unit={}) {
        endpoint?.send(code,Bundle().apply {putLong(Link.TICKET,ticket);body()})
    }
    override fun onSurfaceTextureAvailable(texture:SurfaceTexture,w:Int,h:Int) {
        if(isDestroyed||isFinishing||texture.isReleased)return
        attached=texture
        texture.setDefaultBufferSize(width,height)
        val surface=Surface(texture)
        ticket=SystemClock.elapsedRealtimeNanos()
        try { send(Link.ATTACH){putParcelable(Link.VIEW,surface);putParcelable(Link.REPLY,HomeDisplay.transport(closed))} }
        finally {surface.release()}
    }
    override fun onSurfaceTextureSizeChanged(texture:SurfaceTexture,w:Int,h:Int){
        if(texture===attached && !texture.isReleased)texture.setDefaultBufferSize(width,height)
    }
    override fun onSurfaceTextureDestroyed(texture:SurfaceTexture):Boolean {
        if(attached===texture){attached=null;send(Link.DETACH)}
        return true
    }
    override fun onSurfaceTextureUpdated(texture:SurfaceTexture) {
        if(texture!==attached || !started || restoring)return
        val now=SystemClock.elapsedRealtime()
        if(tick==0L || now-tick>=250){
            if(tick==0L)Log.i("BybusPreview","system game frame live")
            tick=now
            send(Link.FRAME)
        }
        if(!launched)shrink()
    }
}
