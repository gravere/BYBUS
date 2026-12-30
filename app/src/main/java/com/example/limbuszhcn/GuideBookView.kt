package com.example.limbuszhcn

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.example.limbuszhcn.automation.CruiseFullScreenDialog
import com.example.limbuszhcn.mods.ModWorkspace
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

/** A replay can open an editor or a prerequisite, never submit it. */
internal val LocalLessonRoute=staticCompositionLocalOf<((GuideEntry)->Boolean)?>{ null }

@Composable internal fun GuideButton(id:String,modifier:Modifier=Modifier,automatic:Boolean=true,visit:String=id) {
    val page=GuideBook.find(id)
    val scope=LocalVisitScope.current
    val key="$scope/$visit"
    var show by rememberSaveable(key){mutableStateOf(false)}
    val focus=LocalFocusManager.current
    val anchor=firstVisitAnchor(key,automatic,show){show=true}
    IconButton({focus.clearFocus();show=true},modifier.then(anchor).guideTarget("入口/"+id).guideTarget("新手教程").size(44.dp).testTag("guide-$id")
        .semantics{contentDescription="新手教程 · ${page.title}"}) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(C.AccentSoft),contentAlignment=Alignment.Center) {
            LauncherGlyph(Glyph.BookOpen,C.OnAccentSoft,Modifier.size(18.dp))
        }
    }
    if(show)FeatureTour(page){show=false}
}

@Composable internal fun UseManual(onLink:(String)->Unit) {
    val fx=LocalHomeFx.current
    var query by rememberSaveable {mutableStateOf("")}
    var group by rememberSaveable{mutableStateOf<String?>(null)}
    var lesson by rememberSaveable{mutableStateOf<String?>(null)}
    val lessons=remember(query){GuideBook.search(query,BuildConfig.CRUISE_AVAILABLE,BuildConfig.MODS_AVAILABLE)}
    val focus=LocalFocusManager.current
    DetailCard {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
            PartnerSignature(155.dp,42.dp,Modifier.weight(1f))
            Text(androidx.compose.ui.res.stringResource(R.string.app_version_name),color=C.Muted,
                style=MaterialTheme.typography.bodyMedium)
        }
        Text("只用汉化，保持四张纸条关闭，从首页启动游戏即可。",style=MaterialTheme.typography.bodyLarge)
        if(fx!=null)FilledTonalButton(fx::teach,Modifier.guideTarget("重新开始新手引导").fillMaxWidth().heightIn(min=48.dp)) {
            LauncherGlyph(Glyph.BookOpen,C.Accent,Modifier.size(19.dp))
            Spacer(Modifier.width(8.dp));Text("重新开始新手引导")
        }
        TextButton({onLink(PortalHttp.SITE)},Modifier.fillMaxWidth().heightIn(min=48.dp)){
            LauncherGlyph(Glyph.Globe,C.Accent,Modifier.size(19.dp));Spacer(Modifier.width(9.dp))
            Text("www.bybus.org",style=MaterialTheme.typography.titleMedium)
        }
    }
    PartnerHelp(PartnerTip.Manual)
    Text("按功能回顾",style=MaterialTheme.typography.titleLarge,modifier=Modifier.guideTarget("按功能回顾").semantics{heading()})
    OutlinedTextField(query,{query=it.take(80)},Modifier.fillMaxWidth().guideTarget("搜索教程"),singleLine=true,
        shape=RoundedCornerShape(17.dp),placeholder={Text("搜索功能，例如守备、反馈")},
        leadingIcon={LauncherGlyph(Glyph.Search,C.Muted,Modifier.size(19.dp))},
        trailingIcon=if(query.isBlank())null else {{IconButton({query=""},Modifier.semantics{contentDescription="清空搜索"}){
            LauncherGlyph(Glyph.Close,C.Muted,Modifier.size(18.dp))
        }}})
    val navigate=LocalLessonRoute.current
    fun review(item:GuideEntry){
        focus.clearFocus()
        if(navigate?.invoke(item)!=true)lesson=item.key
    }
    if(query.isNotBlank()) {
        if(lessons.isEmpty())Text("没有匹配的教程，请换个关键词。",color=C.Muted)
        else WorkspaceSheet { Column {
            for(item in lessons)key(item.key){SheetAction(Glyph.BookOpen,item.title,navigation=true){review(item)}}
        } }
    } else {
        lessons.groupBy{it.group}.forEach{(name,items)->
            val expanded=group==name
            WorkspaceSheet {
                Column {
                    val glyph=when(name) {
                        "首页与游戏"->Glyph.Gamepad
                        "汉化与扩展"->Glyph.Translation
                        "账号与维护"->Glyph.Account
                        "巡航与编队"->Glyph.Team
                        "镜像迷宫"->Glyph.Cruise
                        else->Glyph.Play
                    }
                    SheetAction(glyph,name,navigation=!expanded){group=if(expanded)null else name}
                    if(expanded) {
                        HorizontalDivider(color=C.Line.copy(.55f))
                        items.forEach { item->
                            TextButton({review(item)},Modifier.fillMaxWidth().testTag("manual-"+item.key).guideTarget("回顾/"+item.key).heightIn(min=50.dp),
                                contentPadding=PaddingValues(horizontal=20.dp,vertical=9.dp)){
                                ControlText(item.title,Modifier.weight(1f),style=MaterialTheme.typography.bodyLarge,color=C.Ink)
                                LauncherGlyph(Glyph.BookOpen,C.Accent,Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
    lesson?.let {FeatureTour(GuideBook.find(it),manual=true){lesson=null}}
}

internal class GuideReview(val topic:String,val close:()->Unit)
internal val LocalGuideReview=staticCompositionLocalOf<GuideReview?> { null }

/** Reuse the real layout. Tutorial navigation never imports, changes a permission,
 * edits the current account or creates a service. */
@Composable internal fun LauncherReview(key:String,close:()->Unit) {
    val context=LocalContext.current
    val host=remember(context) {
        generateSequence(context){(it as? android.content.ContextWrapper)?.baseContext}
            .filterIsInstance<androidx.activity.ComponentActivity>().firstOrNull()
    }
    val shown=remember(key,close){GuideReview(key,close)}
    CompositionLocalProvider(LocalGuideReview provides shown,LocalFirstVisits provides null){
        when {
            key=="background"->BackgroundSettingsDialog(close)
            key=="migration"->CruiseFullScreenDialog(close) {
                com.example.limbuszhcn.migration.MigrationScreen(
                    com.example.limbuszhcn.migration.MigrationState(ready=true,message=""),
                    close,{},{},{},{},close)
            }
            key=="fonts"->CruiseFullScreenDialog(close) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(18.dp)){
                    com.example.limbuszhcn.mods.FontSelection(emptyList(),false){}
                }
            }
            (key=="mods"||key=="music") && host!=null->CruiseFullScreenDialog(close) {
                host.ModWorkspace(music=key=="music",front=false,close=close)
            }
            else->FeatureTour(GuideBook.find(key),close=close)
        }
    }
}
