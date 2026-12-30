package com.example.limbuszhcn

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.limbuszhcn.automation.*
import com.example.limbuszhcn.mods.ModWorkspace
import com.example.limbuszhcn.ui.theme.CraftEase
import com.example.limbuszhcn.ui.theme.PressKind
import com.example.limbuszhcn.ui.theme.craftPress
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.delay
import org.json.JSONObject

private val pine=Color(0xff12372f)
private val chalk=Color(0xfff6f4e9)
private val brass=Color(0xfff0c682)
private val dockInk=Color(0xffdaebe1)
private enum class Tool(val caption:String,val title:String,val glyph:Glyph) {
    Progress("进度","任务进度",Glyph.Progress),
    Tasks("任务","任务设置",Glyph.Team),
    Helm("领航","战斗领航",Glyph.Cruise),
    Library("模组","Mod 与音乐",Glyph.Music),
    Display("画面","游戏画面",Glyph.Image),
    More("更多","更多选项",Glyph.More)
}

@Composable private fun ImmersiveWindow(owner:MainActivity) {
    DisposableEffect(owner) {
        val window=owner.window
        val decor=window.decorView
        val bars=WindowCompat.getInsetsController(window,decor)
        // The first insets can still belong to the immersive game underneath
        // the home activity. Restore the launcher's normal bars, not that stale
        // frame. The OS retains ownership of any freeform caption.
        val owned=WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars()
        val old=bars.systemBarsBehavior
        val changed=!owner.isInMultiWindowMode
        if (changed) {
            bars.systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(owned)
        }
        onDispose {
            if(changed) {
                bars.systemBarsBehavior=old
                if(!owner.isDestroyed)bars.show(owned)
            }
        }
    }
}

private val LocalDeckInMotion=staticCompositionLocalOf { false }

@Composable private fun SplitKey(
    modifier:Modifier, text:String, glyph:Glyph, enabled:Boolean, iconOnly:Boolean=false,
    tab:Boolean=false, picked:Boolean=false, primary:Boolean=false, danger:Boolean=false,
    onClick:()->Unit
) {
    val window=androidx.compose.ui.platform.LocalConfiguration.current
    val spacious=window.screenHeightDp>=600 && window.screenWidthDp>=900 && !iconOnly
    val source=remember{MutableInteractionSource()}
    val shape=RoundedCornerShape(if(primary)14.dp else 11.dp)
    val focus by animateFloatAsState(if(picked)1f else 0f,tween(175,easing=CraftEase),label="当前页")
    // Pointer availability changes during handoff. Do not turn the whole
    // dock grey when it slides in or out.
    val lit=enabled || LocalDeckInMotion.current && glyph!=Glyph.Battery
    val fg=when { !lit->dockInk.copy(.46f); primary->pine;danger->Color(0xffffb6a4)
        picked->brass;else->dockInk }
    val bg=when {primary && lit->brass;danger->Color(0xff793d34).copy(if(lit).54f else .18f)
        !tab->Color.White.copy(.085f);else->Color.White.copy(.105f*focus)}
    Box(modifier.heightIn(min=48.dp).semantics(mergeDescendants=true) {
        if(tab)selected=picked
        if(iconOnly)contentDescription=text
    }.craftPress(if(primary)PressKind.Chip else PressKind.Tab,enabled,source=source,shape=shape)
        .clip(shape).background(bg).then(if(!tab)Modifier.border(1.dp,
            if(primary)brass.copy(.55f) else Color.White.copy(.105f),shape) else Modifier)
        .clickable(source,null,enabled,role=if(tab)Role.Tab else Role.Button,onClick=onClick),
        contentAlignment=Alignment.Center) {
        if(primary && !iconOnly)Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            LauncherGlyph(glyph,fg,Modifier.size(if(spacious)24.dp else 19.dp))
            ControlText(text,modifier=Modifier.weight(1f,fill=false),color=fg,
                style=if(spacious)MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold)
        } else Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(if(spacious)6.dp else 2.dp)){
            LauncherGlyph(glyph,fg,Modifier.size(if(spacious)24.dp else if(iconOnly)22.dp else 18.dp))
            if(!iconOnly)Text(text,color=fg,fontSize=if(spacious)15.sp else 13.sp,lineHeight=if(spacious)19.sp else 15.sp,fontWeight=FontWeight.Medium,maxLines=1)
        }
        if(tab && focus>0f) Box(Modifier.align(Alignment.BottomCenter).width(20.dp*focus).height(2.5.dp)
            .clip(RoundedCornerShape(2.dp)).background(brass))
    }
}

