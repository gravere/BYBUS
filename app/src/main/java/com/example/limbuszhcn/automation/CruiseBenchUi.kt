package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import com.example.limbuszhcn.ui.theme.rowPress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable internal fun CruiseBenchPanel(team:JSONObject,order:List<Int>,open:()->Unit) {
    val ids=remember(team){CruiseBench.ids(team)}
    val slots=ids.groupBy{it/100-101}
    val active=remember(team,order){CruiseBench.active(CruiseSinners.set(team,order))}
    val conflict=slots.keys.intersect(active)
    CruisePanel {
        SectionTitle(CruiseIcon.Rewards,"星光替补轮换")
        Text("仅在新开镜牢时更换未出战的人格。每位罪人可选多个，优先使用星光加成高的，同分优先休息充分的。",
            color=C.Muted,style=MaterialTheme.typography.bodyMedium)
        if(slots.isNotEmpty())Text(slots.entries.joinToString("   "){(i,list)->CruiseSinners.names[i]+" × "+list.size},
            color=C.Accent,style=MaterialTheme.typography.titleSmall)
        if(conflict.isNotEmpty())Text("已改为参战，请移除替补 · "+conflict.joinToString("、"){CruiseSinners.names[it]},color=C.Error)
        else if(active.size==12)Text("先在上方保留要参战的罪人，未选中的位置可设替补。",color=C.Muted)
        FilledTonalButton(open,Modifier.fillMaxWidth(),enabled=active.size<12||ids.isNotEmpty()) {
            Text(if(ids.isEmpty())"选择替补人格" else "调整替补 · "+slots.size+" 位罪人")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun CruiseBenchPicker(team:JSONObject,order:List<Int>,review:Boolean,
    dismiss:()->Unit,accept:(List<Int>)->Unit) {
    val context=LocalContext.current.applicationContext
    val inventory=LocalCruiseInventory.current
    val owned=LocalTeamPortraits.current.owned
    val original=remember(team){CruiseBench.ids(team)}
    var pool by remember(team){mutableStateOf(original)}
    val active=remember(team,order){CruiseBench.active(CruiseSinners.set(team,order))}
    val unavailable=pool.filter{owned?.contains(it)!=true||CruiseSinners.index(it) in active}
    val slots=(0..11).filter{it !in active||original.any{id->CruiseSinners.index(id)==it}}
    var sinner by remember(team){mutableIntStateOf((unavailable.firstOrNull()?:original.firstOrNull())?.let{it/100-101}?:slots.firstOrNull()?:0)}
    val names by produceState<Map<Int,String>>(emptyMap(),context) {
        value=withContext(Dispatchers.IO){runCatching{CruiseIdentityIndex.read(context,false).titles}.getOrDefault(emptyMap())}
    }
    val available=remember(owned,original,sinner,active){
        (original+(if(sinner in active)emptyList() else owned.orEmpty().toList()))
            .distinct().filter{CruiseSinners.index(it)==sinner&&it%100!=0}
    }
    CruiseFullScreenDialog(dismiss) {
        Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
            Box(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
                Column(Modifier.widthIn(max=720.dp).fillMaxSize().padding(horizontal=18.dp)) {
                    CruiseHeader(if(review)"确认导入的星光替补" else "选择星光替补",dismiss){}
                    LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(9.dp),
                        contentPadding=PaddingValues(vertical=12.dp)) {
                        item {
                            CruisePanel {
                                Text(if(review)"这份配置带有替补。请按自己的库存更换，也可以取消全部替补，只导入原队伍。"
                                    else "点选未出战的罪人，再勾选已拥有的人格。只选一个就固定使用，多个会按开局加成轮换。",color=C.Muted)
                                if(owned==null)Text("请先进入游戏同步人格库存，或直接取消替补。",color=C.Error)
                                else if(unavailable.isNotEmpty())Text("请先移除未拥有或已参战的替补，点击标有 ! 的罪人查看。",color=C.Error)
                                FlowRow(Modifier.guideTarget("替补位置"),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                    slots.forEach{i->
                                        val count=pool.count{it/100-101==i}
                                        val invalid=unavailable.any{it/100-101==i}
                                        FilterChip(sinner==i,{sinner=i},label={
                                            Text(CruiseSinners.names[i]+when{invalid->" !";count>0->" · "+count;else->""},
                                                color=if(invalid)C.Error else C.Ink)
                                        })
                                    }
                                }
                            }
                        }
                        item {Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                            Text(CruiseSinners.names[sinner]+" · "+available.size+" 个人格",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                            TextButton({pool=pool.filterNot{it/100-101==sinner}},enabled=pool.any{it/100-101==sinner}){Text("清空本位",Modifier.guideTarget("清空本位"))}
                        }}
                        items(available,key={it}) {id->
                            val checked=id in pool
                            val canAdd=owned?.contains(id)==true&&sinner !in active
                            val point=remember(inventory,id){CruiseStarlight.points(inventory,id)}
                            Surface(shape=RoundedCornerShape(18.dp),color=if(checked)C.AccentSoft else C.Panel) {
                                Row(Modifier.fillMaxWidth().rowPress{
                                    if(checked)pool=pool-id else if(canAdd)pool=pool+id
                                }.padding(12.dp),verticalAlignment=Alignment.CenterVertically,
                                    horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                    TeamPortrait(id,Modifier.size(54.dp).clip(RoundedCornerShape(12.dp)))
                                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                        Text(names[id]?.replace("\n"," ")?:("人格 "+id),style=MaterialTheme.typography.titleSmall)
                                        Text(when {
                                            sinner in active->"已参战 · 请移除替补"
                                            !canAdd->"库存未确认 · 不能选用"
                                            point!=null->"星光 +"+point.optInt("starlight")+"   休息 "+point.optInt("rest")
                                            else->"已拥有 · 开局核对星光"
                                        },color=if(canAdd)C.Muted else C.Error,style=MaterialTheme.typography.labelMedium)
                                    }
                                    Checkbox(checked,null,enabled=checked||canAdd)
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical=10.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        OutlinedButton({accept(emptyList())},Modifier.weight(1f),enabled=review||original.isNotEmpty()||pool.isNotEmpty()){
                            Text(if(review)"不带替补导入" else "取消轮换")
                        }
                        Button({accept(pool)},Modifier.weight(1f).guideTarget("完成"),enabled=unavailable.isEmpty()&&(!review||pool.isNotEmpty())) {
                            Text(if(review)"确认并继续" else "完成 · "+pool.size)
                        }
                    }
                }
            }
        }
    }
}
