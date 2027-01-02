package com.example.limbuszhcn

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable internal fun portalModel():PortalViewModel {
    val app=LocalContext.current.applicationContext as android.app.Application
    return remember(app){PortalViewModel.shared(app)}
}

@Composable internal fun CommunityMonitor(vm:PortalViewModel,visible:Boolean,opened:Boolean) {
    val app=LocalContext.current.applicationContext
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle){mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
    DisposableEffect(lifecycle) {
        val listener=LifecycleEventObserver{ _,_ ->resumed=lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        lifecycle.addObserver(listener)
        onDispose{lifecycle.removeObserver(listener)}
    }
    val front=visible&&resumed
    val inbox=vm.inbox
    val id=vm.session.user?.id
    DisposableEffect(front,inbox) {
        if(front)CommunityNotifications.enter()
        onDispose { if(front && CommunityNotifications.leave())inbox.pauseReads() }
    }
    LaunchedEffect(front,opened) {
        if(front && (!vm.session.ready || vm.session.outdated || opened && vm.session.user==null)) {
            if(!opened && !vm.session.outdated)delay(800)
            vm.session.enter(false)
        }
    }
    LaunchedEffect(id){
        inbox.account(id)
        if(id!=null && CommunityNotifications.enabled(app,id))CommunityNotifications.enable(app,id)
    }
    LaunchedEffect(front,id,opened,inbox.page) {
        if(!front || id==null)return@LaunchedEffect
        inbox.account(id)
        if(opened && !inbox.busy)inbox.refresh(quiet=true)
        while(isActive) {
            val prior=inbox.summary
            inbox.poll { state->
                if(CommunityNotifications.foreground.get()) {
                    CommunityNotifications.seen(app,id,state)
                    if(opened && !inbox.writing && (prior.event!=state.event || prior.activity!=state.activity
                            || prior.feedback!=state.feedback) &&
                        (inbox.page==InboxPage.Activity || inbox.page==InboxPage.Feedback)) inbox.refresh(quiet=true)
                }
            }
            delay(when {
                !opened -> 60_000L
                inbox.page==InboxPage.Thread -> 8_000L
                else -> 24_000L
            })
            if(opened && !inbox.writing && inbox.page in setOf(InboxPage.Chats,InboxPage.Thread,InboxPage.Friends))
                inbox.refresh(quiet=true)
        }
    }
}

internal fun communityTime(iso:String):String {
    if(iso.isBlank())return "暂无记录"
    return runCatching {
        val time=Instant.parse(iso).atZone(ZoneId.systemDefault())
        val pattern=if(time.toLocalDate()==java.time.LocalDate.now())"HH:mm" else "MM-dd HH:mm"
        DateTimeFormatter.ofPattern(pattern).format(time)
    }.getOrElse{"暂无记录"}
}

@Composable internal fun CommunityPane(
    model:PortalViewModel,open:(String)->Unit,link:(String)->Unit
) {
    CommunityContent(model.session,model.inbox,open,link)
}

@Composable internal fun CommunityContent(session:PortalSession,inbox:CommunityController,
    open:(String)->Unit,link:(String)->Unit,small:Boolean=false) {
    val user=session.user
    if(user==null){
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)){
            if(session.busy.isNotEmpty())LinearProgressIndicator(Modifier.fillMaxWidth())
            if(session.message.isNotBlank())Text(session.message,color=if(session.issue)C.Error else C.Muted)
            PortalAuth(session,false,link)
        }
        return
    }
    key(user.id) {
        if(inbox.page==InboxPage.Thread && inbox.peer!=null) {
            ConversationPanel(inbox,link,small)
        } else Column(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
            if (!inbox.isChild) {
                if(!small)InboxAccountRow(inbox,user,open)
                InboxNavigation(inbox)
            }
            if(inbox.page==InboxPage.Directory && user.admin) {
                OutlinedTextField(inbox.filter,inbox::search,label={Text("昵称或用户 ID")},singleLine=true,
                    shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth().padding(top=8.dp))
            }
            Box(Modifier.fillMaxWidth().height(6.dp),contentAlignment=Alignment.BottomCenter){
                if(inbox.busy||inbox.writing)LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
            }
            if(inbox.issue.isNotBlank())InboxNotice(inbox)
            key(inbox.page) {
                val scroll=rememberLazyListState()
                LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("inbox-list"),state=scroll,
                    contentPadding=PaddingValues(top=6.dp,bottom=20.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    when(inbox.page) {
                        InboxPage.Chats -> {
                            if(!small || inbox.threads.isEmpty())item { InboxActions(inbox,user) }
                            items(inbox.threads,key={it.peer.id}) { t->
                                InboxPerson(t.peer,t.preview,t.time,t.unread){inbox.open(t.peer)}
                            }
                            if(inbox.threads.isEmpty()&&!inbox.busy)item { InboxEmpty("还没有私信","从好友列表开始对话",Glyph.Community) }
                        }
                        InboxPage.Friends -> {
                            items(inbox.friends.incoming,key={"request-"+it.id}) { person->
                                Surface(color=C.AccentSoft,shape=RoundedCornerShape(18.dp)){
                                    Column(Modifier.padding(12.dp)) {
                                        Text(person.name+" 想添加你为好友",style=MaterialTheme.typography.titleMedium)
                                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
                                            TextButton({inbox.respond(person,false)},enabled=!inbox.writing){ Text("忽略") }
                                            FilledTonalButton({inbox.respond(person,true)},enabled=!inbox.writing){ Text("接受") }
                                        }
                                    }
                                }
                            }
                            items(inbox.friends.accepted,key={"friend-"+it.id}) { person ->
                                InboxPerson(person,person.rank,person.code,0,false){inbox.open(person)}
                            }
                            if(inbox.friends.accepted.isEmpty()&&inbox.friends.incoming.isEmpty()&&!inbox.busy)
                                item { InboxEmpty("暂无好友","在官网用好友的 ID 添加对方",Glyph.Team) }
                            item { OutlinedButton({link(PortalHttp.SITE+"/profile?tab=friends")},Modifier.fillMaxWidth().heightIn(min=46.dp)){Text("在官网添加好友")} }
                        }
                        InboxPage.Directory->{
                            items(inbox.people.rows,key={it.id}) { person->
                                InboxPerson(person,person.rank,person.code,0,false){inbox.open(person)}
                            }
                            if(inbox.people.rows.isEmpty()&&!inbox.busy)item{InboxEmpty(if(user.admin)"没有匹配的用户" else "暂无可联系的管理员",null,Glyph.Search)}
                            if(inbox.people.next!=null)item{MoreInbox(inbox)}
                        }
                        InboxPage.Activity,InboxPage.Feedback->{
                            val feedback=inbox.page==InboxPage.Feedback
                            val unread=inbox.events.rows.filter{it.unread}.take(40)
                            if(feedback || unread.isNotEmpty())item {
                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                    if(feedback)TextButton({session.records(true);open("feedback")}){Text("我的记录")}
                                    Spacer(Modifier.weight(1f))
                                    if(unread.isNotEmpty())TextButton({inbox.mark(unread)},enabled=!inbox.writing) {
                                        Text("标记 ${unread.size} 条已读")
                                    }
                                }
                            }
                            items(inbox.events.rows,key={it.id}) { entry ->
                                InboxEventRow(entry) {
                                    if(entry.unread)inbox.mark(listOf(entry))
                                    if(feedback){session.records(true,ticket=entry.ticket);open("feedback")}
                                    else link(PortalHttp.SITE+"/configs/"+entry.postId)
                                }
                            }
                            if(inbox.events.rows.isEmpty()&&!inbox.busy)item{
                                InboxEmpty(if(feedback)"暂无进度更新" else "暂无新互动",
                                    if(feedback)"反馈有进展时会在这里提醒你" else "你的配置收到点赞或评论时会在这里显示",
                                    if(feedback)Glyph.File else Glyph.Community)
                            }
                            if(inbox.events.next!=null)item{MoreInbox(inbox)}
                        }
                        InboxPage.Services->if(user.admin){
                            item{ServiceOverview(inbox)}
                        }
                        InboxPage.Thread->Unit
                    }
                }
            }
        }
    }
}

