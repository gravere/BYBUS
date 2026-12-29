package com.example.limbuszhcn

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.example.limbuszhcn.ui.theme.CraftEase
import com.example.limbuszhcn.ui.theme.LauncherColors as C

/** Only the explicit, public control titles in the lesson catalogue are
 * registered. Hold coordinates while attached, not view trees or screenshots. */
private fun View.windowOrigin():Offset {
    val screen=IntArray(2)
    val window=IntArray(2)
    getLocationOnScreen(screen)
    getLocationInWindow(window)
    return Offset((screen[0]-window[0]).toFloat(),(screen[1]-window[1]).toFloat())
}

internal val LocalGuideArea=staticCompositionLocalOf { "" }

// Scope a guide to the original Android window, including full-screen editors.
// Only an open tour needs layout observers or bring-into-view handles.
private class GuideCue(val id:String,val step:Int) {
    val changes=MutableStateFlow(0L)
    fun changed(){changes.value++}
}
private val cues=mutableStateMapOf<View,GuideCue>()
@Composable internal fun guideStep(id:String):Int {
    val cue=cues[LocalView.current]
    return if(cue?.id==id)cue.step else -1
}

@OptIn(ExperimentalFoundationApi::class)
private class GuidePoint(val owner:View,val label:String,val scope:String) {
    val reveal=BringIntoViewRequester()
    var coordinates:LayoutCoordinates?=null
    val attached:Boolean get()=coordinates?.isAttached==true
    fun bounds():Rect? {
        val box=coordinates?.takeIf{it.isAttached}?:return null
        val local=box.boundsInWindow()
        if(local.isEmpty || local.width<box.size.width*.80f || local.height<box.size.height*.60f)return null
        return local.translate(owner.windowOrigin())
    }
    companion object {
        val visible=linkedSetOf<GuidePoint>()
        private fun candidates(owner:View,scope:String,label:String):List<GuidePoint> {
            val points=visible.filter { it.owner===owner && it.attached && it.label==label }
            return if(scope.isNotEmpty() && points.any{it.scope==scope})points.filter{it.scope==scope}
                else points.filter{it.scope=="" || it.scope==scope}
        }
        fun locate(owner:View,scope:String,aliases:List<String>,area:Rect):Pair<Rect,String>? {
            for(label in aliases) {
                val matches=candidates(owner,scope,label).mapNotNull{it.bounds()}.filter{area.contains(it.center)}
                val best=matches.maxByOrNull{it.width*it.height}?:continue
                if(matches.all{best.contains(it.center) || it.contains(best.center)})
                    return best.intersect(area) to label
            }
            return null
        }
        suspend fun reveal(owner:View,scope:String,labels:List<String>):Boolean {
            for(label in labels) {
                val list=candidates(owner,scope,label)
                if(list.isEmpty())continue
                // A row and its label share one destination. Never scroll to a
                // random row among identical user-created entries.
                val target=list.maxByOrNull{it.coordinates?.size?.let{size->size.width.toLong()*size.height}?:0}?:continue
                if(list.size>1 && list.count{it.coordinates?.size==target.coordinates?.size}>1)continue
                try {target.reveal.bringIntoView()} catch(_:IllegalStateException) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                }
                return true
            }
            return false
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.guideTarget(title:String):Modifier {
    if(title !in GuideDestinations.names && !title.startsWith("回顾/") && !title.startsWith("入口/"))return this
    return composed {
        val owner=LocalView.current
        val cue=cues[owner]?:return@composed Modifier
        val area=LocalGuideArea.current
        val point=remember(owner,title,area){GuidePoint(owner,title,area)}
        DisposableEffect(point) {
            GuidePoint.visible.add(point)
            onDispose{GuidePoint.visible.remove(point);point.coordinates=null;cues[owner]?.changed()}
        }
        bringIntoViewRequester(point.reveal).onGloballyPositioned{point.coordinates=it;cue.changed()}
    }
}

@Composable internal fun FeatureTour(page:GuideEntry,manual:Boolean=false,ticket:Boolean=false,close:()->Unit) {
    val owner=LocalView.current
    val areaKey=LocalGuideArea.current
    val scope=if(areaKey.isNotEmpty())areaKey else GuideRoutes.panels[page.key].orEmpty()
    val fallback=remember(page.key,manual) {
        if(manual)listOf("回顾/"+page.key,page.title,"按功能回顾","搜索教程")
        else GuideRoutes.entryLabels(page)+GuideDestinations.steps(page.key).flatten()+listOf("入口/"+page.key)
    }
    var index by rememberSaveable(page.key){mutableIntStateOf(0)}
    val cue=remember(owner,page.key,index){GuideCue(page.key,index)}
    DisposableEffect(cue) {
        cues[owner]=cue
        onDispose{if(cues[owner]===cue)cues.remove(owner)}
    }
    val aliases=if(ticket)GuideRoutes.ticketStep(index) else GuideDestinations.steps(page.key)[index]
    val last=index==page.steps.lastIndex
    fun advance(){if(last)close() else index++}
    // A new transparent window can cover a conventional screen, a full-screen
    // editor or an embedded player without changing that page's navigation stack.
    Dialog(close,DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        val view=LocalView.current
        val window=(view.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.let{
                WindowCompat.setDecorFitsSystemWindows(it,false)
                it.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                it.setDimAmount(0f)
                it.setLayout(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.MATCH_PARENT)
                it.statusBarColor=android.graphics.Color.TRANSPARENT
                it.navigationBarColor=android.graphics.Color.TRANSPARENT
            }
        }
        var origin by remember(view){mutableStateOf<Offset?>(null)}
        BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned{
            origin=it.positionInWindow()+view.windowOrigin()
        }.testTag("tour-${page.key}").semantics{paneTitle=page.title}) {
            val density=LocalDensity.current
            val w=constraints.maxWidth.toFloat()
            val h=constraints.maxHeight.toFloat()
            val safe=WindowInsets.safeDrawing.asPaddingValues()
            val top=safe.calculateTopPadding()+12.dp
            val bottom=safe.calculateBottomPadding()+12.dp
            val gutter=14.dp
            val area=with(density){Rect(gutter.toPx(),top.toPx(),w-gutter.toPx(),h-bottom.toPx())}
            var marked by remember(page.key,w,h){mutableStateOf<Rect?>(null)}
            var entry by remember(page.key,index){mutableStateOf<String?>(null)}
            var focused by remember(page.key,index){mutableStateOf<String?>(null)}
            var searching by remember(page.key,index){mutableStateOf(true)}
            LaunchedEffect(page.key,index,w,h,area,origin,scope,ticket) {
                val delta=origin?:return@LaunchedEffect
                if(w<=0 || h<=0 || area.isEmpty)return@LaunchedEffect
                val allowed=area.translate(delta)
                fun locate(titles:List<String>)=GuidePoint.locate(owner,scope,titles,allowed)
                withFrameNanos{}
                if(manual || locate(aliases)==null)GuidePoint.reveal(owner,scope,if(manual)fallback else aliases)
                // Navigation, list item attachment and keyboard dismissal can all occur
                // on later frames. Keep the last cutout still until a real replacement exists.
                repeat(8) { n->
                    withFrameNanos{}
                    var found=if(manual)null else locate(aliases)
                    if(found==null && (n==1 || n==3))GuidePoint.reveal(owner,scope,if(manual)fallback else aliases)
                    // If content has yet to arrive, a visible prerequisite is
                    // preferable to an empty veil. Never click through to it.
                    if(found==null && !manual && n<5 && marked==null) {
                        val visibleEntry=locate(GuideRoutes.entryLabels(page))
                        if(visibleEntry!=null){
                            marked=visibleEntry.first.translate(-delta)
                            focused=visibleEntry.second;entry=visibleEntry.second;searching=false
                        }
                    }
                    if(found==null && n>=5) {
                        if(n==5 && locate(fallback)==null)GuidePoint.reveal(owner,scope,fallback)
                        found=locate(fallback)
                        entry=found?.second
                    } else if(found!=null)entry=null
                    if(found!=null) {
                        val next=found.first.translate(-delta)
                        if(next.width>5f && next.height>5f) {
                            focused=found.second;marked=next;searching=false
                        }
                    } else if(n==7) {marked=null;searching=false}
                    if(n<7)kotlinx.coroutines.delay(when(n){0->55L;1->90L;else->95L})
                }
                // Deferred data, IME movement or a late list layout can change a target
                // after the initial animation. Follow actual layout events, never poll
                // with a perpetual timer or retain a rectangle after its owner leaves.
                cue.changes.collect{
                    withFrameNanos{}
                    val exact=if(manual)null else locate(aliases)
                    val next=exact?:locate(fallback)
                    if(next!=null){
                        val bounds=next.first.translate(-delta)
                        if(bounds.width>5f && bounds.height>5f) {
                            focused=next.second
                            entry=next.second.takeIf{exact==null}
                            marked=bounds
                        }
                    } else {
                        marked=null;focused=null;entry=null
                    }
                }
            }
            val target=marked?:Rect(w*.5f,area.top,w*.5f,area.top)
            val frame=target.inflate(with(density){5.dp.toPx()}).intersect(Rect(0f,0f,w,h))
            val outline by animateRectAsState(frame,tween(235,easing=CraftEase),label="引导区域")
            val arrival=remember(page.key){Animatable(0f)}
            LaunchedEffect(page.key){arrival.animateTo(1f,tween(215,easing=CraftEase))}
            Canvas(Modifier.matchParentSize()) {
                val radius=CornerRadius(minOf(outline.height*.5f,19.dp.toPx()))
                val veil=Path().apply{
                    fillType=PathFillType.EvenOdd
                    addRect(Rect(Offset.Zero,size))
                    if(marked!=null)addRoundRect(RoundRect(outline,radius))
                }
                drawPath(veil,Color(0xff061b16),alpha=.73f*arrival.value)
                if(marked!=null) {
                    drawRoundRect(Color(0xffd1ede1),outline.topLeft,outline.size,radius,style=Stroke(1.7.dp.toPx()))
                    val above=outline.top-area.top>area.bottom-outline.bottom
                    val anchorX=outline.center.x.coerceIn(20.dp.toPx(),maxOf(20.dp.toPx(),w-20.dp.toPx()))
                    val y=if(above)outline.top else outline.bottom
                    val sign=if(above)-1f else 1f
                    drawLine(Color(0xffd1ede1),Offset(anchorX,y),Offset(anchorX,y+sign*12.dp.toPx()),2.dp.toPx())
                    drawCircle(Color(0xffe0f5df),3.2.dp.toPx(),Offset(anchorX,y))
                }
            }
            if(marked!=null && !searching)Box(Modifier.offset {IntOffset(target.left.toInt(),target.top.toInt())}
                .size(with(density){target.width.toDp()},with(density){target.height.toDp()})
                .testTag("tour-highlight").semantics{
                    contentDescription="高亮控件"
                    stateDescription=if(entry==null)"当前步骤" else "前置入口"
                }
                .clickable(remember{androidx.compose.foundation.interaction.MutableInteractionSource()},null,
                    onClickLabel=if(last)"完成" else "下一步"){advance()})
            val above=frame.top-area.top>area.bottom-frame.bottom
            val side=maxWidth>=600.dp && maxOf(frame.left,w-frame.right)>with(density){270.dp.toPx()} &&
                maxOf(frame.top-area.top,area.bottom-frame.bottom)<with(density){230.dp.toPx()}
            val right=side && frame.center.x < w/2f
            val position=if(side) {if(right) Alignment.CenterEnd else Alignment.CenterStart}
                else if(above)Alignment.BottomCenter else Alignment.TopCenter
            Box(Modifier.fillMaxSize().padding(
                start=if(right)with(density){frame.right.toDp()}+12.dp else gutter,
                end=if(side&&!right)with(density){(w-frame.left).toDp()}+12.dp else gutter,
                top=if(above||side)top else maxOf(top,with(density){frame.bottom.toDp()}+13.dp),
                bottom=if(!above||side)bottom else maxOf(bottom,with(density){(h-frame.top).toDp()}+13.dp)),
                contentAlignment=position) {
                Surface(Modifier.widthIn(max=442.dp).fillMaxWidth().graphicsLayer{
                    alpha=arrival.value;translationY=(1-arrival.value)*9.dp.toPx()
                },shape=RoundedCornerShape(24.dp),color=C.Panel,contentColor=C.Ink) {
                    Column(Modifier.padding(horizontal=17.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            ControlText(page.title,Modifier.weight(1f).semantics{heading()},
                                style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
                            Text("${index+1} / ${page.steps.size}",style=MaterialTheme.typography.labelLarge,color=C.Accent)
                            IconButton(close,Modifier.size(42.dp).semantics{contentDescription="关闭新手教程"}){
                                LauncherGlyph(Glyph.Close,C.Muted,Modifier.size(19.dp))
                            }
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                            page.steps.indices.forEach{i->
                                Box(Modifier.weight(1f).height(3.dp).clip(CircleShape)
                                    .background(if(i<=index)C.Accent else C.Line.copy(.46f)))
                            }
                        }
                        val via=entry
                        val route=if(!searching && (via!=null || marked==null))GuideRoutes.directions(page) else null
                        Crossfade(index,Modifier.weight(1f,fill=false).fillMaxWidth(),tween(135),label="教程步骤"){ step->
                            Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical=5.dp),
                                verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                if(route!=null)Text(route,color=C.Accent,style=MaterialTheme.typography.titleSmall)
                                val message=if(step==index && !manual && via==null)
                                    GuideRoutes.instruction(page,step,focused) else page.steps[step]
                                Text(message,Modifier.semantics{liveRegion=LiveRegionMode.Polite},
                                    color=C.Ink,style=MaterialTheme.typography.bodyMedium)
                            }
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            TextButton({if(index>0)index-- else close()},Modifier.weight(.72f).heightIn(min=48.dp)) {
                                Text(if(index==0)"跳过" else "上一步")
                            }
                            Button({advance()},Modifier.weight(1f).heightIn(min=48.dp)){
                                Text(if(last)"完成" else "下一步")
                            }
                        }
                    }
                }
            }
        }
    }
}
