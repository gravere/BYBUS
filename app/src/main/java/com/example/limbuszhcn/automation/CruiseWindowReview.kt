package com.example.limbuszhcn.automation

import android.content.Context
import android.graphics.Typeface
import android.os.SystemClock
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.Switch
import com.example.limbuszhcn.TicketReview
import com.example.limbuszhcn.prepareTicket
import java.util.concurrent.Executors

/** The same frozen ticket as Home. No Activity launch, hidden auto-start, or
 * inherited one-time permissions. A detached, dismissed or stale view cannot submit. */
internal class CruiseWindowReview(
    context: Context,
    private val cancel:()->Unit,
    private val edit:()->Unit,
    private val valid:()->Boolean,
    private val completed:()->Unit
):LinearLayout(context) {
    private val app=context.applicationContext
    private val ui=OverlayPaper
    private fun dp(n:Int)=(resources.displayMetrics.density*n+.5f).toInt()
    private val rows=LinearLayout(context).apply{orientation=VERTICAL}
    private val scroll=OverlayScroll(context).apply {
        isVerticalScrollBarEnabled=false
        addView(rows,LayoutParams(-1,-2))
    }
    private val editButton=ui.action(context,"调整",android.graphics.Color.TRANSPARENT,ui.Moss,click={if(!busy && alive())edit()})
    private val accept=ui.action(context,"确认开始",ui.Pine,ui.Paper,false,"go"){ submit() }
    private val dismiss=ui.action(context,"取消",ui.Tile,ui.Ink){if(!busy && alive())cancel()}
    private var ticket:TicketReview?=null
    private var exitAfter=false
    private var busy=false
    private var showingLimit=false
    private var armAt=Long.MAX_VALUE
    @Volatile private var cancelled=false
    private fun alive()=!cancelled && isAttachedToWindow && isShown && valid()

    init {
        orientation=VERTICAL
        val header=LinearLayout(context).apply{gravity=Gravity.CENTER_VERTICAL}
        header.addView(ui.word(context,"核对巡航任务",16f,ui.Ink,true),LayoutParams(0,-2,1f))
        header.tutorial("start")
        header.addView(editButton,LayoutParams(dp(64),dp(48)))
        addView(header,LayoutParams(-1,-2))
        addView(scroll,LayoutParams(-1,0,1f))
        val actions=LinearLayout(context)
        actions.addView(accept,LayoutParams(0,dp(48),1.5f))
        actions.addView(dismiss,LayoutParams(0,dp(48),1f).apply {marginStart=dp(10)})
        addView(actions,LayoutParams(-1,-2).apply{topMargin=dp(6)})
        note("正在核对队伍和任务…")
    }

    fun invalidateReview() {
        cancelled=true
        accept.isEnabled=false
        ticket=null
    }
    override fun onDetachedFromWindow(){
        invalidateReview()
        super.onDetachedFromWindow()
    }
    override fun onAttachedToWindow(){
        super.onAttachedToWindow()
        executor.execute {
            val result=runCatching{prepareTicket(app,portrait=false,allowSolo=true)}
            post {
                if(!alive())return@post
                result.onSuccess { item->
                    ticket=item
                    armAt=SystemClock.uptimeMillis()+250
                    render()
                }.onFailure{fail(it.message?:"无法读取当前任务")}
            }
        }
    }
    private fun fail(message:String){
        ticket=null
        armAt=Long.MAX_VALUE
        accept.isEnabled=false;accept.alpha=.45f
        accept.text="确认开始"
        rows.removeAllViews()
        note(message,true)
        rows.addView(ui.action(context,"选择队伍与任务",ui.Mint,ui.Pine,click={if(alive())edit()}))
        scroll.scrollTo(0,0)
    }
    private fun note(text:String,warning:Boolean=false){
        rows.addView(ui.word(context,text,13f,if(warning)ui.Clay else ui.Soft).apply{
            setPadding(dp(4),dp(7),dp(4),dp(7))
        },LayoutParams(-1,-2))
    }
    private fun pair(key:String,value:String,warning:Boolean=false){
        val line=LinearLayout(context).apply{
            gravity=Gravity.CENTER_VERTICAL
            setPadding(dp(4),dp(6),dp(4),dp(6))
        }
        line.addView(ui.word(context,key,13f,ui.Soft),LayoutParams(0,-2,1f))
        line.addView(ui.word(context,value,13f,if(warning)ui.Clay else ui.Ink,true).apply{
            gravity=Gravity.END or Gravity.CENTER_VERTICAL
        },LayoutParams(0,-2,1.18f))
        rows.addView(line,LayoutParams(-1,-2))
    }
    private fun render() {
        val item=ticket?:return
        val req=item.request
        val oldY=scroll.scrollY
        rows.removeAllViews()
        val team=LinearLayout(context).apply {
            orientation=VERTICAL
            setPadding(dp(14),dp(10),dp(14),dp(10))
            background=android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,intArrayOf(ui.PineLight,ui.Pine)
            ).apply{cornerRadius=dp(16).toFloat();setStroke(dp(1),0x40D5B67E)}
        }
        val teamLine=LinearLayout(context).apply{tag="tour/本次队伍";gravity=Gravity.CENTER_VERTICAL}
        teamLine.addView(ui.word(context,req.teamName,16f,ui.Paper,true).apply{setTypeface(typeface,Typeface.BOLD)},
            LayoutParams(0,-2,1f))
        teamLine.addView(ui.word(context,if(req.policy=="winrate")"胜率" else "伤害",13f,ui.Gold,true).apply{
            setPadding(dp(9),dp(3),dp(9),dp(3));background=ui.fill(context,0x1DFFDF9A,9)
        })
        team.addView(teamLine)
        req.plan.steps.forEachIndexed { i,step->
            val extra=if(step.job==AutomationJob.Mirror && req.settings.hardFromFloor==0)
                " · "+req.settings.difficultyLabel() else ""
            val prefix=if(req.plan.steps.size>1)"${i+1}. " else ""
            team.addView(ui.word(context,prefix+step.cruiseSummary()+extra,13f,ui.Paper).apply{
                setPadding(0,dp(6),0,0)
            })
        }
        rows.addView(team,LayoutParams(-1,-2).apply{bottomMargin=dp(6)})
        if(req.settings.isBattleOnly())note("请手动进关。需要自动进关时，点调整设置采光或镜像迷宫。",true)
        if(req.replacesSolo)note("确认后结束独立领航，使用这支队伍的巡航规则。",true)
        val missing=CruiseInventory.missing(CruiseTeams.resolve(item.team),item.inventory).size
        if(missing>0)note("有 $missing 个人格未拥有，本次用初始人格替代。",true)
        val limit=req.settlementLimit
        for(row in cruiseResourceReview(req.settings,item.warning,limit)){
            if(row.value==null)note(row.label,row.warning)
            else pair(row.label,row.value,row.warning)
        }
        if(CruiseSettlementConsent.available(req.settings)) {
            rows.addView(ui.action(context,if(limit==0)"本次领奖 · 仅核实费用" else "本次领奖上限  $limit 星芒",
                ui.Tile,ui.Ink,click={if(!busy && alive()){showingLimit=!showingLimit;render()}}))
            if(showingLimit) {
                note(CruiseSettlementConsent.reviewHint(req.settings,limit))
                fun change(n:Int) {
                    if(busy || !alive() || ticket!==item)return
                    ticket=item.copy(request=req.withSettlementLimit(n))
                    render()
                }
                for(direction in listOf(1,-1)){
                    val line=LinearLayout(context)
                    for(delta in listOf(1,10,100)){
                        val next=limit+direction*delta
                        line.addView(ui.action(context,(if(direction==1)"+" else "−")+delta,
                            ui.Mint,ui.Ink,next in 0..CruiseSettlementConsent.MAX){change(next)},
                            LayoutParams(0,dp(48),1f).apply{setMargins(dp(2),dp(2),dp(2),dp(2))})
                    }
                    rows.addView(line)
                }
                rows.addView(ui.action(context,"清零",enabled=limit>0){change(0)})
            }
        }
        rows.addView(Switch(context).apply{
            text="完成后关闭 BYBUS";setTextColor(ui.Ink);textSize=14f
            isChecked=exitAfter
            setOnCheckedChangeListener { _,on->if(!busy)exitAfter=on }
        },LayoutParams(-1,dp(50)))
        accept.isEnabled=!busy;accept.alpha=if(busy).48f else 1f
        scroll.post{if(alive())scroll.scrollTo(0,oldY)}
    }

    private fun submit() {
        val item=ticket?:return
        if(busy || !alive() || SystemClock.uptimeMillis()<armAt)return
        busy=true;accept.isEnabled=false;dismiss.isEnabled=false;editButton.isEnabled=false
        accept.text="启动中…"
        val closeAfter=exitAfter
        executor.execute {
            val result=runCatching {
                check(!cancelled && CruiseSettings(app).enabled){"巡航已关闭，请重新核对"}
                val req=item.request
                CruiseService.begin(app,req.policy,req.plan,overlayStart=req,exitAfter=closeAfter,
                    overlayVisible={ !cancelled })
            }
            post {
                if(!alive())return@post
                busy=false;dismiss.isEnabled=true;editButton.isEnabled=true
                result.onSuccess { completed() }.onFailure { fail(it.message?:"任务已变化，请重新核对") }
            }
        }
    }
    private companion object {
        val executor=Executors.newSingleThreadExecutor{r->Thread(r,"BYBUS-Floating-Review").apply{isDaemon=true}}
    }
}
