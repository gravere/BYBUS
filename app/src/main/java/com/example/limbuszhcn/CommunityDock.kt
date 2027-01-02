package com.example.limbuszhcn

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.example.limbuszhcn.automation.CruiseSettings
import com.example.limbuszhcn.automation.CruiseShelf
import com.example.limbuszhcn.automation.rememberDeferred
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlin.math.roundToInt

internal enum class ChatControl(val title:String){
    Mini("缩小聊天"),Expand("展开聊天"),Hide("收起到侧边"),Close("关闭小窗"),Back("返回会话列表")
}

@Composable internal fun ChatButton(kind:ChatControl,hit:()->Unit) {
    val color=C.Accent
    Box(Modifier.size(42.dp).clip(CircleShape).clickable(role=Role.Button,onClick=hit)
        .semantics { contentDescription=kind.title },contentAlignment=Alignment.Center) {
        Canvas(Modifier.size(20.dp)){
            val step=size.width/24f
            fun p(x:Int,y:Int)=Offset(x*step,y*step)
            fun line(a:Int,b:Int,c:Int,d:Int)=drawLine(color,p(a,b),p(c,d),2f*step,StrokeCap.Round)
            when(kind) {
                ChatControl.Mini->{
                    drawRoundRect(color,p(2,4),Size(step*20,step*16),CornerRadius(step*3),style=Stroke(1.9f*step))
                    drawRoundRect(color,p(11,11),Size(step*8,step*6),CornerRadius(step*1.3f))
                }
                ChatControl.Expand->{line(4,10,4,4);line(4,4,10,4);line(14,4,20,4);line(20,4,20,10)
                    line(4,14,4,20);line(4,20,10,20);line(14,20,20,20);line(20,20,20,14)}
                ChatControl.Hide->line(5,13,19,13)
                ChatControl.Close->{line(6,6,18,18);line(6,18,18,6)}
                ChatControl.Back->{line(15,5,8,12);line(8,12,15,19)}
            }
        }
    }
}

