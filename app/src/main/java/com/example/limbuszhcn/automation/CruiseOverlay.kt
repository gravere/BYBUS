package com.example.limbuszhcn.automation

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.text.TextUtils
import android.view.*
import android.widget.*
import org.json.JSONObject
import com.example.limbuszhcn.SystemGameActivity

/** Own bounded window only. Never intercepts touches outside the bar. Main-thread confined. */
internal class CruiseOverlay(private val context:Context) {
    companion object {
        private var previewOwner = java.lang.ref.WeakReference<android.app.Activity>(null)
        private var current = java.lang.ref.WeakReference<CruiseOverlay>(null)
        fun preview(owner:android.app.Activity) {
            previewOwner=java.lang.ref.WeakReference(owner)
            current.get()?.setVisible(false)
        }
        fun inPreview():Boolean = previewOwner.get()?.let{!it.isDestroyed&&!it.isFinishing}==true
        fun leavePreview(owner:android.app.Activity) {
            if(previewOwner.get()===owner)previewOwner.clear()
        }
    }
    private val windows=com.example.limbuszhcn.container.GameWindowStore(context.filesDir.toPath())
    // Stay hidden from the portrait request until the home surface takes over.
    private var windowMode=windows.read()
    private var windowRevision=0
    private val windowChanges=runCatching {
        val dir=java.io.File(context.filesDir,"game-display")
        if(!dir.isDirectory)dir.mkdirs()
        val main=android.os.Handler(android.os.Looper.getMainLooper())
        @Suppress("DEPRECATION")
        object:android.os.FileObserver(dir.absolutePath,android.os.FileObserver.CLOSE_WRITE or android.os.FileObserver.MOVED_TO or android.os.FileObserver.DELETE) {
            override fun onEvent(event:Int,path:String?){
                if(path!="window-mode")return
                val mode=windows.read()
                main.post {
                    if(current.get()!==this@CruiseOverlay)return@post
                    val revision=++windowRevision
                    if((windowMode==2 || windowMode==3) && mode==1) {
                        // Consuming the request precedes delivery of onNewIntent.
                        main.postDelayed({
                            if(revision==windowRevision && current.get()===this@CruiseOverlay) {
                                windowMode=mode
                                task?.let{update(it)}
                            }
                        },700)
                    } else {
                        windowMode=mode
                        if(mode==2 || mode==3)setVisible(false) else task?.let{update(it)}
                    }
                }
            }
        }.also { it.startWatching() }
    }.getOrNull()
    init { current=java.lang.ref.WeakReference(this) }
    fun dispose(){
        if(current.get()===this)current.clear()
        windowChanges?.stopWatching()
        close()
    }
    private val wm=context.getSystemService(WindowManager::class.java)
    private val prefs=CruiseSettings(context).preferences
    private var root:OverlayTicket?=null
    private var params:WindowManager.LayoutParams?=null
    private var title:TextView?=null
    private var subtitle:TextView?=null
    private var toggle:CruiseOverlayButton?=null
    private var badge:CruiseOverlayBadge?=null
    private var review:CruiseWindowReview?=null
    private var tasksView:CruiseOverlayTasks?=null
    private var detailList:LinearLayout?=null
    private var detailKey=""
    private var layoutKey=""
    private var task:JSONObject?=null
    private var gameVisible=false
    private var windowVisible=false
    private var screenW=1
    private var screenH=1
    private var safe=0
    private var page=FloatPage.Bar
    private var previous=FloatPage.Bar
    private val paper=OverlayPaper
    private val ink=paper.Ink
    private var hitBounds=android.graphics.Rect()
    private var lastMetricAt=0L
    private fun dp(n:Int)=(n*context.resources.displayMetrics.density+.5f).toInt()
    private fun edge()=prefs.getString("overlay_dock","auto")?:"auto"
    private fun active()=CruiseRecovery.unfinished(task)
    private fun solo()=active() && task?.optBoolean("smartOnly")==true && task?.has("plan")!=true
    private fun canStart()=CruiseOverlayStart.eligible(task)
    private fun live()=gameVisible && windowVisible && !inPreview() && windowMode!=2 && windowMode!=3 && root?.isShown==true
    private fun toast(s:String)=Toast.makeText(context,s,Toast.LENGTH_SHORT).show()
    private fun lp(w:Int,h:Int,weight:Float=0f)=LinearLayout.LayoutParams(w,h,weight)
    private fun row()=LinearLayout(context).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
    private fun column()=LinearLayout(context).apply{orientation=LinearLayout.VERTICAL}
    private fun word(s:String,sp:Float=14f,c:Int=ink,bold:Boolean=false)=paper.word(context,s,sp,c,bold)
    private fun button(icon:String,label:String,click:()->Unit)=CruiseOverlayButton(context,icon,label){
        if(live())click()
    }.apply{layoutParams=lp(dp(48),dp(48))}
    private fun smartMode():Boolean {
        val s=task?.takeIf{CruiseRecovery.unfinished(it)}?:return false
        val smart=s.optJSONObject("smartNext")?:s.optJSONObject("battleOptions")?.optJSONObject("smart")
        return smart?.optBoolean("enabled")==true
    }
    private fun toggleHelm(){
        if(!live())return
        val expected=if(active())task?.optString("id")else null
        runCatching{CruiseService.switchSmart(context,expected,!smartMode(),HelmTrigger.FloatingControl)}
            .onSuccess { refreshTask() }
            .onFailure{toast(it.message?:"战斗状态已改变")}
    }
    private fun refreshTask(){
        review?.invalidateReview()
        page=FloatPage.Bar
        layoutKey=""
        (CruiseService.snapshot(context)?:task)?.let{update(it)}
    }
    private fun show(next:FloatPage){
        if(!live() || next==FloatPage.Review && !canStart())return
        if(next==FloatPage.Review)previous=page
        if(page==FloatPage.Review && next!=page)review?.invalidateReview()
        page=next
        layoutKey=""
        task?.let{update(it)}
    }
    private fun resetMenu(){
        review?.invalidateReview()
        review=null
        page=FloatPage.Bar
        layoutKey=""
    }

