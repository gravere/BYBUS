package com.example.limbuszhcn.automation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import com.example.limbuszhcn.*
import com.example.limbuszhcn.ui.theme.CraftEase
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import kotlin.math.roundToInt

/** The launch ticket and the side rail share one pending-task presentation. */
internal class PendingCruise {
    // Only the automatic reminder waits for the ticket. An explicit tap on a
    // pending launch must still work even while the home is loading.
    var ticketReady by mutableStateOf(false)
    var requested by mutableStateOf<JSONObject?>(null)
        private set
    var gameOnly by mutableStateOf<(() -> Unit)?>(null)
        private set
    fun open(context:android.content.Context,run:JSONObject,launchOnly:(()->Unit)?=null) {
        if(!CruiseRecovery.unfinished(run))return
        CruiseShelf.keep(context,CruiseShelf.token(run))
        gameOnly=launchOnly?.takeIf { run.optString("status")=="paused" && !run.has(CruiseNotificationResume.KEY) }
        requested=run
    }
    fun close(){requested=null;gameOnly=null}
}
internal val LocalPendingCruise=compositionLocalOf<PendingCruise?> { null }

/** App-local only. No overlay permission, timer, or retained task model in the background. */
@Composable internal fun CruiseShelfHost(gameAttached:Boolean=false,reservingDrawer:Boolean=false) {
    if(!BuildConfig.CRUISE_AVAILABLE || !rememberCruiseEnabled())return
    val drawer=LocalPendingCruise.current
    val request=drawer?.requested
    val keys=rememberDeferred()
    if(keys.isEmpty() && request==null)return
    val context=LocalContext.current
    val active=rememberLifecycleAtLeast(LocalLifecycleOwner.current.lifecycle,Lifecycle.State.RESUMED).value
    if(!active)return
    val embedded=gameAttached||LocalGamePanel.current!=null
    val prefs=remember(context){CruiseSettings(context).preferences}
    var pending by remember{mutableStateOf<List<CruiseShelf.Item>>(emptyList())}
    var review by remember{mutableStateOf<String?>(null)}
    var ongoing by remember{mutableStateOf(false)}
    LaunchedEffect(keys,request) {
        while(true) {
            val revision=CruiseUiSignal.revision
            val update=withContext(Dispatchers.IO) {runCatching{
                val run=AutomationStore(File(context.filesDir,"automation-runtime")).read("cruise.json")
                val teams=if(keys.any{it.startsWith('s')})
                    AutomationStore(File(context.filesDir,"automation")).previewProfiles() else emptyList()
                Triple(CruiseShelf.resolve(keys,run,teams),CruiseRecovery.unfinished(run),run)
            }.getOrNull()}
            if(update==null) {
                CruiseUiSignal.awaitChange(revision,2400)
                continue
            }
            if(!CruiseShelf.reconcile(prefs,keys,revision,update.first)) {
                if(CruiseShelf.read(prefs)!=keys)break
                continue
            }
            val live=update.third
            if(request!=null && (live==null || !update.second || live.optString("id")!=request.optString("id") ||
                live.optString("status")!=request.optString("status") || CruiseShelf.token(live)!=CruiseShelf.token(request))) {
                if(drawer?.requested===request)drawer?.close()
            }
            pending=update.first
            ongoing=update.second
            CruiseUiSignal.awaitChange(revision)
        }
    }
    val visible=buildList<CruiseShelf.Item> {
        if(request!=null)add(CruiseShelf.Item(CruiseShelf.token(request)?:"live-"+request.optString("id"),request,CruiseShelf.taskChange(request)))
        addAll(pending.filter{it.key in keys && (request==null || it.run==null)})
    }
    if(visible.isEmpty() || (drawer!=null && request==null && !embedded && (!drawer.ticketReady || reservingDrawer)))return
    val current=visible.firstOrNull{it.key==review}
    if(current!=null) {
        key(current.key) {
            CruiseReview(current.change,current.run,{review=null},gameAttached=embedded) {
                android.widget.Toast.makeText(context,it,android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    } else {
        DeferredRail(visible,ongoing,prefs.getBoolean(CruiseShelf.EDGE,false),prefs.getFloat(CruiseShelf.Y,.57f),
            reveal=request,closeRequest={drawer?.close()},gameOnly=drawer?.gameOnly?.takeUnless{embedded},
            save={left,y->prefs.edit().putBoolean(CruiseShelf.EDGE,left).putFloat(CruiseShelf.Y,y).apply()}) { item->
            when {
                item.change!=null||item.run?.has("teamDuplicate")==true->review=item.key
                item.run!=null && item.run.optString("status")!="paused"->{
                    if(!embedded)context.startActivity(CruiseLaunch.gameIntent(context,item.run.optString("id")))
                }
                item.run!=null->resumeCruise(context,item.run,embedded)
            }
        }
    }
}

@Composable internal fun CruiseReview(change:CruiseTeamChangePrompt?,run:JSONObject?,close:()->Unit,gameAttached:Boolean=false,error:(String)->Unit) {
    val context=LocalContext.current
    val embedded=gameAttached||LocalGamePanel.current!=null
    if(change!=null)TeamChangeActions(change,{CruiseShelf.keep(context,CruiseShelf.token(change));close()},gameAttached=embedded,onChanged=close)
    else if(run?.has("teamDuplicate")==true)PendingTeamChoice(run,null,{close()},{
        if(!embedded)context.startActivity(CruiseLaunch.gameIntent(context,run.getString("id")))
    },{close();error(it)},explicit=true)
}

@Composable internal fun DeferredRail(rows:List<CruiseShelf.Item>,ongoing:Boolean,initialLeft:Boolean,
    initialFraction:Float,save:(Boolean,Float)->Unit,reveal:JSONObject?=null,closeRequest:()->Unit={},gameOnly:(()->Unit)?=null,select:(CruiseShelf.Item)->Unit) {
    if(rows.isEmpty())return
    var open by remember{mutableStateOf(reveal!=null)}
    var mounted by remember{mutableStateOf(open)}
    var automatic by remember{mutableStateOf(open)}
    var interactive by remember{mutableStateOf(false)}
    var menuHeight by remember{mutableIntStateOf(0)}
    val motion=remember{Animatable(0f)}
    var ending by remember{mutableStateOf<CruiseShelf.Item?>(null)}
    val context=LocalContext.current
    val commands=rememberCoroutineScope()
    var stopping by remember{mutableStateOf(false)}
    fun unfold(fromTicket:Boolean){
        if(stopping)return
        if(!mounted) {
            automatic=fromTicket
            menuHeight=0
        }
        ending=null
        mounted=true
        open=true
    }
    LaunchedEffect(reveal){if(reveal!=null)unfold(true)}
    fun fold(){
        if(!open || stopping)return
        if(interactive)automatic=false
        interactive=false
        open=false
    }
    // Start with the content measured and a frame composed at zero opacity.
    // Keep the same rows mounted through the reverse trip to the rail.
    LaunchedEffect(open,mounted,menuHeight>0) {
        if(!mounted)return@LaunchedEffect
        if(open) {
            if(menuHeight==0)return@LaunchedEffect
            withFrameNanos{}
            motion.animateTo(1f,tween(if(automatic)370 else 314,easing=CubicBezierEasing(.22f,.64f,.22f,1f)))
            interactive=true
        } else {
            motion.animateTo(0f,tween(246,easing=CubicBezierEasing(.42f,0f,.34f,1f)))
            ending=null
            mounted=false
            closeRequest()
        }
    }
    var left by remember{mutableStateOf(initialLeft)}
    var fraction by remember{mutableFloatStateOf(initialFraction.coerceIn(0f,1f))}
    LaunchedEffect(initialLeft,initialFraction){left=initialLeft;fraction=initialFraction.coerceIn(0f,1f)}
    val hue=Color(0xFFF5C57B)
    val pine=Color(0xFF154C43)
    val chalk=Color(0xFFFFF9E9)
    val count=rows.size
    val first=rows.first()
    val pause=first.run!=null&&first.change==null&&!first.run.has("teamDuplicate")
    val accessibility=if(count>1)"待处理 $count 项" else if(pause)"已暂停的任务" else "待核对的编队"
    BackHandler(open){if(ending!=null)ending=null else fold()}
    Box(Modifier.fillMaxSize().testTag("cruise-shelf-root")) {
    if(mounted)Box(Modifier.matchParentSize().graphicsLayer{alpha=motion.value}
        .background(Color(0xFF091C17).copy(.29f))
        .clickable(remember{MutableInteractionSource()},indication=null,onClickLabel="收起"){fold()})
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        val density=LocalDensity.current
        val width=constraints.maxWidth.toFloat()
        val height=constraints.maxHeight.toFloat()
        val edge=with(density){32.dp.roundToPx().toFloat()}
        val h=with(density){72.dp.roundToPx().toFloat()}
        val slideX=(width-edge).coerceAtLeast(0f)
        val slideY=(height-h).coerceAtLeast(0f)
        var grab by remember(width,height){mutableStateOf<Offset?>(null)}
        val side=if(left)0f else 1f
        val lift by animateFloatAsState(if(grab==null)0f else 1f,tween(155,easing=CraftEase),label="拉出侧签")
        val horizontal=remember(width){Animatable(if(left)0f else slideX)}
        val scope=rememberCoroutineScope()
        fun snap(x:Float,y:Float) {
            fraction=(y/slideY.coerceAtLeast(1f)).coerceIn(0f,1f)
            left=x+edge/2f<=width/2f
            save(left,fraction)
        }
        LaunchedEffect(slideX,left,grab==null) {
            if(grab==null)horizontal.animateTo(if(left)0f else slideX,spring(dampingRatio=.86f,stiffness=490f))
        }
        val profile=RoundedCornerShape(12.dp)
        val crest=if(left)RoundedCornerShape(0.dp,12.dp,12.dp,0.dp) else RoundedCornerShape(12.dp,0.dp,0.dp,12.dp)
        val display=if(grab!=null)profile else crest
        val press=remember{MutableInteractionSource()}
        if(!open || (!automatic && !interactive))Box(Modifier.offset{IntOffset((grab?.x?:horizontal.value).roundToInt(),(grab?.y?:fraction*slideY).roundToInt())}
            .size(32.dp,72.dp).systemGestureExclusion().graphicsLayer {
                val fade=PassModel.range(motion.value,.02f,.54f)
                alpha=1f-fade
                val scale=1f+lift*.06f-fade*.14f
                scaleX=scale;scaleY=scale
                translationX=(if(left)-1f else 1f)*fade*size.width*.42f
            }.testTag("cruise-shelf")
            .semantics {
                contentDescription=accessibility
                stateDescription=if(left)"停靠在左侧" else "停靠在右侧"
                customActions=listOf(CustomAccessibilityAction(if(left)"移到右侧" else "移到左侧"){
                    left=!left;save(left,fraction);true
                })
            }
            .pointerInput(slideX,slideY){
                detectDragGestures(onDragStart={
                    grab=Offset(horizontal.value,slideY*fraction)
                },onDragEnd={
                    val end=grab
                    if(end!=null)scope.launch {
                        horizontal.snapTo(end.x)
                        snap(end.x,end.y)
                        grab=null
                    }
                },onDragCancel={grab=null}){change,delta->
                    change.consume()
                    grab=grab?.let{Offset((it.x+delta.x).coerceIn(0f,slideX),(it.y+delta.y).coerceIn(0f,slideY))}
                }
            }.clickable(press,indication=null,enabled=!open,
                role=Role.Button,onClickLabel="展开"){unfold(false)},contentAlignment=Alignment.Center) {
            // The counter and glyph are two rows on ONE ticket. No overlay
            // insets are ever added to the page behind it. Keep the count in
            // the rectangular centre of the ink, away from the curved ends.
            val bodyHeight by animateDpAsState(if(count>1)56.dp else 46.dp,tween(180,easing=CraftEase),label="侧签高度")
            Column(Modifier.align(if(left)Alignment.CenterStart else Alignment.CenterEnd)
                .width(if(count>=100)29.dp else 24.dp).height(bodyHeight).testTag("shelf-ink")
                .clip(display)
                .background(Brush.verticalGradient(listOf(Color(0xFF326B5C),pine,Color(0xFF123D35))))
                .border(.8.dp,Brush.verticalGradient(listOf(chalk.copy(.46f),hue.copy(.24f))),display),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                LauncherGlyph(if(pause)Glyph.Pause else Glyph.Team,chalk,Modifier.size(16.dp))
                AnimatedVisibility(count>1,enter=fadeIn(tween(135))+scaleIn(initialScale=.90f),
                    exit=fadeOut(tween(90))+scaleOut(targetScale=.95f)){
                    val numeral=with(density){(if(count>999)8.5.dp else if(count>99)10.5.dp else 12.dp).toSp()}
                    Column(horizontalAlignment=Alignment.CenterHorizontally) {
                        Spacer(Modifier.height(4.dp))
                        Box(Modifier.width(if(count>99)23.dp else 19.dp).height(17.dp).testTag("shelf-count"),
                            contentAlignment=Alignment.Center) {
                            androidx.compose.animation.Crossfade(count,animationSpec=tween(135),label="待办数量"){
                                Text(if(it>999)"999+" else it.toString(),fontSize=numeral,lineHeight=numeral*1.15f,
                                    letterSpacing=with(density){0.dp.toSp()},maxLines=1,softWrap=false,color=hue,
                                    fontWeight=FontWeight.Bold,modifier=Modifier.testTag("shelf-numeral"))
                            }
                        }
                    }
                }
            }
        }
        if(mounted) {
            val y=(slideY*fraction+h/2f)
            val pad=with(density){10.dp.toPx()}
            val top=(y-menuHeight/2f).coerceIn(pad,(height-pad-menuHeight).coerceAtLeast(pad))
            Surface(modifier=Modifier.align(if(left)Alignment.TopStart else Alignment.TopEnd)
                .offset{IntOffset(0,top.roundToInt())}.padding(horizontal=10.dp)
                .widthIn(max=362.dp).fillMaxWidth().heightIn(max=(maxHeight-20.dp).coerceAtLeast(0.dp))
                .onSizeChanged {menuHeight=it.height}.graphicsLayer{
                    val t=motion.value
                    val trail=1f-t
                    val pivot=((y-top)/size.height.coerceAtLeast(1f)).coerceIn(0f,1f)
                    alpha=PassModel.range(t,.04f,.91f)
                    transformOrigin=if(automatic)TransformOrigin(.5f,.65f) else TransformOrigin(side,pivot)
                    scaleX=1f-trail*(if(automatic).055f else .32f)
                    scaleY=1f-trail*(if(automatic).055f else .18f)
                    translationX=if(automatic)0f else (if(left)-1 else 1)*trail*size.width*.24f
                    translationY=if(automatic)trail*23.dp.toPx() else 0f
                }.testTag("cruise-drawer"),shape=RoundedCornerShape(24.dp),color=C.Panel,
                shadowElevation=10.dp,border=BorderStroke(.8.dp,C.Line.copy(.55f))) {
                LazyColumn(Modifier.fillMaxWidth().graphicsLayer {
                    val t=PassModel.range(motion.value,.14f,1f)
                    alpha=t
                    translationY=(1f-t)*7.dp.toPx()
                },contentPadding=PaddingValues(13.dp),
                    verticalArrangement=Arrangement.spacedBy(9.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(start=5.dp),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                            CruiseGlyph(CruiseIcon.Compass,C.Accent,Modifier.size(22.dp))
                            Text("待处理",style=MaterialTheme.typography.titleMedium,color=C.Ink,modifier=Modifier.weight(1f))
                            IconButton({fold()},Modifier.semantics{contentDescription="收起待办"}) {
                                LauncherGlyph(Glyph.Close,C.Muted,Modifier.size(19.dp))
                            }
                        }
                    }
                    if(gameOnly!=null && reveal!=null) item {
                        OutlinedButton({if(open && interactive && !stopping){fold();gameOnly()}},
                            Modifier.fillMaxWidth().heightIn(min=46.dp),enabled=interactive&&!stopping) {
                            Text("只进游戏，保留暂停")
                        }
                    }
                    items(rows,key={it.key}){item->
                        val locked=item.change?.task==false&&ongoing
                        val choice=item.change!=null||item.run?.has("teamDuplicate")==true
                        val waiting=item.run?.has(CruiseNotificationResume.KEY)==true
                        val action=when {
                            locked->"请先处理当前巡航"
                            choice->"核对编队"
                            waiting->"正在返回"
                            item.run!=null && item.run.optString("status")!="paused"->"返回游戏"
                            item.run?.optBoolean("smartOnly")==true->"继续领航"
                            else->"继续巡航"
                        }
                        val run=item.run
                        val confirm=ending?.key==item.key
                        val stopButton:@Composable (Modifier)->Unit={size->
                            if(run!=null) OutlinedButton({
                                if(interactive && !confirm)ending=item
                                else if(interactive && !stopping) {
                                    stopping=true
                                    commands.launch {
                                        val ok=withContext(Dispatchers.IO) { runCatching{
                                            CruiseService.endFromShelf(context,run)
                                        }.getOrDefault(false) }
                                        stopping=false
                                        fold()
                                        if(!ok)android.widget.Toast.makeText(context,"任务已变化，请重新核对",android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },size.heightIn(min=46.dp),enabled=interactive&&!stopping,shape=RoundedCornerShape(12.dp),
                                border=BorderStroke(1.dp,C.Error.copy(.45f)),colors=ButtonDefaults.outlinedButtonColors(
                                    contentColor=C.Error,disabledContentColor=if(stopping)C.Muted else C.Error)){
                                Text(if(confirm)"确认结束" else "结束任务")
                            }
                        }
                        if(choice && run==null) {
                            val similar=rows.filter{it.change!=null&&it.title==item.title}
                            val detail=if(similar.size>1)
                                "方案 ${similar.indexOfFirst{it.key==item.key}+1} · ${item.subtitle.ifBlank{item.detail}}" else item.detail
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(C.AccentSoft.copy(.60f))
                                .clickable(enabled=interactive&&!locked&&!waiting,role=Role.Button,onClickLabel=action) {
                                    if(open){fold();select(item)}
                                }.heightIn(min=67.dp).padding(horizontal=13.dp,vertical=10.dp),
                                horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                    ControlText(item.title,style=MaterialTheme.typography.titleSmall,color=C.Ink)
                                    ControlText(if(locked)action else detail,style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                                }
                                if(!locked) {
                                    Text(action,style=MaterialTheme.typography.labelLarge,color=C.Accent)
                                    LauncherGlyph(Glyph.Chevron,C.Accent,Modifier.size(14.dp))
                                }
                            }
                        }else Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.AccentSoft.copy(.60f))
                            .padding(14.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
                            ControlText(item.title,style=MaterialTheme.typography.titleSmall,color=C.Ink)
                            if(item.detail!=item.title)ControlText(item.detail,style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                            if(confirm)Text("只结束 BYBUS 任务，保留游戏进度和队伍。",style=MaterialTheme.typography.bodyMedium)
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                if(confirm)stopButton(Modifier.weight(1f))
                                Button({if(interactive && open && !stopping){if(confirm)ending=null else {fold();select(item)}}},
                                    Modifier.weight(1f).heightIn(min=46.dp),enabled=interactive&&!stopping&&(confirm||!waiting),
                                    shape=RoundedCornerShape(12.dp),contentPadding=PaddingValues(6.dp),
                                    colors=ButtonDefaults.buttonColors(
                                        containerColor=C.Accent,contentColor=MaterialTheme.colorScheme.onSecondary,
                                        disabledContainerColor=if(stopping||waiting)C.Accent.copy(.22f) else C.Accent,
                                        disabledContentColor=if(stopping||waiting)C.Muted else MaterialTheme.colorScheme.onSecondary)){
                                    Text(if(confirm)"取消" else action)
                                }
                                if(!confirm)stopButton(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
    }
}