@Composable private fun TicketRule(ink:Color) {
    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
        val r=3.dp.toPx()
        drawCircle(ink,r,Offset(0f,center.y))
        drawCircle(ink,r,Offset(size.width,center.y))
        val step=6.dp.toPx()
        var x=step*1.8f
        while(x<size.width-step*1.8f) {
            drawLine(ink,Offset(x,center.y),Offset(x+step*.46f,center.y),strokeWidth=.75.dp.toPx())
            x+=step
        }
    }
}

/** The game owns a single AndroidView. Only the tool inside the right
 * panel can be replaced, including during page transitions and shutdown. */
@Composable internal fun SplitGameDeck(
    owner:MainActivity, player:HomeGame, streamWidth:Int,streamHeight:Int,
    task:JSONObject?,settings:CruiseSettings,enabled:Boolean,active:Boolean,solo:Boolean,paused:Boolean,
    smart:Boolean,live:Boolean,ready:Boolean,present:Boolean,stack:GamePanelStack,
    setTask:(JSONObject?)->Unit,blackout:()->Unit,video:@Composable (Modifier)->Unit,
    display:@Composable (()->Unit)->Unit
) {
    ImmersiveWindow(owner)
    var tool by rememberSaveable{mutableStateOf(Tool.Progress)}
    var workspace by rememberSaveable { mutableIntStateOf(-1) }
    var edit by rememberSaveable{mutableStateOf<String?>(null)}
    var risk by remember { mutableStateOf(false) }
    var review by remember{mutableStateOf<JSONObject?>(null)}
    var dismissed by remember(task?.optString("id")){mutableStateOf<String?>(null)}
    var error by remember{mutableStateOf<String?>(null)}
    val session=task?.optString("id")?.takeIf{active}
    var finishing by remember(session){mutableStateOf<String?>(null)}
    val parked=task?.let{CruiseInactiveMirrorMigration.visibleOffer(it,android.os.SystemClock.elapsedRealtime())}
    val checkTeam=task?.let{it.has("teamDuplicate") || it.has(CruiseTeamChanges.TASK)}==true
    val canControl=live && !checkTeam && parked==null
    val open=stack.pages.isNotEmpty()
    fun choose(next:Tool) {
        if (open || player.returning)return
        finishing=null
        error=null
        edit=null
        workspace=-1
        tool=next
    }
    fun expand(tab:Int,profile:String?=null){edit=profile;workspace=tab}
    fun back(){
        when {
            finishing!=null -> finishing=null
            workspace>=0 -> {workspace=-1;edit=null}
            tool!=Tool.Progress->choose(Tool.Progress)
            else->owner.expandHomeGame(player)
        }
    }
    fun pause(){
        if(!active||open||player.returning)return
        error=null
        if(!paused)CruiseService.pause(owner,"已暂停",expectedId=session)
        else if(!CruiseService.resume(owner,expectedId=session))error="请等画面就绪后继续"
        setTask(CruiseService.snapshot(owner))
    }
    fun helm(on:Boolean){
        if(!canControl||open||!owner.hasWindowFocus()||owner.isChangingConfigurations)return
        if(!enabled&&!settings.acknowledged){risk=true;return}
        error=runCatching {
            if(!enabled)settings.enabled=true
            CruiseService.switchSmart(owner,session,on,HelmTrigger.EmbeddedSwitch)
            setTask(CruiseService.snapshot(owner))
        }.exceptionOrNull()?.message
    }
    fun end(which:DriveEnd) {
        if(player.returning||!present)return
        when(which) {
            DriveEnd.Game->owner.endHomeGame(player)
            DriveEnd.Task->if(session!=null && CruiseService.snapshot(owner)?.optString("id")==session)
                CruiseService.endDisplayed(owner,session)
            DriveEnd.Feature->if(CruiseService.snapshot(owner)?.takeIf(CruiseRecovery::unfinished)?.optString("id")==session)
                settings.enabled=false
        }
        setTask(CruiseService.snapshot(owner))
        choose(Tool.Progress)
    }
    BackHandler(present&&!open&&!player.returning){back()}
    val paper=if(C.Background.luminance()>.5f)Color(0xfffafaf4) else C.Panel
    val shell=if(C.Background.luminance()>.5f)Color(0xffe5ebe2) else C.Background
    BoxWithConstraints(Modifier.fillMaxSize().background(shell).windowInsetsPadding(WindowInsets.displayCutout)) {
        val density=LocalDensity.current
        val direction=androidx.compose.ui.platform.LocalLayoutDirection.current
        val safeLeft=WindowInsets.displayCutout.getLeft(density,direction)/density.density
        val safeRight=WindowInsets.displayCutout.getRight(density,direction)/density.density
        val fly=remember{androidx.compose.animation.core.CubicBezierEasing(.36f,.06f,.18f,1f)}
        val font=density.fontScale
        val scale by animateFloatAsState(player.splitExtent.toFloat(),tween(220,easing=CraftEase),label="分栏大小")
        val fit=SplitDeckFit.measure(maxWidth.value,maxHeight.value,font,streamWidth,streamHeight,scale)
        val pad=fit.edge.dp
        val gap=fit.gutter.dp
        val x=fit.left.dp
        val available=maxHeight-pad*2
        val screenH=fit.screen.dp
        val blocked=open||!present||!player.entered||player.returning
        val videoShape=RoundedCornerShape(16.dp)
        // The matrices are read during draw. Unity keeps the same buffer
        // even while the clip and the paper slide to their final positions.
        val wide=fit.width+safeLeft+safeRight
        val full=minOf(wide/fit.left,fit.height/fit.screen)
        // Both neighboring panels follow the same moving edges as the video.
        // Sampling at draw time also keeps the reverse animation in phase.
        val rightTravel=((wide+fit.left*full)/2-safeLeft-fit.edge-fit.left).coerceAtLeast(0f)
        val bottomTravel=((fit.height+fit.screen*full)/2-fit.edge-fit.screen).coerceAtLeast(0f)
        fun videoInset()=1f-fly.transform(PassModel.range(player.motionProgress(),0f,.9f))
        Box(Modifier.zIndex(1f).offset(pad,pad).width(x).height(screenH).graphicsLayer {
            val u=1f-videoInset()
            transformOrigin=TransformOrigin(0f,0f)
            scaleX=1+(full-1)*(1-u);scaleY=scaleX
            translationX=((wide-fit.left*full)/2-safeLeft-fit.edge).dp.toPx()*(1-u)
            translationY=((fit.height-fit.screen*full)/2-fit.edge).dp.toPx()*(1-u)
        }.clip(videoShape).background(pine).guideTarget("实时游戏画面"),contentAlignment=Alignment.Center) {
            video(Modifier.fillMaxSize())
            if(!ready) {
                val problem=player.displayProblem
                if(problem!=null)Button({player.retryDisplay(problem.id)}){ Text("重新连接") }
                else CircularProgressIndicator(Modifier.size(24.dp),strokeWidth=2.dp,color=brass)
            }
        }
        CompositionLocalProvider(LocalGamePanel provides stack,
            LocalDeckInMotion provides (ready && present && (player.returning || !player.entered))) {
            Column(Modifier.offset(pad,pad+screenH+fit.gap.dp).width(x).height(available-screenH-fit.gap.dp)
                .graphicsLayer{
                    val u=CraftEase.transform(PassModel.range(player.motionProgress(),.14f,1f))
                    translationY=maxOf(14.dp.toPx()*(1-u),bottomTravel.dp.toPx()*videoInset());alpha=u
                }.clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(listOf(Color(0xff214c41),pine,Color(0xff102f2a))))
                .guideTarget("游戏控制区").padding(vertical=6.dp),verticalArrangement=Arrangement.Center) {
                // At reduced video sizes the spare band shows actual session
                // information. Collapse it before either control row would shrink.
                val extra=available-screenH-fit.gap.dp-(2*fit.row+18).dp
                if(extra>=60.dp && x>=460.dp) {
                    Row(Modifier.fillMaxWidth().height(minOf(62.dp,extra)).padding(horizontal=18.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                        LauncherGlyph(Glyph.Gamepad,brass,Modifier.size(22.dp))
                        ControlText(when {
                            !ready->"画面连接中"
                            active->task?.optString("label")?.ifBlank{null} ?: "巡航运行中"
                            else->"游戏画面"
                        },modifier=Modifier.weight(1f),color=dockInk,style=MaterialTheme.typography.titleMedium)
                        Text("$streamWidth × $streamHeight",color=dockInk,style=MaterialTheme.typography.bodyMedium)
                    }
                }
                val scroll=x<322.dp
                val row=if(scroll)Modifier.horizontalScroll(rememberScrollState()).width(322.dp)else Modifier.fillMaxWidth()
                Row(row.padding(horizontal=7.dp).height(fit.row.dp),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    val primary=Modifier.weight(1.94f).fillMaxHeight()
                    if(active&&!solo)SplitKey(primary,if(paused)"继续巡航" else "暂停巡航",
                        if(paused)Glyph.Play else Glyph.Pause,!blocked&&(!paused||canControl),
                        primary=true,onClick=::pause)
                    else GameCruiseStart(primary,!blocked&&canControl,enabled,settings,canControl,
                        openTasks={choose(Tool.Tasks)},started={setTask(it);error=null;choose(Tool.Progress)},
                        control={mod,allowed,busy,click->SplitKey(mod,if(busy)"准备中" else "开始巡航",Glyph.Play,
                            allowed,primary=true,onClick=click)})
                    val key=Modifier.weight(1f).fillMaxHeight()
                    SplitKey(key,"结束",Glyph.Stop,!blocked&&active,fit.compact,danger=true){
                        choose(Tool.Progress);finishing=session
                    }
                    SplitKey(key,"息屏",Glyph.Battery,!blocked&&CruiseShade.active(task),fit.compact,onClick=blackout)
                    SplitKey(key,"全屏",Glyph.Enter,!blocked,fit.compact){owner.expandHomeGame(player)}
                    SplitKey(key,"首页",Glyph.Apps,!blocked,fit.compact){owner.switchPlayerLayout(player,false)}
                }
                TicketRule(brass.copy(.36f))
                Row(row.padding(horizontal=7.dp).height(fit.row.dp).guideTarget("分栏功能切换"),horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                    for(tab in Tool.entries)SplitKey(Modifier.weight(1f).fillMaxHeight(),tab.caption,tab.glyph,!blocked,
                        fit.compact,tab=true,picked=tab==tool && finishing==null){choose(tab)}
                }
            }
        }
        Column(Modifier.offset(x+pad+gap,pad).width(fit.right.dp).height(available).guideTarget("分栏工具页")
            .graphicsLayer {
                val u=CraftEase.transform(PassModel.range(player.motionProgress(),.1f,.96f))
                translationX=maxOf(22.dp.toPx()*(1-u),rightTravel.dp.toPx()*videoInset());alpha=u
            }.clip(RoundedCornerShape(18.dp)).background(paper).imePadding()) {
            Row(Modifier.fillMaxWidth().height(46.dp).padding(horizontal=14.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                BybusSignature(Modifier.width(96.dp).height(31.dp))
                Spacer(Modifier.weight(1f))
                val label=when { !ready -> "连接中"; paused->"已暂停";solo->"领航中";active->"巡航中";else->"待命" }
                val tone=if(paused)Color(0xffa36727)else C.Accent
                Row(Modifier.clip(RoundedCornerShape(16.dp)).background(tone.copy(.09f))
                    .padding(horizontal=10.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(RoundedCornerShape(6.dp)).background(tone))
                    Spacer(Modifier.width(6.dp))
                    ControlText(label,color=tone,style=MaterialTheme.typography.labelLarge)
                }
                if(workspace<0 && tool!=Tool.Tasks && tool!=Tool.Library && tool!=Tool.Display)
                    GuideButton("game-split",automatic=live && !active && !open && tool==Tool.Progress)
            }
            TicketRule(C.Line)
            GamePanelHost(Modifier.fillMaxWidth().weight(1f).padding(horizontal=9.dp,vertical=4.dp),stack) {
                if (error!=null) {
                    Surface(color=C.Error.copy(.08f),shape=RoundedCornerShape(13.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(error.orEmpty(),color=C.Error)
                            TextButton({error=null}){Text("知道了")}
                        }
                    }
                } else if(finishing!=null) {
                    val asked=finishing
                    var arm by remember(asked){mutableStateOf(false)}
                    LaunchedEffect(asked){delay(240);arm=true;delay(10000);finishing=null}
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp),
                        verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        Text(if(solo)"结束战斗领航？" else "结束本次巡航？",style=MaterialTheme.typography.titleLarge)
                        Text("停止自动操作，保留游戏和队伍配置。",color=C.Muted)
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Button({if(arm&&asked==session)end(DriveEnd.Task)},Modifier.weight(1f),enabled=arm,
                                colors=ButtonDefaults.buttonColors(containerColor=C.Error)){ControlText("确认结束")}
                            OutlinedButton({finishing=null},Modifier.weight(1f)){ControlText("取消")}
                        }
                    }
                } else if (workspace>=0) {
                    owner.CruiseWorkspace(workspace,requestedEditProfile=edit,consumeProfile={edit=null},
                        inlinePage=true,front=present,close=::back)
                } else {
                    SplitToolContent(tool=tool,task=task,active=active,solo=solo,smart=smart,enabled=enabled,
                        live=canControl&&!blocked,settings=settings,owner=owner,display=display,
                        helm=::helm,reviewTeam={review=task},reviewNeeded=checkTeam,
                        onBack=::back,onTasks={choose(Tool.Tasks)},openWorkspace=::expand,finish=::end,
                        park={owner.closeHomeGame(player)},pause=::pause)
                }
                if(risk)CruiseRiskDialog({risk=false}){settings.acknowledged=true;settings.enabled=true;risk=false}
                if(enabled&&present) {
                    CruiseTeamChangeReminder(true,0)
                    if(review!=null)CruiseReview(CruiseShelf.taskChange(review!!),review,{review=null},
                        gameAttached=true,error={error=it})
                    else PendingTeamChoice(task,dismissed,{dismissed=it},{setTask(CruiseService.snapshot(owner))},{error=it})
                }
            }
        }
    }
}

