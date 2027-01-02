@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class,androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.example.limbuszhcn.automation

import com.example.limbuszhcn.LocalGuideReview

import com.example.limbuszhcn.guideTarget

import com.example.limbuszhcn.ui.theme.rowPress

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable internal fun CruiseEgoOptions(value:CruiseBattleOptions,members:List<FormationMember>,onChange:(CruiseBattleOptions)->Unit) {
    var show by remember{mutableStateOf(false)}
    OutlinedButton({show=true},Modifier.fillMaxWidth()) {
        Text("指定 E.G.O",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
        Text(if(value.egoRules.isEmpty())"未设置" else "${value.egoRules.size} 条规则")
    }
    if(show)CruiseEgoEditor(value,members,{show=false},onChange)
}

/** Local translation names only: opening an editor neither launches the game nor downloads a pack. */
internal object CruiseEgoNames {
    fun load(context:android.content.Context):Map<Int,String> = runCatching {
        val cache=context.filesDir.toPath().resolve("translation-cache")
        val repo=com.example.limbuszhcn.update.TranslationRepository(cache)
        val version=repo.cachedVersions().firstOrNull()?:return@runCatching emptyMap<Int,String>()
        val root=cache.resolve("patch-cache/$version").toRealPath();val names=mutableMapOf<Int,String>()
        repo.cachedManifest(version).entries.filter{Regex("^(?:(?:EN|JP|KR)_)?Egos[^/]*\\.json$",RegexOption.IGNORE_CASE).matches(it.targetPath.substringAfterLast('/'))}.take(48).forEach{entry->
            runCatching {
                val path=root.resolve(entry.cachePath).toRealPath();require(path.startsWith(root)&&java.nio.file.Files.size(path)<=2*1024*1024)
                val rows=JSONObject(String(java.nio.file.Files.readAllBytes(path),Charsets.UTF_8)).optJSONArray("dataList")?:return@runCatching
                require(rows.length()<=2000)
                for(i in 0 until rows.length()) {
                    val row=rows.getJSONObject(i);val id=row.optInt("id");val name=row.optString("name").replace(Regex("<[^>]*>"),"").trim()
                    if(id in 20000..29999&&name.length in 1..120)names[id]=name
                }
            }
        };names
    }.getOrDefault(emptyMap())
}

@Composable internal fun CruiseEgoEditor(initial:CruiseBattleOptions,members:List<FormationMember>,onDismiss:()->Unit,onChange:(CruiseBattleOptions)->Unit) {
    val context=LocalContext.current
    var rules by remember{mutableStateOf(initial.egoRules)}
    val review=LocalGuideReview.current?.topic=="ego"
    var edited by remember { mutableStateOf(if(review)
        members.firstOrNull{it.identity>0 && it.egos.any{e->e>0}}?.let{m->
            CruiseEgoRule(m.identity,m.egos.first{it>0})
        } else null) }
    var editIndex by remember{mutableIntStateOf(-1)}
    var packs by remember{mutableStateOf(false)}
    var names by remember{mutableStateOf<Map<Int,String>>(emptyMap())}
    LaunchedEffect(Unit){names=withContext(Dispatchers.IO){CruiseEgoNames.load(context)}}
    val available=members.filter{it.identity>0&&it.egos.any{e->e>0}}
    fun start(){available.firstOrNull()?.let{editIndex=-1;edited=CruiseEgoRule(it.identity,it.egos.first{e->e>0})}}
    CruiseFullScreenDialog(onDismiss) {
        Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
            Box(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
                Column(Modifier.widthIn(max=1040.dp).fillMaxSize()) {
                    Box(Modifier.padding(horizontal=20.dp)){CruiseHeader(if(edited==null)"指定 E.G.O" else "E.G.O 规则",{if(edited!=null)edited=null else onDismiss()}){
                        TextButton({val rule=edited;if(rule==null){onChange(initial.copy(egoRules=rules));onDismiss()}
                            else {rules=if(editIndex<0)rules+rule else rules.toMutableList().apply{set(editIndex,rule)};edited=null}},Modifier.guideTarget(if(edited==null)"完成" else "保存")){Text(if(edited==null)"完成" else "保存")}
                    }}
                    val list=androidx.compose.foundation.lazy.rememberLazyListState()
                    val step=com.example.limbuszhcn.guideStep("ego")
                    LaunchedEffect(step,edited!=null){
                        if(step>=0){
                            val i=if(edited!=null) {if(step==0)0 else 2}
                                else list.layoutInfo.totalItemsCount-1
                            list.scrollToItem(i.coerceAtLeast(0))
                        }
                    }
                    LazyColumn(Modifier.weight(1f),state=list,contentPadding=PaddingValues(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                        val rule=edited
                        if(rule==null) {
                            if(rules.isEmpty())item{CruisePanel{Text("按卡包与回合使用指定 E.G.O",style=MaterialTheme.typography.titleMedium)
                                Text("条件不满足时保留普通技能。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)}}
                            items(rules.withIndex().toList(),key={it.index}){(i,r)->CruisePanel {
                                Row(Modifier.fillMaxWidth().rowPress(panelRow=true){editIndex=i;edited=r},
                                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                    Box(Modifier.size(64.dp)) {
                                        TeamPortrait(r.identity,Modifier.size(54.dp),trainingOverlay=false)
                                        EgoPortrait(r.ego,names[r.ego]?:"E.G.O",Modifier.size(34.dp).align(Alignment.BottomEnd))
                                    }
                                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                                        Text(names[r.ego]?:"E.G.O #${r.ego}",Modifier.basicMarquee(),maxLines=1,style=MaterialTheme.typography.titleSmall)
                                        Text("${if(r.themes.isEmpty())"全部卡包" else "${r.themes.size} 个卡包"} · 第 ${r.fromTurn}–${r.toTurn} 回合",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                                    }
                                    IconButton({rules=rules.filterIndexed{n,_->n!=i}}){CruiseGlyph(CruiseIcon.Trash,C.Muted)}
                                }
                            }}
                            item{FilledTonalButton(::start,Modifier.fillMaxWidth().guideTarget("添加规则"),enabled=available.isNotEmpty()&&rules.size<24){Text(if(available.isEmpty())"请先同步或导入完整编队" else "添加规则")}}
                        } else {
                            item{CruisePanel {
                                Text("参战人格",Modifier.guideTarget("参战人格"),style=MaterialTheme.typography.titleSmall)
                                LazyRow(horizontalArrangement=Arrangement.spacedBy(10.dp)) {items(available,key={it.identity}){m->
                                    Surface(shape=RoundedCornerShape(16.dp),border=BorderStroke(2.dp,if(m.identity==rule.identity)C.Accent else C.Line)) {
                                        Column(Modifier.width(96.dp).rowPress{edited=rule.copy(identity=m.identity,ego=m.egos.first{it>0})}.padding(6.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                                            TeamPortrait(m.identity,Modifier.fillMaxWidth().height(86.dp))
                                            Text(CruiseSinners.names[m.sinner-1],Modifier.padding(top=6.dp),style=MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }}
                                Text("已装备的 E.G.O",Modifier.guideTarget("已装备的 E.G.O"),style=MaterialTheme.typography.titleSmall)
                                val member=available.firstOrNull{it.identity==rule.identity}
                                member?.egos?.forEachIndexed{tier,id->if(id>0) {
                                    FilterChip(rule.ego==id,{edited=rule.copy(ego=id)},modifier=Modifier.fillMaxWidth(),label={
                                        Row(Modifier.fillMaxWidth().padding(vertical=6.dp),horizontalArrangement=Arrangement.spacedBy(10.dp),
                                            verticalAlignment=Alignment.CenterVertically) {
                                            EgoPortrait(id,names[id]?:"E.G.O",Modifier.size(44.dp))
                                            Text(CruiseLoadouts.levels[tier],color=C.Accent,style=MaterialTheme.typography.titleSmall)
                                            Text(names[id]?:"E.G.O #$id",Modifier.weight(1f).basicMarquee(),maxLines=1)
                                        }
                                    })
                                }}
                            }}
                            item{CruisePanel {
                                OutlinedButton({packs=true},Modifier.fillMaxWidth().guideTarget("生效卡包")){Text("生效卡包",Modifier.weight(1f));Text(if(rule.themes.isEmpty())"全部" else "${rule.themes.size} 个")}
                                ChoiceChips("战斗类型",CruiseEgoEncounter.entries.map{it.title},rule.encounter.ordinal){edited=rule.copy(encounter=CruiseEgoEncounter.entries[it])}
                                CountOption("开始回合",rule.fromTurn,1..99,true){edited=rule.copy(fromTurn=it,toTurn=maxOf(it,rule.toTurn))}
                                CountOption("截止回合",rule.toTurn,rule.fromTurn..99,true){edited=rule.copy(toTurn=it)}
                                CountOption("每场最多使用",rule.maxUses,1..30,true){edited=rule.copy(maxUses=it)}
                            }}
                            item{CruisePanel {
                                ChoiceChips("释放方式",CruiseEgoMode.entries.map{it.title},rule.mode.ordinal){val mode=CruiseEgoMode.entries[it]
                                    edited=rule.copy(mode=mode,soloUnstable=mode==CruiseEgoMode.StableOverclock&&rule.soloUnstable,allowUnstableOverclock=mode==CruiseEgoMode.StableOverclock&&rule.allowUnstableOverclock,
                                        shortage=if(mode==CruiseEgoMode.Awakening&&rule.shortage in listOf(CruiseEgoShortage.Awakening,CruiseEgoShortage.SafeAwakening))CruiseEgoShortage.Skip else rule.shortage)
                                }
                                val overclock=rule.mode==CruiseEgoMode.StableOverclock
                                val options=CruiseEgoShortage.entries.filter{overclock||it==CruiseEgoShortage.Retry||it==CruiseEgoShortage.Skip}
                                ChoiceChips(if(overclock)"超频备用动作" else "资源不足时",options.map{it.title},options.indexOf(rule.shortage).coerceAtLeast(0)){edited=rule.copy(shortage=options[it])}
                                if(rule.shortage==CruiseEgoShortage.SafeAwakening)Text("超频资源不足或被友伤保护拦下时，先检查觉醒。只有资源够、能装备且不会误伤才释放，否则本回合照常选招。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                                if(rule.shortage==CruiseEgoShortage.Retry)Text("只补放因资源不足错过的招式，可超过截止回合，本场有效。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                                ToggleOption("忽略理智阈值",rule.ignoreSanityThreshold,true){edited=rule.copy(ignoreSanityThreshold=it)}
                                if(!rule.ignoreSanityThreshold)NumberOption("使用后理智至少",rule.minSanityAfter,-45..45,true){edited=rule.copy(minSanityAfter=it)}
                                else Text("只跳过 BYBUS 的理智检查，仍遵守游戏的可用条件。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                                ToggleOption("允许有友伤风险的 E.G.O",rule.allowFriendlyFire,true){edited=rule.copy(allowFriendlyFire=it,allowUnstableOverclock=it&&rule.allowUnstableOverclock)}
                                if(overclock) {
                                    ChoiceChips("不稳定超频",if(rule.allowFriendlyFire)listOf("关闭","仅单人","允许多人") else listOf("关闭","仅单人"),
                                        if(rule.soloUnstable)1 else if(rule.allowFriendlyFire&&rule.allowUnstableOverclock)2 else 0){
                                        edited=rule.copy(soloUnstable=it==1,allowUnstableOverclock=it==2&&rule.allowFriendlyFire)
                                    }
                                    Text(if(rule.allowUnstableOverclock&&rule.allowFriendlyFire)"稳定优先。资源不足时可能误伤队友并欠下资源。"
                                        else "稳定优先。仅单人会核对助战和友军，不稳定超频可使资源变为负数。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                                }
                            }}
                        }
                    }
                }
            }
        }
    }
    if(packs&&edited!=null)CruiseEgoThemePicker(edited!!.themes,{packs=false}){edited=edited?.copy(themes=it);packs=false}
}

@Composable internal fun CruiseEgoThemePicker(initial:Set<Int>,onDismiss:()->Unit,onSave:(Set<Int>)->Unit) {
    val context=LocalContext.current;var chosen by remember{mutableStateOf(initial)}
    var themes by remember{mutableStateOf<List<CruiseTheme>>(emptyList())};var query by remember{mutableStateOf("")}
    var error by remember{mutableStateOf<String?>(null)}
    LaunchedEffect(Unit){runCatching{withContext(Dispatchers.IO){CruiseThemeCatalog.load(context)}}.onSuccess{themes=it}.onFailure{error="无法读取卡包目录"}}
    CruiseFullScreenDialog(onDismiss) {Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Box(Modifier.padding(horizontal=20.dp)){CruiseHeader("生效卡包",onDismiss){TextButton({onSave(chosen)},Modifier.guideTarget("完成")){Text("完成")}}}
            LazyVerticalGrid(GridCells.Adaptive(140.dp),Modifier.weight(1f),contentPadding=PaddingValues(20.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                item("ego-search",contentType="ego-search",span={GridItemSpan(maxLineSpan)}){OutlinedTextField(query,{query=it},Modifier.fillMaxWidth().guideTarget("搜索卡包"),singleLine=true,placeholder={Text("搜索卡包")})}
                item("ego-all",contentType="ego-all",span={GridItemSpan(maxLineSpan)}){FilterChip(chosen.isEmpty(),{chosen=emptySet()},modifier=Modifier.guideTarget("全部卡包"),label={Text("全部卡包")})}
                error?.let{item("ego-error",contentType="ego-error",span={GridItemSpan(maxLineSpan)}){Text(it,color=C.Error)}}
                items(themes.filter{query.isBlank()||it.name.contains(query,true)||it.english.contains(query,true)},key={it.id},contentType={"theme"}){theme->
                    val selected=theme.id in chosen
                    Surface(shape=RoundedCornerShape(18.dp),color=if(selected)C.AccentSoft else C.Panel,border=BorderStroke(1.dp,if(selected)C.Accent else C.Line)) {
                        Column(Modifier.then(if(themes.firstOrNull()?.id==theme.id)Modifier.guideTarget("可选卡包")else Modifier).rowPress{chosen=if(selected)chosen-theme.id else chosen+theme.id}.padding(12.dp)) {
                            CruiseThemePicture(theme,Modifier.fillMaxWidth().height(160.dp))
                            Text(theme.name,Modifier.padding(top=8.dp).basicMarquee(),maxLines=1,style=MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }}
}
