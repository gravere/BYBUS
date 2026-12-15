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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import android.content.Intent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
    onSelect:(AutomationProfile)->Unit,onDelete:(AutomationProfile)->Unit,onImport:(AalcImportResult)->Unit,
    onFile:()->Unit,onCode:(Boolean)->Unit,onExport:(AutomationProfile)->Unit,onEdit:(AutomationProfile)->Unit,onGameSync:()->Unit,onGameRefresh:()->Unit,onClear:()->Unit,onRemark:(AutomationProfile)->Unit) {

    LibraryTab(listOf("我的队伍","发现队伍")[selectedTab],profiles,selected,editable,wide,onSelect,onDelete,onImport,onFile,onCode,onExport,onEdit,onGameSync,onGameRefresh,onClear,onRemark)
}
@OptIn(ExperimentalLayoutApi::class,ExperimentalFoundationApi::class)
@Composable private fun LibraryTab(tab:String,profiles:List<AutomationProfile>,selected:String?,editable:Boolean,wide:Boolean,
    onSelect:(AutomationProfile)->Unit,onDelete:(AutomationProfile)->Unit,onImport:(AalcImportResult)->Unit,
    onFile:()->Unit,onCode:(Boolean)->Unit,onExport:(AutomationProfile)->Unit,onEdit:(AutomationProfile)->Unit,onGameSync:()->Unit,onGameRefresh:()->Unit,onClear:()->Unit,onRemark:(AutomationProfile)->Unit) {
    var search by rememberSaveable {mutableStateOf("")}
    var system by rememberSaveable {mutableStateOf("全部")}
    var page by rememberSaveable {mutableIntStateOf(1)}
    var order by rememberSaveable {mutableStateOf("active")}
    var refresh by remember {mutableIntStateOf(0)}
    var loading by remember {mutableStateOf(false)}
    var message by remember {mutableStateOf<String?>(null)}
    val context=LocalContext.current
    val catalog=remember {NativeTeamCatalog(File(context.cacheDir,"cruise-community"))}
    val remote=remember {PublicTeamSearch(File(context.cacheDir,"cruise-community"))}
    val keyword=when(system){"烧伤"->1;"流血"->2;"震颤"->3;"破裂"->4;"沉沦"->5;"呼吸"->6;"充能"->7;"斩击"->15;"突刺"->16;"打击"->17;else->null}
    val query=remember(search,keyword,order,page){CommunityQuery(search,keyword,order,page)}
    var result by remember(query){mutableStateOf(remote.peek(query))}
    val rows=result?.teams.orEmpty()
    val hasNext=result?.hasNext==true
    var handledRefresh by remember {mutableIntStateOf(0)}
    var importing by remember(query){mutableStateOf<CommunityTeam?>(null)}
    var failed by remember(query){mutableStateOf<Pair<String,String>?>(null)}
    val deliver by rememberUpdatedState(onImport)
    LaunchedEffect(importing,editable) {
        val team=importing?:return@LaunchedEffect
        if(!editable){importing=null;return@LaunchedEffect}
        try {
            val result=withContext(Dispatchers.IO){catalog.import(team)}
            deliver(result)
        } catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:Exception){
            val hint=when(e) {
                is java.io.IOException->"队伍详情加载失败，请检查网络后重试"
                is IllegalArgumentException,is IllegalStateException->e.message?.takeIf{it.any{c->c in '\u4e00'..'\u9fff'}}
                else->null
            }
            failed=team.id to (hint?:"队伍数据暂时无法识别，请刷新后重试")
        } finally {importing=null}
    }
    fun details(url:String){context.startActivity(Intent(context,CommunityTeamsActivity::class.java).putExtra("url",url))}
    LaunchedEffect(tab,query,refresh) {
        if(tab=="发现队伍") {
            val forceRefresh=refresh!=handledRefresh
            handledRefresh=refresh
            message=null
            try {
                if(result==null)result=withContext(Dispatchers.IO){remote.cached(query)}
                if(!forceRefresh&&result?.fresh()==true)return@LaunchedEffect
                loading=true
                if(!forceRefresh&&query.text.isNotBlank())delay(300)
                result=withContext(Dispatchers.IO){remote.load(query,forceRefresh)}
                if(result?.stale==true)message="暂时无法刷新，显示已缓存队伍"
            }catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){message=e.message?.takeIf{it.any{c->c in '\u4e00'..'\u9fff'}}?:"社区暂时无法读取，请稍后刷新"}
            finally{loading=false}
        }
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
    LaunchedEffect(tab,system,search,page) {state.scrollToItem(0)}
    LazyVerticalStaggeredGrid(columns=if(wide)StaggeredGridCells.Adaptive(340.dp*maxOf(1f,LocalDensity.current.fontScale)) else StaggeredGridCells.Fixed(1),modifier=Modifier.fillMaxSize(),state=state,
        contentPadding=PaddingValues(16.dp,8.dp,16.dp,24.dp),verticalItemSpacing=12.dp,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        if(tab=="我的队伍")item(span=StaggeredGridItemSpan.FullLine) {
            CruiseLibraryActions(teams.isEmpty(),teams.size,editable,profiles.any{it.kind!=AalcImportKind.ThemeWeights},
                if(teams.isEmpty())onGameSync else onGameRefresh,{onCode(false)},onFile,{onCode(true)},onClear)
        }
        if(tab=="我的队伍")item(key="speed-teams",span=StaggeredGridItemSpan.FullLine) {
            MirrorGuideTeams(editable,onImport)
        }
        if(tab!="我的队伍"||teams.size>3)item(span=StaggeredGridItemSpan.FullLine) {OutlinedTextField(search,{search=it.take(120);page=1},Modifier.fillMaxWidth(),singleLine=true,
            shape=androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
            textStyle=MaterialTheme.typography.bodyMedium,placeholder={Text(if(tab=="发现队伍")"搜索社区全部队伍" else "搜索队伍")},
            leadingIcon={CruiseGlyph(CruiseIcon.Search,C.Muted,Modifier.size(20.dp))})}
        if(tab!="我的队伍")item(span=StaggeredGridItemSpan.FullLine) {FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            (listOf("全部")+MirrorSystem.entries.filter{it!=MirrorSystem.Any}.map{it.title}).forEach {name->FilterChip(system==name,{system=name;page=1},label={Text(name)})}
        }}
        if(tab=="发现队伍")item(span=StaggeredGridItemSpan.FullLine){SourceTabs(listOf("active","top","new"),order,{when(it){"active"->"近期热门";"top"->"累计热门";else->"最新发布"}},"社区排序",{order=it;page=1})}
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
                    Text("第 $page 页 · ${rows.size} 支队伍",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
                    TextButton({refresh++},enabled=!loading){Text("刷新")}
                }}
                val visible=rows
                items(visible,key={it.id},contentType={"community"}) {team->
                        CruisePanel(Modifier) {
                            CommunityTeamArt(team)
                            Text(team.title,Modifier.fillMaxWidth().rowPress{details(team.source)},style=MaterialTheme.typography.titleSmall)
                            Text("${team.author} · ${team.likes} 赞 · ${team.comments} 条讨论",style=MaterialTheme.typography.bodySmall,color=C.Muted)
                            val reading=importing?.id==team.id
                            val error=failed?.takeIf{it.first==team.id}?.second
                            if(error!=null)Text(error,style=MaterialTheme.typography.bodyMedium,color=C.Error)
                            CruiseActionPair({m->FilledTonalButton({
                                if(editable && importing==null){failed=null;importing=team}
                            },m,enabled=editable&&importing==null&&team.importable){
                                Text(when {
                                    !team.importable->"暂无可用人格"
                                    !editable->"暂不可导入"
                                    reading->"正在读取…"
                                    error!=null->"重试导入"
                                    else->"导入并选用"
                                })
                            }},
                                {m->TextButton({details(team.source)},m){Text("查看详情")}})
                        }
                }
                if(!loading&&visible.isEmpty())item{Text("没有匹配的队伍",color=C.Muted)}
                item(span=StaggeredGridItemSpan.FullLine){CruiseActionPair({m->OutlinedButton({page--},m,enabled=!loading&&page>1){Text("上一页")}},
                    {m->OutlinedButton({page++},m,enabled=!loading&&hasNext){Text("下一页")}})}
                item(span=StaggeredGridItemSpan.FullLine){TextButton({details(TeamDiscovery.builds(search,"",TeamDiscovery.Order.entries.first{it.parameter==order}))},Modifier.fillMaxWidth()){Text("在应用内浏览社区")}}
            }

        }
    }
}

@Composable private fun CommunityTeamArt(team:CommunityTeam) {
    var expanded by rememberSaveable(team.id){mutableStateOf(false)}
    val active=team.activeIdentities
    val equipped=team.identities.filter{it>0}
    val primary=active.ifEmpty{equipped.take(6)}
    val remaining=if(active.isNotEmpty())team.reserveIdentities else equipped.drop(6)
    if(primary.isEmpty()) {
        Text("作者尚未填写人格",Modifier.padding(vertical=12.dp),style=MaterialTheme.typography.bodyMedium,color=C.Muted)
        return
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(if(active.isNotEmpty())"出战 ${active.size} 人" else "已配置 ${equipped.size} 人",Modifier.weight(1f),
            style=MaterialTheme.typography.labelLarge,color=C.Muted)
        if(remaining.isNotEmpty())TextButton({expanded=!expanded}){
            Text(if(expanded)"收起" else if(active.isNotEmpty())"后备 ${remaining.size} 人" else "查看全部")
        }
    }
    CruiseRosterStrip(primary)
    androidx.compose.animation.AnimatedVisibility(expanded&&remaining.isNotEmpty()) {
        CruiseRosterStrip(remaining)
    }
}