/** The handle and the reply window are local to a BYBUS window. No full-screen
 * pointer handler, outside scrim, Android overlay or persisted message body. */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable internal fun CommunityDock(session:PortalSession,inbox:CommunityController,visible:Boolean,
    game:Boolean,expand:()->Unit,open:(String)->Unit,link:(String)->Unit) {
    val owner=session.user?:return
    if(!visible)return
    val edge=inbox.minimized
    val small=inbox.compact
    var mounted by remember(owner.id){mutableStateOf(false)}
    LaunchedEffect(edge,small){
        if(edge||small)mounted=true
        else {kotlinx.coroutines.delay(210);mounted=false}
    }
    if(!mounted && !edge && !small)return
    val context=LocalContext.current
    val prefs=remember(context){ CruiseSettings(context).preferences }
    val occupied=rememberDeferred().isNotEmpty()
    val railOnLeft=occupied && prefs.getBoolean(CruiseShelf.EDGE,false)
    val safe=WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
    val density=LocalDensity.current
    val keyboard=WindowInsets.ime.getBottom(density)>0
    val focus=LocalFocusManager.current
    val hidden=rememberUpdatedState{focus.clearFocus();inbox.resizing(ChatSize.Closed)}
    val accent=C.Accent
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(safe).imePadding()) {
        val span=constraints.maxWidth.toFloat()
        val height=constraints.maxHeight.toFloat()
        val cardWidth=minOf(maxWidth-16.dp,if(maxWidth>=640.dp)356.dp else 310.dp).coerceAtLeast(156.dp).coerceAtMost(maxWidth)
        val cutout=when {
            keyboard && game && maxWidth<600.dp && maxHeight>280.dp ->
                minOf(maxWidth*.5625f+74.dp,maxHeight-178.dp)
            keyboard->6.dp
            game && maxWidth<600.dp->minOf(maxWidth*.5625f+86.dp,maxHeight*.46f)
            else->minOf(64.dp,maxHeight*.21f)
        }
        val foot=if(keyboard)4.dp else minOf(56.dp,maxHeight*.13f)
        val desiredHeight=when {
            inbox.page==InboxPage.Thread -> if(keyboard)262.dp else 284.dp
            keyboard->310.dp
            else->350.dp
        }
        val cardHeight=minOf(desiredHeight,(maxHeight-cutout-foot).coerceAtLeast(0.dp))
        var dragging by remember{mutableStateOf<Offset?>(null)}
        val corner=inbox.onLeft
        val left=if(occupied && edge) !railOnLeft else corner
        val touchWidth=with(density){44.dp.toPx()}
        val cardPx=with(density){cardWidth.toPx()}
        val pad=with(density){8.dp.toPx()}
        val low=with(density){cutout.toPx()}
        val end=(height-with(density){foot.toPx()}).coerceAtLeast(low)
        fun position(width:Float,h:Float,sign:Boolean,padding:Float):Offset{
            val limitX=(span-width-padding).coerceAtLeast(0f)
            val limitY=(end-h).coerceAtLeast(low)
            val top=low+(limitY-low)*inbox.vertical.coerceIn(0f,1f)
            val start=if(sign)padding.coerceAtMost(limitX) else limitX
            return (dragging?:Offset(start,top)).let {Offset(it.x.coerceIn(0f,limitX),it.y.coerceIn(low,limitY))}
        }
        fun Modifier.movable(pos:Offset,width:Float,h:Float):Modifier=pointerInput(span,height,width,h) {
            detectDragGestures(onDragStart={
                dragging=position(width,h,if(width==touchWidth)left else corner,if(width==touchWidth)0f else pad)
            },onDragCancel={dragging=null},onDragEnd={
                dragging?.let { last->
                    inbox.onLeft=last.x+width*.5f<span*.5f
                    inbox.vertical=((last.y-low)/(end-h-low).coerceAtLeast(1f)).coerceIn(0f,1f)
                }
                dragging=null
            }) { change,delta->
                change.consume()
                val p=(dragging?:pos)+delta
                dragging=Offset(p.x.coerceIn(0f,(span-width).coerceAtLeast(0f)),p.y.coerceIn(low,(end-h).coerceAtLeast(low)))
            }
        }
        fun Offset.rounded()=IntOffset(x.roundToInt(),y.roundToInt())
        val glide:FiniteAnimationSpec<IntOffset> =if(dragging!=null||keyboard)snap() else
            spring(dampingRatio=.89f,stiffness=480f)
        val edgeHeight=with(density){56.dp.toPx()}
        val edgeTarget=position(touchWidth,edgeHeight,left,0f)
        val tabLocation by animateIntOffsetAsState(edgeTarget.rounded(),glide,label="消息侧签位置")
        val pivot=TransformOrigin(if(left)0f else 1f,.5f)
        val edgeMotion=remember{MutableTransitionState(false)}
        val paneMotion=remember{MutableTransitionState(false)}
        edgeMotion.targetState=edge && maxHeight>=90.dp
        paneMotion.targetState=small
        androidx.compose.animation.AnimatedVisibility(edgeMotion,
            Modifier.offset{tabLocation},enter=fadeIn(tween(155))+scaleIn(tween(190),.74f,pivot),
            exit=fadeOut(tween(115))+scaleOut(tween(135),.83f,pivot)){
            val count=inbox.summary.total
            val title=if(count>0)"社区消息，$count 条未读" else "继续聊天"
            Box(Modifier.size(44.dp,56.dp).testTag("community-edge").movable(edgeTarget,touchWidth,edgeHeight)
                .combinedClickable(interactionSource=remember{MutableInteractionSource()},indication=null,role=Role.Button,
                    onClickLabel="打开聊天小窗",onClick=inbox::reveal,onLongClickLabel="隐藏侧签",onLongClick=hidden.value)
                .semantics{contentDescription=title},contentAlignment=if(left)Alignment.CenterStart else Alignment.CenterEnd) {
                val shape=if(left)RoundedCornerShape(0.dp,17.dp,17.dp,0.dp) else RoundedCornerShape(17.dp,0.dp,0.dp,17.dp)
                Surface(Modifier.size(32.dp,52.dp),shape=shape,color=Color(0xff1e5248),shadowElevation=3.dp) {
                    Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                        ChatMark(Color(0xfff6f7ee))
                        if(count>0)Text(if(count>99)"99+" else count.toString(),maxLines=1,
                            color=Color(0xffffd590),style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Bold)
                        else if(inbox.draft.isNotEmpty())Box(Modifier.padding(top=3.dp).size(5.dp).background(Color(0xffffd590),CircleShape))
                    }
                }
            }
        }
        val cardPxH=with(density){cardHeight.toPx()}
        val cardTarget=position(cardPx,cardPxH,corner,pad)
        val cardLocation by animateIntOffsetAsState(cardTarget.rounded(),glide,label="小窗位置")
        androidx.compose.animation.AnimatedVisibility(paneMotion,
            Modifier.offset{cardLocation},enter=fadeIn(tween(152))+scaleIn(tween(215,easing=FastOutSlowInEasing),.91f,pivot),
            exit=fadeOut(tween(132))+scaleOut(tween(165),.94f,pivot)){
            Surface(Modifier.size(cardWidth,cardHeight).testTag("community-mini"),
                shape=RoundedCornerShape(23.dp),color=C.Panel,contentColor=C.Ink,
                shadowElevation=11.dp,border=BorderStroke(1.dp,C.Accent.copy(.19f))){
                Column(Modifier.fillMaxSize()){
                    Row(Modifier.fillMaxWidth().height(48.dp).background(accent.copy(.072f)).padding(horizontal=3.dp),
                        verticalAlignment=Alignment.CenterVertically){
                        if(inbox.isChild)ChatButton(ChatControl.Back){focus.clearFocus();inbox.back()}
                        Column(Modifier.weight(1f).fillMaxHeight().movable(cardTarget,cardPx,cardPxH)
                            .padding(start=if(inbox.isChild)0.dp else 12.dp),verticalArrangement=Arrangement.Center){
                            Text(inbox.peer?.name?:inbox.heading,style=MaterialTheme.typography.titleSmall,
                                maxLines=1,overflow=TextOverflow.Ellipsis,color=accent,fontWeight=FontWeight.SemiBold)
                            Box(Modifier.padding(top=3.dp).size(23.dp,2.dp).background(accent.copy(.26f),CircleShape))
                        }
                        ChatButton(ChatControl.Hide){focus.clearFocus();inbox.resizing(ChatSize.Edge)}
                        ChatButton(ChatControl.Expand){focus.clearFocus();expand()}
                        ChatButton(ChatControl.Close,hidden.value)
                    }
                    Box(Modifier.weight(1f)) {
                        CommunityContent(session,inbox,open,link,small=true)
                    }
                }
            }
        }
    }
}

