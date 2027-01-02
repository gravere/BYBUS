package com.example.limbuszhcn

import com.example.limbuszhcn.ui.theme.PressKind
import com.example.limbuszhcn.ui.theme.craftPress

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onGloballyPositioned
import kotlinx.coroutines.flow.collect
import com.example.limbuszhcn.automation.CruiseWorkspace
import com.example.limbuszhcn.migration.MigrationWorkspace
import com.example.limbuszhcn.migration.MigrationUnavailable
import com.example.limbuszhcn.mods.ModWorkspace
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.launch
import kotlin.math.abs

private val LauncherPage.icon get() = when (this) {
    LauncherPage.Home -> Glyph.Play
    LauncherPage.Cruise -> Glyph.Cruise
    LauncherPage.Translation -> Glyph.Translation
    LauncherPage.Coverage -> Glyph.Search
    LauncherPage.Ai -> Glyph.Ai
    LauncherPage.Updates -> Glyph.Upgrade
    LauncherPage.Mods -> Glyph.Apps
    LauncherPage.Orientation -> Glyph.Rotate
    LauncherPage.Migration -> Glyph.Folder
    LauncherPage.Google -> Glyph.Account
    LauncherPage.Icon -> Glyph.Image
}

// Read every move before child clickables consume it. A long home page gets
// the whole gesture until a new stroke begins at the bottom of its scroll.
private fun Modifier.pullTools(open: State<() -> Unit>, scroll: ScrollState? = null) = pointerInput(scroll) {
    val distance = 44.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (scroll?.canScrollForward == true || scroll?.isScrollInProgress == true) return@awaitEachGesture
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.singleOrNull() ?: break
            if (!change.pressed || change.isConsumed || change.id != down.id) break
            val delta = change.position - down.position
            if (abs(delta.x) > viewConfiguration.touchSlop && abs(delta.x) > abs(delta.y)) break
            if (-delta.y > distance && -delta.y > abs(delta.x) * 1.5f) {
                change.consume()
                open.value()
                break
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReturnToTicket(fx:HomeFx,pager:androidx.compose.foundation.pager.PagerState) {
    LaunchedEffect(fx.replay,fx.startGuide) {
        if((fx.replay>0 || fx.startGuide>0) &&
            (pager.currentPage!=0 || pager.currentPageOffsetFraction!=0f || pager.isScrollInProgress))
            pager.scrollToPage(0)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ColumnScope.LauncherPager(
    homeScroll: ScrollState, blocked: Boolean, onTools: () -> Unit, guide: () -> Unit, settings: @Composable () -> Unit,
    game:HomeGame?=null, account:String?=null,geometry:WorkspaceGeometry?=null,railFrame:Modifier=Modifier,
    migrationAllowed:Boolean=true, onMigrated:()->Unit={},onCommunity:(()->Unit)?=null,
    home: @Composable BoxWithConstraintsScope.() -> Unit,
    pageBody: @Composable (String) -> Unit,
    footer: @Composable (String) -> Unit
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("launcher_pages", Context.MODE_PRIVATE) }
    val fx = requireNotNull(LocalHomeFx.current)
    val choices = remember { LauncherPage.available(BuildConfig.CRUISE_AVAILABLE, BuildConfig.MODS_AVAILABLE) }
    var stored by remember { mutableStateOf(prefs.getString("pinned", null)) }
    val pages = remember(stored) { LauncherPage.restore(stored, choices) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var initial by rememberSaveable { mutableStateOf(LauncherPage.Home.id) }
    val tools = rememberUpdatedState<() -> Unit> { if (!blocked && !picking) onTools() }
    // A changed page list starts on the first addition or the previously visible stable ID.
    key(LauncherPage.encode(pages)) {
        val pager = rememberPagerState(initialPage = pages.indexOfFirst { it.id == initial }.coerceAtLeast(0)) { pages.size }
        val scope = rememberCoroutineScope()
        val rail=remember(fx){RailMotion()}
        val tabScroll=rememberScrollState()
        rail.Run(fx,blocked || picking || fx.teachingTabs,pager.isScrollInProgress || tabScroll.isScrollInProgress)
        fun selectPage(index:Int) {
            rail.wake()
            if(index in pages.indices && !blocked && !picking)scope.launch {
                pager.animateScrollToPage(index,animationSpec=tween(260,easing=com.example.limbuszhcn.ui.theme.CraftEase))
            }
        }
        val inWorkspace=pages[pager.settledPage] in listOf(LauncherPage.Cruise,LauncherPage.Mods)
        val warmAllowed=pages.size>1 && game==null
        var warm by remember(account,warmAllowed){mutableStateOf(false)}
        LaunchedEffect(account,warmAllowed) {
            if(warmAllowed) {
                // Leave the launcher's very first frame to the ticket. The neighbour is ready
                // before the first drag, with no automation loop or service started here.
                withFrameNanos { }
                withFrameNanos { }
                warm=true
            }
        }
        LaunchedEffect(pager.settledPage,picking) {
            initial = pages[pager.settledPage].id
            fx.home=pager.settledPage==0 && !picking
        }
        LaunchedEffect(game) {
            if(game!=null) {
                picking=false
                pager.scrollToPage(0)
            }
        }
        LaunchedEffect(fx.teachingTicket){if(fx.teachingTicket)pager.scrollToPage(0)}
        ReturnToTicket(fx,pager)
        BackHandler(!blocked && !picking && pager.currentPage != 0) {
            scope.launch { pager.animateScrollToPage(0) }
        }
        // The prototype is a 390 px phone. Keep system font scaling and only
        // reduce the artwork on narrower windows, never the rest of the app.
        val native=androidx.compose.ui.platform.LocalDensity.current
        val width=androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
        val artwork=remember(native.density,native.fontScale,width) {
            androidx.compose.ui.unit.Density(native.density*(width/390f).coerceIn(.90f,1f),native.fontScale)
        }
        val compact=remember(native,geometry) {
            androidx.compose.ui.unit.Density(native.density*(geometry?.scale?:1f)*(geometry?.panelScale?:1f),native.fontScale)
        }
        Box(railFrame,contentAlignment=Alignment.Center) {
        CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides artwork) {
            Box(Modifier.fillMaxWidth().heightIn(min=56.dp),contentAlignment=Alignment.Center) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.size(30.dp).spot("mark").craftPress(PressKind.Icon).clip(CircleShape)
                        .combinedClickable(interactionSource=remember {androidx.compose.foundation.interaction.MutableInteractionSource()},indication=null,
                            role=Role.Button,onClickLabel="重播开屏动画",onLongClickLabel="打开社区消息",onLongClick=onCommunity,
                            onClick={rail.wake();fx.preview()})
                        .semantics{contentDescription="BYBUS 标志"}) {
                        LauncherGlyph(Glyph.Mark,C.Accent,Modifier.fillMaxSize().graphicsLayer {
                            alpha=fx.revealMark()
                        })
                    }
                    Box(Modifier.weight(1f).heightIn(min=48.dp).then(rail.observe()).graphicsLayer {
                        alpha=fx.revealRail()
                        translationY=(1-alpha)*4.dp.toPx()
                    }, contentAlignment=Alignment.Center) {
                        PageRail(pages,pager.currentPage,{pager.currentPage+pager.currentPageOffsetFraction},
                            ::selectPage,{rail.wake();picking=true},rail,tabScroll)
                        if(rail.dismissesOnly)RailWakeTarget(rail) { delta -> selectPage(pager.currentPage+delta) }
                    }
                    Box(Modifier.graphicsLayer {alpha=.32f+.68f*fx.revealRail()}) {settings()}
                }
                BrandMotion(fx,Modifier.fillMaxWidth().height(56.dp).onGloballyPositioned(rail::track),rail)
            }
        }
        }
        HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f), pageSpacing = 0.dp,
            // An inner swipe stays with its owner until release. A fresh outward stroke can leave an edge.
            // The top rail is always a direct route back to the launcher pages.
            userScrollEnabled=!inWorkspace && game?.panelOpen!=true,
            beyondViewportPageCount=if(warm)1 else 0,
            key = { pages[it].id }, verticalAlignment = Alignment.Top) { index ->
            val page = pages[index]
            if (page == LauncherPage.Home) {
                // The ticket still exists for the whole peel and return. Keep
                // its density fixed when the player attaches underneath it.
                CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides artwork,
                    LocalVisitScope provides "player", LocalVisitVisible provides (LocalVisitVisible.current &&
                        pager.settledPage==index && !pager.isScrollInProgress && !blocked && !picking)) {
                    val pane=if(game==null)Modifier.pullTools(tools,homeScroll) else Modifier
                    BoxWithConstraints(Modifier.fillMaxSize().then(pane),content=home)
                }
            } else {
              // Preview the real layout during a swipe. Use the same physical
              // gutters and design density for every quick workspace.
              val arriving by remember(pager,index) { derivedStateOf {
                  pager.targetPage==index || abs(pager.currentPage+pager.currentPageOffsetFraction-index)<.999f
              } }
              val settled=pager.settledPage==index && !pager.isScrollInProgress
              val quickFrame=if(geometry!=null)Modifier.widthIn(max=geometry.width.dp).fillMaxSize()
                    .padding(horizontal=geometry.margin.dp) else Modifier.fillMaxSize()
              Box(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter){
              Box(quickFrame) {
              CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides compact) {
              if (page==LauncherPage.Cruise || page==LauncherPage.Mods || page==LauncherPage.Migration) {
                key(account) {
                    val host=remember(context) { generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }
                        .filterIsInstance<androidx.activity.ComponentActivity>().first() }
                    val front=pager.settledPage==index && !picking && !blocked
                    val go:(Int)->Unit={ delta ->
                        val target=index+delta
                        if(front && target in pages.indices && !pager.isScrollInProgress)scope.launch {
                            pager.animateScrollToPage(target,animationSpec=tween(238,easing=com.example.limbuszhcn.ui.theme.CraftEase))
                        }
                    }
                    val close:()->Unit={scope.launch{pager.animateScrollToPage(0)}}
                    val active=settled && front
                    var started by remember { mutableStateOf(false) }
                    LaunchedEffect(active){ if(active)started=true }
                    // Recovery can change game files. The neighbour shows the
                    // real transfer form with inert actions until it takes focus.
                    CompositionLocalProvider(LocalQuickEdge provides if(front)go else null,
                        LocalStripOwner provides remember { StripOwner() },
                        LocalVisitScope provides "quick",
                        LocalVisitVisible provides (LocalVisitVisible.current && front && !pager.isScrollInProgress),
                        LocalQuickWorkspace provides (page!=LauncherPage.Cruise)) {
                        when {
                            page==LauncherPage.Cruise -> host.CruiseWorkspace(0,inlinePage=true,front=front){close()}
                            page==LauncherPage.Mods -> host.ModWorkspace(quick=true,front=active,
                                arriving=arriving && !blocked && !picking,close=close)
                            !active && !started -> com.example.limbuszhcn.migration.MigrationScreen(
                                com.example.limbuszhcn.migration.MigrationModel.currentState()
                                    ?:com.example.limbuszhcn.migration.MigrationState(message=""),
                                {},{},{},{},{},{},quick=true)
                            !migrationAllowed && com.example.limbuszhcn.migration.MigrationModel.currentState()?.busy!=true &&
                                com.example.limbuszhcn.migration.MigrationModel.currentState()?.done!=true -> MigrationUnavailable()
                            else -> host.MigrationWorkspace(front,migrationAllowed,onMigrated,close)
                        }
                    }
                }
            } else {
                var entered by remember { mutableStateOf(false) }
                LaunchedEffect(settled){if(settled)entered=true}
                if(arriving || entered || page in listOf(LauncherPage.Translation,LauncherPage.Orientation,LauncherPage.Google))
                CompositionLocalProvider(LocalQuickWorkspace provides true, LocalVisitScope provides "quick",
                    LocalVisitVisible provides (LocalVisitVisible.current && pager.settledPage==index &&
                        !pager.isScrollInProgress && !blocked && !picking)) {
                    BoxWithConstraints(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter) {
                    // The primary action stays sticky only if there is space for both
                    // the full action and the editor above it. A short sheet scrolls as one.
                    val pageWidth=if(page==LauncherPage.Orientation && maxWidth>=740.dp)1060.dp else 680.dp
                            val short=maxHeight<660.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale>1.12f
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Column(Modifier.weight(1f).widthIn(max = pageWidth).fillMaxWidth()
                            .verticalScroll(rememberScrollState()).padding(vertical=10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            WorkspaceTitle(page.icon,page.label,guide=GuideBook.quick(page))
                            pageBody(if(page==LauncherPage.Google)"game-accounts" else page.id)
                            if(short)footer(page.id)
                        }
                        if(!short)Box(Modifier.widthIn(max = pageWidth).fillMaxWidth()) { footer(page.id) }
                    }
                    }
                }
            }
        }
              }
              }
              }
            }
        Box(railFrame.fillMaxWidth().height(48.dp).pullTools(tools),contentAlignment=Alignment.Center) {
            TextButton(guide,Modifier.spot("guide").craftPress(PressKind.Chip,shape=CircleShape)) {
                Text("使用说明",color=C.Muted,style=MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(6.dp))
                LauncherGlyph(Glyph.Chevron,C.Muted,Modifier.size(12.dp))
            }
        }
        if (picking && !blocked) PagePicker(choices, pages, { picking = false }) { updated ->
            initial = LauncherPage.afterEdit(pages, pages[pager.currentPage], updated).id
            stored = LauncherPage.encode(updated)
            prefs.edit().putString("pinned", stored).apply()
            picking = false
        }
    }
}

