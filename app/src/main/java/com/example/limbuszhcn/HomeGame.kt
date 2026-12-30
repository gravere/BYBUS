package com.example.limbuszhcn

import android.content.Intent
import android.graphics.SurfaceTexture
import android.os.Bundle
import android.os.ResultReceiver
import android.os.SystemClock
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import com.example.limbuszhcn.mods.ModWorkspace
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import com.example.limbuszhcn.ui.theme.CraftEase
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.example.limbuszhcn.automation.*
import com.example.limbuszhcn.container.GameFrameRateStore
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import com.lody.virtual.client.automation.LimbusEmbedded as Link
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** The same protected launcher entry is used by the host provider and the guest fallback.
 * Public launcher intents never supply a display endpoint. */
internal object HomeDisplay {
    private const val SUFFIX=".HomePreview"
    const val SAVED="home_game_session"
    const val SPLIT="bybus_split"
    const val PARKED="home_game_parked"

    /** The player and the host load different application classes. Both
     * directions of this channel must parcel the platform ResultReceiver. */
    fun transport(receiver:ResultReceiver):ResultReceiver {
        val parcel=android.os.Parcel.obtain()
        return try {
            receiver.writeToParcel(parcel,0)
            parcel.setDataPosition(0)
            ResultReceiver.CREATOR.createFromParcel(parcel)
        } finally { parcel.recycle() }
    }

    @Suppress("DEPRECATION")
    private fun endpoint(data:Bundle)=data.getParcelable<ResultReceiver>(Link.EXTRA)

    fun release(data:Bundle?) {
        if(data!=null)endpoint(data)?.send(Link.FINISH,Bundle().apply { putLong(Link.TICKET,data.getLong(Link.TICKET)) })
    }

    /** Check the exact detached player, not just whether some game task still exists. */
    suspend fun canReopen(data:Bundle):Boolean {
        val id=data.getLong(Link.TICKET)
        val receiver=endpoint(data) ?:return false
        if(id<=0L)return false
        val answer=kotlinx.coroutines.CompletableDeferred<Boolean>()
        val reply=object:ResultReceiver(null) {
            override fun onReceiveResult(resultCode:Int,resultData:Bundle?) {
                answer.complete(resultCode==Link.CHECK)
            }
        }
        receiver.send(Link.CHECK,Bundle().apply {putLong(Link.TICKET,id);putParcelable(Link.REPLY,transport(reply))})
        return withTimeoutOrNull(750) { answer.await() }==true
    }

    fun intent(host:String,extras:Bundle)=Intent().setClassName(host,host+SUFFIX)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
            Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        .putExtras(extras)

    fun incoming(host:String,value:Intent?):Bundle? {
        val name=value?.component ?:return null
        if(name.packageName!=host || name.className!=host+SUFFIX)return null
        return value.extras
    }

    @Suppress("DEPRECATION")
    fun create(owner:MainActivity,extras:Bundle?):HomeGame? {
        val endpoint=extras?.getParcelable<ResultReceiver>(Link.EXTRA) ?:return null
        val width=extras.getInt("width")
        val height=extras.getInt("height")
        if(width !in 1..1280 || height !in 1..1280)return null
        return HomeGame(owner,endpoint,width,height,extras.getLong(Link.PREVIOUS),extras.getBoolean(SPLIT),extras.getLong(SplitArrival.ID))
    }
}

