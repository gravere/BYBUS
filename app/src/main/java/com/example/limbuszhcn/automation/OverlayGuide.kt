package com.example.limbuszhcn.automation

import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.widget.TextView
import com.example.limbuszhcn.GuideDestinations
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.example.limbuszhcn.GuideBook

/** Native window owned by the service. Preserve the page under the lesson,
 * including an unsubmitted task draft. No separate overlay or launch intent. */
internal class OverlayGuide(context:Context,private val body:View):FrameLayout(context) {
    init {addView(body,LayoutParams(-1,-1))}

    fun firstShow(id:String) {
        val visits=com.example.limbuszhcn.FirstVisits(context)
        val key="overlay/$id"
        if(visits.seen(key))return
        postOnAnimation {
            if(isAttachedToWindow && isShown && width>0 && height>0 && childCount==1 && !visits.seen(key))open(id)
        }
    }
    fun open(id:String) {
        if(childCount!=1 || !isAttachedToWindow)return
        val entry=GuideBook.find(id)
        // The service menu has a different set of actions than the settings
        // screen. Never point at the editor of an unrelated page.
        val steps=when(id) {
            "background"->listOf(
                "收起为图标" to "只收起控制条，任务会继续运行。",
                "关闭悬浮窗" to "隐藏游戏上的控制。以后可以在 BYBUS 设置里重新打开。",
                "关闭巡航功能" to "这里会停用整个巡航功能。只想暂停时请用控制条的暂停按钮。")
            "game-orientation"->listOf(
                "切换系统小窗/系统小窗 · 画中画/返回全屏/游戏画面" to "系统支持时可缩到桌面。画中画用悬浮窗操作，手动点游戏请先放大。",
                "分辨率" to "减少渲染像素可以减轻游戏绘制压力。",
                "帧率上限" to "限制游戏帧率。跟随游戏时采用游戏自己的设置。")
            "mods"->listOf(
                "模组开关" to "这里可关闭 Mod。要重新启用，请在 BYBUS 中确认。",
                "音乐开关" to "背景音乐单独控制，不改变已导入的歌曲。",
                "模组状态/Mod 与背景音乐" to "核对应用状态。可热加载的替换会在当前游戏生效，其余以列表提示为准。")
            "run"->listOf(
                "任务进度" to "这里显示当前任务和队列进度。",
                "首项状态/任务进度" to "任务左侧的标记区分等待、执行和结束。点击返回后可以暂停或继续。",
                "返回上一层" to "返回控制菜单。查看进度不会重启巡航。")
            "preset"->listOf(
                "选择编队与任务/下一次任务/任务设置/编辑任务" to "先核对下次要用的编队。这里的调整不会改变正在执行的任务。",
                "调整下一次任务/保存修改/另存为快捷任务/已保存的快捷任务" to "可以单独调整下一次，也可以另存为快捷任务。",
                "开始巡航/设为下一次/返回上一层" to "先选好下一次配置。启动时还会核对资源和任务。")
            "start"->listOf(
                "核对巡航任务" to entry.steps[0],
                "完成后关闭 BYBUS/本次队伍/选择队伍与任务/调整" to entry.steps[1],
                "确认开始/选择队伍与任务/取消" to entry.steps[2])
            else->GuideDestinations.steps(entry.key).mapIndexed{i,names->names.joinToString("/") to entry.steps[i]}
        }
        fun dp(n:Int)=(resources.displayMetrics.density*n+.5f).toInt()
        val ui=OverlayPaper
        val prior=body.importantForAccessibility
        val shade=FrameLayout(context).apply{isClickable=true}
        val focus=RectF()
        val curtain=object:View(context) {
            val ink=Paint(Paint.ANTI_ALIAS_FLAG)
            val path=Path()
            override fun onDraw(canvas:Canvas) {
                val r=dp(14).toFloat()
                path.rewind()
                path.fillType=Path.FillType.EVEN_ODD
                path.addRect(0f,0f,width.toFloat(),height.toFloat(),Path.Direction.CW)
                if(!focus.isEmpty)path.addRoundRect(focus,r,r,Path.Direction.CW)
                ink.style=Paint.Style.FILL;ink.color=0xB806201A.toInt()
                canvas.drawPath(path,ink)
                if(!focus.isEmpty){
                    ink.style=Paint.Style.STROKE;ink.strokeWidth=dp(2).toFloat();ink.color=ui.Gold
                    canvas.drawRoundRect(focus,r,r,ink)
                }
            }
        }
        shade.addView(curtain,LayoutParams(-1,-1))
        body.importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        fun close(){removeView(shade);body.importantForAccessibility=prior}
        fun find(v:View,label:String):View? {
            if(!v.isShown || v.alpha<.35f)return null
            if(v.contentDescription?.toString()==label || (v as? TextView)?.text?.toString()==label ||
                v.tag=="tour/$label")return v
            if(v is ViewGroup)for(i in 0 until v.childCount)find(v.getChildAt(i),label)?.let{return it}
            return null
        }
        fun render(index:Int) {
            if(shade.parent==null)return
            if(shade.childCount>1)shade.removeViews(1,shade.childCount-1)
            val names=steps[index].first.split('/')
            val node=names.firstNotNullOfOrNull{find(body,it)}
            val control=node?:find(body,"返回上一层")?:find(body,"返回巡航菜单")?:
                find(body,"收起巡航菜单")?:find(body,"取消")
            control?.requestRectangleOnScreen(Rect(0,0,control.width,control.height),true)
            val target=Rect().takeIf{control?.getGlobalVisibleRect(it)==true && it.width()>=dp(10) && it.height()>=dp(10)}
            val frame=Rect()
            shade.getGlobalVisibleRect(frame)
            focus.setEmpty()
            if(target!=null&&!frame.isEmpty){
                target.offset(-frame.left,-frame.top)
                target.inset(-dp(3),-dp(3))
                if(kotlin.math.max(target.top,height-target.bottom)>=dp(96))focus.set(target)
            }
            curtain.invalidate()
            val above=!focus.isEmpty&&focus.top>height-focus.bottom
            val heightLimit=when{
                focus.isEmpty->height
                above->focus.top.toInt()
                else->height-focus.bottom.toInt()
            }
            val compact=heightLimit<dp(166)
            val sheet=LinearLayout(context).apply {
                orientation=LinearLayout.VERTICAL
                setPadding(dp(11),0,dp(11),dp(7))
                background=ui.fill(context,ui.Paper,18)
                isClickable=true
            }
            fun marquee(label:TextView)=label.apply{
                setSingleLine(true);ellipsize=android.text.TextUtils.TruncateAt.MARQUEE
                marqueeRepeatLimit=-1;isSelected=ui.motion(context)
            }
            val head=LinearLayout(context).apply{gravity=Gravity.CENTER_VERTICAL}
            head.addView(marquee(ui.word(context,entry.title,15f,ui.Ink,true)),LinearLayout.LayoutParams(0,-2,1f))
            head.addView(ui.word(context,"${index+1} / ${entry.steps.size}",13f,ui.Moss,true))
            head.addView(CruiseOverlayButton(context,"close","关闭新手教程"){close()},LinearLayout.LayoutParams(dp(44),dp(44)))
            if(!compact)sheet.addView(head)
            val help=LinearLayout(context).apply{orientation=LinearLayout.VERTICAL}
            val instruction=if(node==null)"先返回菜单，打开「"+entry.title+"」。" else steps[index].second
            help.addView(ui.word(context,instruction,14f).apply{setPadding(0,dp(5),0,dp(7))})
            sheet.addView(OverlayScroll(context).apply{addView(help)},LinearLayout.LayoutParams(-1,0,1f))
            val actions=LinearLayout(context)
            actions.addView(ui.action(context,if(index==0)"跳过" else "上一步"){
                if(index==0)close() else render(index-1)
            },LinearLayout.LayoutParams(0,dp(44),1f))
            actions.addView(ui.action(context,if(index==entry.steps.lastIndex)"完成" else "下一步",ui.Pine,ui.Paper){
                if(index==entry.steps.lastIndex)close() else render(index+1)
            },LinearLayout.LayoutParams(0,dp(44),1.3f).apply{leftMargin=dp(8)})
            if(compact)actions.addView(CruiseOverlayButton(context,"close","关闭新手教程"){close()},
                LinearLayout.LayoutParams(dp(44),dp(44)))
            sheet.addView(actions)
            val max=heightLimit.coerceAtLeast(dp(80))
            val size=if(focus.isEmpty)(max*.90f).toInt() else max-dp(10)
            shade.addView(sheet,LayoutParams(-1,size.coerceAtMost(dp(248)),when {
                focus.isEmpty->Gravity.BOTTOM
                above->Gravity.TOP
                else->Gravity.BOTTOM
            }).apply{setMargins(dp(6),dp(5),dp(6),dp(5))})
            if(ui.motion(context)){
                sheet.translationY=dp(6).toFloat();sheet.alpha=.3f
                sheet.animate().translationY(0f).alpha(1f).setDuration(195).setInterpolator(ui.ease).start()
            }
            sheet.announceForAccessibility(entry.title+" "+instruction)
        }
        addView(shade,LayoutParams(-1,-1))
        shade.post{
            if(!isAttachedToWindow || !isShown || shade.parent==null){if(shade.parent!=null)close();return@post}
            render(0)
            com.example.limbuszhcn.FirstVisits(context).mark("overlay/$id")
        }
    }
}
internal fun LinearLayout.tutorial(id:String) {
    val size=(48f*resources.displayMetrics.density+.5f).toInt()
    val button=CruiseOverlayButton(context,"book","新手教程 · "+GuideBook.find(id).title){
        var ancestor=parent
        while(ancestor is View && ancestor !is OverlayGuide)ancestor=ancestor.parent
        (ancestor as? OverlayGuide)?.open(id)
    }
    button.addOnAttachStateChangeListener(object:View.OnAttachStateChangeListener{
        override fun onViewAttachedToWindow(v:View){
            var node=v.parent
            while(node is View && node !is OverlayGuide)node=node.parent
            (node as? OverlayGuide)?.firstShow(id)
        }
        override fun onViewDetachedFromWindow(v:View)=Unit
    })
    addView(button,LinearLayout.LayoutParams(size,size))
}
