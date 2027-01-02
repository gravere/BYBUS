package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import com.example.limbuszhcn.ui.theme.rowPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.SourceTabs
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.foundation.ExperimentalFoundationApi
import kotlinx.coroutines.delay
import androidx.compose.foundation.shape.RoundedCornerShape

internal class CruiseLibraryIndex private constructor(val source:List<AutomationProfile>,val teams:List<AutomationProfile>,
    val portraits:Map<String,TeamRoster>) {
    companion object {
        val empty=CruiseLibraryIndex(emptyList(),emptyList(),emptyMap())
        fun build(source:List<AutomationProfile>):CruiseLibraryIndex {
            val teams=source.filter(CruiseTeamBinding::real)
            return CruiseLibraryIndex(source,teams,teams.associate { it.id to profileRoster(it) })
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun CruiseLibraryPage(library:CruiseLibraryIndex,selected:String?,editable:Boolean,wide:Boolean,
    onSelect:(AutomationProfile)->Unit,onDelete:(AutomationProfile)->Unit,canImport:Boolean,importing:String?,onImport:(CruisePost)->Unit,
    onFile:()->Unit,onCode:(Boolean)->Unit,onExport:(AutomationProfile)->Unit,onEdit:(AutomationProfile)->Unit,onGameSync:()->Unit,onGameRefresh:()->Unit,onClear:()->Unit,onRemark:(AutomationProfile)->Unit,onBackup:()->Unit={},onCreate:(()->Unit)?=null,inset:androidx.compose.ui.unit.Dp=16.dp,inFront:Boolean=true,
    reorder:((String?)->Unit)?=null,push:((AutomationProfile)->Unit)?=null) {

    val review=com.example.limbuszhcn.guideStep("discover")>=0
    var discovering by rememberSaveable { mutableStateOf(false) }
    val showCommunity=discovering || review
    val focus=LocalFocusManager.current
    fun changeTab(next:Boolean) {
        if(discovering==next)return
        focus.clearFocus()
        discovering=next
    }
    androidx.activity.compose.BackHandler(discovering && inFront) { changeTab(false) }
    Column(Modifier.fillMaxSize()) {
        val holder=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
        Box(Modifier.fillMaxWidth().padding(horizontal=inset,vertical=8.dp)) {
            CruiseSegments(listOf("我的队伍","发现队伍"),if(showCommunity)1 else 0){ changeTab(it==1) }
        }
        holder.SaveableStateProvider(if(showCommunity)"community" else "local") {
            LibraryTab(if(showCommunity)"发现队伍" else "我的队伍",library,selected,editable,wide,onSelect,onDelete,canImport,importing,onImport,onFile,onCode,onExport,onEdit,onGameSync,onGameRefresh,onClear,onRemark,onBackup,onCreate,inset,inFront,reorder,push)
        }
    }
}
@OptIn(ExperimentalLayoutApi::class,ExperimentalFoundationApi::class)
@Composable private fun LibraryTab(tab:String,library:CruiseLibraryIndex,selected:String?,editable:Boolean,wide:Boolean,
    onSelect:(AutomationProfile)->Unit,onDelete:(AutomationProfile)->Unit,canImport:Boolean,importing:String?,onImport:(CruisePost)->Unit,
    onFile:()->Unit,onCode:(Boolean)->Unit,onExport:(AutomationProfile)->Unit,onEdit:(AutomationProfile)->Unit,onGameSync:()->Unit,onGameRefresh:()->Unit,onClear:()->Unit,onRemark:(AutomationProfile)->Unit,onBackup:()->Unit,onCreate:(()->Unit)?,inset:androidx.compose.ui.unit.Dp,inFront:Boolean,
    reorder:((String?)->Unit)?,push:((AutomationProfile)->Unit)?) {
    var search by rememberSaveable {mutableStateOf("")}
    var system by rememberSaveable {mutableStateOf("全部")}
    var page by rememberSaveable {mutableIntStateOf(1)}
    var order by rememberSaveable {mutableStateOf("active")}
    var refresh by remember {mutableIntStateOf(0)}
    var loading by remember {mutableStateOf(false)}
    var message by remember {mutableStateOf<String?>(null)}
    val context=LocalContext.current
    val app=context.applicationContext
    val remote=remember(app){CruiseDiscovery(File(app.cacheDir,"bybus-discovery"),{
        app.assets.open("automation/cruise-posts.json").bufferedReader().use{it.readText()}
    })}
    val query=remember(search,system,order,page){CruiseQuery(search,system,order,page)}
    var result by remember(query){mutableStateOf<CruisePage?>(null)}
    val rows=result?.posts.orEmpty()
    val hasNext=result?.hasNext==true
    var details by remember(query){mutableStateOf<CruisePost?>(null)}
    val tutorial=com.example.limbuszhcn.guideStep("discover")
    LaunchedEffect(inFront,tab,query,refresh) {
        if(tab!="发现队伍")return@LaunchedEffect
        if(!inFront) {
            if(tutorial>=0)result=withContext(Dispatchers.IO){runCatching{remote.offline(query)}.getOrNull()}
            return@LaunchedEffect
        }
        loading=true
        message=null
        try {
            val cache=withContext(Dispatchers.IO){remote.cached(query)}
            if(cache!=null)result=cache
            if(refresh==0 && cache?.fresh()==true)return@LaunchedEffect
            if(result==null && page==1) result=withContext(Dispatchers.IO){remote.offline(query)}
            if(query.search.isNotBlank())delay(300)
            result=withContext(Dispatchers.IO){remote.load(query)}
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:Exception){
            val reason=if(e.message=="主站维护中")"主站维护中" else "暂时无法同步"
            message=when{
                result?.bundled==true->"$reason，显示随版本保存的方案"
                result!=null->"$reason，显示上次同步的配置"
                else->"$reason，请稍后重试"
            }
        }finally{loading=false}
    }
    details?.let{post->
        com.example.limbuszhcn.BybusDialog(guide="discover", onDismissRequest={details=null},title={Text(post.title)},
            text={Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text(listOf(post.author,post.system,post.floor).filter{it.isNotBlank()}.joinToString(" · "),color=C.Accent)
                if(post.portraits.isNotEmpty())CruiseRosterStrip(post.portraits)
                Text(post.description.ifBlank{"作者未填写说明"})
            }},confirmButton={TextButton({details=null;onImport(post)},enabled=canImport){Text("一键导入",Modifier.guideTarget("一键导入"))}},
            dismissButton={TextButton({details=null}){Text("取消")}})
    }
    val profiles=library.source
    val teams=library.teams
    val portraits=library.portraits
    val visibleTeams=remember(teams,search){if(teams.size<=3||search.isBlank())teams else teams.filter{CruiseTeamLabels.matches(it,search)}}
    val state=rememberLazyGridState()
    var firstView by remember { mutableStateOf(true) }
    var editingSearch by remember { mutableStateOf(false) }
    val focus=LocalFocusManager.current
    LaunchedEffect(inFront) { if(!inFront && editingSearch)focus.clearFocus() }
    LaunchedEffect(tutorial,rows.isEmpty()) {
        if(tutorial>=0 && tab=="发现队伍"){
            val offset=if(tutorial==2 && rows.isNotEmpty())4+(if(loading)1 else 0)+(if(message!=null)1 else 0) else 0
            state.scrollToItem(offset)
        }
    }
    LaunchedEffect(tab,system,search,order,page) {
        // Keep the active editor attached during IME resize/filtering. It may
        // sit below a full-screen header, so scrolling to zero can evict it.
        if(!firstView && !editingSearch)state.scrollToItem(0)
        firstView=false
    }
    LazyVerticalGrid(columns=GridCells.Fixed(if(wide)2 else 1),modifier=Modifier.fillMaxSize(),state=state,
        contentPadding=PaddingValues(inset,12.dp,inset,24.dp),verticalArrangement=Arrangement.spacedBy(12.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        if(tab=="我的队伍")item("library-actions",contentType="library-actions",span={GridItemSpan(maxLineSpan)}) {
            CruiseLibraryActions(onCreate,editable,canImport,profiles.any{it.kind!=AalcImportKind.ThemeWeights},
                if(teams.isEmpty())onGameSync else onGameRefresh,{onCode(false)},onFile,{onCode(true)},onClear,onBackup,reorder?.let{fn->{fn(null)}})
        }
        if(tab=="我的队伍" && teams.isEmpty())item("team-empty",contentType="team-empty",span={GridItemSpan(maxLineSpan)}){
            Text("从游戏同步，或新建第一支队伍。",style=MaterialTheme.typography.bodyLarge,color=C.Muted,modifier=Modifier.padding(12.dp))
        }
        if(tab!="我的队伍"||teams.size>3)item("team-search",contentType="team-search",span={GridItemSpan(maxLineSpan)}) {OutlinedTextField(search,{search=it.take(120);page=1},Modifier.fillMaxWidth().onFocusChanged { editingSearch=it.hasFocus }.guideTarget(if(tab=="发现队伍")"搜索配置、作者或人格" else "搜索队伍"),singleLine=true,
            shape=RoundedCornerShape(14.dp),
            textStyle=MaterialTheme.typography.bodyMedium,placeholder={Text(if(tab=="发现队伍")"搜索配置、作者或人格" else "搜索队伍")},
            leadingIcon={CruiseGlyph(CruiseIcon.Search,C.Muted,Modifier.size(20.dp))})}
        if(tab!="我的队伍")item("team-filter",contentType="team-filter",span={GridItemSpan(maxLineSpan)}) {FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            (listOf("全部")+MirrorSystem.entries.filter{it!=MirrorSystem.Any}.map{it.title}).forEach {name->FilterChip(system==name,{system=name;page=1},label={Text(name)})}
        }}
        if(tab=="发现队伍")item("team-order",contentType="team-order",span={GridItemSpan(maxLineSpan)}){SourceTabs(listOf("active","top","new"),order,{when(it){"active"->"推荐";"top"->"最受欢迎";else->"最新发布"}},"配置排序",{order=it;page=1})}
        if(loading)item("team-loading",contentType="team-loading",span={GridItemSpan(maxLineSpan)}){LinearProgressIndicator(Modifier.fillMaxWidth())}
        message?.let {text->item("team-message",contentType="team-message",span={GridItemSpan(maxLineSpan)}){Text(text,style=MaterialTheme.typography.bodyMedium,color=C.Accent)}}
        when(tab) {
            "我的队伍"->{
                val visible=visibleTeams
                items(visible,key={"team:"+it.id},contentType={"team"}) {profile->
                    ProfileCard(profile,profile.id==selected,Modifier,portraits[profile.id]?.activeIds.orEmpty(),
                        reserves=portraits[profile.id]?.reserveIds.orEmpty(),
                        onReorder=reorder?.let{fn->{fn(profile.id)}},
                        onPush=if(CruiseTeamBinding.pending(profile))push?.let{fn->{fn(profile)}} else null,
                        onSelect={if(editable)onSelect(profile)},onDelete={if(editable)onDelete(profile)},
                        onEdit={onEdit(profile)},onExport={onExport(profile)},editable=editable,onRemark={onRemark(profile)})
                }
                if(teams.isNotEmpty()&&visible.isEmpty())item{Text("没有匹配的队伍",color=C.Muted)}
                if(profiles.any{it.kind==AalcImportKind.ThemeWeights})item("weights-label",contentType="weights-label",span={GridItemSpan(maxLineSpan)}){Text("主题权重",style=MaterialTheme.typography.titleSmall)}
                items(profiles.filter{it.kind==AalcImportKind.ThemeWeights},key={"weight:"+it.id},contentType={"weight"}) {profile->
                    ProfileCard(profile,false,Modifier,onSelect={if(editable)onSelect(profile)},
                        onDelete={if(editable)onDelete(profile)},onEdit={},onExport={onExport(profile)},editable=editable)
                }
            }
            "发现队伍"->{
                item("post-actions",contentType="post-actions",span={GridItemSpan(maxLineSpan)}) {Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("巡航配置",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                    com.example.limbuszhcn.GuideButton("discover")
                    TextButton({refresh++},Modifier.guideTarget("刷新配置"),enabled=!loading){Text("刷新")}
                }}
                items(rows,key={"post:"+it.id},contentType={"cruise-post"}) {post->
                    CruisePanel {
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            if(post.featured)CruiseGlyph(CruiseIcon.Compass,C.Accent,Modifier.size(21.dp))
                            Text(post.title,Modifier.weight(1f).rowPress{details=post},style=MaterialTheme.typography.titleMedium)
                        }
                        Text(listOf(post.system,post.floor,post.author).filter{it.isNotBlank()}.joinToString(" · "),
                            style=MaterialTheme.typography.bodySmall,color=C.Muted)
                        if(post.portraits.isNotEmpty())CruiseRosterStrip(post.portraits)
                        if(post.description.isNotBlank())Text(post.description,style=MaterialTheme.typography.bodyMedium,
                            maxLines=3,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        CruiseActionPair({m->Button({onImport(post)},m.then(if(post.id==rows.firstOrNull()?.id)Modifier.guideTarget("一键导入") else Modifier),enabled=canImport){
                            Text(if(importing==post.id)"正在导入…" else "一键导入")
                        }},{m->OutlinedButton({details=post},m){Text("查看详情")}})
                    }
                }
                if(!loading&&rows.isEmpty()&&result!=null)item{Text("没有匹配的配置",color=C.Muted)}
                if(page>1||hasNext)item("post-pages",contentType="post-pages",span={GridItemSpan(maxLineSpan)}){
                    CruiseActionPair({m->OutlinedButton({page--},m,enabled=!loading&&page>1){Text("上一页")}},
                        {m->OutlinedButton({page++},m,enabled=!loading&&hasNext){Text("下一页")}})
                }
            }
        }
    }
}