@Composable private fun SplitToolContent(
    tool:Tool,task:JSONObject?,active:Boolean,solo:Boolean,smart:Boolean,enabled:Boolean,live:Boolean,
    settings:CruiseSettings,owner:MainActivity,display:@Composable (()->Unit)->Unit,helm:(Boolean)->Unit,
    reviewTeam:()->Unit,reviewNeeded:Boolean,onBack:()->Unit,onTasks:()->Unit,
    openWorkspace:(Int,String?)->Unit,finish:(DriveEnd)->Unit,park:()->Unit,pause:()->Unit
) {
    // Only the incoming page is interactive. Avoid keeping a second
    // settings editor or subscription alive during the transition.
    val arrival=remember(tool){androidx.compose.animation.core.Animatable(0f)}
    var last by remember{mutableStateOf(tool.ordinal)}
    val direction=remember(tool){if(tool.ordinal>=last)1 else -1}
    LaunchedEffect(tool){last=tool.ordinal;arrival.animateTo(1f,tween(220,easing=CraftEase))}
    Box(Modifier.fillMaxSize().graphicsLayer {
        translationX=direction*14.dp.toPx()*(1-arrival.value)
        alpha=arrival.value
    }) {
        when(tool) {
            Tool.Tasks->GameTaskPane(active,onBack,openWorkspace)
            Tool.Library->owner.ModWorkspace(embedded=true,close=onBack)
            Tool.Display->display(onBack)
            else->Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(5.dp),
                verticalArrangement=Arrangement.spacedBy(9.dp)) {
                when(tool) {
                    Tool.Progress->{
                        val rows=remember(task){task?.let{CruiseProgress.tasks(it)}.orEmpty()}
                        val current=rows.firstOrNull{it.state=="current" || it.state=="paused" || it.state=="waiting"}
                        val title=current?.title?:when {
                            solo->"战斗领航"
                            active->"本次巡航"
                            task?.optString("status")=="done"->"巡航已完成"
                            else->"巡航待命"
                        }
                        Row(Modifier.fillMaxWidth().padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically) {
                            ControlText(title,Modifier.weight(1f),C.Ink,MaterialTheme.typography.titleLarge,FontWeight.Bold)
                            if(rows.isNotEmpty()&&!solo&&active)ControlText("已完成 ${rows.count{it.state=="done"}} / ${rows.size}",
                                color=C.Accent,style=MaterialTheme.typography.titleMedium)
                        }
                        if(rows.isNotEmpty()&&!solo&&active) {
                            RenderProgressBar(rows.count{it.state=="done"}.toFloat()/rows.size)
                        }
                        if(reviewNeeded)Button(reviewTeam,Modifier.fillMaxWidth()){Text("核对编队")}
                        task?.let { request->
                            val migration=CruiseInactiveMirrorMigration.visibleOffer(request,android.os.SystemClock.elapsedRealtime())
                            if(migration!=null) {
                                Text(migration.description,style=MaterialTheme.typography.bodyMedium)
                                CruiseActionPair({m->Button({CruiseService.answerParkedMirror(owner,migration,true)},m){Text("继续探索")}},
                                    {m->OutlinedButton({CruiseService.answerParkedMirror(owner,migration,false)},m){Text("暂不继续")}})
                            }
                        }
                        val note=task?.optString("label").orEmpty().trim()
                        if(active && note.isNotBlank() && note!=title && note!="已暂停" && note!="巡航已暂停")
                            ControlText(note,color=C.Muted,style=MaterialTheme.typography.bodyMedium)
                        if(solo&&active)Button(pause,Modifier.fillMaxWidth(),enabled=live) {
                            Text(if(task?.optString("status")=="paused")"继续领航" else "暂停领航")
                        }
                        if(rows.isNotEmpty()) {
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(C.Background).padding(6.dp)) {
                                rows.forEachIndexed {index,item->
                                    val now=item===current
                                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp))
                                        .background(if(now)C.AccentSoft else Color.Transparent).heightIn(min=if(rows.size>=6)34.dp else 39.dp)
                                        .padding(horizontal=9.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),
                                        verticalAlignment=Alignment.CenterVertically) {
                                        if(item.state=="done")CruiseGlyph(CruiseIcon.Check,C.Accent,Modifier.size(17.dp))
                                        else Text((index+1).toString().padStart(2,'0'),fontSize=13.sp,
                                            color=if(now)C.Accent else C.Muted,fontWeight=FontWeight.SemiBold)
                                        ControlText(item.title,Modifier.weight(1.2f),C.Ink,MaterialTheme.typography.bodyMedium)
                                        val detail=if(now && active && (item.detail.isBlank() || item.detail==note))
                                            "当前步骤" else item.detail
                                        ControlText(detail,Modifier.weight(.88f),if(now)C.Accent else C.Muted,MaterialTheme.typography.bodyMedium,
                                            textAlign=androidx.compose.ui.text.style.TextAlign.End)
                                    }
                                }
                            }
                        } else {
                            DeckGroup {
                                DeckRow(CruiseIcon.Plans,"配置任务"){onTasks()}
                                DeckLine()
                                DeckRow(CruiseIcon.Crew,"队伍与策略"){openWorkspace(1,null)}
                            }
                        }
                        val revenue=remember(task){task?.let{CruiseEarnings.summary(it)}.orEmpty()}
                        if(revenue.isNotEmpty()) {
                            Text(if(active)"本次收益" else "上次收益",style=MaterialTheme.typography.titleMedium)
                            revenue.forEach{(label,value)->
                                Row(Modifier.fillMaxWidth().heightIn(min=if(androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp>=600)42.dp else 0.dp)
                                .padding(vertical=2.dp),verticalAlignment=Alignment.CenterVertically,
                                horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    ControlText(label,Modifier.weight(1f),color=C.Muted)
                                    ControlText(value,color=C.Accent,fontWeight=FontWeight.SemiBold)
                                }
                            }
                        }
                        DeckRow(CruiseIcon.Signal,"状态与记录"){openWorkspace(2,null)}
                    }
                    Tool.Helm->{
                        Row(Modifier.fillMaxWidth().padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically){
                            Text("战斗领航",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                            Switch(checked=smart,onCheckedChange=helm,enabled=live,
                                modifier=Modifier.semantics{contentDescription=if(smart)"关闭领航" else "开启领航"})
                        }
                        ControlText(when{
                            !smart && !active->"开启后在战斗中自动选招"
                            !smart->"按巡航战斗设置选招"
                            solo->"独立领航"
                            else->"跟随当前任务"
                        },color=C.Muted,style=MaterialTheme.typography.bodyMedium)
                        val scene=CruiseProgress.currentScene(task)?.title
                        if(scene!=null)ControlText(scene,color=C.Accent,style=MaterialTheme.typography.titleMedium)
                        DeckGroup {
                            DeckRow(CruiseIcon.Compass,"领航规则"){openWorkspace(3,null)}
                            DeckLine()
                            DeckRow(CruiseIcon.Crew,"队伍与策略"){openWorkspace(1,null)}
                        }
                    }
                    Tool.More->{
                        var folded by remember{mutableStateOf(settings.preferences.getBoolean("overlay_collapsed",false))}
                        DeckGroup {
                            DeckRow(CruiseIcon.Library,"收起画面","返回车票",action=park)
                            DeckLine()
                            Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
                                ControlText("全屏悬浮窗收起为图标",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                                Switch(folded,{folded=it;settings.preferences.edit().putBoolean("overlay_collapsed",it).apply()})
                            }
                        }
                        if(BuildConfig.CRUISE_AVAILABLE)CruiseDisplaySettings()
                        GameEndRail(task?.optString("id")?.takeIf{active},solo,live,finish)
                    }
                    else->Unit
                }
            }
        }
    }
}

@Composable private fun RenderProgressBar(value:Float) {
    val progress by animateFloatAsState(value,tween(265,easing=CraftEase),label="任务进度")
    Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp)).background(C.Line.copy(.5f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f,1f)).background(C.Accent))
    }
}
