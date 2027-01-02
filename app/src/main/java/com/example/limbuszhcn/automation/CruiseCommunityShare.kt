package com.example.limbuszhcn.automation

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.*
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** Preview and publish the exact same snapshot. A local note must not become public
 * just because the shortcut was used. The portable exporter owns the team schema. */
internal data class CommunityTeamDraft(
    val name:String, val document:String, val roster:TeamRoster, val system:String,
    val task:String, val floor:String, val constraints:Int
) {
    val portraits get()=(roster.activeIds+roster.reserveIds).distinct().take(12)
    fun body(code:String,title:String,note:String):JSONObject {
        require(title.trim().length in 2..60 && note.length<=800)
        return JSONObject().put("code",code).put("title",title.trim())
            .put("archetype",system).put("floorTag",floor).put("constraints",constraints)
            .put("description",note.trim().ifEmpty{"$task。包含出战顺序、E.G.O、巡航任务和领航规则。"})
            .put("portraitIds",JSONArray(portraits)).put("bybusVersion","v"+BuildConfig.VERSION_NAME)
    }
    companion object {
        fun from(profile:AutomationProfile,source:CruisePresetSelection.Draft):CommunityTeamDraft {
            val plan=source.plan
            val exported=JSONObject(CruiseConfigExport.build(profile,plan,source.policy,false).text)
            exported.remove("remark")
            exported.getJSONObject("team").remove("remark_name")
            val floor=when {
                plan.mirror->"${plan.difficultyLabel()} · ${plan.endFloor} 层"
                plan.daily->"采光"
                plan.isBattleOnly()->"自动战斗"
                else->"日常任务"
            }
            val system=plan.strategy.selectedSystems.joinToString("·"){it.title}.ifBlank{"通用"}
            val task=if(plan.mirror && plan.daily)"采光 · $floor" else floor
            return CommunityTeamDraft(profile.name,exported.toString(2),profileRoster(profile),system,
                task,floor,if(plan.mirror)plan.constraintTarget() else 0)
        }
    }
}

@Composable internal fun CruiseCommunityShare(draft:CommunityTeamDraft,back:()->Unit,close:()->Unit) {
    val context=LocalContext.current
    val app=context.applicationContext
    val session=portalModel().session
    val scope=rememberCoroutineScope()
    val user=session.user
    var working by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf("") }
    var title by rememberSaveable(draft.name){mutableStateOf(draft.name.take(60).let{if(it.trim().length<2)"$it · ${draft.floor}" else it})}
    var note by rememberSaveable(draft.name){mutableStateOf("")}
    var result by remember {mutableStateOf<PublishedTeam?>(null)}
    LaunchedEffect(session){if(!session.ready||session.outdated||user==null)session.enter(false)}
    fun visit(url:String) {
        if(!communityWebLink(url)&&url!=PortalHttp.SITE+"/privacy")return
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url))) }
            .onFailure{issue="无法打开浏览器，请到 BYBUS 官网查看。"}
    }
    fun publish(owner:String) {
        if(working||session.user?.id!=owner)return
        working=true
        issue=""
        val name=title
        val description=note
        scope.launch {
            try {
                val code=session.authorized(owner) {
                    CruiseOnlineShare.local(app).publish(ShortShareKind.Team,CruiseShareCode.encode(draft.document))
                }
                result=session.authorized(owner) {key-> CommunityApi().publish(key,draft.body(code,name,description)) }
            } catch(cancelled:CancellationException) { throw cancelled }
            catch(error:PortalError){issue=error.message?:"发布失败，请重试"}
            catch(_:Exception){issue="分享尚未确认。请检查网络后重试，已生成的短码会复用。"}
            finally { working=false }
        }
    }
    val receipt=result
    val canPublish=user!=null && session.idle && !working && title.trim().length>=2
    BybusDialog(onDismissRequest={if(!working){if(receipt==null)back() else close()}},
        title={Text(if(receipt==null)"分享到社区" else if(receipt.existing)"这份配置已分享" else "分享成功")},
        text={
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
                Surface(shape=RoundedCornerShape(18.dp),color=C.AccentSoft) {
                    Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        Text(draft.name,style=MaterialTheme.typography.titleMedium,color=C.Accent)
                        CruiseRosterStrip(draft.roster.activeIds)
                        Text("${draft.system} · ${draft.task}",style=MaterialTheme.typography.bodyMedium)
                    }
                }
                when {
                    receipt!=null -> Text(if(receipt.existing)"已找到你的原帖，未重复发布。" else "其他人现在可以从官网或「发现队伍」导入。")
                    !session.ready -> Text("正在核对登录状态…")
                    user==null -> {
                        PortalAuth(session,false,::visit)
                        if(session.message.isNotEmpty())Text(session.message,color=if(session.issue)C.Error else C.Accent)
                    }
                    else -> {
                        Text("以 ${user.name} 的名义公开编队、E.G.O、任务和领航规则。本地备注不会上传。")
                        OutlinedTextField(title,{if(it.length<=60)title=it},Modifier.fillMaxWidth(),
                            label={Text("标题")},singleLine=true,enabled=!working)
                        OutlinedTextField(note,{if(it.length<=800)note=it},Modifier.fillMaxWidth(),
                            label={Text("打法说明（选填）")},minLines=2,maxLines=4,enabled=!working)
                    }
                }
                if(issue.isNotEmpty())Text(issue,color=C.Error)
            }
        },
        confirmButton={
            when {
                receipt!=null -> Button({visit(receipt.url)}){Text("查看帖子")}
                user!=null -> Button({publish(user.id)},enabled=canPublish,contentPadding=PaddingValues(12.dp)){
                    Text(if(working)"正在发布…" else "公开发布")
                }
                else -> TextButton(close){Text("退出分享")}
            }
        },
        dismissButton={
            TextButton({if(receipt==null)back() else close()},enabled=!working){
                Text(when {receipt!=null->"完成";user==null->"返回";else->"取消"})
            }
        })
}
