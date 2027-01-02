package com.example.limbuszhcn

import android.app.Application
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

internal class PortalViewModel(app:Application):AndroidViewModel(app) {
    val session=PortalSession(viewModelScope,PortalStorage(app),PortalApi()) {
        CommunityNotifications.clear(app)
    }
    val inbox=CommunityController(viewModelScope,session)
    companion object {
        // All BYBUS activities share one process-local inbox. Only the Application
        // is held. Activity owners, UI subscriptions and polling are never retained.
        @Volatile private var model:PortalViewModel?=null
        fun shared(app:Application)=model?:synchronized(this){model?:PortalViewModel(app).also{model=it}}
        fun existing()=model
    }
}

/** One in-flight action per account, including when the sheet rotates. */
internal class PortalSession(private val scope:CoroutineScope,private val store:PortalStorage,private val api:PortalApi,private val afterLogout:()->Unit={}) {
    private var token:String?=null
    private var revision=store.revision
    val outdated get()=revision!=store.revision
    private fun invalidate() {
        revision=store.revision
        token=null;user=null;history=emptyList();next=null;focusedTicket=null;showHistory=false;sent=0;codeUntil=0
        ready=false;notice("")
    }
    var user by mutableStateOf<PortalUser?>(null)
        private set
    var ready by mutableStateOf(false)
        private set
    var busy by mutableStateOf("")
        private set
    var message by mutableStateOf("")
        private set
    var issue by mutableStateOf(false)
        private set
    var history by mutableStateOf<List<FeedbackRecord>>(emptyList())
        private set
    var focusedTicket by mutableStateOf<Long?>(null)
        private set
    var next by mutableStateOf<Long?>(null)
        private set
    var codeUntil by mutableStateOf(0L)
        private set
    var sent by mutableStateOf(0L)
        private set
    var showHistory by mutableStateOf(false)
        private set
    val idle get()=busy.isEmpty()
    fun notice(text:String,bad:Boolean=false){message=text;issue=bad}

