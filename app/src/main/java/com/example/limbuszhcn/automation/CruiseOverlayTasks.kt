package com.example.limbuszhcn.automation

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.util.concurrent.Executors

/** The overlay edits only future tasks. Starting one requires the visible review page. */
internal class CruiseOverlayTasks(
    context: Context,
    private val back: () -> Unit,
    private val openBybus: (Int,String?) -> Unit,
    private var reviewOnOpen:Boolean=false,
) : LinearLayout(context) {
    private val app=context.applicationContext
    private val store=AutomationStore(File(app.filesDir,"automation"))
    private val presets=CruisePresets(store)
    private val main=Handler(Looper.getMainLooper())
    private val ink=Color.rgb(30,73,60)
    private val muted=Color.rgb(82,103,94)
    private val errorColor=Color.rgb(162,59,52)
    private val rows=LinearLayout(context).apply { orientation=VERTICAL }
    private val status=label("正在读取快捷任务…",12f,muted)
    private enum class Page { List, Edit, Review }
    private val heading=label("任务设置",15f).apply{typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)}
    private data class Review(val request:CruiseOverlayStart,val opening:String?,val missing:Int,val exit:Boolean=false)
    private var review:Review?=null
    private var lastPage=Page.List
    private var returnToTop=false
    private enum class Field { Exit, Team, Policy, Mirror, Difficulty, Floor, HardFrom, Runs, Rewards, NetStars, Daily, Exp, Thread, Battle, Missions, Pass, Mail }
    private var expandedChoice:Field?=null
    private var numberPage:Int?=null
    private var mirrorOpen=false
    private var dailyOpen=false
    private var page=Page.List
    private var active=false
    private var busy=false
    private var loaded=false
    private var message:String?=null
    private var error=false
    private var teams=emptyList<AutomationProfile>()
    private var entries=emptyList<CruisePreset>()
    private var editing:CruisePreset?=null
    private var draft=CruisePlanSettings()
    private var teamId:String?=null
    private var policy="winrate"
    private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
    private fun label(value:String,size:Float,color:Int=ink)=TextView(context).apply {
        text=value;textSize=size;setTextColor(color);includeFontPadding=false;gravity=Gravity.CENTER_VERTICAL
    }
    private fun surface(color:Int)=GradientDrawable().apply {cornerRadius=dp(14).toFloat();setColor(color)}
    init {
        orientation=VERTICAL
        val toolbar=LinearLayout(context).apply{orientation=HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
        toolbar.addView(CruiseOverlayButton(context,"left","返回上一层",{
            if(!busy) when(page){
                Page.List->back()
                Page.Edit,Page.Review->showList()
            }
        }),LayoutParams(dp(48),dp(48)))
        toolbar.addView(heading,LayoutParams(0,-2,1f))
        addView(toolbar,LayoutParams(-1,-2))
        addView(status.apply {setPadding(dp(8),dp(4),dp(8),dp(8));maxLines=3;ellipsize=TextUtils.TruncateAt.END},LayoutParams(-1,-2))
        addView(rows,LayoutParams(-1,-2))
    }
    override fun onAttachedToWindow(){ super.onAttachedToWindow();read() }
    private fun showList(){
        review=null;page=Page.List;message=null;error=false;render()
    }
    fun dismissReview(){
        reviewOnOpen=false
        if(page==Page.Review)showList()
    }
    fun refreshVisibleList(){
        if(page==Page.List&&!busy){message=null;read()}
    }
    fun updateActive(value:Boolean){
        if(active==value)return
        active=value
        if(active)dismissReview()
        if(loaded)render() else writeStatus()
    }
    private fun writeStatus(){
        heading.text=when(page){Page.Review->"确认巡航";Page.List->"任务设置";Page.Edit->"编辑任务"}
        status.text=if(busy)"正在处理…" else message?:if(!loaded)"正在读取快捷任务…" else
            if(active)"只设置下一次任务，不改变当前巡航。" else if(page==Page.Review)"核对队伍和消耗后开始。" else ""
        status.visibility=if(status.text.isEmpty())GONE else VISIBLE
        status.setTextColor(if(error&&!busy)errorColor else muted)
    }
    private data class Data(val teams:List<AutomationProfile>,val entries:List<CruisePreset>)
    private fun snapshots()=Data(store.profiles().filter(CruiseTeamBinding::real),presets.list())
    private fun read()=runIO({ snapshots() }){data->
        teams=data.teams;entries=data.entries;loaded=true
        if(reviewOnOpen){
            reviewOnOpen=false
            if(!active && isShown)reviewNext()
        }
    }
    private fun <T> runIO(job:()->T,done:(T)->Unit) {
        if(busy)return
        busy=true;error=false;writeStatus()
        executor.execute {
            val result=runCatching(job)
            main.post {
                busy=false
                if(isAttachedToWindow) {
                    result.onSuccess(done).onFailure{
                        review=null
                        if(page==Page.Review)page=Page.List
                        message=it.message?:"操作失败，请重试";error=true;returnToTop=true
                    }
                    render()
                }
            }
        }
    }
    private fun teamName(id:String?)=teams.firstOrNull{it.id==id}?.displayName
    private fun beginEdit(value:CruisePreset?) {
        val next=CruisePresetSelection.load(app)
        editing=value;draft=CruiseTeams.effective(teams.firstOrNull{it.id==(value?.profile?:next.profile)},value?.plan?:next.plan)
        teamId=if(value!=null)value.profile else next.profile
        policy=value?.policy?:next.policy
        expandedChoice=null;numberPage=null;mirrorOpen=false;dailyOpen=false
        page=Page.Edit;message=null;error=false;render()
    }
    private fun apply(value:CruisePreset){
        runIO({
            val current=presets.list().singleOrNull{it.id==value.id}?:error("快捷任务已被删除")
            applyNext(current)
        }){message="已设为下一次：${value.name}";error=false;returnToTop=true}
    }
    private fun applyNext(preset:CruisePreset) {
        CruisePresetSelection.apply(app,preset,store.profiles())
    }
    private fun useDraft() {
        val next=CruisePresetSelection.Draft(teamId,policy,draft)
        runIO({
            val team=store.profiles().singleOrNull{it.id==next.profile&&CruiseTeamBinding.real(it)}
                ?:error("请先选择编队")
            val effective=CruiseTeams.effective(team,next.plan)
            effective.plan(team.id)
            CruisePresetSelection.saveDraft(app,next.copy(plan=effective))
        }) {page=Page.List;message="下一次任务已更新"}
    }
    private fun save() {
        val prior=editing;val plan=draft;val id=teamId;val mode=policy
        runIO({
            val team=store.profiles().singleOrNull{it.id==id&&CruiseTeamBinding.real(it)}
                ?:error("请先选择要一起保存的编队")
            val name=prior?.name?:("${team.displayName} · ${plan.summary()}").take(40)
            val current=CruisePresetSelection.load(app)
            val saved=presets.save(name,team.id,mode,CruiseTeams.effective(team,plan),System.currentTimeMillis(),prior?.id)
            if(prior!=null&&current.presetId==prior.id)applyNext(saved)
            saved to snapshots()
        }){(saved,data)->editing=saved;teams=data.teams;entries=data.entries;page=Page.List;message="已保存快捷任务与编队";error=false}
    }
    private fun render() {
        writeStatus()
        val window=generateSequence(parent){it.parent}.filterIsInstance<ScrollView>().firstOrNull()
        val oldY=if(returnToTop || lastPage!=page)0 else window?.scrollY?:0
        lastPage=page;returnToTop=false
        rows.removeAllViews()
        when(page) {
            Page.List->renderList()
            Page.Edit->renderEdit()
            Page.Review->review?.let(::renderReview)
        }
        window?.post{if(isAttachedToWindow)window.scrollTo(0,oldY)}
    }
    private fun section(value:String) {
        rows.addView(label(value,13f).apply{typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL);setPadding(dp(8),dp(12),dp(8),dp(6))},LayoutParams(-1,-2))
    }
    private fun action(container:LinearLayout,text:String,enabled:Boolean=true,click:()->Unit):TextView=label(text,13f).apply{
        gravity=Gravity.CENTER;minHeight=dp(44);setPadding(dp(9),dp(5),dp(9),dp(5))
        maxLines=2;ellipsize=TextUtils.TruncateAt.END;background=surface(0x142B7157)
        isEnabled=enabled;alpha=if(enabled)1f else .48f;setOnClickListener{if(!busy)click()}
        container.addView(this,LayoutParams(-1,-2).apply{topMargin=dp(5)})
    }
    private fun card():LinearLayout=LinearLayout(context).apply {
        orientation=VERTICAL;setPadding(dp(11),dp(9),dp(11),dp(9));background=surface(0xFFE8F2EC.toInt())
        rows.addView(this,LayoutParams(-1,-2).apply{topMargin=dp(6)})
    }
    private fun reviewNext() {
        if(active || !isShown)return
        runIO({
            val next=CruisePresetSelection.load(app)
            val team=store.profiles().singleOrNull{it.id==next.profile}
            val request=CruiseOverlayStart.prepare(next,team,CruiseService.snapshot(app))
            val plan=request.settings
            val opening=if(plan.mirror && !plan.strategy.spendStartStarlight) {
                val raw=AutomationStore(File(app.filesDir,"automation-runtime")).read("snapshot.json")
                CruiseStartBuffs.startupWarning(CruiseFrame.read(raw,android.os.SystemClock.elapsedRealtime()),plan.strategy)
            } else null
            val missing=CruiseInventory.missing(CruiseTeams.resolve(team),CruiseInventory.load(app)).size
            Review(request,opening,missing)
        }){result->
            if(!active && isShown) {
                review=result;page=Page.Review;message=null
            }
        }
    }
    private fun renderReview(value:Review) {
        val request=value.request
        val header=card()
        header.addView(label(request.teamName,15f).apply{setTypeface(typeface,Typeface.BOLD)})
        request.plan.steps.forEachIndexed { index, step->
            val line=if(step.job==AutomationJob.Mirror && request.settings.hardFromFloor==0)
                step.cruiseSummary()+" · "+request.settings.difficultyLabel() else step.cruiseSummary()
            header.addView(label((index+1).toString()+"  "+line,13f).apply{setPadding(0,dp(6),0,0)})
        }
        action(header,"更换或调整任务",click=::showList)
        switchChoice(header,Field.Exit,"全部任务完成后",value.exit,"关闭 BYBUS","保持游戏"){
            if(!active && review===value && !busy){review=value.copy(exit=it);render()}
        }
        val limit=request.settlementLimit
        if(CruiseSettlementConsent.available(request.settings)) {
            val box=card()
            choice(box,Field.NetStars,"本次领奖扣星芒上限",if(limit>0)"$limit 星芒" else "仅已核实费用"){ options ->
                options.addView(label(CruiseSettlementConsent.reviewHint(request.settings,limit),12f,muted))
                fun adjust(amount:Int) {
                    if(active || review!==value || busy)return
                    review=value.copy(request=request.withSettlementLimit(amount))
                    render()
                }
                for(sign in listOf(1,-1)) {
                    val row=LinearLayout(context).apply{orientation=HORIZONTAL}
                    for(delta in listOf(1,10,100)) {
                        val next=limit+sign*delta
                        action(row,(if(sign>0)"+" else "−")+delta,next in 0..CruiseSettlementConsent.MAX){
                            adjust(next)
                        }.layoutParams=LayoutParams(0,-2,1f).apply{marginStart=dp(3);topMargin=dp(5)}
                    }
                    options.addView(row,LayoutParams(-1,-2))
                }
                action(options,"清零",limit>0){adjust(0)}
            }
        }
        val lines=buildList {
            addAll(cruiseResourceReview(request.settings,value.opening,limit))
            if(value.missing>0)add(CruiseReviewLine("有 "+value.missing+" 个人格未拥有，游戏内会使用初始人格。",warning=true))
        }
        if(lines.isNotEmpty()){
            val details=card()
            lines.forEach { line->
                val color=if(line.warning)errorColor else ink
                if(line.value==null)details.addView(label(line.label,12f,if(line.warning)errorColor else muted)
                    .apply{setPadding(0,dp(5),0,dp(4))})
                else {
                    val row=LinearLayout(context).apply{orientation=HORIZONTAL;setPadding(0,dp(6),0,dp(6))}
                    row.addView(label(line.label,13f,muted),LayoutParams(0,-2,1f))
                    row.addView(label(line.value,13f,color).apply{gravity=Gravity.END},LayoutParams(0,-2,1.25f))
                    details.addView(row,LayoutParams(-1,-2))
                }
            }
        }
        val controls=LinearLayout(context).apply{orientation=HORIZONTAL}
        two(controls,"确认开始","取消",{
            if(!active && isShown && review===value)runIO({
                CruiseService.begin(app,request.policy,request.plan,overlayStart=request,exitAfter=value.exit)
            }) {
                // Leave the task panel owned by the overlay until its active snapshot arrives.
                // Going "back" here reopens the large settings menu on top of the running game.
                review=null;message="正在开始巡航…"
            }
        },::showList)
        primary(controls.getChildAt(0) as TextView)
        rows.addView(controls,LayoutParams(-1,-2))
    }
    private fun primary(button:TextView){
        button.background=surface(0xFF276149.toInt())
        button.setTextColor(Color.WHITE)
        button.setTypeface(button.typeface,Typeface.BOLD)
    }
    private fun renderList(){
        val next=CruisePresetSelection.load(app)
        if(loaded) {
            val current=card()
            val name=teamName(next.profile)
            current.addView(label("下一次 · "+(name?:"请选择编队"),14f).apply{setTypeface(typeface,Typeface.BOLD)})
            current.addView(label(next.plan.summary(),12f,muted).apply{maxLines=3;ellipsize=TextUtils.TruncateAt.END})
            val row=LinearLayout(context).apply{orientation=HORIZONTAL}
            if(!active && name!=null) {
                two(row,"开始巡航","调整任务",::reviewNext,{beginEdit(null)})
                primary(row.getChildAt(0) as TextView)
            } else action(row,if(name==null)"选择编队与任务" else "调整下一次任务"){beginEdit(null)}
            current.addView(row,LayoutParams(-1,-2))
        }
        section("已保存的快捷任务")
        if(loaded&&entries.isEmpty())rows.addView(label("暂无保存的快捷任务",13f,muted).apply{setPadding(dp(8),dp(5),0,dp(4))})
        entries.forEach { p ->
            val item=card()
            val applied=CruisePresetSelection.isApplied(next,p,teams.firstOrNull{it.id==p.profile})
            item.addView(label(if(applied)"✓  ${p.name}" else p.name,14f).apply{typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL);maxLines=2})
            item.addView(label(teamName(p.profile)?:if(p.profile==null)"未绑定编队" else "原编队已不存在",12f,muted))
            item.addView(label(p.plan.summary(),12f,muted).apply{maxLines=2;ellipsize=TextUtils.TruncateAt.END})
            val row=LinearLayout(context).apply{orientation=HORIZONTAL}
            two(row,"设为下一次","编辑",{apply(p)},{beginEdit(p)})
            item.addView(row,LayoutParams(-1,-2))
        }
        section("更多设置 · 打开 BYBUS")
        val more=LinearLayout(context).apply{orientation=HORIZONTAL}
        two(more,"队伍配置","任务配置",{openBybus(1,next.profile)},{openBybus(0,null)})
        rows.addView(more,LayoutParams(-1,-2))
        if(!busy&&!loaded)action(rows,"重新读取"){read()}
    }
    private fun two(row:LinearLayout,a:String,b:String,first:()->Unit,second:()->Unit){
        action(row,a,click=first).layoutParams=LayoutParams(0,-2,1f).apply{topMargin=dp(5);marginEnd=dp(4)}
        action(row,b,click=second).layoutParams=LayoutParams(0,-2,1f).apply{topMargin=dp(5);marginStart=dp(4)}
    }
    private fun change(f:(CruisePlanSettings)->CruisePlanSettings){
        draft=f(draft);message=null;error=false;render()
    }
    private fun disclosure(container:LinearLayout,title:String,value:String,open:Boolean,group:Boolean=false,onClick:()->Unit){
        val header=LinearLayout(context).apply{
            orientation=HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
            minimumHeight=dp(if(group)52 else 46)
            setPadding(dp(10),dp(6),dp(9),dp(6))
            background=surface(if(open)0x262B7157 else 0x142B7157)
            isFocusable=true
            contentDescription="$title，$value，"+if(open)"收起" else "展开"
            setOnClickListener{if(!busy)onClick()}
        }
        val words=LinearLayout(context).apply{orientation=VERTICAL;gravity=Gravity.CENTER_VERTICAL}
        words.addView(label(title,13f).apply{
            typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL);maxLines=1;ellipsize=TextUtils.TruncateAt.END
        })
        words.addView(label(value,12f,muted).apply{
            setPadding(0,dp(2),0,0);maxLines=1;ellipsize=TextUtils.TruncateAt.END
        })
        header.addView(words,LayoutParams(0,-2,1f))
        val arrow=object:View(context){
            private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{
                color=ink;style=Paint.Style.STROKE;strokeWidth=dp(2).toFloat()
                strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND
            }
            private val chevron=Path()
            override fun onDraw(canvas:Canvas){
                val x=width/2f;val y=height/2f;val half=dp(5).toFloat();val rise=dp(3).toFloat()
                val shift=if(open)rise else -rise
                chevron.rewind()
                chevron.moveTo(x-half,y+shift);chevron.lineTo(x,y-shift);chevron.lineTo(x+half,y+shift)
                canvas.drawPath(chevron,paint)
            }
        }.apply{
            background=surface(0x252B7157)
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        header.addView(arrow,LayoutParams(dp(30),dp(30)).apply{marginStart=dp(8)})
        container.addView(header,LayoutParams(-1,-2).apply{topMargin=dp(5)})
    }
    private fun choice(container:LinearLayout,key:Field,title:String,value:String,body:(LinearLayout)->Unit){
        val open=expandedChoice==key
        disclosure(container,title,value,open){
            expandedChoice=if(open)null else key
            numberPage=null
            render()
        }
        if(open)body(LinearLayout(context).apply{
            orientation=VERTICAL;setPadding(dp(5),0,dp(5),dp(5))
            container.addView(this,LayoutParams(-1,-2))
        })
    }
    private fun option(container:LinearLayout,text:String,selected:Boolean,compact:Boolean=false,click:()->Unit){
        action(container,if(selected)"✓ $text" else text){
            expandedChoice=null;numberPage=null;click()
        }.apply{
            isSelected=selected
            if(selected)background=surface(0x352B7157)
            if(compact){
                setPadding(dp(2),dp(5),dp(2),dp(5))
                layoutParams=LayoutParams(0,-2,1f).apply{topMargin=dp(4);marginStart=dp(2);marginEnd=dp(2)}
            }
        }
    }
    private fun switchChoice(container:LinearLayout,key:Field,title:String,value:Boolean,on:String="开启",off:String="关闭",click:(Boolean)->Unit){
        choice(container,key,title,if(value)on else off){options->
            val row=LinearLayout(context).apply{orientation=HORIZONTAL}
            option(row,off,!value,true){click(false)}
            option(row,on,value,true){click(true)}
            options.addView(row,LayoutParams(-1,-2))
        }
    }
    private fun numberChoice(container:LinearLayout,key:Field,title:String,value:Int,min:Int,max:Int,zeroLabel:String="0",click:(Int)->Unit){
        fun caption(n:Int)=if(n==0)zeroLabel else if(key==Field.Floor||key==Field.HardFrom)"$n 层" else n.toString()
        choice(container,key,title,caption(value)){options->
            val pages=(min..max).toList().chunked(if(key==Field.Floor)15 else 10)
            val initial=pages.indexOfFirst{value in it}.coerceAtLeast(0)
            val pageIndex=(numberPage?:initial).coerceIn(pages.indices)
            val numbers=pages[pageIndex]
            if(pages.size>1) {
                val nav=LinearLayout(context).apply{orientation=HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
                fun step(caption:String,target:Int,description:String){
                    action(nav,caption,target in pages.indices){numberPage=target;render()}.apply{
                        contentDescription=description
                        layoutParams=LayoutParams(dp(44),-2)
                    }
                }
                step("‹",pageIndex-1,"上一组选项")
                nav.addView(label(numbers.first().toString()+"–"+numbers.last(),13f).apply{gravity=Gravity.CENTER},LayoutParams(0,-2,1f))
                step("›",pageIndex+1,"下一组选项")
                options.addView(nav,LayoutParams(-1,-2))
            }
            numbers.chunked(3).forEach { line->
                val row=LinearLayout(context).apply{orientation=HORIZONTAL}
                line.forEach { n->option(row,caption(n),n==value,true){click(n)} }
                repeat(3-line.size){row.addView(View(context),LayoutParams(0,1,1f))}
                options.addView(row,LayoutParams(-1,-2))
            }
        }
    }
    private fun group(title:String,value:String,open:Boolean,toggle:()->Unit,body:(LinearLayout)->Unit){
        val box=card()
        disclosure(box,title,value,open,true,toggle)
        if(open)body(box)
    }
    private fun renderEdit(){
        section(editing?.name?:"下一次任务")
        choice(rows,Field.Team,"编队",teamName(teamId)?:"请选择"){options->
            if(teams.isEmpty())options.addView(label("没有可用编队",13f,muted))
            teams.forEach { team -> option(options,team.displayName,team.id==teamId){
                runCatching{if(team.id!=teamId)draft=CruiseTeams.selectPlan(team,draft)}.onSuccess{
                    teamId=team.id;message=null;error=false
                }.onFailure{message=it.message?:"无法加载编队";error=true};render()
            }}
        }
        switchChoice(rows,Field.Policy,"战斗策略",policy=="damage","伤害优先","胜率优先"){v->
            policy=if(v)"damage" else "winrate";message=null;error=false;render()
        }
        val mirrorSummary=if(!draft.mirror)"未启用" else {
            val difficulty=draft.difficultyLabel()
            val reward=if(draft.saveRewards)"保留奖励" else if(draft.mirrorRuns==0)"不限轮次" else draft.mirrorRuns.toString()+" 轮"
            "$difficulty · $reward"
        }
        group("镜牢设置",mirrorSummary,mirrorOpen,{mirrorOpen=!mirrorOpen;expandedChoice=null;render()}){box->
            switchChoice(box,Field.Mirror,"镜像迷宫",draft.mirror){v->change{it.copy(mirror=v)}}
            if(draft.mirror){
                switchChoice(box,Field.Difficulty,"难度",draft.hard,"困难","普通"){v->change{it.withMirrorFloors(hard=v)}}
                numberChoice(box,Field.Floor,"结束层数",draft.endFloor,1,CruiseFloorThemes.maximum(draft.hard)){v->change{it.withMirrorFloors(endFloor=v)}}
                if(!draft.hard&&draft.endFloor>=2)choice(box,Field.HardFrom,"中途转困难",if(draft.hardFromFloor==0)"关闭" else "第 ${draft.hardFromFloor} 层"){options->
                    val row=LinearLayout(context).apply{orientation=HORIZONTAL}
                    for(n in listOf(0)+(2..draft.endFloor))option(row,if(n==0)"关" else "${n}层",draft.hardFromFloor==n,true){change{it.withHardFrom(n)}}
                    options.addView(row,LayoutParams(-1,-2))
                }
                if(!draft.saveRewards)numberChoice(box,Field.Runs,"运行轮次",draft.mirrorRuns,0,99,"不限"){v->change{it.copy(mirrorRuns=v)}}
                switchChoice(box,Field.Rewards,"结算方式",draft.saveRewards,"保留奖励，不结算","正常结算"){v->
                    change{it.copy(saveRewards=v,mirrorRuns=if(v)1 else it.mirrorRuns)}
                }
            }
        }
        val dailySummary=if(draft.daily)"经验 "+draft.exp+" 次 · 纽结 "+draft.thread+" 次" else "未启用"
        group("每日采光设置",dailySummary,dailyOpen,{dailyOpen=!dailyOpen;expandedChoice=null;render()}){box->
            switchChoice(box,Field.Daily,"每日采光",draft.daily){v->change{it.copy(daily=v)}}
            if(draft.daily){
                numberChoice(box,Field.Exp,"经验采光次数",draft.exp,0,99){v->change{it.copy(exp=v)}}
                numberChoice(box,Field.Thread,"纽结采光次数",draft.thread,0,99){v->change{it.copy(thread=v)}}
            }
        }
        switchChoice(rows,Field.Battle,"当前战斗",draft.battle){v->change{it.copy(battle=v)}}
        switchChoice(rows,Field.Missions,"任务领奖",draft.missions){v->change{it.copy(missions=v)}}
        switchChoice(rows,Field.Pass,"通行证领奖",draft.pass){v->change{it.copy(pass=v)}}
        switchChoice(rows,Field.Mail,"邮箱领奖",draft.mail){v->change{it.copy(mail=v)}}
        if(editing==null)primary(action(rows,"设为下一次",teamName(teamId)!=null){useDraft()})
        action(rows,if(editing==null)"另存为快捷任务" else "保存修改",teamName(teamId)!=null){save()}
    }
    private companion object { val executor=Executors.newSingleThreadExecutor() }
}
