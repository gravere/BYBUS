package com.example.limbuszhcn.automation

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.DetailDisclosure
import com.example.limbuszhcn.ui.theme.LauncherColors as C

/** Entry actions stay together; an empty library never invents example formations. */
@Composable internal fun CruiseLibraryActions(empty:Boolean,count:Int,editable:Boolean,canClear:Boolean,
    onSync:()->Unit,onCode:()->Unit,onFile:()->Unit,onWeights:()->Unit,onClear:()->Unit) {
    var more by remember {mutableStateOf(false)}
    var importing by remember {mutableStateOf(false)}
    if(!empty) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            Text("$count 支队伍",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge,color=C.Muted)
            TextButton(onSync,enabled=editable,contentPadding=PaddingValues(horizontal=8.dp)){
                CruiseGlyph(CruiseIcon.Sync,C.Accent,Modifier.size(20.dp));Spacer(Modifier.width(7.dp));Text("同步")
            }
            Box {
                FilledTonalButton({importing=true},enabled=editable,contentPadding=PaddingValues(horizontal=14.dp)){Text("导入")}
                CruiseMenu(importing,{importing=false}) {
                    DropdownMenuItem(text={Text("编队码（游戏／BYBUS）")},onClick={importing=false;onCode()})
                    DropdownMenuItem(text={Text("配置文件（BYBUS／AALC）")},onClick={importing=false;onFile()})
                    DropdownMenuItem(text={Text("主题权重文件（BYBUS／AALC）")},onClick={importing=false;onFile()})
                    DropdownMenuItem(text={Text("主题权重码（AALC）")},onClick={importing=false;onWeights()})
                }
            }
            Box {
                IconButton({more=true},Modifier.semantics{contentDescription="队伍管理"},enabled=editable){CruiseGlyph(CruiseIcon.More,C.Muted,Modifier.size(22.dp))}
                CruiseMenu(more,{more=false}) {
                    if(canClear)DropdownMenuItem(text={Text("清空队伍",color=C.Error)},onClick={more=false;onClear()},leadingIcon={CruiseGlyph(CruiseIcon.Trash,C.Error)})
                }
            }
        }
        return
    }
    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.TopCenter) {
    Surface(Modifier.widthIn(max=840.dp).fillMaxWidth(),color=C.Panel,shape=RoundedCornerShape(22.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                CruiseIconTile(CruiseIcon.Crew)
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                    Text("添加第一支队伍",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
                }
                Box {
                    IconButton({more=true},Modifier.semantics{contentDescription="队伍管理"},enabled=editable){CruiseGlyph(CruiseIcon.More,C.Muted,Modifier.size(22.dp))}
                    CruiseMenu(more,{more=false}) {
                        DropdownMenuItem(text={Text("主题权重文件（BYBUS／AALC）")},onClick={more=false;onFile()},leadingIcon={CruiseGlyph(CruiseIcon.Plans)})
                        DropdownMenuItem(text={Text("主题权重码（AALC）")},onClick={more=false;onWeights()},leadingIcon={CruiseGlyph(CruiseIcon.Plans)})
                        if(canClear)DropdownMenuItem(text={Text("清空队伍",color=C.Error)},onClick={more=false;onClear()},leadingIcon={CruiseGlyph(CruiseIcon.Trash,C.Error)})
                    }
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // No tall empty illustration: the first import uses the same compact action rows.
                val wide=maxWidth>=600.dp*maxOf(1f,LocalDensity.current.fontScale)
                val sync:@Composable (Modifier)->Unit={m->
                    Surface(onClick=onSync,enabled=editable,modifier=m.heightIn(min=if(wide)104.dp else 0.dp),shape=RoundedCornerShape(16.dp),color=C.AccentSoft) {
                        Row(Modifier.padding(horizontal=16.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            CruiseGlyph(CruiseIcon.Sync,if(editable)C.Accent else C.Muted,Modifier.size(22.dp))
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                                Text("同步游戏队伍",style=MaterialTheme.typography.labelLarge,color=C.Ink)
                                if(empty)Text("读取实际编队与队名",style=MaterialTheme.typography.bodySmall,color=C.Muted)
                            }
                        }
                    }
                }
                val imports:@Composable (Modifier)->Unit={m->
                    CruiseImportActions(m,editable,onCode,onFile,wide)
                }
                if(wide)Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
                    sync(Modifier.weight(1f));imports(Modifier.weight(1f))
                } else Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    sync(Modifier.fillMaxWidth());imports(Modifier.fillMaxWidth())
                }
            }
        }
    }
    }
}