    private fun perform(label:String,auth:Boolean=false,task:suspend ()->Unit) {
        if(!idle)return
        notice("")
        busy=label
        scope.launch {
            try {task()} catch(cancel:CancellationException){throw cancel}
            catch(e:Exception) {
                if(e is PortalError && e.status==401 && auth)clear()
                notice(when(e) {
                    is PortalError->if(auth&&e.status==401)"登录已过期，请重新登录" else e.message.orEmpty()
                    is IOException->if(label=="提交反馈"||label=="撤回反馈")"连接中断，请先刷新记录，核对操作结果。" else "连接官网失败，请检查网络后重试。"
                    else->"暂时无法完成，请稍后重试。"
                },true)
            } finally {busy="";ready=true}
        }
    }
    // Never deliver a late response into a new account.
    internal suspend fun <T> authorized(id:String,request:(String)->T):T {
        if(outdated)throw PortalError(401,"登录状态已更新，请重新打开社区")
        val key=token?.takeIf{user?.id==id}?:throw PortalError(401,"请先登录 BYBUS")
        val data=try { withContext(Dispatchers.IO) { request(key) } }
        catch(e:PortalError) {
            if(e.status==401 && key==token && user?.id==id)clear()
            throw e
        }
        if(outdated || key!=token || user?.id!=id)throw CancellationException("会话已切换")
        return data
    }
    private suspend fun clear() {
        if(!outdated) {
            afterLogout()
            withContext(Dispatchers.IO){if(!outdated)store.clear()}
        }
        invalidate()
    }
    fun enter(historyPage:Boolean) {
        if(!idle)return
        if(outdated)invalidate()
        if(ready && user==null && token==null)return
        perform("核对登录状态",true) {
            val saved=token?:withContext(Dispatchers.IO){store.read()}?:return@perform
            token=saved
            user=withContext(Dispatchers.IO){api.me(saved)}
            if(historyPage)refresh(saved,false)
        }
    }
    fun sendCode(email:String) {
        if(codeUntil>SystemClock.elapsedRealtime())return
        if(!email.trim().matches(Regex("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")))return notice("请填写有效邮箱",true)
        perform("发送验证码") {
            val (wait,message)=try{withContext(Dispatchers.IO){api.code(email)}}catch(e:PortalError){
                if(e.retrySeconds>0)codeUntil=SystemClock.elapsedRealtime()+e.retrySeconds*1000L
                throw e
            }
            codeUntil=SystemClock.elapsedRealtime()+wait*1000L
            notice(message)
        }
    }
    fun login(id:String,password:String,name:String?,code:String,historyPage:Boolean) {
        if(id.isBlank()||password.isEmpty())return notice("请填写账号和密码",true)
        if(name!=null && (name.trim().length !in 2..20 || !code.trim().matches(Regex("[0-9]{6}")) || password.length !in 6..128))
            return notice("昵称 2–20 字、密码 6–128 位，请填写 6 位邮箱验证码。",true)
        perform(if(name==null)"登录中" else "注册中") {
            val reply=withContext(Dispatchers.IO){api.authenticate(id,password,name,code)}
            val saved=withContext(Dispatchers.IO){
                runCatching{store.write(reply.session)}.onFailure{store.clear()}.isSuccess
            }
            revision=store.revision
            token=reply.session
            user=reply.user
            sent=0
            if(!saved)notice("本机无法保存登录状态，退出后需重新登录。")
            if(historyPage)refresh(reply.session,false)
        }
    }
    fun logout() {
        if(!idle)return
        val session=token
        perform("退出登录") {
            clear()
            val remote=session==null||withContext(Dispatchers.IO){runCatching{api.logout(session)}.isSuccess}
            notice(if(remote)"已退出 BYBUS 账号" else "已清除本机登录状态，未收到网站注销回执。")
        }
    }
    private suspend fun refresh(key:String,more:Boolean) {
        val cursor=if(more)next?:return else null
        val now=SystemClock.elapsedRealtime()
        val result=withContext(Dispatchers.IO){api.history(key,cursor)}
        val ticket=focusedTicket
        val items=if(!more && ticket!=null && result.next!=null && result.items.none{it.id==ticket}){
            val match=withContext(Dispatchers.IO){api.history(key,ticket+1)}.items.firstOrNull{it.id==ticket}
            listOfNotNull(match)+result.items
        }else result.items
        val rows=items.map{row->row.copy(remainingMs=if(row.remainingMs>0L)row.remainingMs+now else 0)}
        history=if(more)(history+rows).distinctBy{it.id} else rows.sortedByDescending{it.id==ticket}
        next=result.next
    }
    fun records(visible:Boolean,more:Boolean=false,ticket:Long?=null) {
        if(!idle)return
        if(!more)focusedTicket=ticket?.takeIf{it in 1L..9007199254740990L}
        showHistory=visible
        val key=token?:return
        if(visible)perform("读取反馈",true){refresh(key,more)}
        else notice("")
    }
    fun submit(category:String,device:String,version:String,description:String,archive:(()->ByteArray)?) {
        val key=token?:return
        val uid=user?.id?:return
        if(description.trim().length !in 6..3000)return notice("问题描述请填写 6–3000 字。",true)
        if(device.isBlank())return notice("请填写机型与系统",true)
        perform("提交反馈",true){
            val id=withContext(Dispatchers.IO){
                val bytes=archive?.invoke()
                try{api.send(key,uid,category,device,version,description,bytes)}finally{bytes?.fill(0)}
            }
            sent=id
            showHistory=true
            notice("已提交反馈 #$id")
            try {refresh(key,false)}catch(e:IOException){notice("已提交反馈 #$id，请刷新查看记录。")}
        }
    }
    fun withdraw(id:Long) {
        val key=token?:return
        perform("撤回反馈",true){
            withContext(Dispatchers.IO){api.withdraw(key,id)}
            history=history.map {if(it.id==id)it.copy(device="",version="",message="",reply="",size=0,status="withdrawn",remainingMs=0) else it}
            notice("已撤回 #$id，正文和诊断包已删除。")
        }
    }
}
