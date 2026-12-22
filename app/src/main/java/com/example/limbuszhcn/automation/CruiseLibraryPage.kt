package com.example.limbuszhcn.automation

import com.example.limbuszhcn.ui.theme.rowPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign

/** Labels stay fixed; only the selection follows the content swipe. */
@Composable internal fun CruiseLibraryTabs(position:()->Float,onTab:(Int)->Unit) {
    val selectedIndex by remember(position){derivedStateOf{if(position()<.5f)0 else 1}}
    val selectionColor=C.AccentSoft
    Box(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp)
        .clip(RoundedCornerShape(16.dp)).background(C.Panel)) {
        Canvas(Modifier.matchParentSize()) {
            val inset=4.dp.toPx();val cell=(size.width-inset*2)/2
            drawRoundRect(selectionColor,Offset(inset+cell*position().coerceIn(0f,1f),inset),
                Size(cell,size.height-inset*2),CornerRadius(12.dp.toPx()))
        }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(4.dp).selectableGroup()) {
            listOf("我的队伍","发现队伍").forEachIndexed {index,title->
                val selected=selectedIndex==index
                Box(Modifier.weight(1f).fillMaxHeight().heightIn(min=48.dp)
                    .clip(RoundedCornerShape(12.dp)).selectable(selected,role=Role.Tab,onClick={onTab(index)})
                    .padding(horizontal=8.dp,vertical=12.dp),contentAlignment=Alignment.Center) {
                    Text(title,style=MaterialTheme.typography.titleSmall,color=if(selected)C.Accent else C.Muted,textAlign=TextAlign.Center)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun CruiseLibraryPage(profiles:List<AutomationProfile>,selected:String?,editable:Boolean,wide:Boolean,
    selectedTab:Int,
    onSelect:(AutomationProfile)->Unit,onDelete:(AutomationProfile)->Unit,canImport:Boolean,importing:String?,onImport:(CruisePost)->Unit,
    onFile:()->Unit,onCode:(Boolean)->Unit,onExport:(AutomationProfile)->Unit,onEdit:(AutomationProfile)->Unit,onGameSync:()->Unit,onGameRefresh:()->Unit,onClear:()->Unit,onRemark:(AutomationProfile)->Unit,onBackup:()->Unit={}) {

    LibraryTab(listOf("我的队伍","发现队伍")[selectedTab],profiles,selected,editable,wide,onSelect,onDelete,canImport,importing,onImport,onFile,onCode,onExport,onEdit,onGameSync,onGameRefresh,onClear,onRemark,onBackup)
}
@OptIn(ExperimentalLayoutApi::class,ExperimentalFoundationApi::class)
@Composable private fun LibraryTab(tab:String,profiles:List<AutomationProfile>,selected:String?,editable:Boolean,wide:Boolean,
    onSelect:(AutomationProfile)->Unit,onDelete:(AutomationProfile)->Unit,canImport:Boolean,importing:String?,onImport:(CruisePost)->Unit,
    onFile:()->Unit,onCode:(Boolean)->Unit,onExport:(AutomationProfile)->Unit,onEdit:(AutomationProfile)->Unit,onGameSync:()->Unit,onGameRefresh:()->Unit,onClear:()->Unit,onRemark:(AutomationProfile)->Unit,onBackup:()->Unit={}) {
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
    LaunchedEffect(tab,query,refresh) {
        if(tab!="发现队伍")return@LaunchedEffect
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
        com.example.limbuszhcn.BybusDialog(onDismissRequest={details=null},title={Text(post.title)},
            text={Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text(listOf(post.author,post.system,post.floor).filter{it.isNotBlank()}.joinToString(" · "),color=C.Accent)
                if(post.portraits.isNotEmpty())CruiseRosterStrip(post.portraits)
                Text(post.description.ifBlank{"作者未填写说明"})
                Text("保存到「我的队伍」，不会自动开始巡航。",color=C.Muted,style=MaterialTheme.typography.bodySmall)
            }},confirmButton={TextButton({details=null;onImport(post)},enabled=canImport){Text("一键导入")}},
            dismissButton={TextButton({details=null}){Text("取消")}})
    }
    val teams=remember(profiles){profiles.filter(CruiseTeamBinding::real)}
    // Resolve each formation once per library snapshot, not on every re-entry into the viewport.
    val portraits=remember(teams) { teams.associate { p -> p.id to profileRoster(p) } }
    if(tab=="我的队伍") LaunchedEffect(portraits) {
        val app=context.applicationContext
        withContext(Dispatchers.IO) {
            // Only warm local files. Never start a network request for an off-screen card.
            for(id in portraits.values.flatMap{it.activeIds}.distinct().take(96)) {
                kotlinx.coroutines.yield()
                if(TeamArtwork.thumbnail(id)==null)TeamArtwork.loadThumbnail(app,id,localOnly=true)
            }
        }
    }
    val visibleTeams=remember(teams,search){if(teams.size<=3||search.isBlank())teams else teams.filter{CruiseTeamLabels.matches(it,search)}}
    val state=rememberLazyStaggeredGridState()
    LaunchedEffect(tab,system,search,order,page) {state.scrollToItem(0)}
    LazyVerticalStaggeredGrid(columns=if(wide)StaggeredGridCells.Adaptive(340.dp*maxOf(1f,LocalDensity.current.fontScale)) else StaggeredGridCells.Fixed(1),modifier=Modifier.fillMaxSize(),state=state,
        contentPadding=PaddingValues(16.dp,8.dp,16.dp,24.dp),verticalItemSpacing=12.dp,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        if(tab=="我的队伍")item(span=StaggeredGridItemSpan.FullLine) {
            CruiseLibraryActions(teams.isEmpty(),teams.size,editable,canImport,profiles.any{it.kind!=AalcImportKind.ThemeWeights},
                if(teams.isEmpty())onGameSync else onGameRefresh,{onCode(false)},onFile,{onCode(true)},onClear,onBackup)
        }
        if(tab!="我的队伍"||teams.size>3)item(span=StaggeredGridItemSpan.FullLine) {OutlinedTextField(search,{search=it.take(120);page=1},Modifier.fillMaxWidth(),singleLine=true,
            shape=androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
            textStyle=MaterialTheme.typography.bodyMedium,placeholder={Text(if(tab=="发现队伍")"搜索配置、作者或人格" else "搜索队伍")},
            leadingIcon={CruiseGlyph(CruiseIcon.Search,C.Muted,Modifier.size(20.dp))})}
        if(tab!="我的队伍")item(span=StaggeredGridItemSpan.FullLine) {FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            (listOf("全部")+MirrorSystem.entries.filter{it!=MirrorSystem.Any}.map{it.title}).forEach {name->FilterChip(system==name,{system=name;page=1},label={Text(name)})}
        }}
        if(tab=="发现队伍")item(span=StaggeredGridItemSpan.FullLine){SourceTabs(listOf("active","top","new"),order,{when(it){"active"->"推荐";"top"->"最受欢迎";else->"最新发布"}},"配置排序",{order=it;page=1})}
        if(loading)item(span=StaggeredGridItemSpan.FullLine){LinearProgressIndicator(Modifier.fillMaxWidth())}
        message?.let {text->item(span=StaggeredGridItemSpan.FullLine){Text(text,style=MaterialTheme.typography.bodyMedium,color=C.Accent)}}
        when(tab) {
            "我的队伍"->{
                val visible=visibleTeams
                items(visible,key={it.id},contentType={"team"}) {profile->
                    ProfileCard(profile,profile.id==selected,Modifier,portraits[profile.id]?.activeIds.orEmpty(),
                        reserves=portraits[profile.id]?.reserveIds.orEmpty(),
                        onSelect={if(editable)onSelect(profile)},onDelete={if(editable)onDelete(profile)},
                        onEdit={onEdit(profile)},onExport={onExport(profile)},editable=editable,onRemark={onRemark(profile)})
                }
                if(teams.isNotEmpty()&&visible.isEmpty())item{Text("没有匹配的队伍",color=C.Muted)}
                if(profiles.any{it.kind==AalcImportKind.ThemeWeights})item(span=StaggeredGridItemSpan.FullLine){Text("主题权重",style=MaterialTheme.typography.titleSmall)}
                items(profiles.filter{it.kind==AalcImportKind.ThemeWeights},key={it.id}) {profile->
                    ProfileCard(profile,false,Modifier,onSelect={if(editable)onSelect(profile)},
                        onDelete={if(editable)onDelete(profile)},onEdit={},onExport={onExport(profile)},editable=editable)
                }
            }
            "发现队伍"->{
                item(span=StaggeredGridItemSpan.FullLine) {Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("bybus.org · 巡航配置",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                    TextButton({refresh++},enabled=!loading){Text("刷新")}
                }}
                items(rows,key={it.id},contentType={"cruise-post"}) {post->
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
                        CruiseActionPair({m->Button({onImport(post)},m,enabled=canImport){
                            Text(if(importing==post.id)"正在导入…" else "一键导入")
                        }},{m->OutlinedButton({details=post},m){Text("查看详情")}})
                    }
                }
                if(!loading&&rows.isEmpty()&&result!=null)item{Text("没有匹配的配置",color=C.Muted)}
                if(page>1||hasNext)item(span=StaggeredGridItemSpan.FullLine){
                    CruiseActionPair({m->OutlinedButton({page--},m,enabled=!loading&&page>1){Text("上一页")}},
                        {m->OutlinedButton({page++},m,enabled=!loading&&hasNext){Text("下一页")}})
                }
            }
        }
    }
}
