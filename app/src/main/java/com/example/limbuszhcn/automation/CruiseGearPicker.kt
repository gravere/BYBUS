package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.rowPress
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun CruiseGearPicker(initial:FormationMember,catalogue:GearCatalogue,
    dismiss:()->Unit,save:(FormationMember)->Unit) {
    var choice by remember(initial){mutableStateOf(initial)}
    var equipment by rememberSaveable { mutableStateOf(false) }
    var rank by rememberSaveable { mutableIntStateOf(0) }
    var search by remember {mutableStateOf("")}
    val sinner=initial.sinner
    val candidates=remember(catalogue,sinner,equipment,rank) {
        if(equipment)catalogue.ranks.keys.filter {it/100==200+sinner && catalogue.ranks[it]==rank}.sorted()
        else catalogue.identities.keys.filter {it/100==100+sinner && it%100 in 1..99}.sorted()
    }
    val owned=if(equipment)catalogue.ownedEgos else catalogue.ownedIds
    val equipped=if(equipment)choice.egos[rank] else choice.identity
    val filtered=remember(candidates,search,owned,catalogue,equipment){candidates.filter {id->
        (if(equipment)catalogue.ego(id) else catalogue.title(id)).contains(search.trim(),true) || id.toString().contains(search.trim())
    }.sortedBy { if(owned?.contains(it)==false)1 else 0 }}
    fun select(id:Int) {
        choice=if(!equipment)choice.copy(identity=id)
        else choice.copy(egos=choice.egos.toMutableList().apply {set(rank,id)})
    }
    CruiseFullScreenDialog(dismiss) {
        Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
                val compact=maxHeight<540.dp || LocalDensity.current.fontScale>1.4f
                Column(Modifier.widthIn(max=660.dp).fillMaxSize().padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    CruiseHeader(CruiseSinners.names[sinner-1],dismiss,"gear"){
                        TextButton({save(choice)},Modifier.guideTarget("完成")){Text("完成")}
                    }
                    DeckTabs(listOf("人格","E.G.O"),if(equipment)1 else 0) { equipment=it==1;search="" }
                    if(equipment) {
                        BoxWithConstraints(Modifier.fillMaxWidth()){
                            val cell=maxOf(54.dp*LocalDensity.current.fontScale,(maxWidth-24.dp)/5)
                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                CruiseLoadouts.levels.forEachIndexed {i,name->
                                    val equippedId=choice.egos.getOrNull(i)?:0
                                    val title=catalogue.ego(equippedId)
                                    val selected=rank==i
                                    Surface(modifier=Modifier.width(cell).semantics{contentDescription="$name · $title"},
                                        color=if(selected)C.AccentSoft else C.Panel,shape=RoundedCornerShape(13.dp),
                                        border=if(selected)BorderStroke(1.dp,C.Accent)else null) {
                                        Column(Modifier.rowPress{rank=i;search=""}.padding(vertical=7.dp),
                                            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                            if(!compact)EgoPortrait(equippedId,title,Modifier.size(42.dp))
                                            Text(name,style=MaterialTheme.typography.titleSmall,maxLines=1,
                                                color=if(selected)C.Accent else C.Ink,fontWeight=FontWeight.Medium)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if(!compact && !equipment) {
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            TeamPortrait(choice.identity,Modifier.size(52.dp),trainingOverlay=false,detail=true)
                            Column(Modifier.weight(1f)){
                                Text(catalogue.title(choice.identity),style=MaterialTheme.typography.titleMedium)
                                LocalTeamPortraits.current.training[choice.identity]?.let {
                                    Text("Lv. ${it.level} · 同步 ${it.stage}",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                                }
                            }
                            choice.egos.filter{it>0}.take(2).forEach { id->
                                EgoPortrait(id,catalogue.ego(id),Modifier.size(36.dp))
                            }
                        }
                    }
                    if(!equipment)OutlinedTextField(search,{search=it.take(60)},Modifier.fillMaxWidth(),singleLine=true,
                        placeholder={Text("搜索人格")},shape=RoundedCornerShape(16.dp),
                        leadingIcon={CruiseGlyph(CruiseIcon.Search,C.Muted,Modifier.size(20.dp))})
                    if(owned==null)Text("持有记录未同步，进游戏时核对。",color=C.Muted,style=MaterialTheme.typography.bodyMedium)
                    key(equipment,rank) {
                        LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp),
                            contentPadding=PaddingValues(bottom=20.dp)) {
                            if(equipment && rank>0)item {
                                Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
                                    Text(catalogue.ego(equipped),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                                    if(equipped>0)TextButton({select(0)}){Text("卸下")}
                                }
                            }
                            if(filtered.isEmpty())item { Text(if(equipment)"当前档位暂无 E.G.O" else "没有匹配的人格",Modifier.padding(16.dp),color=C.Muted) }
                            items(filtered,key={it}) {id->
                                val selected=id==equipped
                                val usable=owned?.contains(id)!=false
                                Surface(onClick={select(id)},enabled=usable,
                                    modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp),
                                    color=if(selected)C.AccentSoft else C.Panel,contentColor=C.Ink,
                                    border=if(selected)BorderStroke(1.dp,C.Accent)else null) {
                                    Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically,
                                        horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                        if(!equipment)TeamPortrait(id,Modifier.size(58.dp),trainingOverlay=false,detail=true)
                                        else EgoPortrait(id,catalogue.ego(id),Modifier.size(58.dp),usable)
                                        Text(if(equipment)catalogue.ego(id) else catalogue.title(id),Modifier.weight(1f),
                                            style=MaterialTheme.typography.titleMedium,color=if(usable)C.Ink else C.Muted)
                                        if(selected)CruiseGlyph(CruiseIcon.Check,C.Accent,Modifier.size(20.dp))
                                        else if(!usable)Text("未持有",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