@Composable
private fun BoxScope.RailWakeTarget(rail:RailMotion,step:(Int)->Unit) {
    val go by rememberUpdatedState(step)
    Box(Modifier.matchParentSize().guideTarget("展开快速页面").semantics { contentDescription="展开快速页面" }
        .pointerInput(rail) {
            var moved=false
            detectHorizontalDragGestures(onDragStart={moved=false}) { change, dx ->
                change.consume()
                if(!moved && dx!=0f) {
                    moved=true
                    go(if(dx<0)1 else -1)
                }
            }
        }.clickable(remember {androidx.compose.foundation.interaction.MutableInteractionSource()},
            indication=null,role=Role.Button,onClick=rail::wake))
}

@Composable
private fun PageRail(pages: List<LauncherPage>, selected: Int, position: () -> Float, select: (Int) -> Unit,
    add: () -> Unit, motion:RailMotion,scroll:ScrollState) {
    val home=requireNotNull(LocalHomeFx.current)
    val accent=C.Accent
    val density=androidx.compose.ui.platform.LocalDensity.current
    val measurer=androidx.compose.ui.text.rememberTextMeasurer()
    val font=LocalTextStyle.current.copy(fontSize=14.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold)
    val preferred=remember(pages,font,density,measurer) {
        with(density) { maxOf(52.dp.roundToPx(),pages.maxOf{measurer.measure(it.title,font,softWrap=false).size.width}+20.dp.roundToPx()) }
    }
    val dark=C.Background.luminance()<.5f
    val ring=if(dark)Color.White.copy(.13f) else Color(0xff1b2f27).copy(.13f)
    val glass=if(dark)Color(0xb329322c) else Color.White.copy(.72f)
    val thumb=if(dark)Color(0xff3c493f) else Color.White
    // Content keeps its measured size, scroll position and tab geometry through the fold.
    // Only the empty sheet contracts. The label and the original ink stay undistorted.
    Box(Modifier.spot("rail").guideTarget("快速页面").then(if(motion.dismissesOnly)Modifier.clearAndSetSemantics{} else Modifier),
        contentAlignment=Alignment.Center) {
        Box(Modifier.matchParentSize().graphicsLayer {
            val t=motion.amount()
            val fold=RailMotion.ramp(t/.54f)
            val travel=RailMotion.travel(t)
            alpha=RailMotion.paper(t)
            val endWidth=(64+46*travel).dp.toPx()
            val half=(size.width-endWidth)*.5f
            translationX=motion.anchor().coerceIn(-half.coerceAtLeast(0f),half.coerceAtLeast(0f))*RailMotion.gathering(t)
            scaleX=1f-fold*(1f-(endWidth/size.width.coerceAtLeast(1f)).coerceAtMost(1f))
            scaleY=1f-.86f*RailMotion.ramp((t-.21f)/.41f)
        }.shadow(3.dp,CircleShape,ambientColor=ring,spotColor=ring)
            .background(glass,CircleShape).border(.5.dp,ring,CircleShape))
        Row(Modifier.graphicsLayer {
            val k=RailMotion.tabs(motion.amount())
            alpha=k*(home.landing?.labels(home.elapsed) ?: 1f)
            translationY=(k-1f)*2.5.dp.toPx()
            scaleX=.975f+.025f*k
            scaleY=scaleX
        }.clip(CircleShape).padding(3.dp),verticalAlignment=Alignment.CenterVertically) {
            BoxWithConstraints(Modifier.weight(1f,fill=false)) {
                val gap=with(density){2.dp.roundToPx()}
                val available=constraints.maxWidth.coerceAtLeast(1)
                val slots=((available+gap)/(preferred+gap)).coerceIn(1,pages.size)
                val unit=if(pages.size<=slots)minOf(preferred,(available+gap)/slots-gap)
                         else (available+gap)/slots-gap
                val width=unit.coerceAtLeast(1)
                val pitch=width+gap
                val view=(pitch*slots-gap).coerceAtLeast(1)
                val maxOffset=(pages.size-slots)*pitch
                fun snap(v:Int)=((v+pitch/2)/pitch*pitch).coerceIn(0,maxOffset)
                LaunchedEffect(selected,width,slots,scroll.maxValue) {
                    if(scroll.maxValue==Int.MAX_VALUE)return@LaunchedEffect
                    val target=PassModel.tabOffset(List(pages.size){width},selected,gap,view,scroll.value,maxOffset)
                    if(snap(target)!=scroll.value)scroll.animateScrollTo(snap(target),tween(180,easing=com.example.limbuszhcn.ui.theme.CraftEase))
                }
                LaunchedEffect(scroll,pitch,maxOffset) {
                    snapshotFlow{scroll.isScrollInProgress}.collect { moving ->
                        if(!moving && scroll.maxValue!=Int.MAX_VALUE) {
                            val stop=snap(scroll.value).coerceAtMost(scroll.maxValue)
                            if(stop!=scroll.value)scroll.animateScrollTo(stop,tween(125))
                        }
                    }
                }
                Row(Modifier.width(with(density){view.toDp()}).horizontalScroll(scroll).selectableGroup().drawBehind {
                    val at=position().coerceIn(0f,pages.lastIndex.toFloat())
                    val w=width.toFloat()
                    val left=at*pitch
                    val radius=CornerRadius(size.height/2)
                    drawRoundRect(ring,Offset(left,1.dp.toPx()),Size(w,size.height),radius,alpha=.46f)
                    drawRoundRect(thumb,Offset(left,0f),Size(w,size.height),radius)
                    drawRoundRect(ring,Offset(left,0f),Size(w,size.height),radius,alpha=.5f,
                        style=androidx.compose.ui.graphics.drawscope.Stroke(.5.dp.toPx()))
                },horizontalArrangement=Arrangement.spacedBy(2.dp),verticalAlignment=Alignment.CenterVertically) {
                pages.forEachIndexed { i,page->
                    val color by animateColorAsState(if(i==selected)accent else C.Muted,tween(140),label="page color")
                    Box(Modifier.width(with(density){width.toDp()}).guideTarget(page.title).testTag("rail-"+page.id)
                        .onGloballyPositioned {if(selected==i)motion.select(it)}
                        .graphicsLayer {
                            val pull=1f-RailMotion.tabs(motion.amount())
                            translationX=(selected-i).coerceIn(-1,1)*pull*9.dp.toPx()
                            if(selected!=i)alpha=1f-pull
                        }.craftPress(PressKind.Tab).clip(CircleShape)
                        .selectable(selected==i,role=Role.Tab){select(i)}
                        .heightIn(min=32.dp).padding(horizontal=2.dp,vertical=3.dp),
                        contentAlignment=Alignment.Center) {
                        Text(page.title,fontSize=14.sp,lineHeight=18.sp,
                            fontWeight=if(i==selected)FontWeight.SemiBold else FontWeight.Medium,color=color)
                    }
                }
                }
            }
            Spacer(Modifier.width(4.dp))
            Box(Modifier.size(1.dp,16.dp).background(C.Line))
            Spacer(Modifier.width(3.dp))
            Box(Modifier.size(30.dp).guideTarget("自选快速页面").craftPress(PressKind.Add).clip(CircleShape)
                .clickable(role=Role.Button,onClick=add).semantics{contentDescription="自选快速页面"},
                contentAlignment=Alignment.Center) {
                Canvas(Modifier.size(16.dp)) {
                    val pad=2.dp.toPx()
                    drawLine(accent,Offset(pad,center.y),Offset(size.width-pad,center.y),1.55.dp.toPx(),StrokeCap.Round)
                    drawLine(accent,Offset(center.x,pad),Offset(center.x,size.height-pad),1.55.dp.toPx(),StrokeCap.Round)
                }
            }
        }
    }
}