    @Suppress("DEPRECATION")
    private fun measureWindow(){
        val metrics=android.util.DisplayMetrics()
        wm.defaultDisplay.getRealMetrics(metrics)
        var width=metrics.widthPixels;var height=metrics.heightPixels
        if(android.os.Build.VERSION.SDK_INT>=30)runCatching {
            val window=wm.maximumWindowMetrics
            val insets=window.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.displayCutout() or WindowInsets.Type.navigationBars() or WindowInsets.Type.statusBars())
            // The system positions application overlays relative to the usable
            // parent, not the physical corner inside a cutout.
            val w=window.bounds.width()-insets.left-insets.right
            val h=window.bounds.height()-insets.top-insets.bottom
            if(w>0 && h>0 && (w>h)==(width>height)){width=w;height=h}
        }
        screenW=width.coerceAtLeast(1)
        screenH=height.coerceAtLeast(1)
        safe=minOf(dp(7),screenW/12,screenH/12)
    }

    fun update(state:JSONObject,visible:Boolean=gameVisible) {
        val old=task
        val player=SystemGameActivity.running()
        gameVisible=visible||player
        if(!CruiseSettings(context).enabled||!prefs.getBoolean("overlay_enabled",true)||!Settings.canDrawOverlays(context)){
            close();return
        }
        CruiseShade.check(state)
        if(!gameVisible||CruiseShade.visible||windowMode==2||windowMode==3||inPreview()){
            task=state;setVisible(false);return
        }
        val now=android.os.SystemClock.elapsedRealtime()
        val parked=CruiseInactiveMirrorMigration.visibleOffer(state,now)
        task=state
        val fresh=old!=null && (old.optString("id")!=state.optString("id") ||
            CruiseRecovery.unfinished(old)!=active())
        if(fresh || page==FloatPage.Review && !canStart() ||
            page==FloatPage.Stop && !active() || parked!=null && page!=FloatPage.Bar)resetMenu()
        if(root==null || !windowVisible || now-lastMetricAt>=900L){
            measureWindow()
            lastMetricAt=now
        }
        val collapse=prefs.getBoolean("overlay_collapsed",false) && parked==null
        val token=listOf(screenW,screenH,edge(),page,collapse,active(),solo(),smartMode(),player,state.optBoolean("systemMultiWindow"),
            CruiseShade.active(task),parked?.nonce,state.optString("id")).joinToString("/")
        if(root==null || layoutKey!=token) {
            val motion=layoutKey.isNotEmpty() || root?.isShown==true
            layoutKey=token
            install(collapse,parked,motion)
        }
        setVisible(true)
        val paused=state.optString("status")=="paused"
        val running=active() && !paused && !CruiseProgress.navigatorWaiting(state)
        val location=if(active())CruiseProgress.location(state)else null
        val label=when{
            !active()->"巡航待命"
            paused->if(solo())"领航已暂停" else "巡航已暂停"
            CruiseProgress.navigatorWaiting(state)->"领航待命"
            solo()->listOfNotNull("战斗领航",state.optString("helmMatchName").takeIf{it.isNotBlank()},
                CruiseProgress.currentScene(state)?.title,
                state.optString("helmSceneName").takeIf{it.isNotBlank() && it!=CruiseProgress.currentScene(state)?.title})
                .joinToString(" · ")
            else->location?:CruisePlanRunner.progress(state)?:"巡航中"
        }
        title?.apply {
            scrollWhileRunning(running)
            setChangedText(if(page==FloatPage.Bar && location!=null && !paused)
                "镜像迷宫 · "+(state.optInt("mirrorFloor")+1)+" 层" else label)
            setTextColor(if(paused)paper.Brass else ink)
        }
        subtitle?.apply{
            scrollWhileRunning(running)
            setChangedText(if(active())state.optString("label","正在准备") else "选择下一次任务")
        }
        toggle?.apply{
            action=if(paused)"play" else "pause"
            contentDescription=if(paused)"继续巡航" else "暂停巡航"
        }
        badge?.update(state)
        val progress=if(active()&&!solo())CruiseProgress.notificationProgress(state) else 0 to 0
        root?.setProgress(if(progress.first>0)progress.second.toFloat()/progress.first else 0f)
        root?.paperOpacity=if(page!=FloatPage.Bar || parked!=null).99f else prefs.getFloat("overlay_opacity",.92f).coerceIn(.35f,1f)
        updateDetails(state)
        tasksView?.updateActive(active()&&!solo())
    }
    private fun setVisible(show:Boolean) {
        val box=root?:return
        val p=params?:return
        if(!show && page!=FloatPage.Bar)resetMenu()
        if(windowVisible==show)return
        windowVisible=show
        box.visibility=if(show)View.VISIBLE else View.INVISIBLE
        p.flags=if(show)p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            else p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        p.alpha=if(show)1f else 0f
        runCatching{wm.updateViewLayout(box,p)}
    }
    private fun text(value:String,size:Float=13f)=word(value,size).apply{
        maxLines=1;ellipsize=TextUtils.TruncateAt.END;marqueeRepeatLimit=-1
        setHorizontallyScrolling(true);isSelected=false
    }
    private fun TextView.setChangedText(value:String) {
        if(text.toString()==value)return
        text=value
        // A short paused hint should start at the left edge even after a long marquee.
        if(!isSelected && scrollX!=0)scrollTo(0,scrollY)
    }
    private fun TextView.scrollWhileRunning(running:Boolean) {
        val mode=if(running)TextUtils.TruncateAt.MARQUEE else TextUtils.TruncateAt.END
        if(ellipsize!=mode)ellipsize=mode
        if(isSelected!=running)isSelected=running
    }
    private fun anchored(width:Int,height:Int):android.graphics.Rect {
        val xRange=(screenW-width-safe*2).coerceAtLeast(0)
        val yRange=(screenH-height-safe*2).coerceAtLeast(0)
        fun fraction(value:Float)=if(value.isFinite())value.coerceIn(0f,1f)else .5f
        val fx=when(edge()){
            "left"->0f
            "right"->1f
            else->fraction(prefs.getFloat("overlay_x",.91f))
        }
        val fy=when(edge()){
            "top"->0f
            "bottom"->1f
            else->fraction(prefs.getFloat("overlay_y",.08f))
        }
        val x=safe+(xRange*fx).toInt()
        val y=safe+(yRange*fy).toInt()
        return android.graphics.Rect(x,y,x+width,y+height)
    }
    private fun place(p:WindowManager.LayoutParams,rect:android.graphics.Rect){
        p.x=rect.left;p.y=rect.top;p.width=rect.width();p.height=rect.height()
    }

    private fun present(content:View,width:Int,height:Int,folded:Boolean,tear:Boolean,motion:Boolean) {
        val existing=root
        val box=existing?:OverlayTicket(context)
        val p=params?:WindowManager.LayoutParams(width,height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT).apply{gravity=Gravity.TOP or Gravity.LEFT}
        val prior=(if(existing!=null&&box.moving)box.visibleRect(p.x,p.y) else hitBounds).takeIf {
            existing!=null && windowVisible && !it.isEmpty && it.left>=0 && it.top>=0 &&
                it.right<=screenW && it.bottom<=screenH && motion && OverlayPaper.motion(context) }
        val target=if(folded && prior!=null && (prior.width()>width||prior.height()>height))
            box.foldedTarget(p.x,p.y,width,height)?.apply {
                offsetTo(left.coerceIn(safe,(screenW-width-safe).coerceAtLeast(safe)),
                    top.coerceIn(safe,(screenH-height-safe).coerceAtLeast(safe)))
            }?:anchored(width,height) else anchored(width,height)
        val envelope=android.graphics.Rect(target)
        if(prior!=null)envelope.union(prior)
        fun local(r:android.graphics.Rect)=android.graphics.Rect(r).apply{offset(-envelope.left,-envelope.top)}
        val from=prior?.let(::local)
        hitBounds=target
        place(p,envelope)
        params=p;root=box
        if(existing==null)windowVisible=true
        // Avoid window churn on every observation. Only a layout or dock change
        // resizes this single window, and its final frame is always clamped.
        runCatching {
            if(existing!=null)wm.updateViewLayout(box,p)
            box.replace(content,width,height,from,local(target),folded,tear,active(),from!=null) {
                if(root===box && hitBounds===target && envelope!=target) {
                    place(p,target)
                    if(box.isAttachedToWindow)runCatching{wm.updateViewLayout(box,p)}
                }
            }
            if(existing==null)wm.addView(box,p)
        }.onFailure {
            android.util.Log.w("BybusCruise","Overlay unavailable: "+it.javaClass.simpleName)
            close()
        }
    }

    private fun draggable(surface:View,label:String,tap:()->Unit){
        val d=dp(8).toFloat()
        var x0=0;var y0=0;var downX=0f;var downY=0f;var dragging=false
        surface.contentDescription=label
        surface.setOnClickListener { if(live())tap() }
        surface.setOnTouchListener { v,e->
            val p=params?:return@setOnTouchListener false
            val frame=root?:return@setOnTouchListener false
            when(e.actionMasked){
                MotionEvent.ACTION_DOWN->{
                    if(frame.moving || !live())return@setOnTouchListener false
                    downX=e.rawX;downY=e.rawY;x0=p.x;y0=p.y;dragging=false
                    v.isPressed=true
                    true
                }
                MotionEvent.ACTION_MOVE->{
                    if(e.pointerCount!=1){dragging=true;v.isPressed=false;return@setOnTouchListener true}
                    val dx=e.rawX-downX;val dy=e.rawY-downY
                    if(!dragging && dx*dx+dy*dy>=d*d){dragging=true;v.isPressed=false}
                    if(dragging && !frame.moving){
                        p.x=(x0+dx.toInt()).coerceIn(safe,(screenW-p.width-safe).coerceAtLeast(safe))
                        p.y=(y0+dy.toInt()).coerceIn(safe,(screenH-p.height-safe).coerceAtLeast(safe))
                        hitBounds.offsetTo(p.x,p.y)
                        runCatching{wm.updateViewLayout(frame,p)}
                    }
                    true
                }
                MotionEvent.ACTION_UP->{
                    v.isPressed=false
                    if(dragging){
                        savePosition()
                        val side=CruiseOverlayPlacement.edge(p.x,p.y,p.width,p.height,screenW,screenH,dp(34))
                        prefs.edit().putString("overlay_dock",side).apply()
                        if(page==FloatPage.Review)page=FloatPage.Bar
                        layoutKey=""
                        task?.let{update(it)}
                    }else if(e.eventTime-e.downTime<android.view.ViewConfiguration.getLongPressTimeout()*2L)v.performClick()
                    true
                }
                MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_POINTER_DOWN->{
                    v.isPressed=false;dragging=true;true
                }
                else->false
            }
        }
    }
    private fun savePosition(){
        val p=params?:return
        if(root?.moving==true)return
        val fx=(p.x-safe).toFloat()/(screenW-p.width-safe*2).coerceAtLeast(1)
        val fy=(p.y-safe).toFloat()/(screenH-p.height-safe*2).coerceAtLeast(1)
        prefs.edit().putFloat("overlay_x",fx.coerceIn(0f,1f)).putFloat("overlay_y",fy.coerceIn(0f,1f)).apply()
    }
    private fun collapse(to:Boolean){
        prefs.edit().putBoolean("overlay_collapsed",to).apply()
        show(FloatPage.Bar)
    }
    private fun rail(vertical:Boolean,narrow:Boolean,stacked:Boolean):LinearLayout {
        val bar=if(vertical)column().apply{gravity=Gravity.CENTER_HORIZONTAL}else row()
        val extra=if(stacked)row().apply{gravity=Gravity.CENTER}else bar
        val side=if(vertical)dp(60) else dp(48)
        fun add(v:View,w:Int=48,height:Int=48){
            (if(stacked && v!==badge)extra else bar).addView(v,lp(if(vertical)side else dp(w),dp(height)))
        }
        val emblem=CruiseOverlayBadge(context)
        badge=emblem
        draggable(emblem,"收起为图标，拖动移动"){collapse(true)}
        add(emblem)
        if(canStart()){
            val starter=paper.action(context,if(vertical)"开始\n巡航" else "开始巡航",
                paper.Pine,paper.Paper,glyph=if(vertical || narrow)null else "go"){
                if(live())show(FloatPage.Review)
            }.apply{
                contentDescription="开始巡航"
                if(!vertical)maxLines=1
                background=android.graphics.drawable.InsetDrawable(
                    GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(0xFF32715C.toInt(),0xFF164436.toInt()))
                        .apply{cornerRadius=dp(if(vertical)17 else 22).toFloat();setStroke(dp(1),0x374CB18F)},0,dp(3),0,dp(3))
            }
            bar.addView(starter,if(vertical)lp(side,dp(58))else lp(0,dp(48),1f).apply{marginStart=dp(7);marginEnd=dp(4)})
        } else {
            val stack=column().apply {
                gravity=Gravity.CENTER_VERTICAL
                setPadding(dp(9),0,dp(6),0)
                background=paper.fill(context,0xF2F8F9F0.toInt(),14)
                paper.feedback(this,14)
            }
            title=text("",if(vertical)13f else 14f).apply{typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)}
            subtitle=text("",12f).apply{setTextColor(paper.Soft);setPadding(0,dp(2),0,0)}
            stack.addView(title,lp(-1,-2))
            if(!vertical && !narrow)stack.addView(subtitle,lp(-1,-2))
            if(vertical)add(stack)else bar.addView(stack,lp(0,dp(42),1f).apply{marginStart=dp(7)})
            draggable(stack,"查看任务进度，拖动移动"){show(FloatPage.Progress)}
        }
        if(active()){
            val pause=button("pause","暂停巡航"){pauseOrResume()}
            toggle=pause;add(pause)
            if(stacked || !narrow || !solo())add(button("stop","结束巡航"){show(FloatPage.Stop)})
        }
        val on=smartMode()
        val helm=paper.action(context,"领航",if(on)paper.Pine else paper.Mint,if(on)paper.Gold else paper.Ink){
            toggleHelm()
        }.apply{
            maxLines=1
            contentDescription=if(on)"战斗领航已开启" else "战斗领航"
            background=android.graphics.drawable.InsetDrawable(
                paper.fill(context,if(on)paper.Pine else paper.Mint,18,if(on)0x92EFBD78.toInt() else 0),0,dp(6),0,dp(6))
        }
        add(helm,if(narrow)48 else 56)
        add(button("more","展开巡航菜单"){show(FloatPage.Menu)})
        if(stacked)return column().apply {
            addView(bar,lp(-1,dp(48)))
            addView(extra,lp(-1,dp(48)).apply{topMargin=dp(6)})
        }
        return bar
    }
    private fun install(folded:Boolean,offer:CruiseInactiveMirrorMigration.Offer?,animate:Boolean) {
        title=null;subtitle=null;badge=null;toggle=null;detailList=null;tasksView=null;detailKey=""
        review?.invalidateReview();review=null
        val density=context.resources.displayMetrics.density
        val spec=FloatLayout.fit(((screenW-2*safe)/density).toInt(),((screenH-2*safe)/density).toInt(),
            edge(),page,folded,active(),solo(),offer!=null,context.resources.configuration.fontScale>1.22f)
        val content=column()
        when {
            folded -> {
                val mark=CruiseOverlayBadge(context)
                badge=mark
                draggable(mark,"展开巡航浮窗，拖动移动"){collapse(false)}
                content.addView(mark,lp(-1,-1))
            }
            offer!=null -> {
                content.setPadding(dp(14),dp(5),dp(14),dp(12))
                content.addView(header("已有探索",allowBack=false),lp(-1,dp(46)))
                val copy=word(offer.description,14f,paper.Ink)
                content.addView(scrolled(copy),lp(-1,0,1f))
                val choices=row()
                fun respond(allow:Boolean) {
                    if(!live())return
                    val ok=runCatching{CruiseService.answerParkedMirror(context,offer,allow)}.getOrDefault(false)
                    if(!ok)toast("确认已过期，请重试")
                    refreshTask()
                }
                choices.addView(paper.action(context,"继续探索",paper.Pine,paper.Paper){respond(true)},lp(0,dp(48),1f))
                choices.addView(paper.action(context,"暂不继续"){respond(false)},lp(0,dp(48),1f).apply{marginStart=dp(8)})
                content.addView(choices,lp(-1,dp(48)).apply{topMargin=dp(6)})
            }
            page==FloatPage.Bar -> {
                content.gravity=Gravity.CENTER
                content.setPadding(dp(4),dp(4),dp(4),dp(4))
                content.addView(rail(spec.vertical,spec.tight,spec.stacked),lp(-1,-1))
            }
            else->{
                content.setPadding(dp(12),dp(5),dp(12),dp(11))
                when(page) {
                    FloatPage.Menu->menu(content,spec.tight)
                    FloatPage.Review-> {
                        val back=if(previous==FloatPage.Tasks)FloatPage.Tasks else FloatPage.Bar
                        val view=CruiseWindowReview(context,cancel={show(back)},edit={show(FloatPage.Tasks)},
                            valid={page==FloatPage.Review && live() && canStart()},completed={refreshTask()})
                        review=view
                        content.addView(view,lp(-1,-1))
                    }
                    FloatPage.Tasks->{
                        val pane=CruiseOverlayTasks(context,{show(FloatPage.Menu)},::openTasks){
                            if(canStart())show(FloatPage.Review)
                        }
                        tasksView=pane
                        content.addView(scrolled(pane),lp(-1,-1))
                    }
                    FloatPage.Mods->content.addView(CruiseOverlayMods(context){show(FloatPage.Menu)},lp(-1,-1))
                    FloatPage.Progress->{
                        content.addView(header("任务进度"))
                        val list=column()
                        detailList=list
                        content.addView(scrolled(list),lp(-1,0,1f))
                        if(active() && solo())content.addView(paper.action(context,"开始巡航",paper.Pine,paper.Paper,glyph="go"){
                            show(FloatPage.Review)
                        })
                    }
                    FloatPage.Display->displayOptions(content)
                    FloatPage.More->{
                        content.addView(header("更多选项"))
                        val list=column()
                        list.addView(paper.action(context,"收起为图标",paper.Tile,ink,glyph="hide"){collapse(true)})
                        list.addView(paper.action(context,"关闭悬浮窗",paper.Tile,ink,glyph="close"){
                            if(live()){
                                prefs.edit().putBoolean("overlay_enabled",false).apply()
                                close()
                                (context as? CruiseService)?.onOverlayHiddenByUser()
                            }
                        },lp(-1,dp(48)).apply{topMargin=dp(6)})
                        list.addView(paper.action(context,"关闭巡航功能",paper.Rose,paper.Clay,glyph="power"){
                            if(live()){CruiseSettings(context).enabled=false;close()}
                        },lp(-1,dp(48)).apply{topMargin=dp(6)})
                        content.addView(scrolled(list),lp(-1,0,1f))
                    }
                    FloatPage.Stop->{
                        content.addView(header(if(solo())"结束独立领航？" else "结束本次巡航？",to=FloatPage.Bar))
                        val note=word("停止自动操作，保留当前游戏与队伍配置。",14f,paper.Soft)
                        content.addView(scrolled(note),lp(-1,0,1f))
                        val id=task?.optString("id")
                        val actions=row()
                        actions.addView(paper.action(context,"确认结束",paper.Rose,paper.Clay){
                            if(live() && active() && task?.optString("id")==id) {
                                CruiseService.endDisplayed(context,id)
                                refreshTask()
                            }
                        },lp(0,dp(48),1f))
                        actions.addView(paper.action(context,"取消"){show(FloatPage.Bar)},
                            lp(0,dp(48),1f).apply{marginStart=dp(8)})
                        content.addView(actions)
                    }
                    FloatPage.Bar->Unit
                }
            }
        }
        val view=if(page!=FloatPage.Bar && page!=FloatPage.Stop && !folded && offer==null)OverlayGuide(context,content) else content
        present(view,dp(spec.width),dp(spec.height),folded,
            !spec.vertical && !spec.stacked && !folded && page==FloatPage.Bar && offer==null,animate)
    }

    private fun scrolled(view:View)=OverlayScroll(context).apply{
        isFillViewport=false
        isVerticalScrollBarEnabled=false
        overScrollMode=View.OVER_SCROLL_IF_CONTENT_SCROLLS
        addView(view,ViewGroup.LayoutParams(-1,-2))
    }
    private fun header(name:String,allowBack:Boolean=true,to:FloatPage=FloatPage.Menu):LinearLayout {
        val bar=row()
        if(allowBack)bar.addView(button("left","返回上一层"){show(to)})
        val label=word(name,16f,ink,true)
        label.maxLines=1;label.ellipsize=TextUtils.TruncateAt.END
        draggable(label,name){ }
        bar.addView(label,lp(0,dp(48),1f))
        when(page){
            FloatPage.Display->bar.tutorial("game-orientation")
            FloatPage.Progress->bar.tutorial("run")
            FloatPage.More->bar.tutorial("background")
            else->Unit
        }
        if(allowBack)bar.addView(button("close","收起巡航菜单"){show(FloatPage.Bar)})
        return bar
    }

    private fun menu(parent:LinearLayout,tight:Boolean) {
        val header=row()
        val emblem=CruiseOverlayBadge(context)
        badge=emblem
        draggable(emblem,"收起为图标，拖动移动"){collapse(true)}
        header.addView(emblem,lp(dp(48),dp(48)).apply{marginEnd=dp(5)})
        val status=word(if(solo())"战斗领航" else if(active())"本次巡航" else "巡航待命",16f,ink,true)
        draggable(status,"拖动移动悬浮窗"){ }
        header.addView(status,lp(0,dp(48),1f))
        header.tutorial("floating")
        header.addView(button("close","收起巡航菜单"){show(FloatPage.Bar)})
        parent.addView(header)
        val body=column()
        val main=row()
        if(canStart()){
            main.addView(paper.action(context,"开始巡航",paper.Pine,paper.Paper,glyph="go"){
                show(FloatPage.Review)
            },lp(0,dp(48),1.36f))
        } else {
            val group=column().apply{
                gravity=Gravity.CENTER_VERTICAL
                setPadding(dp(9),dp(5),dp(8),dp(5))
                background=paper.fill(context,paper.Mint)
                paper.feedback(this)
                setOnClickListener{show(FloatPage.Progress)}
            }
            title=text("",14f).apply{typeface=Typeface.DEFAULT_BOLD}
            subtitle=text("",12f).apply{setTextColor(paper.Soft)}
            group.addView(title);group.addView(subtitle)
            main.addView(group,lp(0,dp(54),1.4f))
        }
        if(active()){
            val btn=button("pause","暂停巡航"){pauseOrResume()}
            toggle=btn
            main.addView(btn)
            main.addView(button("stop","结束巡航"){show(FloatPage.Stop)})
        } else {
            main.addView(paper.action(context,"领航",paper.Mint,ink,glyph=if(tight)null else "helm"){
                toggleHelm()
            },lp(0,dp(48),1f).apply{marginStart=dp(8)})
        }
        body.addView(main,lp(-1,-2).apply{topMargin=dp(2);bottomMargin=dp(8)})
        val shortcuts=buildList<Triple<String,String,()->Unit>> {
            add(Triple("tasks","任务设置"){show(FloatPage.Tasks)})
            add(Triple("mods","Mod 与音乐"){show(FloatPage.Mods)})
            add(Triple("screen","游戏画面"){show(FloatPage.Display)})
            if(SystemGameActivity.running())add(Triple("screen","返回全屏"){show(FloatPage.Bar);SystemGameActivity.fullScreen()})
            else add(Triple("home","缩小到首页"){embed()})
            if(active()) {
                add(Triple("progress","任务进度"){show(FloatPage.Progress)})
                add(Triple("helm",if(smartMode())"关闭领航" else "开启领航"){toggleHelm()})
            }
            if(CruiseShade.active(task))add(Triple("moon","息屏挂机"){blackout()})
            add(Triple("more","更多设置"){show(FloatPage.More)})
        }
        val count=if(tight)2 else 3
        shortcuts.chunked(count).forEach { entries->
            val bar=row()
            for((i,entry) in entries.withIndex()) {
                val (key,label,click)=entry
                val isReturn=key=="home"
                val group=column().apply{
                    gravity=Gravity.CENTER
                    contentDescription=label
                    background=paper.fill(context,if(isReturn)paper.Mint else 0xC8FFFFFF.toInt(),15,paper.Line)
                    paper.feedback(this)
                    setOnClickListener{if(live())click()}
                }
                val pic=ImageView(context).apply{
                    setImageDrawable(OverlayVector(context,key,if(isReturn)paper.Moss else paper.Pine,21))
                }
                group.addView(pic,lp(dp(23),dp(23)))
                group.addView(word(label,13f,ink,true).apply{
                    gravity=Gravity.CENTER;maxLines=2
                },lp(-1,-2).apply{topMargin=dp(4)})
                bar.addView(group,lp(0,dp(if(tight)70 else 62),1f).apply{if(i>0)marginStart=dp(6)})
            }
            body.addView(bar,lp(-1,-2).apply{bottomMargin=dp(6)})
        }
        parent.addView(scrolled(body),lp(-1,0,1f))
    }

    private fun embed(){
        runCatching{windows.write(3)}.onSuccess{
            windowMode=3
            resetMenu()
            setVisible(false)
        }.onFailure{toast("无法切换到首页，请重试")}
    }
    private fun blackout(){
        show(FloatPage.Bar)
        runCatching { context.startActivity(Intent(context,CruiseShadeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
            .onFailure { toast("无法打开息屏界面，请回到 BYBUS 重试") }
    }
    private fun pauseOrResume(){
        val s=task?:return
        if(!live() || !active())return
        if(s.optString("status")=="paused") {
            if(!CruiseService.resume(context))toast("请回到游戏，等画面就绪再继续")
        }else CruiseService.pause(context,"已暂停")
    }
    private fun displayOptions(parent:LinearLayout) {
        parent.addView(header("游戏画面"))
        val content=column()
        if(!SystemGameActivity.running() && task?.optBoolean("systemMultiWindow")!=true) {
            content.addView(paper.action(context,"应用内分栏",paper.Tile,ink,glyph="screen"){
                if(!live())return@action
                runCatching { windows.write(2) }.onSuccess {
                    windowMode=2
                    resetMenu()
                    setVisible(false)
                }.onFailure {toast("无法切换分栏，请重试")}
            },lp(-1,dp(46)).apply{bottomMargin=dp(5)})
        }
        if(SystemGameActivity.running()) {
            content.addView(paper.action(context,"返回全屏",paper.Mint,ink,glyph="screen"){
                show(FloatPage.Bar)
                SystemGameActivity.fullScreen()
            },lp(-1,dp(46)))
        } else if(task?.optBoolean("systemMultiWindow")!=true && SystemGameActivity.supported(context)) {
            val name=if(SystemGameActivity.freeform(context))"切换系统小窗" else "系统小窗 · 画中画"
            content.addView(paper.action(context,name,paper.Mint,ink,glyph="shrink"){
                val pid=task?.optInt("windowPid")?:0
                if(!live()||pid<=0)return@action toast("请先回到游戏")
                runCatching { windows.requestSystemWindow(pid) }.onSuccess {
                    show(FloatPage.Bar)
                }.onFailure {toast("暂时无法打开系统小窗")}
            },lp(-1,dp(46)))
        }
        fun choices(label:String,values:List<Int>,activeValue:Int,format:(Int)->String,onPick:(Int)->Unit){
            content.addView(word(label,14f,ink,true).apply{setPadding(dp(4),dp(12),0,dp(6))})
            values.chunked(3).forEach {set->
                val line=row()
                set.forEach { value->
                    val on=activeValue==value
                    val choice=paper.action(context,format(value),if(on)paper.Pine else paper.Tile,if(on)paper.Paper else ink){
                        if(live())runCatching{onPick(value)}.onSuccess{show(FloatPage.Display)}
                            .onFailure{toast("未能保存画面设置，请重试")}
                    }
                    choice.isSelected=on
                    line.addView(choice,lp(0,dp(48),1f).apply{setMargins(dp(2),0,dp(2),dp(4))})
                }
                content.addView(line)
            }
        }
        val files=context.filesDir.toPath()
        val store=com.example.limbuszhcn.container.GameResolutionStore(files)
        choices("分辨率",listOf(100,75,50),store.read().percent,{"$it%"}){
            store.write(store.read().copy(percent=it))
        }
        val rate=com.example.limbuszhcn.container.GameFrameRateStore(files)
        choices("帧率上限",com.example.limbuszhcn.container.GameFrameRateStore.choices,
            com.example.limbuszhcn.container.GameFrameRateStore.read(context),{if(it==0)"跟随" else "$it FPS"},rate::write)
        parent.addView(scrolled(content),lp(-1,0,1f))
    }
    private fun openTasks(tab:Int,profile:String?) {
        runCatching { context.startActivity(Intent(context,AutomationActivity::class.java).putExtra("tab",tab).apply{
            profile?.let{putExtra("edit_profile",it)}
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
            .onFailure { toast("无法打开 BYBUS 设置") }
    }
    private fun updateDetails(state:JSONObject) {
        val list=detailList?:return
        val rows=CruiseProgress.tasks(state);val key=rows.toString()
        if(key==detailKey)return
        detailKey=key;list.removeAllViews()
        rows.forEach {item->
            val row=LinearLayout(context).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(4),dp(8),dp(8),dp(8))}
            row.addView(CruiseTaskMark(context,item.icon),LinearLayout.LayoutParams(dp(32),dp(32)))
            val words=LinearLayout(context).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(8),0,0,0)}
            words.addView(text(item.title,13f).apply{scrollWhileRunning(item.state=="current");typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)})
            words.addView(text(item.detail,12f).apply{scrollWhileRunning(item.state=="current");setTextColor(0xFF66756B.toInt());setPadding(0,dp(4),0,0)})
            if(list.childCount==0)row.tag="tour/首项状态"
            row.addView(words,LinearLayout.LayoutParams(0,-2,1f));list.addView(row,LinearLayout.LayoutParams(-1,dp(56)))
        }
    }
    fun close(){
        resetMenu()
        root?.let{box->box.cleanup();runCatching{wm.removeView(box)}}
        root=null;params=null;title=null;subtitle=null;toggle=null;badge=null
        detailList=null;tasksView=null;detailKey="";windowVisible=false
        hitBounds.setEmpty()
    }
}
