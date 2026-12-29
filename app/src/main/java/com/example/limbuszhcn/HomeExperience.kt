package com.example.limbuszhcn

import android.animation.ValueAnimator
import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.layout.boundsInRoot
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.delay
import kotlin.math.*
import kotlinx.coroutines.flow.first
import androidx.compose.ui.composed
import androidx.compose.foundation.gestures.waitForUpOrCancellation

internal val LocalHomeFx = staticCompositionLocalOf<HomeFx?> { null }

@OptIn(ExperimentalFoundationApi::class)
internal class HomeFx(private val prefs: SharedPreferences, val close: () -> Unit,
    restoredStyle:BrandStyle?=null, restoredSilk:Silk?=null) {
    private fun next()=PassModel.nextStyle(BrandStyle.entries.firstOrNull {it.name==prefs.getString("last_intro",null)})
        .also {prefs.edit().putString("last_intro",it.name).apply()}
    var style by mutableStateOf(restoredStyle ?: next())
        private set
    var silk by mutableStateOf(restoredSilk ?: Silk.entries.random())
        private set
    val clock=Animatable(0f)
    fun revealRail():Float {
        if(style==BrandStyle.Still)return 1f
        return PassModel.railReveal(clock.value,style)
    }
    var locked by mutableStateOf(false)
    private var profile=prefs.getString("ticket_profile",null)?:"original"
    var cruise by mutableStateOf(prefs.getBoolean("ticket_cruise:$profile",false))
        private set
    fun useProfile(id:String?) {
        if(id.isNullOrBlank() || id==profile)return
        profile=id
        prefs.edit().putString("ticket_profile",id).apply()
        cruise=prefs.getBoolean("ticket_cruise:$id",false)
    }
    fun chooseCruise(value:Boolean) {
        cruise=value
        prefs.edit().putBoolean("ticket_cruise:$profile",value).apply()
    }
    var portrait by mutableStateOf(prefs.getBoolean("portrait",false))
        private set
    fun choosePortrait(on:Boolean) {
        portrait=on
        prefs.edit().putBoolean("portrait",on).apply()
    }
    var replay by mutableIntStateOf(0)
    // A tap changes replay synchronously. Do not reuse the previous finished
    // clock while the new intro is still waiting for its first composition.
    private var startedReplay by mutableIntStateOf(-1)
    fun beginIntro(){startedReplay=replay}
    val paperAtRest by derivedStateOf { startedReplay==replay && progress()>=1f }
    var tour by mutableIntStateOf(-1)
    var teachingTabs by mutableStateOf(false)
    var teachingTicket by mutableStateOf(false)
    var startGuide by mutableIntStateOf(0)
    var home by mutableStateOf(true)
    val boxes=mutableStateMapOf<String,Rect>()
    val requests=mutableStateMapOf<String,BringIntoViewRequester>()
    var first=prefs.getBoolean("welcome",true)
    fun progress()=if(style.duration==0)1f else (clock.value/style.duration).coerceIn(0f,1f)
    fun preview(){
        close()
        style=next()
        silk=Silk.entries.filterNot {it==silk}.random()
        replay++
    }
    fun teach(){close();startGuide++}
    fun advance(count:Int) {
        if (tour<0) return
        if (tour>=count-1) done() else tour+=1
    }
    fun done(){tour=-1;first=false;prefs.edit().putBoolean("welcome",false).apply()}
}

@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.spot(id:String):Modifier = composed {
    val fx=LocalHomeFx.current ?: return@composed this
    val requester=remember(id){BringIntoViewRequester()}
    DisposableEffect(fx,id) {
        fx.requests[id]=requester
        onDispose { if (fx.requests[id]===requester){ fx.requests.remove(id);fx.boxes.remove(id) } }
    }
    bringIntoViewRequester(requester).onGloballyPositioned {
        if(it.isAttached)fx.boxes[id]=it.boundsInRoot()
    }
}

