package com.example.limbuszhcn.automation

import com.example.limbuszhcn.LocalGuideReview

import androidx.compose.runtime.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.example.limbuszhcn.BybusDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.example.limbuszhcn.FeatureTour
import com.example.limbuszhcn.GuideBook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The manual opens the same editors, with an in-memory draft and no save path.
 * A full-screen editor owns another Android window. Host the curtain inside it. */
@Composable internal fun CruiseLessonPage(topic:String,close:()->Unit) {
    key(topic) {
        val lesson=com.example.limbuszhcn.GuideReview(topic,close)
        val plan=remember{CruisePlanSettings()}
        val members=remember{CruiseLoadouts.base().members}
        CompositionLocalProvider(LocalGuideReview provides lesson,com.example.limbuszhcn.LocalFirstVisits provides null){
            when(topic) {
                "start"->CruiseStartDialog(quickTemplate("每日",plan),null,null,close,{})
                "preset"->CruiseQuickSetup(close,{},plan,null)
                "backup"->LibraryBackupOptions(1,true,close,{},{})
                "team-import"->CruiseLibraryActions(null,true,true,false,{},{},{},{},{})
                "team-share"->BybusDialog(guide=topic,onDismissRequest=close,title={Text("导出")},
                    text={Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
                        ShareMethod(false,true){}
                        ToggleOption("导出队伍已存任务",false,true){}
                        CruiseDialogChoice("复制完整配置码",CruiseIcon.Crew){}
                    }},confirmButton={TextButton(close){Text("关闭")}})
                "teams","discover"->CruiseFullScreenDialog(close){
                    CruiseLibraryPage(CruiseLibraryIndex.empty,null,true,false,
                        onSelect={},onDelete={},canImport=false,importing=null,onImport={},
                        onFile={},onCode={},onExport={},onEdit={},onGameSync={},onGameRefresh={},
                        onClear={},onRemark={},onCreate={},inFront=false)
                }
                "run","team-task","cruise","helm"->CruiseFullScreenDialog(close){
                    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
                        .padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        CruiseHeader(GuideBook.find(topic).title,close,topic)
                        when(topic) {
                            "helm"->HelmStudio(plan.battleOptions,members,true,true,ego={}){}
                            "team-task"->CruiseTeamActions(remember{CruiseLoadouts.fresh()},true,{},{},{},{})
                            "run"->CruiseTicketCard(remember{org.json.JSONObject().put("status","paused")
                                .put("label","已暂停")},false,onPause={},onGame={},onEnd={},review={})
                            else->TaskTeamStrip(null,true,{},{},{},{},{},{})
                        }
                    }
                }
                "team-helm","scene","guard-plan","helm-advanced","branches","rule","rule-share"->{
                    val part=when(topic){
                        "guard-plan"->1
                        "helm-advanced","rule-share"->2
                        "branches"->3
                        else->0
                    }
                    val venue=if(topic=="scene")SmartVenue.Mirror else null
                    HelmWorkshop(plan.battleOptions,members,global=true,scene=venue,layer=venue!=null,
                        entryTitle="全局规则",initial=part,close=close){}
                }
                "actor"->RuleActor(SmartRule(),SmartRuleGuide.actors(members),SmartSkillBook.current){}
                "condition"->SmartStatusField(SmartRule(),SmartStatusIndex.common,{})
                "ego"->CruiseEgoEditor(plan.battleOptions,members,close){}
                "ego-packs"->CruiseEgoThemePicker(emptySet(),close){}
                "daily","mirror","energy","rewards"->CruiseFullScreenDialog(close) {
                    val grid=rememberLazyGridState(initialFirstVisibleItemIndex=if(topic in listOf("energy","rewards"))1 else 0)
                    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal=16.dp)) {
                        CruiseHeader("任务配置",close,topic)
                        LazyVerticalGrid(GridCells.Fixed(1),state=grid,verticalArrangement=Arrangement.spacedBy(12.dp)) {
                            cruiseTaskOptions(plan.copy(modules=true),true,openMirrorPage={},observations={}){}
                        }
                    }
                }
                "shop-skills"->CruiseFullScreenDialog(close){
                    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
                        .padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        CruiseHeader("商店技能替换",close,topic)
                        val configured=plan.strategy.copy(shop=plan.strategy.shop.copy(skillExchange=SkillExchange.OneToThree))
                        CruisePanel { SkillExchangeSettings(configured,true,members.map{it.identity}){} }
                    }
                }
                "team-edit","opening"->{
                    val draft=remember{CruiseTeamDraft(CruiseLoadouts.fresh(),plan).apply {
                        page=if(topic=="opening")3 else 0
                        order.value=(0..5).toList()
                        if(page==3)team.value.put("opening_items",true)
                    }}
                    CruiseTeamEditor(draft,false,close){_,_,_->}
                }
                "order"->OrderSheet((0..5).toList(),close){}
                "gear"->{
                    val ctx=LocalContext.current.applicationContext
                    val catalogue by produceState(GearCatalogue(emptyMap(),emptyMap(),emptyMap(),null,null),ctx){
                        withContext(Dispatchers.IO){runCatching{GearCatalogue.load(ctx)}.getOrNull()}?.let{value=it}
                    }
                    CruiseGearPicker(members.first(),catalogue,close){}
                }
                "bench"->{
                    val team=remember{CruiseLoadouts.fresh().configuration}
                    CruiseBenchPicker(team,(0..5).toList(),false,close){}
                }
                "shop","packs","events"->MirrorEditorPage(when(topic){
                    "shop"->MirrorPage.Shop
                    "packs"->MirrorPage.Packs
                    else->MirrorPage.Events
                },plan,emptySet(),close){}
                "constraints"->CruiseAdversityPicker(plan,close){}
                "observation"->CruiseObservationPicker(plan.strategy,close){}
                "priority"->PossibilityGiftPicker(plan.strategy,close){}
                "buy","enhance"->CruiseEnhancementPicker(plan.strategy.shop,close,topic=="buy"){}
                "gift-book","fusion"->CruiseFusionGoalPicker(emptyList(),close,topic=="gift-book"){}
                "locks","trigger"->CruiseGiftLockPicker(emptySet(),close,topic=="trigger"){}
                else->CompositionLocalProvider(LocalGuideReview provides null) {
                    FeatureTour(GuideBook.find(topic),close=close)
                }
            }
        }
    }
}
