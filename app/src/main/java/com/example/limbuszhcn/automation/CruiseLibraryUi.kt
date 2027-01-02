package com.example.limbuszhcn.automation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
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
import com.example.limbuszhcn.*
import com.example.limbuszhcn.ui.theme.LauncherColors as C

/** Entry actions stay together; an empty library never invents example formations. */
@Composable internal fun CruiseLibraryActions(create:(()->Unit)?,editable:Boolean,canPreview:Boolean,canClear:Boolean,
    onSync:()->Unit,onCode:()->Unit,onFile:()->Unit,onWeights:()->Unit,onClear:()->Unit,onBackup:()->Unit={},onReorder:(()->Unit)?=null) {
    val review=LocalGuideReview.current?.topic
    var menu by androidx.compose.runtime.saveable.rememberSaveable {mutableStateOf(if(review=="team-import")"import" else "")}
    DeckGroup {
        if(create!=null) {
            val ink=C.OnPrimary
            Button(onClick=create,enabled=editable,modifier=Modifier.fillMaxWidth().guideTarget("新建队伍").padding(vertical=6.dp).heightIn(min=48.dp),
                shape=RoundedCornerShape(15.dp)) {
                androidx.compose.foundation.Canvas(Modifier.size(17.dp)) {
                    val width=1.8.dp.toPx()
                    drawLine(ink,androidx.compose.ui.geometry.Offset(0f,center.y),
                        androidx.compose.ui.geometry.Offset(size.width,center.y),width,androidx.compose.ui.graphics.StrokeCap.Round)
                    drawLine(ink,androidx.compose.ui.geometry.Offset(center.x,0f),
                        androidx.compose.ui.geometry.Offset(center.x,size.height),width,androidx.compose.ui.graphics.StrokeCap.Round)
                }
                Spacer(Modifier.width(9.dp))
                Text("新建队伍",style=MaterialTheme.typography.titleSmall)
            }
        }
        DeckActions {
            DeckTool(CruiseIcon.Sync,"同步",editable,onSync)
            DeckTool(CruiseIcon.Import,"导入"){menu="import"}
            DeckTool(CruiseIcon.More,"管理"){menu="manage"}
        }
    }
    if(menu.isNotEmpty())BybusDialog(guide=if(menu=="import")"team-import" else null, onDismissRequest={menu=""},title={Text(if(menu=="import")"导入队伍" else "管理队伍")},
        confirmButton={TextButton({menu=""}){Text("关闭")}},text={
            fun doAction(action:()->Unit) {menu="";action()}
            if(menu=="import"){
                SheetAction(Glyph.Team,"编队码或在线短码",canPreview){doAction(onCode)}
                DetailActionDivider()
                SheetAction(Glyph.File,"配置或主题权重文件",canPreview){doAction(onFile)}
                DetailActionDivider()
                SheetAction(Glyph.Folder,"主题权重码",canPreview){doAction(onWeights)}
            } else {
                if(onReorder!=null && canClear) {
                    SheetAction(Glyph.Team,"调整队伍顺序",editable,navigation=true){doAction(onReorder)}
                    DetailActionDivider()
                }
                SheetAction(Glyph.Export,"备份与还原",editable,navigation=true){doAction(onBackup)}
                if(canClear) {
                    DetailActionDivider()
                    SheetAction(Glyph.Delete,"清空队伍",editable,destructive=true){doAction(onClear)}
                }
            }
        })
}
@Composable internal fun CruiseRosterStrip(identities:List<Int>,modifier:Modifier=Modifier) {
    if(identities.isNotEmpty()) CompactRoster(identities,modifier)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun ProfileCard(profile:AutomationProfile,selected:Boolean,modifier:Modifier,members:List<Int> = emptyList(),
    onSelect:()->Unit,onDelete:()->Unit,onEdit:()->Unit,onExport:()->Unit,editable:Boolean=true,onRemark:()->Unit={},reserves:List<Int> = emptyList(),
    onReorder:(()->Unit)?=null,onPush:(()->Unit)?=null) {
    var more by remember {mutableStateOf(false)}
    val theme=profile.kind==AalcImportKind.ThemeWeights
    Surface(modifier.fillMaxWidth(),color=C.Panel,shape=RoundedCornerShape(18.dp),
        border=if(selected)BorderStroke(1.dp,C.Accent.copy(alpha=.65f)) else null) {
        Column(Modifier.padding(horizontal=16.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                if(members.size==1)TeamPortrait(members.single(),Modifier.size(52.dp),trainingOverlay=false)
                else if(theme)CruiseIconTile(CruiseIcon.Plans)
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(profile.displayName,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
                    if(profile.remark.isNotEmpty()&&profile.remark!=profile.name)
                        Text(profile.name,style=MaterialTheme.typography.bodyMedium,color=C.Muted,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text(if(theme)"主题与路线偏好" else buildString {
                        append(CruiseTeamBinding.status(profile).removePrefix("游戏"));if(members.isNotEmpty())append(" · ${members.size} 人")
                    },style=MaterialTheme.typography.bodySmall,color=C.Muted)
                }
                Box {
                    IconButton({more=true},Modifier.semantics{contentDescription="管理${profile.displayName}"},enabled=editable){CruiseGlyph(CruiseIcon.More,C.Muted,Modifier.size(20.dp))}
                    if(more)CruiseMenu(true,{more=false}) {
                        if(onReorder!=null)DropdownMenuItem(text={Text("调整位置")},onClick={more=false;onReorder()},leadingIcon={CruiseGlyph(CruiseIcon.Crew)})
                        if(onPush!=null)DropdownMenuItem(text={Text("同步此队到游戏")},onClick={more=false;onPush()},leadingIcon={CruiseGlyph(CruiseIcon.Sync)})
                        if(!theme)DropdownMenuItem(text={Text("编辑备注")},onClick={more=false;onRemark()},leadingIcon={CruiseGlyph(CruiseIcon.Edit)})
                        DropdownMenuItem(text={Text("删除队伍",color=C.Error)},onClick={more=false;onDelete()},leadingIcon={CruiseGlyph(CruiseIcon.Trash,C.Error)})
                    }
                }
            }
            if(members.size>1)CruiseRosterStrip(members)
            if(reserves.isNotEmpty())key(profile.id,reserves) {
                DetailDisclosure("未出战人格 · ${reserves.size} 人") { CruiseRosterStrip(reserves) }
            }
            DeckLine()
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                TextButton(onSelect,Modifier.weight(1f).heightIn(min=48.dp),enabled=editable,contentPadding=PaddingValues(2.dp)) {
                    if(selected){CruiseGlyph(CruiseIcon.Check,C.Accent,Modifier.size(16.dp));Spacer(Modifier.width(4.dp))}
                    Text(if(selected)"已选" else if(theme)"应用权重" else "选用")
                }
                if(!theme)TextButton(onEdit,Modifier.weight(1f).heightIn(min=48.dp),enabled=editable,contentPadding=PaddingValues(2.dp)){Text("编辑",Modifier.guideTarget("编辑"))}
                TextButton(onExport,Modifier.weight(1f).heightIn(min=48.dp).semantics{contentDescription="导出${profile.displayName}"},contentPadding=PaddingValues(2.dp)){Text(if(theme)"导出" else "分享与导出",maxLines=1)}
            }
            if(profile.warnings.isNotEmpty())DetailDisclosure("${profile.warnings.size} 项配置提醒") {
                profile.warnings.forEach {Text(it,style=MaterialTheme.typography.bodySmall)}
            }
        }
    }
}

@Composable internal fun CruiseImportPreview(result:AalcImportResult,preview:AalcTeamTemplate.Companion.Preview) {
    val members=preview.members
    Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            CruiseIconTile(if(result.kind==AalcImportKind.ThemeWeights)CruiseIcon.Plans else CruiseIcon.Crew)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Text(result.title,style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold)
                val deployment=when(preview.plan?.takeIf{it.mirror}?.strategy?.guide) {
                    MirrorGuide.Rabbit -> if(preview.plan?.strategy?.rabbitReserve==true)"兔子洞 · 兔浮单人，连续战增援"
                        else "兔子洞 · 仅兔浮出战，其余后备"
                    MirrorGuide.Thrill -> "破裂快感 · 按关卡人数上场，优先非反击初始人格"
                    null -> if(preview.defaultOrder)"未排出战顺序，按罪人编号依次上场"
                        else if(members.isNotEmpty())"${members.size} 人编队" else result.kind.title
                }
                Text(deployment,style=MaterialTheme.typography.bodySmall,color=C.Muted)
            }
        }
        CruiseRosterStrip(members.map{it.identity})
        preview.plan?.let {plan->
            HorizontalDivider(color=C.Line)
            Text(plan.summary(),style=MaterialTheme.typography.bodyMedium,color=C.Ink)
            if(plan.mirror) {
                Text(if(plan.saveRewards)"结束后保留奖励" else if(plan.weeklyBonus==0)"领取奖励 · 不用每周加成" else "领取奖励 · 每周加成 ${plan.weeklyBonus} 次",style=MaterialTheme.typography.bodyMedium)
                Text("模块上限 ${plan.moduleBudget()} · 观测 ${plan.strategy.observationBudget} · 合成 ${plan.strategy.fusionStars} 星芒",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                if(plan.strategy.observedGifts.isNotEmpty()||plan.strategy.floorThemes.isNotEmpty())
                    Text("观测 ${plan.strategy.observedGifts.size} 件 · 卡包 ${plan.strategy.floorThemes.size} 层",style=MaterialTheme.typography.bodyMedium,color=C.Accent)
                if(plan.strategy.shop.enhancements.isNotEmpty())Text("逐件强化 ${plan.strategy.shop.enhancements.size} 项",style=MaterialTheme.typography.bodyMedium,color=C.Accent)
                if(plan.strategy.shop.freeRefreshOnly)Text("商店仅免费刷新",style=MaterialTheme.typography.bodyMedium,color=C.Accent)
            }
            if(plan.refill||plan.mirrorSupply.lunacy)Text("已开启狂气补充",style=MaterialTheme.typography.bodyMedium,color=C.Error)
            if(plan.boxes||plan.mirrorSupply.boxes)Text("已开启脑啡肽盒子补充",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
        }
        preview.team?.let {team->
            if(!result.data.has("_bybus_plan"))AalcTeamTemplate.giftNotice(team)?.let{
                Text(it,style=MaterialTheme.typography.bodyMedium,color=C.Muted)
            }
            val missing=CruiseInventory.missing(team,LocalCruiseInventory.current)
            if(missing.isNotEmpty())Text("${missing.size} 个人格未拥有，游戏内使用初始人格，原配置保留。",style=MaterialTheme.typography.bodyMedium,color=C.Error)
        }
        if(result.kind==AalcImportKind.Configuration&&result.teamCount>1)Text("配置中包含 ${result.teamCount} 支队伍，先使用配置中的首支启用队伍。",style=MaterialTheme.typography.bodySmall,color=C.Muted)
        if(result.data.has("source_url") && result.warnings.size==1)
            Text(result.warnings.single(),style=MaterialTheme.typography.bodyMedium,color=C.Accent)
        else if(result.warnings.isNotEmpty())DetailDisclosure("${result.warnings.size} 项配置提醒") {
            result.warnings.forEach {Text(it,style=MaterialTheme.typography.bodySmall)}
        }
    }
}