@Composable private fun CruiseImportActions(modifier:Modifier,editable:Boolean,onCode:()->Unit,onFile:()->Unit,vertical:Boolean=false) {
    BoxWithConstraints(modifier) {
        val stacked=vertical||maxWidth<520.dp*LocalDensity.current.fontScale
        val code:@Composable (Modifier)->Unit={m->OutlinedButton(onCode,m.heightIn(min=48.dp),enabled=editable,contentPadding=PaddingValues(horizontal=12.dp,vertical=8.dp)) {
            Text("编队码（游戏／BYBUS）",style=MaterialTheme.typography.labelLarge)
        }}
        val file:@Composable (Modifier)->Unit={m->OutlinedButton(onFile,m.heightIn(min=48.dp),enabled=editable,contentPadding=PaddingValues(horizontal=12.dp,vertical=8.dp)) {
            Text("配置文件（BYBUS／AALC）",style=MaterialTheme.typography.labelLarge)
        }}
        if(stacked)Column(verticalArrangement=Arrangement.spacedBy(4.dp)){code(Modifier.fillMaxWidth());file(Modifier.fillMaxWidth())}
        else Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){code(Modifier.weight(1f));file(Modifier.weight(1f))}
    }
}

/** Bounded portraits form a compact strip rather than stretching a single member into a banner. */
@Composable internal fun CruiseRosterStrip(identities:List<Int>,modifier:Modifier=Modifier) {
    if(identities.isEmpty())return
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width=((maxWidth-6.dp*5)/6).coerceIn(42.dp,88.dp)
        LazyRow(Modifier.fillMaxWidth().height(width*1.12f),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            items(identities){TeamPortrait(it,Modifier.width(width).fillMaxHeight())}
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun ProfileCard(profile:AutomationProfile,selected:Boolean,modifier:Modifier,
    onSelect:()->Unit,onDelete:()->Unit,onEdit:()->Unit,onExport:()->Unit,editable:Boolean=true,onRemark:()->Unit={}) {
    val members=remember(profile.id,profile.configuration){profileMembers(profile)}
    var more by remember {mutableStateOf(false)}
    val outline by animateColorAsState(if(selected)C.Accent.copy(alpha=.55f) else C.Line.copy(alpha=.45f),label="队伍选择")
    val theme=profile.kind==AalcImportKind.ThemeWeights
    Surface(modifier.fillMaxWidth(),color=C.Panel,shape=RoundedCornerShape(20.dp),border=BorderStroke(1.dp,outline)) {
        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                if(members.size==1)TeamPortrait(members.single().identity,Modifier.width(54.dp).height(64.dp))
                else if(theme)CruiseIconTile(CruiseIcon.Plans)
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(profile.displayName,style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
                    if(profile.remark.isNotEmpty()&&profile.remark!=profile.name)
                        Text("游戏内 · ${profile.name}",Modifier.basicMarquee(iterations=Int.MAX_VALUE),style=MaterialTheme.typography.bodySmall,color=C.Muted,maxLines=1,softWrap=false)
                    Text(if(theme)"主题与路线偏好" else buildString {
                        append(CruiseTeamBinding.status(profile).removePrefix("游戏"));if(members.isNotEmpty())append(" · ${members.size} 人")
                    },style=MaterialTheme.typography.bodySmall,color=C.Muted)
                }
                Box {
                    IconButton({more=true},Modifier.semantics{contentDescription="管理${profile.displayName}"},enabled=editable){CruiseGlyph(CruiseIcon.More,C.Muted,Modifier.size(20.dp))}
                    CruiseMenu(more,{more=false}) {
                        if(!theme)DropdownMenuItem(text={Text("编辑备注")},onClick={more=false;onRemark()},leadingIcon={CruiseGlyph(CruiseIcon.Edit)})
                        DropdownMenuItem(text={Text("删除队伍",color=C.Error)},onClick={more=false;onDelete()},leadingIcon={CruiseGlyph(CruiseIcon.Trash,C.Error)})
                    }
                }
            }
            if(members.size>1)CruiseRosterStrip(members.map{it.identity})
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                FilledTonalButton(onSelect,Modifier.weight(1f).heightIn(min=48.dp),enabled=editable,contentPadding=PaddingValues(horizontal=10.dp,vertical=8.dp)) {
                    if(selected){CruiseGlyph(CruiseIcon.Check,C.Accent,Modifier.size(17.dp));Spacer(Modifier.width(6.dp))}
                    Text(if(selected)"已选择" else if(theme)"应用权重" else "选择队伍",style=MaterialTheme.typography.labelLarge)
                }
                if(!theme)TextButton(onEdit,Modifier.heightIn(min=48.dp),enabled=editable,contentPadding=PaddingValues(horizontal=10.dp)){Text("配置",style=MaterialTheme.typography.labelLarge)}
                IconButton(onExport,Modifier.semantics{contentDescription="导出${profile.displayName}"}){CruiseGlyph(CruiseIcon.Export,C.Accent,Modifier.size(21.dp))}
            }
            if(profile.warnings.isNotEmpty())DetailDisclosure("${profile.warnings.size} 项配置提醒") {
                profile.warnings.forEach {Text(it,style=MaterialTheme.typography.bodySmall)}
            }
        }
    }
}