@Composable private fun ChatMark(ink:Color){
    Canvas(Modifier.size(21.dp)){
        val k=size.width/24f
        val outline=androidx.compose.ui.graphics.Path().apply{
            moveTo(6*k,4*k);lineTo(18*k,4*k);quadraticBezierTo(21*k,4*k,21*k,7*k)
            lineTo(21*k,14*k);quadraticBezierTo(21*k,17*k,18*k,17*k)
            lineTo(11*k,17*k);lineTo(6*k,21*k);lineTo(6*k,17*k)
            quadraticBezierTo(3*k,17*k,3*k,14*k);lineTo(3*k,7*k);quadraticBezierTo(3*k,4*k,6*k,4*k)
        }
        drawPath(outline,ink,style=Stroke(1.8f*k))
        for(x in listOf(8,12,16))drawCircle(ink,1.08f*k,Offset(x*k,10.5f*k))
    }
}

/** Extra activity surfaces reuse the same in-memory conversation and draft.
 * A secondary page never creates its own background account or service. */
@Composable internal fun CommunityCompanion(monitor:Boolean=true) {
    val vm=PortalViewModel.existing()?:return
    val chat=vm.inbox
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var visible by remember(lifecycle){mutableStateOf(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))}
    DisposableEffect(lifecycle) {
        val watcher=androidx.lifecycle.LifecycleEventObserver{_,_->visible=lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)}
        lifecycle.addObserver(watcher)
        onDispose{lifecycle.removeObserver(watcher)}
    }
    if(monitor)CommunityMonitor(vm,visible,chat.floating)
    if(!visible||vm.session.user==null)return
    fun browse(url:String){
        if(communityWebLink(url)||url==PortalHttp.SITE+"/profile"||url==PortalHttp.SITE+"/feedback")
            runCatching {context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}
    }
    fun section(value:String){chat.resizing(ChatSize.Edge);browse(PortalHttp.SITE+if(value=="feedback")"/feedback" else "/profile")}
    if(chat.size==ChatSize.Expanded) {
        BoxWithConstraints(Modifier.fillMaxSize()){
            val layout=LauncherLayout.calculate(maxWidth.value,maxHeight.value,LocalDensity.current.fontScale)
            LauncherDetailSurface(layout,"community",onDismiss={chat.resizing(ChatSize.Closed)},
                onBack=if(chat.isChild)chat::back else null,communityTitle=chat.heading,
                minimize={chat.resizing(ChatSize.Small)}){CommunityPane(vm,::section,::browse)}
        }
    }else CommunityDock(vm.session,chat,true,false,{chat.resizing(ChatSize.Expanded)},::section,::browse)
}