@Composable private fun InboxAccountRow(inbox:CommunityController,user:PortalUser,open:(String)->Unit) {
    val ctx=LocalContext.current
    var alerts by remember(user.id){mutableStateOf(CommunityNotifications.enabled(ctx,user.id))}
    fun enable() {
        alerts=CommunityNotifications.enable(ctx,user.id)
        if(!alerts)inbox.issue="请在系统设置中允许 BYBUS 发送社区通知"
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){if(it)enable()else inbox.issue="未开启系统通知，应用内仍会显示未读提醒"}
    Row(Modifier.fillMaxWidth().heightIn(min=60.dp),verticalAlignment=Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clip(RoundedCornerShape(15.dp)).clickable{open("portal")}.padding(vertical=8.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            InboxPortrait(user.name,user.admin)
            Column(Modifier.weight(1f)) {
                Text(user.name,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium)
                Text(user.badge+" · Lv."+user.level,style=MaterialTheme.typography.bodyMedium,color=C.Muted,
                    maxLines=1,overflow=TextOverflow.Ellipsis)
            }
        }
        IconButton({
            when {
                alerts->{CommunityNotifications.clear(ctx);alerts=false}
                Build.VERSION.SDK_INT>=33 && !CommunityNotifications.granted(ctx)->permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else->enable()
            }
        },Modifier.guideTarget("社区系统通知").semantics{stateDescription=if(alerts)"已开启" else "已关闭"}) {
            LauncherGlyph(if(alerts)Glyph.Bell else Glyph.QuietBell,if(alerts)C.Accent else C.Muted,Modifier.size(21.dp),"社区系统通知")
        }
        IconButton({inbox.poll();inbox.refresh()},enabled=!inbox.busy) {
            LauncherGlyph(Glyph.Refresh,C.Accent,Modifier.size(21.dp),"刷新消息")
        }
    }
}