@Composable internal fun CruiseImportPreview(result:AalcImportResult) {
    val profile=remember(result){AutomationProfile("preview",result.title,result.kind,0L,
        org.json.JSONObject(result.data.toString()).apply{if(result.kind!=AalcImportKind.ThemeWeights)put("_gameCreatePending",true)},result.warnings)}
    val members=remember(profile){profileMembers(profile)}
    Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            CruiseIconTile(if(result.kind==AalcImportKind.ThemeWeights)CruiseIcon.Plans else CruiseIcon.Crew)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Text(result.title,style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold)
                Text(if(members.isNotEmpty())"${members.size} 人出战" else result.kind.title,style=MaterialTheme.typography.bodySmall,color=C.Muted)
            }
        }
        CruiseRosterStrip(members.map{it.identity})
        result.data.optJSONObject("_bybus_plan")?.let {saved->
            val plan=remember(saved.toString()){CruisePlanSettings.parse(saved)}
            HorizontalDivider(color=C.Line)
            Text(plan.summary(),style=MaterialTheme.typography.bodyMedium,color=C.Ink)
            if(plan.mirror) {
                Text(if(plan.saveRewards)"结束后保留奖励" else if(plan.weeklyBonus==0)"领取奖励 · 不用每周加成" else "领取奖励 · 每周加成 ${plan.weeklyBonus} 次",style=MaterialTheme.typography.bodyMedium)
                Text("模块上限 ${plan.moduleBudget()} · 星芒上限 ${plan.strategy.observationBudget}",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                if(plan.strategy.observedGifts.isNotEmpty()||plan.strategy.floorThemes.isNotEmpty())
                    Text("观测 ${plan.strategy.observedGifts.size} 件 · 卡包 ${plan.strategy.floorThemes.size} 层",style=MaterialTheme.typography.bodyMedium,color=C.Accent)
                if(plan.strategy.shop.enhancements.isNotEmpty())Text("逐件强化 ${plan.strategy.shop.enhancements.size} 项",style=MaterialTheme.typography.bodyMedium,color=C.Accent)
                if(plan.strategy.shop.freeRefreshOnly)Text("商店仅免费刷新",style=MaterialTheme.typography.bodyMedium,color=C.Accent)
            }
            if(plan.refill||plan.mirrorSupply.lunacy)Text("已开启狂气补充",style=MaterialTheme.typography.bodyMedium,color=C.Error)
            if(plan.boxes||plan.mirrorSupply.boxes)Text("已开启脑啡肽盒子补充",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
        }
        if(result.kind!=AalcImportKind.ThemeWeights) {
            val missing=CruiseInventory.missing(CruiseTeams.resolve(profile),LocalCruiseInventory.current)
            if(missing.isNotEmpty())Text("${missing.size} 个人格未拥有，游戏内使用初始人格，原配置保留。",style=MaterialTheme.typography.bodyMedium,color=C.Error)
        }
        if(result.kind==AalcImportKind.Configuration&&result.teamCount>1)Text("配置中包含 ${result.teamCount} 支队伍，先使用配置中的首支启用队伍。",style=MaterialTheme.typography.bodySmall,color=C.Muted)
        if(result.warnings.isNotEmpty())DetailDisclosure("${result.warnings.size} 项配置提醒") {
            result.warnings.forEach {Text(it,style=MaterialTheme.typography.bodySmall)}
        }
    }
}