internal class HomeGame(private val owner:MainActivity,private val link:ResultReceiver,
                        private val streamWidth:Int,private val streamHeight:Int,
                        private val previous:Long=0,splitMode:Boolean=false,internal val arrivalId:Long=0):TextureView.SurfaceTextureListener {
    var split by mutableStateOf(splitMode)
        private set
    private val layoutOptions by lazy { owner.getSharedPreferences("game_split",android.content.Context.MODE_PRIVATE) }
    private val preferredExtent by lazy { mutableIntStateOf(layoutOptions.getInt("extent",2).coerceIn(0,2)) }
    internal val splitExtent get()=preferredExtent.intValue

    private var layoutChanging=false
    fun changeLayout(wide:Boolean,inPlace:Boolean=false) {
        disconnect()
        layoutChanging=inPlace
        returning=false
        entered=inPlace
        transition=if(inPlace)1f else 0f
        split=wide
    }
    fun finishLayoutChange(){layoutChanging=false}
    private var video:TextureView?=null
    private var attachedTexture:SurfaceTexture?=null
    private var ticket = 0L
    // Kept by the game process while its Activity is stopped. Never retain a
    // destroyed launcher (or its entire Compose tree) across a sign-in.
    private class Viewer(game:HomeGame):ResultReceiver(android.os.Handler(android.os.Looper.getMainLooper())) {
        private val target=java.lang.ref.WeakReference(game)
        override fun onReceiveResult(code:Int,data:Bundle?) {
            if(code!=Link.RETURNED && code!=Link.FINISH)return
            val current=target.get() ?:return
            current.retire(data?.getLong(Link.TICKET) ?:return,code==Link.RETURNED)
        }
    }
    private val viewer=HomeDisplay.transport(Viewer(this))
    private fun retire(reported:Long,returned:Boolean) {
        owner.retirePreview(this,ticket,reported,returning || layoutChanging,returned)
    }
    internal fun requestPortraitReturn()=send(Link.REOPEN)
    private var attached = false
    private var shown = false
    private var frontPage=false
    private var lastFrame = 0L
    private var firstBufferAt=0L
    private var arrivals=0
    private var streamWarm by mutableStateOf(false)
    private var attachedAt = 0L
    private var retried = false
    private var healthyOutputSince=0L
    private var rotatingView: TextureView? = null
    private var playing by mutableStateOf(false)
    private var timedOut by mutableStateOf(false)
    private var dismissedTicket by mutableLongStateOf(-1L)
    internal val displayProblem:LaunchProblem? get() =
        if(timedOut && entered && !returning && ticket!=dismissedTicket)LaunchProblems.embedded(ticket,exited) else null
    fun acknowledgeDisplay(id:Long){if(id==ticket)dismissedTicket=id}
    fun retryDisplay(id:Long){
        if(!timedOut || returning || id!=ticket)return
        if(exited)owner.closeHomeGame(this) else {disconnect();connect()}
    }
    private var exited by mutableStateOf(false)
    private var transition by mutableFloatStateOf(0f)
    private var animationGeneration=0
    private suspend fun moveTicket(goal:Float) {
        val generation=++animationGeneration
        val scale=kotlinx.coroutines.currentCoroutineContext()[androidx.compose.ui.MotionDurationScale]?.scaleFactor?:1f
        var time=withFrameNanos {it}
        var longest=0L
        var frames=0
        var missed=0
        while(generation==animationGeneration && transition!=goal) {
            withFrameNanos {frame->
                val interval=frame-time
                longest=maxOf(longest,interval)
                if(interval>32_000_000L)missed++
                frames++
                if(generation==animationGeneration)transition=PassModel.transitionStep(transition,goal,interval,scale)
                time=frame
            }
        }
        if(generation==animationGeneration)android.util.Log.i("BybusPreview",
            "ticket flow enter=${goal>0f} frames=$frames slow=$missed maxMs=${longest/1_000_000L}")
    }
    var entered by mutableStateOf(false)
        private set
    var returning by mutableStateOf(false)
        private set
    var ending by mutableStateOf(false)
        private set
    val firstFrameReady get()=playing && !timedOut && !exited
    fun motionProgress()=transition

    suspend fun reveal(animate:Boolean) {
        if(entered || returning)return
        val moving=animate && android.animation.ValueAnimator.areAnimatorsEnabled()
        if(moving || split && SplitArrival.waiting(arrivalId)) {
            // Attach the real surface behind the ticket. Never block the retry controls on a slow guest.
            withTimeoutOrNull(4600) { snapshotFlow { playing }.first { it } }
        }
        if(split && SplitArrival.waiting(arrivalId)) {
            if(playing)withTimeoutOrNull(400) {snapshotFlow {streamWarm}.first{it}}
            withFrameNanos{}
            SplitArrival.release(arrivalId)
        }
        if(moving) {
            // Let the first buffer and the new layers settle before the shared
            // clock starts. Only a slow handoff needs additional display ticks.
            var last=withFrameNanos {it}
            for(i in 0..2){
                if(returning)return
                val frame=withFrameNanos {it}
                if(frame-last<=28_000_000L)break
                last=frame
            }
            if(returning)return
            moveTicket(1f)
        }else transition=1f
        if(!returning)entered=true
    }

    suspend fun joinTicket(end:Boolean) = withContext(androidx.compose.ui.platform.AndroidUiDispatcher.Main) {
        if(returning)return@withContext
        ending=end
        returning=true
        entered=false
        shade=false
        // Measure the restored stub and hanging strips before moving the
        // seam. Retain the real TextureView until it is behind the paper.
        animationGeneration++
        if(shown && transition>0f && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            withFrameNanos { }
            withFrameNanos { }
            moveTicket(0f)
            withFrameNanos { }
        } else transition=0f
    }

    suspend fun cancelReturn() {
        animationGeneration++
        transition=1f
        ending=false
        returning=false
        entered=true
        connect()
    }
    private var task by mutableStateOf<JSONObject?>(null)
    var panelOpen by mutableStateOf(false)
        private set
    private var shade by mutableStateOf(false)
    private enum class Panel { Control, Quick, Workspace, Mods, Display }

    /** Keep a local black surface over the same activity. Restore the exact
     * per-window brightness and bars on double tap, pause or task completion. */
    @Composable fun Shade() {
        if(!shade)return
        val active=CruiseShade.active(task)
        val window=owner.window
        var hint by remember { mutableStateOf(true) }
        DisposableEffect(window) {
            val previous=window.attributes.screenBrightness
            val insets=androidx.core.view.ViewCompat.getRootWindowInsets(window.decorView)
            val bars=androidx.core.view.WindowCompat.getInsetsController(window,window.decorView)
            val status=androidx.core.view.WindowInsetsCompat.Type.statusBars()
            val nav=androidx.core.view.WindowInsetsCompat.Type.navigationBars()
            bars.hide(status or nav)
            val observer=androidx.lifecycle.LifecycleEventObserver { _,event ->
                if(event==Lifecycle.Event.ON_STOP)shade=false
            }
            owner.lifecycle.addObserver(observer)
            onDispose {
                owner.lifecycle.removeObserver(observer)
                window.attributes=window.attributes.apply{screenBrightness=previous}
                if(insets?.isVisible(status)!=false)bars.show(status)
                if(insets?.isVisible(nav)!=false)bars.show(nav)
            }
        }
        LaunchedEffect(active) { if(!active)shade=false }
        LaunchedEffect(Unit) {
            delay(2000)
            hint=false
            window.attributes=window.attributes.apply{screenBrightness=WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF}
        }
        BackHandler { shade=false }
        Box(Modifier.fillMaxSize().background(Color.Black).semantics{contentDescription="双击返回巡航"}
            .pointerInput(Unit){detectTapGestures(onDoubleTap={shade=false})},contentAlignment=Alignment.Center) {
            if(hint)Text("双击屏幕返回巡航",color=Color.White)
        }
    }

    fun save()=Bundle().apply {
        putParcelable(Link.EXTRA,link)
        putLong(Link.PREVIOUS,previous)
        putInt("width",streamWidth)
        putInt("height",streamHeight)
        putBoolean(HomeDisplay.SPLIT,split)
        if(split && !entered && arrivalId>0)putLong(SplitArrival.ID,arrivalId)
    }

    private fun createVideo():GameStreamView {
        if(attached)disconnect()
        return GameStreamView(owner,streamWidth,streamHeight,this,
            { video===it && attached && playing && entered && !returning && !layoutChanging && shown },
            { event -> send(Link.TOUCH) { putParcelable(Link.INPUT,event) } }
        ).also {output->
            video=output.texture
            // The host handles orientation without recreating the activity.
            // As soon as the final viewport is laid out, release the rotation
            // guard. The fallback is still needed for OEMs that ignore rotation.
            output.addOnLayoutChangeListener { _,l,t,r,b,_,_,_,_ ->
                if(r>l && b>t && video===output.texture && rotatingView===output.texture)
                    output.postOnAnimation {
                        if(video===output.texture && rotatingView===output.texture)connect()
                    }
            }
        }
    }

    private fun send(action: Int, payload: Bundle.() -> Unit = {}) {
        link.send(action, Bundle().apply { putLong(Link.TICKET,ticket); payload() })
    }

    private fun connect(allowRotation:Boolean=true,retry:Boolean=false) {
        if (!shown || returning || attached && !retry) return
        val view = video ?: return
        val texture = view.surfaceTexture ?: return
        if(allowRotation && !owner.isInMultiWindowMode) {
            val config=owner.resources.configuration
            val wide=config.screenWidthDp>config.screenHeightDp
            if(wide!=(split||PassModel.tablet(config.smallestScreenWidthDp))) {
                // A request from landscape can briefly create a landscape MainActivity
                // before the portrait instance. Never hand Unity that dying surface.
                if(rotatingView!==view) {
                    rotatingView=view
                    view.postDelayed({
                        if(rotatingView===view) {
                            rotatingView=null
                            // Android can ignore orientation on freeform displays.
                            if(video===view && view.isAttachedToWindow && view.surfaceTexture===texture &&
                                !owner.isChangingConfigurations && !owner.isDestroyed)connect(allowRotation=false)
                        }
                    },480)
                }
                return
            }
        }
        if(texture.isReleased || !view.isAttachedToWindow || owner.isChangingConfigurations)return
        rotatingView=null
        texture.setDefaultBufferSize(streamWidth,streamHeight)
        val surface = Surface(texture)
        ticket = SystemClock.elapsedRealtimeNanos()
        firstBufferAt=0L
        arrivals=0
        streamWarm=false
        timedOut = false
        exited=false
        playing = false
        lastFrame = 0
        try {
            send(Link.ATTACH) {
                putParcelable(Link.VIEW,surface)
                putLong(Link.PREVIOUS,previous)
                putParcelable(Link.REPLY,viewer)
                putBoolean(Link.PORTRAIT,!split)
            }
            attachedTexture=texture
            attached = true
            attachedAt=SystemClock.elapsedRealtime()
            retried=retry
            if(retry)android.util.Log.i("BybusPreview","renewed stalled presentation")
        } finally { surface.release() }
    }

    private fun disconnect() {
        rotatingView=null
        CruiseNotificationResume.hidden(ticket)
        if (attached) send(Link.DETACH)
        attached = false
        attachedTexture=null
        playing = false
    }

    fun show() {
        if(shown)return
        shown=true
        attachedAt=SystemClock.elapsedRealtime()
        lastFrame=0L
        retried=false
        owner.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        CruiseOverlay.preview(owner)
        connect()
    }

    fun lostFocus(){CruiseNotificationResume.hidden(ticket)}

    fun hide() {
        if(!shown)return
        shown=false
        disconnect()
        owner.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        CruiseOverlay.leavePreview(owner)
    }

    fun park():Bundle? {
        if(ticket<=0 || exited || timedOut) {dispose(true);return null}
        hide()
        send(Link.PARK)
        return save().apply { putLong(Link.TICKET,ticket); putLong(Link.PREVIOUS,ticket) }
    }

    fun dispose(finishing:Boolean) {
        hide()
        if(finishing) {
            SplitArrival.release(arrivalId)
            send(Link.FINISH)
        }
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        if(video?.surfaceTexture!==surface)return
        if(attached && attachedTexture!==surface)disconnect()
        connect()
    }
    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        if(video?.surfaceTexture===surface && !surface.isReleased)surface.setDefaultBufferSize(streamWidth,streamHeight)
    }
    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        // A TextureView may outlive several surfaces after Home. Keep its
        // owner and detach only the ticket issued to this actual buffer.
        if(attachedTexture===surface)disconnect()
        return true
    }
    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
        if (!attached || attachedTexture!==surface || video?.surfaceTexture!==surface) return
        val now = SystemClock.elapsedRealtime()
        if(split && !streamWarm) {
            if(firstBufferAt==0L)firstBufferAt=now
            if(PassModel.splitFramesReady(++arrivals,now-firstBufferAt))streamWarm=true
        }
        if (lastFrame == 0L || now-lastFrame >= 250) {
            // Rearm after 30 seconds of actual output, not after one isolated frame.
            if(retried) {
                if(healthyOutputSince==0L || lastFrame==0L || now-lastFrame>1500)healthyOutputSince=now
                else if(now-healthyOutputSince>=30_000)retried=false
            }
            lastFrame = now
            if(shown && frontPage && entered && !returning && !shade && owner.hasWindowFocus() &&
                owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && video?.isShown==true)
                CruiseNotificationResume.seen(ticket,now)
            else CruiseNotificationResume.hidden(ticket)
            send(Link.FRAME)
            if (!playing) {
                android.util.Log.i("BybusPreview","video live")
                playing = true
            }
            if (timedOut) {timedOut = false;dismissedTicket= -1L}
            exited=false
        }
    }

    @Composable fun Player(handleBack:Boolean) {
        var menu by remember { mutableStateOf(Panel.Control) }
        var previousMenu by remember { mutableStateOf(Panel.Control) }
        var selectedTab by remember { mutableIntStateOf(0) }
        var requestedTeam by remember { mutableStateOf<String?>(null) }
        fun openWorkspace(tab:Int,team:String?=null) {
            previousMenu=menu
            selectedTab=tab
            requestedTeam=team
            menu=Panel.Workspace
        }
        fun back() {
            menu=if(menu==Panel.Workspace)previousMenu else Panel.Control
        }
        val layers=remember { GamePanelStack() }
        val hasPage=layers.pages.isNotEmpty()
        SideEffect {
            layers.front=handleBack
            panelOpen=handleBack && (menu!=Panel.Control || hasPage || shade)
            frontPage=handleBack && !panelOpen
            if(!frontPage)lostFocus()
        }
        DisposableEffect(Unit){onDispose{frontPage=false;lostFocus();panelOpen=false;shade=false}}
        var review by remember{mutableStateOf<JSONObject?>(null)}
        var dismissedChoice by remember(task?.optString("id")){mutableStateOf<String?>(null)}
        var details by remember(task?.optString("id")) { mutableStateOf(false) }
        val enabled = rememberCruiseEnabled()
        val active = enabled && CruiseRecovery.unfinished(task)
        val solo=active && task?.optBoolean("smartOnly")==true && task?.has("plan")==false
        val paused = task?.optString("status")=="paused"
        val smart = active && (task?.optJSONObject("smartNext") ?: task?.optJSONObject("battleOptions")
            ?.optJSONObject("smart"))?.optBoolean("enabled")==true
        var error by remember { mutableStateOf<String?>(null) }
        val isRunning by rememberUpdatedState(active)
        var risk by remember { mutableStateOf(false) }
        val context = LocalContext.current
        val settings = remember { CruiseSettings(context) }
        LaunchedEffect(enabled) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                val reader=CruiseUiReader(owner.filesDir.toPath().resolve("automation-runtime/cruise.json"))
                while (true) {
                    val revision=CruiseUiSignal.revision
                    if (enabled) {
                        val previous=task
                        val next=withContext(Dispatchers.IO) {
                            reader.current(previous) { CruiseService.snapshot(owner.applicationContext) }
                        }
                        if(task===previous && revision==CruiseUiSignal.revision)task=next
                    } else task=null
                    val now=SystemClock.elapsedRealtime()
                    val decision=PreviewDelivery.action(now,attachedAt,lastFrame,shown && !returning,
                        retried,timedOut)
                    if(decision!=PreviewDelivery.Action.NONE) {
                        val frame=lastFrame
                        val attempt=ticket
                        val live=owner.homeGameAlive()
                        if(frame==lastFrame && attempt==ticket && shown && !returning) {
                            if(live && decision==PreviewDelivery.Action.RENEW && video?.isAvailable==true) {
                                // Keep the existing presentation. A new monotonically
                                // increasing ticket invalidates the old output and touch.
                                connect(allowRotation=false,retry=true)
                            } else if(decision==PreviewDelivery.Action.TIMEOUT) {
                                timedOut=true
                                playing=false
                                exited= !live
                            }
                        }
                    }
                    if(enabled)CruiseUiSignal.awaitChange(revision,if (isRunning) 600 else 950)
                    else delay(950)
                }
            }
        }
        val firstFrame=remember { Animatable(if(playing)1f else 0f) }
        LaunchedEffect(playing) {
            if(playing && (layoutChanging || !entered && motionProgress()<.18f))firstFrame.snapTo(1f)
            else if(playing)firstFrame.animateTo(1f,tween(330,easing=CraftEase))
            else firstFrame.snapTo(0f)
        }
        if(split) {
            SplitGameDeck(owner,this,streamWidth,streamHeight,task,settings,enabled,active,solo,paused,smart,
                playing && entered && shown && attached && !returning && !shade && handleBack,
                ready=playing, present=handleBack, stack=layers, setTask={task=it}, blackout={shade=true},
                video={modifier->
                    AndroidView({createVideo()},modifier)
                },
                display={close->
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom=14.dp),
                        verticalArrangement=Arrangement.spacedBy(10.dp)){DisplaySettings(close)}
                })
            return
        }
        val stub=Modifier.graphicsLayer {
            val t=motionProgress()
            val slide=CraftEase.transform(PassModel.range(t,.07f,.91f))
            translationY=20.dp.toPx()*(1f-slide)
            alpha=PassModel.controlOpacity(t)
        }
        BackHandler(handleBack) { if(!returning){ if(menu!=Panel.Control)back() else owner.closeHomeGame(this) } }
        BoxWithConstraints(Modifier.fillMaxSize().padding(top=10.dp)) {
            val density=androidx.compose.ui.platform.LocalDensity.current
            val fit=PlayerFit.measure(constraints.maxWidth,constraints.maxHeight,density.density,density.fontScale,streamWidth,streamHeight)
            val available=with(density){fit.width.toDp()}
            val screenHeight=with(density){fit.height.toDp()}
            val railWidth=maxWidth-available-with(density){fit.gutter.toDp()}
            val tallRail=fit.sideBySide && maxHeight>=540.dp && railWidth>=320.dp
            val railScale=if(tallRail && density.fontScale<=1.15f)
                minOf(railWidth.value/305f,maxHeight.value/528f).coerceIn(1f,1.15f) else 1f
            val screen:@Composable ColumnScope.()->Unit={
                Box(Modifier.size(available,screenHeight).guideTarget("实时游戏画面")
                    .graphicsLayer {
                        val t=motionProgress()
                        val u=CraftEase.transform(PassModel.range(t,.025f,.76f))
                        // Keep the texture attached even at the start of the reveal.
                        alpha=PassModel.screenOpacity(t).coerceAtLeast(.001f)
                        translationY= -20.dp.toPx()*(1-u)
                        scaleX=.965f+.035f*u;scaleY=scaleX
                    }.clip(RoundedCornerShape(18.dp)).background(Color(0xff172a23)),
                    contentAlignment=Alignment.Center) {
                    AndroidView({createVideo()},Modifier.fillMaxSize().graphicsLayer {alpha=firstFrame.value.coerceAtLeast(.001f)})
                    if(!entered)AssembleWindow(this@HomeGame,Modifier.matchParentSize())
                    if (!playing) {
                        if(exited)FilledTonalButton({owner.closeHomeGame(this@HomeGame)}){Text("游戏已退出 · 返回车票")}
                        else if(timedOut) FilledTonalButton({ disconnect(); connect() }) { Text("重新连接") }
                        else CircularProgressIndicator(color=Color.White,modifier=Modifier.size(28.dp))
                    }
                }
                Row(stub.widthIn(max=if(tallRail)available else 680.dp).fillMaxWidth().guideTarget("游戏控制区").padding(vertical=8.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    TextButton({
                        if(menu==Panel.Control && !hasPage)menu=Panel.Display
                        else owner.onBackPressedDispatcher.onBackPressed()
                    },Modifier.weight(1f),contentPadding=PaddingValues(1.dp)) {
                        LauncherGlyph(if(menu==Panel.Control && !hasPage)Glyph.Settings else Glyph.Chevron,C.Accent,
                            Modifier.size(16.dp).graphicsLayer{rotationZ=if(menu==Panel.Control && !hasPage)0f else 180f})
                        Spacer(Modifier.width(5.dp))
                        ControlText(if(hasPage || menu!=Panel.Control)"返回上页" else "画面设置",style=MaterialTheme.typography.labelLarge)
                    }
                    TextButton({owner.closeHomeGame(this@HomeGame)},Modifier.weight(1f).guideTarget("收起画面"),contentPadding=PaddingValues(1.dp)){
                        LauncherGlyph(Glyph.Apps,C.Accent,Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        ControlText("收起画面",style=MaterialTheme.typography.labelLarge)
                    }
                    Button({owner.expandHomeGame(this@HomeGame)},Modifier.weight(.85f).guideTarget("全屏"),contentPadding=PaddingValues(2.dp)) {
                        LauncherGlyph(Glyph.Enter,C.OnPrimary,Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp));ControlText("全屏")
                    }
                }
            }
            val panel:@Composable ()->Unit={
                GamePanelHost(stub.widthIn(max=680.dp).fillMaxSize(),layers) {
                    when(menu) {
                        Panel.Quick -> GameTaskPane(active,::back,::openWorkspace)
                        Panel.Workspace -> owner.CruiseWorkspace(selectedTab,requestedEditProfile=requestedTeam,
                            consumeProfile={requestedTeam=null},inlinePage=true,front=handleBack,close=::back)
                        Panel.Mods -> owner.ModWorkspace(embedded=true,close=::back)
                        Panel.Display -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom=16.dp),
                            verticalArrangement=Arrangement.spacedBy(12.dp)) { DisplaySettings(::back) }
                        Panel.Control -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            .padding(bottom=6.dp),verticalArrangement=Arrangement.spacedBy(if(tallRail)14.dp else 7.dp)) {
                                val parked=task?.let { CruiseInactiveMirrorMigration.visibleOffer(it,SystemClock.elapsedRealtime()) }
                                Surface(Modifier.fillMaxWidth(),color=C.Panel,shape=androidx.compose.foundation.shape.RoundedCornerShape(18.dp)){
                                  Column(Modifier.padding(horizontal=13.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                        GuideButton("game",automatic=playing && entered && handleBack && !hasPage && !returning && !shade)
                                        Surface(shape=androidx.compose.foundation.shape.CircleShape,color=when {
                                            exited||timedOut -> C.Error
                                            paused|| !playing -> C.Muted
                                            else -> C.Accent
                                        },modifier=Modifier.size(9.dp)){}
                                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                            ControlText(when {
                                                exited->"游戏已退出"
                                                timedOut->"画面连接中断"
                                                !playing->"正在连接游戏"
                                                solo->when {
                                                    paused->"独立领航已暂停"
                                                    task?.optString("status")=="waiting"->"独立领航待命"
                                                    else->CruiseProgress.currentScene(task)?.let{"独立领航中 · "+it.title}?:"独立领航中"
                                                }
                                                active->CruiseProgress.panelTitle(requireNotNull(task))
                                                !enabled->"游戏运行中"
                                                task?.optString("status")=="done"->"巡航已完成"
                                                else->"巡航待命"
                                            },style=MaterialTheme.typography.titleMedium)
                                            if(active)ControlText(task?.optString("label").orEmpty().ifBlank{"等待任务数据"},
                                                color=C.Muted,style=MaterialTheme.typography.bodyMedium)
                                        }
                                        if(active)TextButton({details=!details},contentPadding=PaddingValues(2.dp)){
                                            Text(if(details)"收起" else "进度")
                                        } else if(BuildConfig.CRUISE_AVAILABLE)Switch(enabled,{ on ->
                                            if(on&&!settings.acknowledged)risk=true else settings.enabled=on
                                        })
                                    }
                                    if(active) {
                                        val (total,done)=CruiseProgress.notificationProgress(requireNotNull(task))
                                        if(total>0)LinearProgressIndicator(progress={done.toFloat()/total},modifier=Modifier.fillMaxWidth(),
                                            color=C.Accent,trackColor=C.AccentSoft)
                                        if(details)CruiseProgress.tasks(requireNotNull(task)).forEach { line ->
                                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                                CruiseGlyph(when(line.state){"done"->CruiseIcon.Check;"current"->CruiseIcon.Compass;else->CruiseIcon.Plans},
                                                    if(line.state=="current")C.Accent else C.Muted,Modifier.size(16.dp))
                                                ControlText(line.title,style=MaterialTheme.typography.labelLarge,modifier=Modifier.weight(1f))
                                                ControlText(line.detail,style=MaterialTheme.typography.bodyMedium,color=C.Muted,modifier=Modifier.weight(1.5f))
                                            }
                                        }
                                    }
                                    if(parked!=null) {
                                        Text(parked.description,style=MaterialTheme.typography.bodyMedium)
                                        CruiseActionPair({m->Button({CruiseService.answerParkedMirror(context,parked,true)},m){Text("继续探索")}},
                                            {m->OutlinedButton({CruiseService.answerParkedMirror(context,parked,false)},m){Text("暂不继续")}})
                                    }
                                    if(BuildConfig.CRUISE_AVAILABLE) {
                                        val gameLive=playing && entered && !returning && handleBack && !shade && shown && attached
                                        val interactive=gameLive && !hasPage
                                        val reviewNeeded=task?.has("teamDuplicate")==true||task?.has(CruiseTeamChanges.TASK)==true
                                        GameDriveDeck(active,solo,paused,smart,interactive&&!reviewNeeded&&parked==null,
                                            parked==null&&!reviewNeeded&&(playing||!paused),
                                            changeHelm=toggle@{on->
                                                if(!interactive||owner.isChangingConfigurations||!owner.hasWindowFocus())return@toggle
                                                if(!active && (!on || !shown || !attached))return@toggle
                                                if(!enabled&&!settings.acknowledged){risk=true;return@toggle}
                                                error=runCatching {
                                                    if(!enabled)settings.enabled=true
                                                    CruiseService.switchSmart(context,if(active)task?.optString("id") else null,on,
                                                        HelmTrigger.EmbeddedSwitch)
                                                    task=CruiseService.snapshot(context)
                                                }.exceptionOrNull()?.message
                                            },pause={
                                                error=null
                                                if(!paused)CruiseService.pause(context,"已暂停",expectedId=task?.optString("id"))
                                                else if(!CruiseService.resume(context,expectedId=task?.optString("id")))error="暂时无法继续，请先核对当前任务"
                                                task=CruiseService.snapshot(context)
                                            }) {m,compact->
                                            GameCruiseStart(m,interactive&&!reviewNeeded&&parked==null,enabled,settings,
                                                // The review itself is a stacked page. It blocks opening
                                                // another dialog, never the current dialog's confirmation.
                                                canConfirm=gameLive&&!reviewNeeded&&parked==null,
                                                openTasks={menu=Panel.Quick},started={task=it;error=null},compact=compact)
                                        }
                                        if(reviewNeeded)Button({review=task},Modifier.fillMaxWidth()){Text("核对编队")}
                                    }
                                    error?.let {Text(it,color=C.Error)}
                                  }
                                }
                                if(enabled || BuildConfig.MODS_AVAILABLE)DeckGroup {
                                    GameDeckActions(enabled,BuildConfig.MODS_AVAILABLE,vertical=tallRail,
                                        tasks={menu=Panel.Quick},helm={openWorkspace(3)},
                                        status={openWorkspace(2)},library={menu=Panel.Mods})
                                    if(enabled && CruiseShade.active(task)) {
                                        DeckLine()
                                        DeckRow(CruiseIcon.Pause,"息屏挂机","双击返回"){shade=true}
                                    }
                                }
                                val session=task?.optString("id")?.takeIf{active}
                                GameEndRail(session,solo,playing&&handleBack&&!returning) {which->
                                    if(which==DriveEnd.Game)owner.endHomeGame(this@HomeGame)
                                    else if(session!=null&&CruiseService.snapshot(context)?.optString("id")==session){
                                        if(which==DriveEnd.Feature)settings.enabled=false
                                        else CruiseService.end(context)
                                        task=CruiseService.snapshot(context)
                                    }
                                }
                        }
                    }
                    if (risk) CruiseRiskDialog({risk=false}) {
                        settings.acknowledged=true;settings.enabled=true;risk=false
                    }
                    if(handleBack && enabled && menu==Panel.Control) {
                        CruiseTeamChangeReminder(true,0)
                        if(review!=null)CruiseReview(CruiseShelf.taskChange(review!!),review,{review=null},error={error=it})
                        else PendingTeamChoice(task,dismissedChoice,{dismissedChoice=it},
                            {task=CruiseService.snapshot(context)},{error=it})
                    }
                }
            }
            if(fit.sideBySide)Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(with(density){fit.gutter.toDp()})) {
                Column(Modifier.width(available),horizontalAlignment=Alignment.CenterHorizontally,content=screen)
                Box(Modifier.weight(1f)){
                    CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides
                        androidx.compose.ui.unit.Density(density.density*railScale,density.fontScale)){ panel() }
                }
            } else Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally) {
                screen()
                Box(Modifier.weight(1f).widthIn(max=680.dp).fillMaxWidth()){panel()}
            }
        }

    }

    @Composable private fun DisplaySettings(back:()->Unit) {
        val store=remember{GameFrameRateStore(owner.filesDir.toPath())}
        val resolution=remember{com.example.limbuszhcn.container.GameResolutionStore(owner.filesDir.toPath())}
        var render by remember {mutableStateOf(resolution.read())}
        var selected by remember { mutableIntStateOf(GameFrameRateStore.read(owner)) }
        var failed by remember { mutableStateOf(false) }
        CruiseHeader("画面设置",back)
        CruisePanel {
            Text("游戏画面",style=MaterialTheme.typography.titleMedium)
            Text("分辨率",Modifier.guideTarget("分辨率"),style=MaterialTheme.typography.labelLarge)
            SourceTabs(listOf(100,75,50),render.percent,{ "$it%" },"游戏分辨率",{ percent->
                failed=runCatching{val next=render.copy(percent=percent);resolution.write(next);render=next}.isFailure
            })
            if(split) {
                Text("分栏画面大小",style=MaterialTheme.typography.labelLarge)
                SourceTabs(listOf(0,1,2),splitExtent,{ listOf("小","中","大")[it] },"分栏画面大小",{ extent->
                    preferredExtent.intValue=extent
                    layoutOptions.edit().putInt("extent",extent).apply()
                })
            } else FilledTonalButton({owner.switchPlayerLayout(this@HomeGame,true)},
                Modifier.fillMaxWidth()) {Text("切换到应用内分栏")}
            if(remember { SystemGameActivity.supported(owner) }) {
                OutlinedButton({owner.moveToSystemWindow(this@HomeGame)},Modifier.fillMaxWidth()) {
                    ControlText(if(SystemGameActivity.freeform(owner))"切换系统小窗" else "系统小窗 · 画中画")
                }
            }
            Text("帧率上限",Modifier.guideTarget("帧率上限"),style=MaterialTheme.typography.labelLarge)
            GameFrameRateStore.choices.forEach { rate ->
                val title=if(rate==0)"跟随游戏" else "$rate FPS"
                val set={ failed=runCatching {store.write(rate);selected=rate}.isFailure }
                TextButton(set,Modifier.fillMaxWidth()){
                    Text(title,Modifier.weight(1f),color=C.Ink)
                    RadioButton(selected==rate,onClick=null)
                }
            }
            if(failed)Text("保存失败，请重试",color=C.Error)
        }
        if(rememberCruiseEnabled())CruiseDisplaySettings()
    }
}