@Composable private fun InboxNavigation(inbox:CommunityController){
    Row(Modifier.fillMaxWidth().guideTarget("私信与互动").background(C.Accent.copy(alpha=.065f),RoundedCornerShape(18.dp)).padding(4.dp),
        horizontalArrangement=Arrangement.spacedBy(2.dp)) {
        listOf(InboxPage.Chats,InboxPage.Activity,InboxPage.Feedback,InboxPage.Friends).forEach { tab->
            val active=tab==inbox.page
            val count=inbox.count(tab)
            val background by animateColorAsState(if(active)C.Accent else Color.Transparent,tween(210),label="社区分页")
            Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(background)
                .clickable(role=Role.Tab){inbox.switch(tab)}
                .semantics{selected=active;if(count>0)stateDescription="$count 条未读"}.heightIn(min=44.dp),
                contentAlignment=Alignment.Center) {
                Text(tab.title,style=MaterialTheme.typography.labelLarge,fontWeight=FontWeight.SemiBold,
                    color=if(active)MaterialTheme.colorScheme.onPrimary else C.Ink,maxLines=1)
                if(count>0)Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(6.dp)
                    .background(if(active)Color(0xFFF9CE86) else Color(0xFFC88030),CircleShape))
            }
        }
    }
}

@Composable private fun InboxActions(inbox:CommunityController,user:PortalUser) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        FilledTonalButton({inbox.switch(if(user.admin)InboxPage.Services else InboxPage.Friends)},
            Modifier.weight(1f).heightIn(min=48.dp),contentPadding=PaddingValues(8.dp)) {
            Text(if(user.admin)"服务状态" else "与好友聊天",maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        OutlinedButton({inbox.switch(InboxPage.Directory)},Modifier.weight(1f).heightIn(min=48.dp).guideTarget("发起对话"),
            contentPadding=PaddingValues(8.dp)) {
            Text(if(user.admin)"联系用户" else "联系管理员",maxLines=1,overflow=TextOverflow.Ellipsis)
        }
    }
}

