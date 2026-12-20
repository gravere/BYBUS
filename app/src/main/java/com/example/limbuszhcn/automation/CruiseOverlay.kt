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

/** Own bounded window only. Never intercepts touches outside the bar. Main-thread confined. */
internal class CruiseOverlay(private val context:Context) {
    private val wm=context.getSystemService(WindowManager::class.java)
    private val prefs=CruiseSettings(context).preferences
    private var root:LinearLayout?=null
    private var title:TextView?=null
    private var subtitle:TextView?=null
    private var toggle:CruiseOverlayButton?=null
    private var badge:CruiseOverlayBadge?=null
    private var params:WindowManager.LayoutParams?=null
    private var layoutKey=""
    private var task:JSONObject?=null
    private var gameVisible=false
    private var windowVisible=false
    private fun toggleHelm(){
        val active=CruiseRecovery.unfinished(task)
        val expected=if(active)task?.optString("id")else null
        runCatching{CruiseService.switchSmart(context,expected,smartMode()==null)}
            .onSuccess{
                details=false;resolutionMenu=false;tasksMenu=false;modsMenu=false
                (CruiseService.snapshot(context)?:task)?.let{update(it)}
            }
            .onFailure{Toast.makeText(context,it.message?:"战斗状态已改变",Toast.LENGTH_SHORT).show()}
    }
    private fun smartMode():String? {
        val state=task?.takeIf{CruiseRecovery.unfinished(it)}?:return null
        val smart=state.optJSONObject("smartNext")?:state.optJSONObject("battleOptions")?.optJSONObject("smart")
        return smart?.takeIf{it.optBoolean("enabled")}?.let{"active"}
    }
    private var details=false
    private var resolutionMenu=false
    private var tasksMenu=false
    private var reviewOnOpen=false
    private var modsMenu=false
    private var tasksView:CruiseOverlayTasks?=null
    private var detailList:LinearLayout?=null
    private var detailKey=""
    private var screenW=1
    private var screenH=1
    private val ink=Color.rgb(30,73,60)
    private fun dp(n:Int)=(n*context.resources.displayMetrics.density+.5f).toInt()
    fun update(state:JSONObject,visible:Boolean=gameVisible) {
        if(tasksMenu && !CruiseRecovery.unfinished(task) && CruiseRecovery.unfinished(state)) {
            tasksMenu=false;reviewOnOpen=false;details=false
        }
        task=state
        gameVisible=visible
        if(!CruiseSettings(context).enabled||!prefs.getBoolean("overlay_enabled",true)||!Settings.canDrawOverlays(context)) {close();return}
        CruiseShade.check(state)
        if(!visible||CruiseShade.visible){tasksView?.dismissReview();setVisible(false);return}
        val metrics=android.util.DisplayMetrics().also {wm.defaultDisplay.getRealMetrics(it)}
        screenW=metrics.widthPixels;screenH=metrics.heightPixels
        val parkedOffer=CruiseInactiveMirrorMigration.visibleOffer(state,android.os.SystemClock.elapsedRealtime())
        val collapsed=prefs.getBoolean("overlay_collapsed",false)&&parkedOffer==null
        val edge=prefs.getString("overlay_dock","auto")?:"auto"
        val horizontal=CruiseOverlayPlacement.horizontal(edge,screenW,screenH)
        val active=CruiseRecovery.unfinished(state)
        val key="$screenW/$screenH/$collapsed/$edge/$details/$active/${CruiseShade.active(state)}/$resolutionMenu/$tasksMenu/$modsMenu/${smartMode()}/${parkedOffer?.nonce}"
        if(root==null||layoutKey!=key) {layoutKey=key;create(collapsed,horizontal,parkedOffer)}
        setVisible(true)
        val headline=if(collapsed) "巡航" else if(!active)"巡航待命" else if(state.optString("status")=="paused")"巡航已暂停"
            else if(CruiseProgress.navigatorWaiting(state))"领航待命"
            else if(state.optBoolean("smartOnly"))"战斗领航"
            else CruiseProgress.location(state)?:CruisePlanRunner.progress(state)?:
                if(state.optString("status")=="waiting")"准备进入游戏" else "巡航进行中"
        val running=active&&state.optString("status") in setOf("running","recovering")
        title?.scrollWhileRunning(running)
        subtitle?.scrollWhileRunning(running)
        title?.setChangedText(headline)
        badge?.update(state)
        subtitle?.setChangedText(if(active)state.optString("label","准备中") else "选择配置，开始下一次任务")
        updateDetails(state)
        tasksView?.updateActive(active)
        toggle?.apply {
            action=if(state.optString("status")=="paused")"play" else "pause"
            contentDescription=if(action=="play")"继续巡航" else "暂停巡航"
        }
        params?.let{p->
            val alpha=prefs.getFloat("overlay_opacity",.92f).coerceIn(.35f,1f)
            if(p.alpha!=alpha){p.alpha=alpha;root?.let{runCatching{wm.updateViewLayout(it,p)}}}
        }
    }
    private fun setVisible(show:Boolean) {
        val view=root?:return
        val p=params?:return
        if(windowVisible==show)return
        windowVisible=show
        view.visibility=if(show)View.VISIBLE else View.INVISIBLE
        if(show)tasksView?.refreshVisibleList()
        p.flags=if(show)p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            else p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        p.alpha=if(show)prefs.getFloat("overlay_opacity",.92f).coerceIn(.35f,1f) else 0f
        runCatching{wm.updateViewLayout(view,p)}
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
    private fun text(value:String,size:Float=13f)=TextView(context).apply {
        text=value;textSize=size;setTextColor(ink);gravity=Gravity.CENTER_VERTICAL
        maxLines=1;ellipsize=TextUtils.TruncateAt.END;marqueeRepeatLimit=-1
        setHorizontallyScrolling(true);isSelected=false;includeFontPadding=false
    }
    private fun button(action:String,description:String,click:()->Unit)=CruiseOverlayButton(context,action,description,click).apply {
        layoutParams=LinearLayout.LayoutParams(dp(48),dp(48))
    }
    private fun create(collapsed:Boolean,horizontal:Boolean,parkedOffer:CruiseInactiveMirrorMigration.Offer?) {
        val existing=root
        title=null;subtitle=null;toggle=null;badge=null
        val box=(existing?:LinearLayout(context)).apply {
            removeAllViews()
            orientation=LinearLayout.VERTICAL
            gravity=Gravity.CENTER_VERTICAL;val inset=if(collapsed)0 else dp(8);setPadding(inset,inset,inset,inset)
            background=if(collapsed)null else GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(0xFFFAFCF7.toInt(),0xFFEBF1E9.toInt())).apply{
                cornerRadius=dp(24).toFloat();setStroke(dp(1),0x9997AFA0.toInt())}
            elevation=if(collapsed)0f else dp(5).toFloat()
        }
        val wide=horizontal||collapsed||details||parkedOffer!=null
        val width=(if(collapsed)dp(48) else if(details||parkedOffer!=null)dp(380) else if(horizontal)dp(420) else dp(144)).coerceAtMost(screenW-dp(16))
        val bar=LinearLayout(context).apply {orientation=if(wide)LinearLayout.HORIZONTAL else LinearLayout.VERTICAL;gravity=Gravity.CENTER_VERTICAL}
        box.addView(bar,LinearLayout.LayoutParams(-1,-2))
        val info=LinearLayout(context).apply {orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(6),dp(6),dp(6),dp(6))}
        if(collapsed) {
            info.setPadding(0,0,0,0)
            badge=CruiseOverlayBadge(context);info.addView(badge,LinearLayout.LayoutParams(dp(48),dp(48)))
        } else {title=text("巡航",14f).apply{typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)};info.addView(title)}
        if(!collapsed) {subtitle=text("准备中",12f).apply{setTextColor(0xFF56675F.toInt());setPadding(0,dp(5),0,0)};info.addView(subtitle)}
        bar.addView(info,if(wide)LinearLayout.LayoutParams(0,-2,1f) else LinearLayout.LayoutParams(-1,-2))
        info.contentDescription=if(CruiseRecovery.unfinished(task))"查看巡航任务进度" else "展开巡航选项"
        info.setOnClickListener {
            savePosition()
            details=if(collapsed)!CruiseRecovery.unfinished(task) else !details
            if(!details){resolutionMenu=false;tasksMenu=false;modsMenu=false}
            prefs.edit().putBoolean("overlay_collapsed",false).apply()
            task?.let{update(it)}
        }
        var downX=0f;var downY=0f;var x=0;var y=0;var dragging=false
        info.setOnTouchListener {v,event->
            val p=params?:return@setOnTouchListener false
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN->{downX=event.rawX;downY=event.rawY;x=p.x;y=p.y;dragging=false;true}
                MotionEvent.ACTION_MOVE->{val dx=event.rawX-downX;val dy=event.rawY-downY
                    if(kotlin.math.abs(dx)+kotlin.math.abs(dy)>dp(6))dragging=true
                    if(dragging){p.x=(x+dx.toInt()).coerceIn(0,(screenW-box.width).coerceAtLeast(0));p.y=(y+dy.toInt()).coerceIn(0,(screenH-box.height).coerceAtLeast(0));runCatching{wm.updateViewLayout(box,p)}};true}
                MotionEvent.ACTION_UP->{if(dragging){
                    savePosition()
                    val edge=CruiseOverlayPlacement.edge(p.x,p.y,box.width,box.height,screenW,screenH,dp(40))
                    prefs.edit().putString("overlay_dock",edge).apply();task?.let{update(it)}
                } else v.performClick();true}
                MotionEvent.ACTION_CANCEL->{if(dragging)savePosition();true}
                else->false
            }
        }
        if(!collapsed) {
            val actions=LinearLayout(context).apply {orientation=if(wide)LinearLayout.HORIZONTAL else LinearLayout.VERTICAL;gravity=Gravity.CENTER}
            if(CruiseRecovery.unfinished(task)) {
                toggle=button("pause","暂停巡航") {task?.let {if(it.optString("status")=="paused") {
                    if(parkedOffer!=null)Toast.makeText(context,"请先确认是否继续探索",Toast.LENGTH_SHORT).show()
                    else if(!CruiseService.resume(context))Toast.makeText(context,"游戏画面尚未就绪，请先返回游戏",Toast.LENGTH_SHORT).show()
                } else CruiseService.pause(context,"已暂停")}}
                actions.addView(toggle)
                actions.addView(button("stop","结束巡航"){CruiseService.end(context) })
            } else if(!tasksMenu) {
                actions.addView(text("开始巡航",13f).apply {
                    gravity=Gravity.CENTER
                    setTypeface(typeface,Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    background=GradientDrawable().apply{cornerRadius=dp(13).toFloat();setColor(0xFF276149.toInt())}
                    setOnClickListener { showTasks(review=true) }
                },LinearLayout.LayoutParams(dp(88),dp(40)).apply {
                    if(actions.orientation==LinearLayout.HORIZONTAL)marginEnd=dp(6) else bottomMargin=dp(6)
                })
            }
            actions.addView(text("领航",13f).apply {
                isSingleLine=true
                setPadding(0,0,0,0)
                val enabledMode=smartMode()!=null
                contentDescription=if(enabledMode)"战斗领航已开启" else "战斗领航"
                gravity=Gravity.CENTER
                setTypeface(typeface,android.graphics.Typeface.BOLD)
                setTextColor(if(enabledMode)0xFFFFFFFF.toInt() else 0xFF245944.toInt())
                background=GradientDrawable().apply{cornerRadius=dp(13).toFloat();setColor(if(enabledMode)0xFF276149.toInt() else 0x16276149)}
                setOnClickListener{
                    toggleHelm()
                }
            },LinearLayout.LayoutParams(dp(48),dp(40)))
            actions.addView(button(CruiseOverlayPlacement.arrow(prefs.getString("overlay_dock","auto")?:"auto",false),"收起巡航状态条"){savePosition();details=false;resolutionMenu=false;tasksMenu=false;modsMenu=false;prefs.edit().putBoolean("overlay_collapsed",true).apply();task?.let{update(it)}})
            bar.addView(actions)
        }
        if(parkedOffer!=null) {
            val summary=TextView(context).apply {
                text=parkedOffer.description;textSize=13f;setTextColor(ink);setPadding(dp(7),dp(5),dp(7),dp(8))
            }
            box.addView(summary,LinearLayout.LayoutParams(-1,-2))
            val choices=LinearLayout(context).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER}
            for((label,accept) in listOf("继续探索" to true,"暂不继续" to false)) {
                val choice=TextView(context).apply {
                    text=label;textSize=13f;gravity=Gravity.CENTER
                    setTextColor(if(accept)Color.WHITE else ink)
                    background=GradientDrawable().apply{
                        setColor(if(accept)0xFF276149.toInt() else 0x121E493C)
                        cornerRadius=dp(12).toFloat()
                    }
                    setOnClickListener {
                        val ok=runCatching{CruiseService.answerParkedMirror(context,parkedOffer,accept)}.getOrDefault(false)
                        if(!ok)Toast.makeText(context,"确认已过期，请重试",Toast.LENGTH_SHORT).show()
                        CruiseService.snapshot(context)?.let{update(it)}
                    }
                }
                choices.addView(choice,LinearLayout.LayoutParams(0,dp(44),1f).apply{marginStart=dp(4);marginEnd=dp(4)})
            }
            box.addView(choices,LinearLayout.LayoutParams(-1,-2))
        }
        detailList=null;detailKey="";tasksView=null
        if(details&&!collapsed&&modsMenu) {
            box.addView(CruiseOverlayMods(context,{modsMenu=false;task?.let{update(it)}}),
                LinearLayout.LayoutParams(-1,minOf(dp(500),(screenH-dp(110)).coerceAtLeast(dp(100)))))
        } else if(details&&!collapsed) {
            val list=LinearLayout(context).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(4),dp(8),dp(4),dp(4))}
            val content=LinearLayout(context).apply{orientation=LinearLayout.VERTICAL;addView(list)}
            val scroll=ScrollView(context).apply {isFillViewport=false;addView(content);isVerticalScrollBarEnabled=false}
            val count=task?.let{CruiseProgress.tasks(it).size}?:1
            val contentHeight=when { tasksMenu->dp(500);resolutionMenu->dp(480);else->dp(count*56+324) }
            box.addView(scroll,LinearLayout.LayoutParams(-1,minOf(contentHeight,(screenH-dp(110)).coerceAtLeast(dp(100)))))
            detailList=if(resolutionMenu||tasksMenu)null else list
            fun menu(label:String,danger:Boolean=false,action:()->Unit) {
                val row=text(label,14f).apply {
                    gravity=Gravity.CENTER;setTextColor(if(danger)0xFFB33D38.toInt() else ink)
                    background=GradientDrawable().apply{cornerRadius=dp(14).toFloat();setColor(if(danger)0x0FB33D38 else 0x121E493C)}
                    setOnClickListener{action()}
                }
                content.addView(row,LinearLayout.LayoutParams(-1,dp(46)).apply{topMargin=dp(6)})
            }
            if(tasksMenu) {
                val pane=CruiseOverlayTasks(context,{tasksMenu=false;task?.let{update(it)}},::openTasks,
                    reviewOnOpen&&!CruiseRecovery.unfinished(task))
                reviewOnOpen=false
                tasksView=pane
                content.addView(pane,LinearLayout.LayoutParams(-1,-2))
            } else if(resolutionMenu) {
                val store=com.example.limbuszhcn.container.GameResolutionStore(context.filesDir.toPath())
                val selected=store.read()
                listOf(100 to "原始",75 to "均衡",50 to "低分辨率").forEach{(percent,label)->
                    menu("${if(selected.percent==percent)"✓  " else ""}$label · $percent%") {
                        runCatching{store.write(selected.copy(percent=percent))}.onSuccess{
                            layoutKey="";task?.let{update(it)}
                        }.onFailure{Toast.makeText(context,"保存失败，请重试",Toast.LENGTH_SHORT).show()}
                    }
                }
                val rateStore=com.example.limbuszhcn.container.GameFrameRateStore(context.filesDir.toPath())
                val rate=com.example.limbuszhcn.container.GameFrameRateStore.read(context)
                com.example.limbuszhcn.container.GameFrameRateStore.choices.forEach { fps ->
                    menu("${if(rate==fps)"✓  " else ""}${if(fps==0)"帧率 · 跟随游戏" else "帧率 · $fps FPS"}") {
                        runCatching{rateStore.write(fps)}.onSuccess{layoutKey="";task?.let{update(it)}}
                            .onFailure{Toast.makeText(context,"保存帧率失败，请重试",Toast.LENGTH_SHORT).show()}
                    }
                }
                menu("返回任务") {resolutionMenu=false;task?.let{update(it)}}
            } else {
                menu(if(smartMode()!=null)"关闭战斗领航" else "开启战斗领航") {toggleHelm()}
                menu("任务设置") {showTasks(review=false)}
                menu("Mod 与背景音乐") {modsMenu=true;task?.let{update(it)}}
                if(CruiseShade.active(task))menu("息屏挂机 · 双击返回") {
                    details=false;layoutKey=""
                    runCatching { context.startActivity(Intent(context,CruiseShadeActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
                        .onFailure { Toast.makeText(context,"无法打开息屏界面，请回到 BYBUS 后重试",Toast.LENGTH_SHORT).show() }
                }
                menu("游戏画面") {resolutionMenu=true;task?.let{update(it)}}
                menu("关闭悬浮窗") {
                    savePosition();details=false;tasksMenu=false;resolutionMenu=false;modsMenu=false
                    prefs.edit().putBoolean("overlay_enabled",false).apply();close()
                    (context as? CruiseService)?.onOverlayHiddenByUser()
                }
                menu("关闭巡航",true) {CruiseSettings(context).enabled=false;close()}
            }
        }
        val p=WindowManager.LayoutParams(width,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT).apply {gravity=Gravity.TOP or Gravity.LEFT;alpha=prefs.getFloat("overlay_opacity",.92f).coerceIn(.35f,1f)}
        params=p;root=box;windowVisible=true;box.visibility=View.VISIBLE
        p.x=((screenW-width).coerceAtLeast(0)*prefs.getFloat("overlay_x",.95f).coerceIn(0f,1f)).toInt()
        p.y=((screenH-dp(130)).coerceAtLeast(0)*prefs.getFloat("overlay_y",.12f).coerceIn(0f,1f)).toInt()
        runCatching{if(existing==null)wm.addView(box,p) else wm.updateViewLayout(box,p)}.onFailure{
            android.util.Log.w("BybusCruise","Overlay unavailable: "+it.javaClass.simpleName)
            root=null;params=null
        }
        box.post {if(root===box&&params===p){
            val right=(screenW-box.width).coerceAtLeast(0);val bottom=(screenH-box.height).coerceAtLeast(0)
            p.x=p.x.coerceIn(0,right);p.y=p.y.coerceIn(0,bottom)
            when(prefs.getString("overlay_dock","auto")) {
                "left"->p.x=0;"right"->p.x=right;"top"->p.y=0;"bottom"->p.y=bottom
            }
            runCatching{wm.updateViewLayout(box,p)}
        }}
    }
    private fun showTasks(review:Boolean) {
        if(review && CruiseRecovery.unfinished(task))return
        details=true;tasksMenu=true;resolutionMenu=false;modsMenu=false
        reviewOnOpen=review
        task?.let{update(it)}
    }
    private fun openTasks(tab:Int,profile:String?) {
        runCatching { context.startActivity(Intent(context,AutomationActivity::class.java).putExtra("tab",tab).apply{profile?.let{putExtra("edit_profile",it)}}
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
            .onFailure { Toast.makeText(context,"无法打开 BYBUS 设置",Toast.LENGTH_SHORT).show() }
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
            words.addView(text(item.detail,11f).apply{scrollWhileRunning(item.state=="current");setTextColor(0xFF66756B.toInt());setPadding(0,dp(4),0,0)})
            row.addView(words,LinearLayout.LayoutParams(0,-2,1f));list.addView(row,LinearLayout.LayoutParams(-1,dp(56)))
        }
    }
    private fun savePosition() {val p=params?:return;val v=root?:return
        prefs.edit().putFloat("overlay_x",p.x.toFloat()/(screenW-v.width).coerceAtLeast(1))
            .putFloat("overlay_y",p.y.toFloat()/(screenH-v.height).coerceAtLeast(1)).apply()
    }
    fun close(){root?.let{runCatching{wm.removeView(it)}};root=null;params=null;title=null;subtitle=null;toggle=null;badge=null;detailList=null;tasksView=null;detailKey="";windowVisible=false}
}
