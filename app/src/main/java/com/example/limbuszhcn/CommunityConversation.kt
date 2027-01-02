package com.example.limbuszhcn

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable internal fun ConversationPanel(inbox:CommunityController,link:(String)->Unit,small:Boolean=false) {
    val person=inbox.peer?:return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide=!small && maxWidth>=610.dp
        val clipped=small || maxHeight<296.dp
        Row(Modifier.fillMaxSize()){
            if(wide && inbox.threads.isNotEmpty()) {
                LazyColumn(Modifier.width(246.dp).fillMaxHeight().padding(8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    items(inbox.threads,key={it.peer.id}) { t->
                        InboxPerson(t.peer,t.preview,"",if(person.id==t.peer.id)0 else t.unread){inbox.open(t.peer)}
                    }
                }
                VerticalDivider(color=C.Line)
            }
            key(person.id) {
                Column(Modifier.fillMaxSize().padding(horizontal=14.dp)) {
                    val initial=remember {inbox.position(person.id)}
                    val first=initial?.let { saved -> inbox.messages.rows.asReversed().indexOfFirst{it.id==saved.first} }?:0
                    val list=rememberLazyListState(first.coerceAtLeast(0),if(first>0)initial?.second?:0 else 0)
                    DisposableEffect(list) {
                        onDispose {
                            if(inbox.peer?.id==person.id) {
                                val index=list.firstVisibleItemIndex
                                val top=if(index>0)list.layoutInfo.visibleItemsInfo.firstOrNull{it.index==index}?.key as? Long else null
                                inbox.rememberPosition(person.id,top,list.firstVisibleItemScrollOffset)
                            }
                        }
                    }
                    val focused=LocalWindowInfo.current.isWindowFocused
                    if(!clipped)Row(Modifier.fillMaxWidth().padding(vertical=8.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        InboxPortrait(person.name,person.admin)
                        Column(Modifier.weight(1f)){
                            Text(person.name,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium)
                            Text(person.rank,style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                        }
                        IconButton({inbox.refresh()},enabled=!inbox.busy){
                            LauncherGlyph(Glyph.Refresh,C.Accent,Modifier.size(21.dp),"刷新对话")
                        }
                    }
                    if(inbox.issue.isNotEmpty())InboxNotice(inbox)
                    val rows=inbox.messages.rows
                    // The thread is subcomposed inside BoxWithConstraints. Changing its
                    // contents can start this effect in the middle of a layout pass.
                    // Request the next placement instead of forcing a nested remeasure.
                    val initialJump=remember{inbox.jump}
                    LaunchedEffect(inbox.jump) {
                        if(inbox.jump!=initialJump && rows.isNotEmpty() && !list.isScrollInProgress) {
                            withFrameNanos { }
                            list.requestScrollToItem(0)
                        }
                    }
                    // Compose layout may settle several frames after the HTTP result, especially
                    // when the keyboard animates. Only acknowledge an inbound row actually in view.
                    LaunchedEffect(rows,focused,list){
                        if(focused && rows.isNotEmpty()) {
                            val incoming=rows.filterNot{it.mine}.mapTo(hashSetOf()){it.id}
                            snapshotFlow { list.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? Long }
                                .filter { it in incoming }.maxOrNull() }.collect { seen ->
                                if(seen!=null)inbox.confirmVisible(seen)
                            }
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()){
                        if(rows.isEmpty()&&!inbox.busy && !clipped)InboxEmpty("向 ${person.name} 发送私信",null,Glyph.Community)
                        LazyColumn(Modifier.fillMaxSize().testTag("community-dialog"),state=list,reverseLayout=true,
                            contentPadding=PaddingValues(vertical=if(small)4.dp else 10.dp),verticalArrangement=Arrangement.spacedBy(if(small)5.dp else 9.dp,Alignment.Bottom)) {
                            items(rows.asReversed(),key={it.id}) {msg->Bubble(msg,link,small)}
                            if(inbox.messages.next!=null)item {
                                TextButton({inbox.refresh(more=true)},Modifier.fillMaxWidth(),enabled=!inbox.busy){Text("更早的消息")}
                            }
                        }
                        if(inbox.busy)LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                        OutlinedTextField(inbox.draft,{if(it.length<=1200)inbox.draft=it},modifier=Modifier.weight(1f).testTag("message-draft"),
                            placeholder={Text(if(clipped)"发给 "+person.name else "写一条私信",maxLines=1,overflow=TextOverflow.Ellipsis)},
                            maxLines=if(clipped)1 else 3,shape=RoundedCornerShape(23.dp))
                        FilledIconButton(inbox::send,Modifier.size(48.dp).testTag("send-message"),
                            enabled=!inbox.writing && inbox.draft.isNotBlank()){
                            if(inbox.writing)CircularProgressIndicator(Modifier.size(17.dp),strokeWidth=2.dp)
                            else LauncherGlyph(Glyph.Send,LocalContentColor.current,Modifier.size(22.dp),"发送")
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun Bubble(item:CommunityMessage,link:(String)->Unit,small:Boolean) {
    val clipboard=LocalClipboardManager.current
    var copied by remember(item.id){mutableStateOf(false)}
    Column(Modifier.fillMaxWidth(),horizontalAlignment=if(item.mine) Alignment.End else Alignment.Start,
        verticalArrangement=Arrangement.spacedBy(3.dp)){
        Surface(modifier=Modifier.widthIn(max=410.dp),shape=if(item.mine)RoundedCornerShape(18.dp,18.dp,5.dp,18.dp)
            else RoundedCornerShape(18.dp,18.dp,18.dp,5.dp),
            color=if(item.mine)C.Accent else C.AccentSoft,
            contentColor=if(item.mine)MaterialTheme.colorScheme.onPrimary else C.OnAccentSoft) {
            Column(Modifier.padding(horizontal=14.dp,vertical=10.dp)){
                if(item.body.isNotEmpty())SelectionContainer { Text(item.body,style=if(small)MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge) }
                if(item.postId.isNotBlank())TextButton({link(PortalHttp.SITE+"/configs/"+item.postId)}) {
                    Text(item.postTitle.ifBlank{"查看配置"},color=if(item.mine)MaterialTheme.colorScheme.onPrimary else C.Accent)
                }
                if(item.sharedCode.isNotBlank())TextButton({clipboard.setText(AnnotatedString(item.sharedCode));copied=true}) {
                    Text(if(copied)"配置码已复制" else "复制配置码",color=if(item.mine)MaterialTheme.colorScheme.onPrimary else C.Accent)
                } else if(item.body.isBlank()&&item.postId.isBlank())Text("配置已不可用")
            }
        }
        if(!small)Text(communityTime(item.time),color=C.Muted,style=MaterialTheme.typography.labelMedium)
    }
}

@Composable internal fun ServiceOverview(inbox:CommunityController) {
    Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Text("邮件通道 · 自动选择",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            TextButton({inbox.refresh()},enabled=!inbox.busy){Text("刷新状态")}
        }
        if(!inbox.busy&&inbox.channels.isEmpty())Text("邮件通道暂不可用",color=C.Muted)
        inbox.channels.forEach { mail ->
            val label=when(mail.state){
                "ready"->"可用"
                "unconfigured"->"未配置"
                "daily_full"->"今日已满"
                "monthly_full"->"本月已满"
                "cooldown"->"暂时停用"
                else->"待检查"
            }
            DetailCard {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    LauncherGlyph(Glyph.Community,C.Accent,Modifier.size(22.dp))
                    Text(mail.provider,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                    Text(label,color=if(mail.state=="ready")C.Accent else C.Muted,fontWeight=FontWeight.SemiBold)
                }
                LinearProgressIndicator(progress={ (mail.used.toFloat()/mail.daily.coerceAtLeast(1)).coerceIn(0f,1f) },
                    modifier=Modifier.fillMaxWidth().height(5.dp))
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    Text("今日 ${mail.used} / ${mail.daily}",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                    Text("本月 ${mail.month} / ${mail.monthly}",style=MaterialTheme.typography.bodyMedium)
                }
                if(mail.hourly>0)Text("每小时最多 ${mail.hourly} 封",color=C.Muted,style=MaterialTheme.typography.bodyMedium)
                if(mail.failed>0)Text("今日 ${mail.failed} 次发送失败",color=C.Error)
            }
        }
        Text("小爪牙",style=MaterialTheme.typography.titleMedium)
        if(!inbox.busy&&inbox.groups.isNullOrEmpty())Text(if(inbox.groups==null)"暂未连接" else "暂无记录",color=C.Muted)
        inbox.groups.orEmpty().forEach{ group->
            DetailCard {
                Text(group.label,style=MaterialTheme.typography.titleMedium)
                listOf("收到消息" to group.inbound,"最近回复" to group.reply,"最近过滤" to group.filtered,
                    "最近失败" to group.failure).forEach{ (label,stamp)->
                    Row(Modifier.fillMaxWidth()) {
                        Text(label,Modifier.weight(1f),color=C.Muted)
                        Text(communityTime(stamp))
                    }
                }
            }
        }
    }
}