@Composable internal fun InboxNotice(inbox:CommunityController) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Text(inbox.issue,Modifier.weight(1f),color=C.Error,style=MaterialTheme.typography.bodyMedium,maxLines=3,overflow=TextOverflow.Ellipsis)
        TextButton({inbox.refresh()}){Text("刷新")}
    }
}

@Composable private fun MoreInbox(inbox:CommunityController) {
    TextButton({inbox.refresh(more=true)},Modifier.fillMaxWidth(),enabled=!inbox.busy){Text("加载更多")}
}

@Composable internal fun InboxPortrait(name:String,staff:Boolean) {
    Box(Modifier.size(38.dp).background(if(staff)C.Accent else C.AccentSoft,CircleShape),contentAlignment=Alignment.Center){
        if(staff)LauncherGlyph(Glyph.Shield,MaterialTheme.colorScheme.onPrimary,Modifier.size(21.dp))
        else Text(if(name.isEmpty())"·" else String(Character.toChars(name.codePointAt(0))),
            style=MaterialTheme.typography.titleMedium,color=C.OnAccentSoft,fontWeight=FontWeight.SemiBold)
    }
}
@Composable internal fun InboxPerson(person:CommunityPeer,preview:String,time:String,count:Int,clock:Boolean=true,open:()->Unit) {
    Surface(onClick=open,color=if(count>0)C.AccentSoft.copy(alpha=.52f) else C.Panel,
        shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth()) {
        Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(11.dp)){
            InboxPortrait(person.name,person.admin)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Text(person.name+(if(person.admin)" · 首脑" else ""),maxLines=1,overflow=TextOverflow.Ellipsis,
                    style=MaterialTheme.typography.titleMedium,fontWeight=if(count>0)FontWeight.Bold else FontWeight.Medium)
                Text(preview.ifBlank{"发起对话"},maxLines=1,overflow=TextOverflow.Ellipsis,color=C.Muted,style=MaterialTheme.typography.bodyMedium)
            }
            Column(horizontalAlignment=Alignment.End,verticalArrangement=Arrangement.spacedBy(3.dp)){
                if(time.isNotEmpty())Text(if(clock)communityTime(time) else time,color=C.Muted,style=MaterialTheme.typography.labelMedium)
                if(count>0)Badge(containerColor=C.Accent,contentColor=MaterialTheme.colorScheme.onPrimary) {Text(if(count>99)"99+" else count.toString())}
                else if(!clock)LauncherGlyph(Glyph.Chevron,C.Muted,Modifier.size(15.dp))
            }
        }
    }
}

@Composable private fun InboxEventRow(item:CommunityEvent,action:()->Unit){
    Surface(onClick=action,shape=RoundedCornerShape(18.dp),color=if(item.unread)C.AccentSoft.copy(.57f) else C.Panel) {
        Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.spacedBy(11.dp)){
            LauncherGlyph(when(item.kind){"like"->Glyph.Heart;"feedback"->Glyph.File;else->Glyph.Community},C.Accent,Modifier.size(23.dp))
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                Text(item.title,style=MaterialTheme.typography.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                Text(item.detail,style=MaterialTheme.typography.bodyMedium,color=C.Muted,maxLines=3,overflow=TextOverflow.Ellipsis)
                Text(communityTime(item.time),style=MaterialTheme.typography.labelMedium,color=C.Muted)
            }
            if(item.unread)Box(Modifier.size(8.dp).background(Color(0xFFC78033),CircleShape).semantics { contentDescription="未读" })
        }
    }
}
@Composable internal fun InboxEmpty(title:String,detail:String?,icon:Glyph) {
    Column(Modifier.fillMaxWidth().padding(vertical=22.dp,horizontal=12.dp),
        verticalArrangement=Arrangement.spacedBy(9.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Box(Modifier.size(50.dp).background(C.AccentSoft,CircleShape),contentAlignment=Alignment.Center){
            LauncherGlyph(icon,C.Accent,Modifier.size(23.dp))
        }
        Text(title,style=MaterialTheme.typography.titleMedium)
        if(!detail.isNullOrEmpty())Text(detail,style=MaterialTheme.typography.bodyMedium,color=C.Muted,
            textAlign=androidx.compose.ui.text.style.TextAlign.Center)
    }
}