@Composable
private fun PagePicker(choices: List<LauncherPage>, pages: List<LauncherPage>, cancel: () -> Unit,
                       apply: (List<LauncherPage>) -> Unit) {
    var selection by rememberSaveable { mutableStateOf(LauncherPage.encode(pages)) }
    val draft = LauncherPage.restore(selection, choices)
    BybusDialog(guide="quick", onDismissRequest = cancel, title = { Text("快速页面",Modifier.guideTarget("快速页面")) },
        confirmButton = { Button({ apply(draft) }, Modifier.fillMaxWidth().guideTarget("确认快速页")) { Text("完成") } },
        dismissButton = { TextButton(cancel, Modifier.fillMaxWidth()) { Text("取消") } },
        text = {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val count = if (maxWidth.value / androidx.compose.ui.platform.LocalDensity.current.fontScale >= 289) 3 else 2
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    choices.chunked(count).forEach { group ->
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            group.forEach { page ->
                                val on = page in draft
                                val color = if (on) C.Accent else C.Muted
                                val shape = RoundedCornerShape(16.dp)
                                Column(Modifier.weight(1f).fillMaxHeight().guideTarget("添加"+page.id).craftPress(PressKind.Chip,shape=shape)
                                    .background(if (on) C.AccentSoft else C.Panel)
                                    .border(1.dp, if (on) C.Accent else C.Line, shape)
                                    .toggleable(on, role = Role.Checkbox) {
                                        selection = LauncherPage.encode(if (it) draft + page else draft - page)
                                    }.padding(horizontal = 4.dp, vertical = 12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    LauncherGlyph(page.icon, color, Modifier.size(21.dp))
                                    Text(page.label, color = color, style = MaterialTheme.typography.labelMedium,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                }
                            }
                            repeat(count - group.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        })
}
