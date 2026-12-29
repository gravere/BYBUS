package com.example.limbuszhcn.automation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Disposable Android UI fixture only. Never opens the game or starts an actual service. */
class CruiseFloatingTicketTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val app=instrumentation.targetContext.applicationContext
    private fun <T> ui(block:()->T):T {
        val task=java.util.concurrent.FutureTask(block)
        instrumentation.runOnMainSync(task)
        return task.get()
    }
    private fun waitFor(message:String,ready:()->Boolean){
        repeat(100){
            if(ready())return
            Thread.sleep(55)
        }
        fail(message)
    }
    private fun nodes(v:View):List<View> = listOf(v)+if(v is ViewGroup)
        (0 until v.childCount).flatMap{nodes(v.getChildAt(it))} else emptyList()
    private fun root()=WindowInspector.getGlobalWindowViews().filterIsInstance<OverlayTicket>().firstOrNull()
    private fun find(label:String):View? {
        val ticket=root()?:return null
        if(ticket.moving || !ticket.isShown)return null
        return nodes(ticket).firstOrNull {it.isShown && (it.contentDescription==label || (it as? TextView)?.text==label)}
    }
    private fun await(label:String)=waitFor(label){ui{find(label)!=null}}
    private fun click(label:String) {
        await(label)
        ui {
            val view=requireNotNull(find(label))
            assertTrue(label,view.isEnabled)
            assertTrue(label,view.performClick())
        }
    }
    private fun touch(label:String) {
        await(label)
        val xy=ui {
            val view=requireNotNull(find(label))
            val rect=android.graphics.Rect()
            check(view.getGlobalVisibleRect(rect))
            val pos=IntArray(2)
            view.getLocationOnScreen(pos)
            (pos[0]+view.width*.5f) to (pos[1]+view.height*.5f)
        }
        val down=android.os.SystemClock.uptimeMillis()
        for(stage in listOf(android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_UP)){
            val event=android.view.MotionEvent.obtain(down,android.os.SystemClock.uptimeMillis(),stage,xy.first,xy.second,0)
            event.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
            try { assertTrue(instrumentation.uiAutomation.injectInputEvent(event,true)) }
            finally {event.recycle()}
            if(stage==android.view.MotionEvent.ACTION_DOWN)Thread.sleep(65)
        }
    }
    private fun capture(name:String) {
        instrumentation.waitForIdleSync()
        Thread.sleep(135)
        val image=requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        val file=File(app.getExternalFilesDir(null),"floating-"+name+"-"+image.width+".png")
        file.outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
        image.recycle()
    }

    @Test fun playSymbolAndTextShareTheSameVisibleCenterEvenWithTextViewScroll() {
        assumeTrue(Build.VERSION.SDK_INT>=29 && Build.HARDWARE in setOf("ranchu","goldfish"))
        ui {
            val factor=app.resources.displayMetrics.density
            val w=(152*factor).toInt();val h=(48*factor).toInt()
            val action=OverlayPaper.action(app,"开始巡航",OverlayPaper.Pine,OverlayPaper.Paper,glyph="go"){}
            action.layoutParams=ViewGroup.LayoutParams(w,h)
            action.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
            action.layout(0,0,w,h)
            // Mirror ViewGroup's scroll-origin translation. The drawable and
            // type must have the same measured bounds at either viewport origin.
            for(origin in listOf(0,197)) {
                val bmp=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
                val c=android.graphics.Canvas(bmp)
                action.scrollTo(origin,0);c.translate(-origin.toFloat(),0f)
                action.draw(c)
                val lit=(0 until w).filter{x->(h/4 until 3*h/4).any{y->Color.red(bmp.getPixel(x,y))>195}}
                assertTrue("caption or icon absent",lit.isNotEmpty())
                val span=lit.last()-lit.first()+1
                val text=action.paint.measureText(action.text.toString())
                assertTrue("play glyph missing $span / $text",span>text+10*factor)
                assertTrue("start content off centre",kotlin.math.abs(lit.first()+lit.last()+1-w)<=7*factor)
                bmp.recycle()
            }
        }
    }

    @Test fun confirmationChecksTheVisibleGameAndDispatchesExactlyTheReviewedPlan() {
        assumeTrue(Build.VERSION.SDK_INT>=29 && Build.HARDWARE in setOf("ranchu","goldfish"))
        assumeTrue(Settings.canDrawOverlays(app))
        assumeTrue(Build.VERSION.SDK_INT<33 ||
            app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)==android.content.pm.PackageManager.PERMISSION_GRANTED)
        // Isolate both storage and service delivery. No guest, live team or
        // real automation service is used by this positive dispatch case.
        val dir=java.nio.file.Files.createTempDirectory(app.cacheDir.toPath(),"ticket-review-").toFile()
        val calls=java.util.concurrent.atomic.AtomicInteger()
        val preference="review-"+dir.name
        val prefs=java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val host=object:android.content.ContextWrapper(app) {
            override fun getApplicationContext():Context=this
            override fun getFilesDir():File=dir
            override fun getSharedPreferences(name:String,mode:Int)=this@CruiseFloatingTicketTest.app
                .getSharedPreferences("$preference-$name".also {prefs.add(it)},mode)
            override fun startForegroundService(service:android.content.Intent):android.content.ComponentName {
                val target=requireNotNull(service.component)
                assertEquals(CruiseService::class.java.name,target.className)
                calls.incrementAndGet()
                return target
            }
        }
        try {
            host.getSharedPreferences("cruise",0).edit().putBoolean("enabled",true)
                .putBoolean("overlay_enabled",true).putString("overlay_dock","top").commit()
            val roster=FormationCode.write(Formation("bitset-553",(1..12).map {
                FormationMember(it,10001+100*it,if(it<=6)it else 0,listOf(20001+it*100,0,0,0,0))
            }))
            val config=CruisePlanSettings(mirror=true,battle=false,saveRewards=true)
            val store=AutomationStore(File(dir,"automation"))
            val room=AutomationStore(File(dir,"automation-runtime"))
            val team=store.createTeam(JSONObject().put("team_code",roster).put("use_team_code",true)
                .put(CruiseTeamLabels.KEY,"核对样本"),config)
            CruisePresetSelection.saveDraft(host,CruisePresetSelection.Draft(team.id,"damage",config))
            val frozen=com.example.limbuszhcn.prepareTicket(host,false).request
            val window=JSONObject().put("schema",1).put("foreground",true)
            fun windowAt(age:Long)=room.write("window.json",window.put("observedElapsed",android.os.SystemClock.elapsedRealtime()-age))
            fun blocked(visible:Boolean){
                assertThrows(IllegalArgumentException::class.java){
                    CruiseService.begin(host,frozen.policy,frozen.plan,overlayStart=frozen,overlayVisible={visible})
                }
                assertNull(room.read("cruise.json"));assertEquals(0,calls.get())
            }
            windowAt(10_001)
            blocked(true)
            windowAt(0)
            blocked(false)
            ActivityScenario.launch(ComponentActivity::class.java).use {
                val overlay=ui{CruiseOverlay(host)}
                try{
                    ui {overlay.update(JSONObject().put("status","idle"),true)}
                    touch("开始巡航")
                    await("核对样本")
                    await("确认开始")
                    assertNull(room.read("cruise.json"))
                    Thread.sleep(565)
                    windowAt(0)
                    touch("确认开始")
                    waitFor("foreground-service request"){calls.get()==1}
                    val accepted=requireNotNull(room.read("cruise.json"))
                    assertEquals("waiting",accepted.getString("status"))
                    assertEquals(team.id,accepted.getString("profileId"))
                    assertEquals("damage",accepted.getString("policy"))
                    assertEquals(AutomationJob.Mirror,AutomationPlan.parse(accepted.getJSONObject("plan")).steps.single().job)
                    assertEquals(0,accepted.getInt("modulesUsed"))
                    assertEquals(0,accepted.getInt("lunacyUsed"))
                    await("暂停巡航")
                    assertEquals(1,calls.get())
                } finally {ui{overlay.dispose()}}
            }
        } finally {
            prefs.forEach {app.deleteSharedPreferences(it)}
            check(dir.canonicalFile.parentFile==app.cacheDir.canonicalFile && dir.name.startsWith("ticket-review-"))
            dir.deleteRecursively()
        }
    }

    @Test fun startsAtTheTicketKeepsTheGameVisibleAndCancelNeverRuns() {
        assumeTrue(Build.VERSION.SDK_INT>=29 && Build.HARDWARE in setOf("ranchu","goldfish"))
        assumeTrue(Settings.canDrawOverlays(app))
        val store=AutomationStore(File(app.filesDir,"automation"))
        assumeTrue(CruiseService.snapshot(app)==null)
        val prefs=app.getSharedPreferences("cruise", Context.MODE_PRIVATE)
        val saved=prefs.all
        val roster=FormationCode.write(Formation("bitset-553",(1..12).map {
            FormationMember(it,10001+it*100,if(it<=6)it else 0,listOf(20001+it*100,0,0,0,0))
        }))
        val team=store.createTeam(JSONObject().put("team_code",roster).put("use_team_code",true)
            .put(CruiseTeamLabels.KEY,"测试队伍"),CruisePlanSettings(mirror=true))
        try {
            prefs.edit().putBoolean("enabled",true).putBoolean("overlay_enabled",true)
                .putFloat("overlay_opacity",.42f).putBoolean("overlay_collapsed",false)
                .putString("overlay_dock","top").putFloat("overlay_x",.58f).commit()
            CruisePresetSelection.saveDraft(app,CruisePresetSelection.Draft(team.id,"winrate",
                CruisePlanSettings(mirror=true,saveRewards=true)))
            ActivityScenario.launch(ComponentActivity::class.java).use { scene->
                scene.onActivity{it.window.decorView.setBackgroundColor(Color.rgb(47,50,55))}
                val window=ui{CruiseOverlay(app)}
                val standby=JSONObject().put("status","idle")
                try {
                    ui {window.update(standby,true)}
                    await("开始巡航")
                    capture("idle")
                    val host=ui{requireNotNull(root())}
                    val sizes=mutableListOf<Pair<Int,Int>>()
                    val observer=android.view.ViewTreeObserver.OnDrawListener {
                        if(host.moving)host.visibleRect(0,0).let{sizes+=it.width() to it.height()}
                    }
                    ui{host.viewTreeObserver.addOnDrawListener(observer)}
                    touch("收起为图标，拖动移动")
                    waitFor("folded emblem"){ui{!host.moving&&host.childCount==1&&nodes(host).any{
                        it is CruiseOverlayBadge && it.contentDescription.toString().contains("展开") &&
                            host.visibleRect(0,0).width() <= (50*app.resources.displayMetrics.density).toInt()
                    }}}
                    val compact=ui{host.visibleRect(0,0)}
                    capture("collapsed")
                    val label=ui{nodes(host).filterIsInstance<CruiseOverlayBadge>().single().contentDescription.toString()}
                    touch(label)
                    await("开始巡航")
                    ui {
                        host.viewTreeObserver.removeOnDrawListener(observer)
                        assertSame(host,root())
                        val full=host.visibleRect(0,0)
                        assertTrue(full.width()>compact.width() || full.height()>compact.height())
                        if(OverlayPaper.motion(app))assertTrue("动画中间帧 $sizes",sizes.distinct().any{ (x,y)->
                            x>compact.width()&&x<full.width() || y>compact.height()&&y<full.height()})
                        assertEquals(1,host.childCount)
                    }
                    touch("开始巡航")
                    await("测试队伍")
                    await("确认开始")
                    capture("review")
                    touch("新手教程 · 核对巡航")
                    await("关闭新手教程")
                    touch("关闭新手教程")
                    await("测试队伍")
                    touch("取消")
                    await("开始巡航")
                    assertNull(CruiseService.snapshot(app))
                    touch("展开巡航菜单")
                    await("缩小到首页")
                    capture("menu")
                    touch("新手教程 · 悬浮窗")
                    await("关闭新手教程")
                    touch("关闭新手教程")
                    await("缩小到首页")
                    click("游戏画面")
                    await("帧率上限")
                    click("返回上一层")
                    click("任务设置")
                    await("已保存的快捷任务")
                    click("开始巡航")
                    await("测试队伍")
                    ui{window.update(standby,false)}
                    assertFalse(ui{root()?.isShown==true})
                    ui{window.update(standby,true)}
                    await("开始巡航")
                    assertNull(ui{find("确认开始")})
                    val task=JSONObject().put("id","test").put("status","running")
                        .put("plan",CruisePlanSettings(mirror=true).plan(team.id).json())
                        .put("label","选择主题卡包").put("mirrorFloor",2).put("mirrorFloors",5)
                    ui {window.update(task,true)}
                    await("暂停巡航")
                    assertNull(ui{find("开始巡航")})
                    capture("running")
                    ui {window.update(task.put("status","paused").put("label","等待确认"),true)}
                    await("继续巡航")
                    click("结束巡航")
                    await("确认结束")
                    click("取消")
                    await("继续巡航")
                    assertNull(CruiseService.snapshot(app))
                } finally { ui{window.dispose()} }
            }
        } finally {
            store.delete(team.id)
            val edit=prefs.edit()
            val changed=prefs.all.keys+saved.keys
            for(key in changed)if(CruisePresetSelection.affectsDraft(key) || key in setOf("enabled","overlay_enabled",
                "overlay_opacity","overlay_collapsed","overlay_dock","overlay_x")) {
                when(val value=saved[key]){
                    is Boolean->edit.putBoolean(key,value)
                    is Float->edit.putFloat(key,value)
                    is String->edit.putString(key,value)
                    null->edit.remove(key)
                }
            }
            edit.commit()
        }
    }
}