@Composable internal fun HomeAnimations(fx: HomeFx,visible:Boolean,available:Boolean) {
    val canGuide by rememberUpdatedState(available)
    LaunchedEffect(fx.replay) {
        val motion=fx.style
        if(motion!=BrandStyle.Still && ValueAnimator.areAnimatorsEnabled()) {
            fx.clock.snapTo(0f)
            fx.beginIntro()
            fx.clock.animateTo(motion.duration.toFloat(),tween(motion.duration,easing=LinearEasing))
        }else {
            fx.clock.snapTo(motion.duration.toFloat())
            fx.beginIntro()
        }
    }
    LaunchedEffect(fx.startGuide) {
        if(fx.startGuide>0) {
            fx.clock.snapTo(fx.style.duration.toFloat())
            snapshotFlow { fx.home && fx.boxes.containsKey("mark") }.first { it }
            fx.tour=0
        }
    }
    LaunchedEffect(visible) {
        if(fx.first && visible) {
            snapshotFlow { fx.progress()>=1f && canGuide && fx.home }.first { it }
            delay(280)
            if(fx.first && canGuide && fx.home) fx.tour=0
        }
    }
}

private data class Stop(val target:String,val title:String,val help:String)
private fun tourStops(tablet:Boolean)=buildList {
    add(Stop("launch","第一次上车","先安装原版游戏，或从设置导入独立游戏。只用汉化，保持四张纸条关闭，点「启动游戏」即可。"))
    add(Stop("route","看懂车票上的版本","左边是本机汉化，右边是展示来源。两边日期相同也可能有新修订。点日期查看更新，切换实际使用的版本请去汉化中心。"))
    add(Stop("meta","游戏和启动记录","这里显示游戏本体版本和上次启动时间。点游戏版本查看运行记录。启动异常时，可从设置导出诊断。"))
    add(Stop("portrait",if(tablet)"在平板首页玩" else "在竖屏首页玩",
        (if(tablet)"向右拉出纸条" else "向下拉出纸条")+"，松手切换，也能直接轻点。勾选后启动，实况和控制都在首页。点全屏放大，展开悬浮窗可缩回。"))
    if(BuildConfig.CRUISE_AVAILABLE) {
        add(Stop("rail","先选队伍，再配任务","点顶部字标展开快速页面，或左右滑动切页。进入「巡航」后，点队员下方的「修改」更换人格和 E.G.O。"))
        add(Stop("cruise","巡航负责整个任务","勾选巡航后点首页启动键，先核对队伍、轮次和资源预算。点「确认开始」才会执行。任务运行中可暂停、继续和结束。"))
        add(Stop("cruise","领航负责战斗","领航可以单独开启。导入的队伍可使用随队策略，也能改用全局规则。想指定守备、技能或 E.G.O，打开队伍配置的战斗页。"))
    }
    if(BuildConfig.MODS_AVAILABLE) {
        add(Stop("mods","使用 Mod","先在设置的「Mod 与音乐」里导入、选择并启用文件。这张纸条是总开关，关闭会保留原文件，已加载内容重启游戏后才会完全还原。"))
        add(Stop("music","替换背景音乐","导入音乐后选择使用位置和曲目。音乐开关独立于 Mod，关掉它即可使用原声。"))
    }
    add(Stop("tools","设置与工具","点右上角，或在首页空白处上滑。这里可以管理游戏、汉化、备份和扩展。"))
    add(Stop("tools","切换游戏账号","在「账号与后台」中为不同登录建立档案。先结束游戏和巡航再切换。只能删除已切出的档案，删除前请确认能重新登录。"))
    add(Stop("portrait","内嵌游戏操作","画面内的手势用于游戏。在操作区或顶栏左右滑动切换页面。「收起画面」保留游戏，「结束游戏」只关闭游戏。"))
    add(Stop("guide","随时可以回来","点「使用说明」查看详细步骤或重看引导。轻点左上角标志可重播随机开屏动画。"))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun GuidedHome(fx:HomeFx) {
    if(fx.tour<0)return
    val tablet=PassModel.tablet(androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp)
    val steps=remember(tablet) { tourStops(tablet) }
    val index=fx.tour.coerceIn(0,steps.lastIndex)
    val stop=steps[index]
    val request=fx.requests[stop.target]
    val density=LocalDensity.current
    var origin by remember { mutableStateOf(Offset.Zero) }
    BackHandler { fx.done() }
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { origin=it.positionInRoot() }
        .semantics { paneTitle="新手引导" }) {
        val w=constraints.maxWidth
        val h=constraints.maxHeight
        LaunchedEffect(index,request,w,h) { request?.bringIntoView() }
        val bounds=fx.boxes[stop.target]?.takeUnless { it.isEmpty }?.translate(-origin)
        val highlight=bounds?.inflate(with(density){3.dp.toPx()})?.intersect(Rect(0f,0f,w.toFloat(),h.toFloat()))?:Rect.Zero
        Box(Modifier.matchParentSize().pointerInput(index,highlight) {
            awaitEachGesture {
                val first=awaitFirstDown()
                first.consume()
                val up=waitForUpOrCancellation()
                if(up!=null && highlight.contains(first.position) && highlight.contains(up.position))fx.advance(steps.size)
            }
        })
        if(!highlight.isEmpty)Box(Modifier.offset{IntOffset(highlight.left.toInt(),highlight.top.toInt())}
            .size(with(density){highlight.width.toDp()},with(density){highlight.height.toDp()})
            .testTag("welcome-focus").semantics{contentDescription="高亮操作位置"})
        Canvas(Modifier.matchParentSize().graphicsLayer { compositingStrategy=CompositingStrategy.Offscreen }) {
            drawRect(Color.Black.copy(.73f))
            if(!highlight.isEmpty){
                drawRoundRect(Color.Black,highlight.topLeft,highlight.size,CornerRadius(15.dp.toPx()),blendMode=BlendMode.Clear)
                drawRoundRect(Color.White.copy(.68f),highlight.topLeft,highlight.size,CornerRadius(15.dp.toPx()),style=Stroke(1.3.dp.toPx()))
            }
        }
        val safe=WindowInsets.safeDrawing.asPaddingValues()
        val top=safe.calculateTopPadding()+8.dp
        val bottom=safe.calculateBottomPadding()+8.dp
        val before=with(density){ highlight.top.toDp() }
        val after=with(density){ highlight.bottom.toDp() }
        val above=before-top>maxHeight-after-bottom
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(horizontal=16.dp)
            .padding(top=if(above)top else maxOf(top,after+8.dp),
                bottom=if(above)maxOf(bottom,maxHeight-before+8.dp) else bottom),
            contentAlignment=if(above)Alignment.BottomCenter else Alignment.TopCenter) {
            Surface(Modifier.widthIn(max=430.dp).fillMaxWidth(),color=C.Panel,shape=RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(horizontal=16.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("${index+1} / ${steps.size}",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge,color=C.Accent)
                        TextButton(fx::done){Text("跳过引导")}
                    }
                    Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()),
                        verticalArrangement=Arrangement.spacedBy(10.dp)){
                        LinearProgressIndicator(progress={ (index+1f)/steps.size },modifier=Modifier.fillMaxWidth().height(3.dp),color=C.Accent,trackColor=C.Line)
                        Text(stop.title,style=MaterialTheme.typography.titleLarge,color=C.Ink)
                        Text(stop.help,style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                    }
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        if(index>0)TextButton({fx.tour--}){Text("上一步")}
                        Spacer(Modifier.width(12.dp))
                        Button(onClick={fx.advance(steps.size)},modifier=Modifier.weight(1f)) {Text(if(index==steps.lastIndex)"完成" else "下一步")}
                    }
                }
            }
        }
    }
}
