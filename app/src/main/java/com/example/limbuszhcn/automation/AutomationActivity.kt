package com.example.limbuszhcn.automation

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.example.limbuszhcn.*
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

class AutomationActivity : ComponentActivity() {
    private val runtime by lazy { AutomationStore(File(filesDir,"automation-runtime")) }
    private var requestedTab by mutableIntStateOf(0)
    private var requestedLesson by mutableStateOf<String?>(null)
    private var tabRequestSerial by mutableIntStateOf(0)
    private var showPresets by mutableStateOf(false)
    override fun onStop() {
        super.onStop()
        if(!isChangingConfigurations) TeamArtwork.releaseMemory()
    }
    private var requestedEditProfile by mutableStateOf<String?>(null)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!BuildConfig.CRUISE_AVAILABLE) { finish();return }
        enableEdgeToEdge()
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        if(android.os.Build.VERSION.SDK_INT>=29) window.isNavigationBarContrastEnforced=false
        readRoute(intent,0)
        if(BuildConfig.BUILD_TYPE=="debug") {
            val minutes=intent.getIntExtra("observe_minutes",0).coerceIn(0,15)
            if(minutes>0) observe(minutes)
            if(intent.getBooleanExtra("export_observation",false)) lifecycleScope.launch(Dispatchers.IO) {
                runtime.read("snapshot.json")?.let { source ->
                    source.optJSONArray("controls")?.let { a->for(i in 0 until a.length())a.getJSONObject(i).remove("labels") }
                    File(getExternalFilesDir("automation"),"last-observation.json").writeText(source.toString(),Charsets.UTF_8)
                }
            }
        }
        setContent { LimbusZhCNTheme(firstVisits=true) {
            Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalVisitVisible provides (requestedLesson==null && requestedEditProfile==null && !showPresets)){
            CruiseWorkspace(requestedTab, tabRequestSerial, requestedEditProfile, showPresets,
                consumeProfile={requestedEditProfile=null;intent.removeExtra("edit_profile")},
                consumePresets={showPresets=false;intent.removeExtra("presets")}, close={finish()})
            }
            requestedLesson?.let { topic->
                CruiseLessonPage(topic) {
                    requestedLesson=null;intent.removeExtra("lesson")
                }
            }
            com.example.limbuszhcn.CommunityCompanion()
            CruiseShelfHost()
            }
        } }
    }
    override fun onResume() {
        super.onResume()
        if(!handleNotificationResume(intent)) lifecycleScope.launch {
            CruiseForeground.restore(this@AutomationActivity)
        }
    }
    override fun onNewIntent(intent:Intent) {
        super.onNewIntent(intent);setIntent(intent);readRoute(intent,2);tabRequestSerial++
        if(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))handleNotificationResume(intent)
    }
    private fun handleNotificationResume(input:Intent):Boolean {
        if(input.action!=CruiseNotificationResume.ACTION)return false
        val task=input.getStringExtra("task").orEmpty()
        // Shared by the explicit Continue button and the immutable notification PendingIntent.
        // Consuming the action here avoids replay on activity recreation.
        setIntent(Intent(input).setAction(null).setData(null).apply{removeExtra("task")})
        lifecycleScope.launch {
            val app=applicationContext
            val eligible=withContext(Dispatchers.IO) {
                runCatching{CruiseService.canRequestNotificationResume(app,task)}.getOrDefault(false)
            }
            if(!eligible) {
                android.widget.Toast.makeText(this@AutomationActivity,"该任务已变化，或需要先确认编队",android.widget.Toast.LENGTH_SHORT).show()
                return@launch
            }
            if(isFinishing||isDestroyed||!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))return@launch
            val openedAt=SystemClock.elapsedRealtime()
            val opened=runCatching {
                CruiseService.keepEnabled(this@AutomationActivity)
                startActivity(CruiseLaunch.gameIntent(this@AutomationActivity,task))
            }
            if(opened.isFailure) {
                android.widget.Toast.makeText(this@AutomationActivity,"未能返回游戏，任务仍暂停",android.widget.Toast.LENGTH_SHORT).show()
                return@launch
            }
            // A Back/Home cancellation before dispatch must never arm later resume.
            // Once the user's launch actually dispatched, bind the bounded wait even
            // if Android immediately replaces this Activity on the way to the game.
            withContext(NonCancellable+Dispatchers.IO) {
                runCatching{CruiseService.requestNotificationResume(app,task,openedAt)}
            }
            if(!isDestroyed)finish()
        }
        return true
    }
    private fun readRoute(intent:Intent, defaultTab:Int) {
        requestedEditProfile=intent.getStringExtra("edit_profile")?.takeIf{it.isNotBlank()}
        requestedTab=if(requestedEditProfile!=null)1 else intent.getIntExtra("tab",defaultTab).coerceIn(0,3)
        requestedLesson=intent.getStringExtra("lesson")?.takeIf { key->
            com.example.limbuszhcn.GuideBook.entries.any{it.key==key && it.group in setOf("巡航与编队","镜像迷宫","战斗领航")}
        }
        showPresets=requestedEditProfile==null&&intent.getBooleanExtra("presets",false)
    }
    private fun observe(minutes:Int)=runtime.write("observe.json",JSONObject().put("schema",1)
        .put("untilElapsed",if(minutes>0)SystemClock.elapsedRealtime()+minutes*60_000L else 0))
    companion object {const val ACTION="io.github.gravere.bybus.AUTOMATION"}
}

// One editor for the home rail, Settings, task notifications and the in-game controls.
// The host only supplies its initial location and the way back.
@OptIn(ExperimentalFoundationApi::class,ExperimentalLayoutApi::class)
@Composable internal fun ComponentActivity.CruiseWorkspace(
    requestedTab:Int, tabRequestSerial:Int=0, requestedEditProfile:String?=null, presetsRequested:Boolean=false,
    consumeProfile:()->Unit={}, consumePresets:()->Unit={}, inlinePage:Boolean=false, front:Boolean=true, close:()->Unit
) {
        val inGame=LocalGamePanel.current!=null
        val settings=remember(this){CruiseSettings(this)}
        val store=remember(this){AutomationStore(File(filesDir,"automation"))}
        val runtime=remember(this){AutomationStore(File(filesDir,"automation-runtime"))}
        val importer by remember(this) { lazy { AalcImport(JSONObject(assets.open("automation/aalc-v1.6.2-schema.json").bufferedReader().use { it.readText() })) } }
        val gameRuntime by remember(this){lazy{com.example.limbuszhcn.container.AndroidContainerRuntimeFactory.create(applicationContext,filesDir.toPath().resolve("container-workspace"))}}
        val teamEdits=remember(this,inGame){
            val provider=ViewModelProvider(this)
            if(inGame)provider["embedded-team-edit",CruiseTeamEdits::class.java]
            else provider[CruiseTeamEdits::class.java]
        }
        var showPresets by rememberSaveable {mutableStateOf(false)}
        LaunchedEffect(tabRequestSerial,presetsRequested) {
            if(presetsRequested){ showPresets=true;consumePresets() }
        }
        var resumed by remember {mutableIntStateOf(0)}
        DisposableEffect(lifecycle) {
            val observer=LifecycleEventObserver { _,event->
                if(event==Lifecycle.Event.ON_RESUME)resumed++
                if(inlinePage && event==Lifecycle.Event.ON_STOP && !isChangingConfigurations) TeamArtwork.releaseMemory()
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }
    fun returnToGame() {
        if(inGame){close();return}
        lifecycleScope.launch {
        val task=withContext(Dispatchers.IO){CruiseService.snapshot(this@CruiseWorkspace)}
        if(CruiseRecovery.unfinished(task)) {
            startActivity(CruiseLaunch.gameIntent(this@CruiseWorkspace,requireNotNull(task).getString("id")))
            close()
        }
    }}

        val scope=rememberCoroutineScope()
        val pager=rememberPagerState(initialPage=CruisePaging.fromRoute(requestedTab)){4}
        val enabled=rememberCruiseEnabled()
        var profiles by remember {mutableStateOf(emptyList<AutomationProfile>(),referentialEqualityPolicy())}
        var profilesLoaded by remember {mutableStateOf(false)}
        var localPlanReady by remember {mutableStateOf(false)}
        var previewFinished by remember {mutableStateOf(false)}
        // Decode formations once per roster generation. A user can move between all four
        // pages without re-parsing dozens of codes or waiting for a thumbnail request.
        val library by produceState(CruiseLibraryIndex.empty,profiles) {
            val snapshot=profiles
            value=withContext(Dispatchers.Default){CruiseLibraryIndex.build(snapshot)}
        }
        var draft by remember {mutableStateOf(CruisePresetSelection.Draft(null,"winrate",CruisePlanSettings()))}
        var draftRevision by remember {mutableIntStateOf(0)}
        LaunchedEffect(draftRevision) {
            if(draftRevision!=0) draft=withContext(Dispatchers.IO){CruisePresetSelection.load(this@CruiseWorkspace)}
        }
        val selected=draft.profile
        val policy=draft.policy
        val selectedTeam=profiles.firstOrNull{it.id==selected&&it.kind!=AalcImportKind.ThemeWeights}
        val teamSkips=remember(selectedTeam){selectedTeam?.let{
            CruiseTeamChoices.skippedShops(runCatching{CruiseTeams.resolve(it)}.getOrDefault(it.configuration))
        }.orEmpty()}
        val teamHelm=remember(selectedTeam){CruiseTeams.teamHelm(selectedTeam)}
        val nextPlan=remember(draft.plan,teamHelm){if(teamHelm==null)draft.plan else draft.plan.copy(battleOptions=teamHelm)}
        val members=remember(selectedTeam){selectedTeam?.let{
            val team=runCatching{CruiseTeams.resolve(it)}.getOrDefault(it.configuration)
            (FormationCode.read(CruiseTeams.displayCode(team)) as? FormationRead.Known)?.formation?.members
        }.orEmpty()}
        // A one-time allowance expires with its plan or when the review is dismissed.
        var settlementLimit by remember(draft,nextPlan) { mutableIntStateOf(0) }
        DisposableEffect(settings) {
            val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { _,key ->
                if(CruisePresetSelection.affectsDraft(key))draftRevision++
            }
            settings.preferences.registerOnSharedPreferenceChangeListener(listener)
            onDispose { settings.preferences.unregisterOnSharedPreferenceChangeListener(listener) }
        }
        fun saveDraft(value:CruisePresetSelection.Draft) {
            draft=CruisePresetSelection.saveDraft(this@CruiseWorkspace,value)
        }
        var preview by remember {mutableStateOf<AalcImportResult?>(null)}
        var benchReviewed by remember {mutableStateOf<AalcImportResult?>(null)}
        var codeError by remember {mutableStateOf<String?>(null)}
        var portraits by remember {mutableStateOf(CruiseInventory.portraits(null))}
        var inventory by remember {mutableStateOf<JSONObject?>(null)}
        var error by remember {mutableStateOf<String?>(null)}
        var notice by remember {mutableStateOf<String?>(null)}
        var dismissedDuplicate by remember {mutableStateOf<String?>(null)}
        var requestTeamRefresh by remember {mutableStateOf(false)}
        var orderDialog by remember {mutableStateOf(false)}
        var swapSource by remember {mutableStateOf<String?>(null)}
        var pushTeam by remember {mutableStateOf<AutomationProfile?>(null)}
        var clearTeams by remember {mutableStateOf(false)}
        var dailyCatalog by remember {mutableStateOf<JSONObject?>(null)}
        var requestDailyRead by remember {mutableStateOf(false)}
        val snackbar=remember {SnackbarHostState()}
        var nameCatalog by remember {mutableStateOf<FormationNameCatalog?>(null)}
        var pendingDelete by remember {mutableStateOf<AutomationProfile?>(null)}
        val editor=if(front)teamEdits.current else null
        fun editTeam(profile:AutomationProfile) {
            teamEdits.open(profile,CruiseTeams.editorPlan(profile,selected,nextPlan))
        }
        var remarkProfile by remember {mutableStateOf<AutomationProfile?>(null)}
        var pendingEnd by remember {mutableStateOf<String?>(null)}
        var review by remember {mutableStateOf<JSONObject?>(null)}
        var codeDialog by remember {mutableStateOf(false)}
        var code by rememberSaveable {mutableStateOf("")}
        var weights by remember {mutableStateOf(false)}
        var busy by remember {mutableStateOf(false)}
        var history by remember {mutableStateOf(CruiseHistory.Page())}
        var task by remember {mutableStateOf<JSONObject?>(null)}
        var gameRunning by remember {mutableStateOf<Boolean?>(null)}
        var risk by remember {mutableStateOf(false)}
        var query by rememberSaveable {mutableStateOf("")}
        var category by rememberSaveable {mutableStateOf("全部")}
        var observationTask by remember {mutableStateOf<Pair<String,MirrorStrategy>?>(null)}
        var quickDraft by remember {mutableStateOf(runCatching {
            settings.preferences.getString("quick_setup_draft",null)?.let{CruisePlanSettings.parse(JSONObject(it))}
        }.getOrNull())}
        var observations by rememberSaveable {mutableStateOf(false)}
        var quickSetup by rememberSaveable {mutableStateOf(quickDraft!=null)}
        var mirrorPage by rememberSaveable {mutableStateOf<MirrorPage?>(null)}
        var importedTasks by remember {mutableStateOf<CruisePresetSelection.Draft?>(null)}
        var chooseTaskTeam by remember {mutableStateOf(false)}
        var importPrompt by remember {mutableStateOf(false)}
        var reuseTeam by remember {mutableStateOf(false)}
        var importedTeam by remember {mutableStateOf<org.json.JSONObject?>(null)}
        var exportProfile by remember {mutableStateOf<AutomationProfile?>(null)}
        var preparedExport by remember {mutableStateOf<CruiseExport?>(null)}
        val exportDraft=remember {CruiseExportDraft(File(cacheDir,"cruise-export.json"))}
        var exportWarnings by remember {mutableStateOf(false)}
        val exportPicker=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
            if(uri!=null)scope.launch {
                busy=true;error=null;notice=null
                runCatching{withContext(Dispatchers.IO){
                    val data=preparedExport?:exportDraft.read()?:error("导出内容已失效")
                    contentResolver.openOutputStream(uri,"wt")?.use{it.write(data.text.toByteArray(Charsets.UTF_8))}
                    ?:error("无法写入所选文件")}}
                    .onSuccess{notice="配置已导出"}.onFailure{error="导出失败，请重试"}
                busy=false;preparedExport=null;exportDraft.clear()
            } else {preparedExport=null;exportDraft.clear()}
        }
        var importingPost by remember {mutableStateOf<String?>(null)}
        fun importPost(post:CruisePost) {
            if(busy || importingPost!=null)return
            importingPost=post.id
            busy=true;error=null;notice=null
            scope.launch {
                try {
                    val incoming=withContext(Dispatchers.IO){post.read(importer)}
                    if(incoming.data.has(CruiseBench.KEY)) {
                        preview=incoming
                        return@launch
                    }
                    val (saved,existing)=withContext(Dispatchers.IO) {
                        store.importDiscovered(incoming)
                    }
                    profiles=withContext(Dispatchers.IO){store.profiles()}
                    // Do not change the selected task or any game slot while running/paused.
                    val available=if(CruiseTeams.hasTask(saved))"和任务" else ""
                    notice=if(existing)"「${saved.displayName}」已在我的队伍"
                        else "已将队伍${available}保存到「我的队伍」"
                } catch(e:kotlinx.coroutines.CancellationException){throw e}
                catch(e:Exception) {
                    error=e.message?.takeIf{it.length<140 && it.any{c->c in '\u4e00'..'\u9fff'}}
                        ?:if(e is java.io.IOException)"无法读取在线短码，请检查网络后重试" else "配置不完整，未能导入"
                } finally {busy=false;importingPost=null}
            }
        }
        fun selectProfile(profile:AutomationProfile) {
            runCatching{CruisePresetSelection.withTeam(draft,profile)}.onSuccess {
                if(it!=draft)saveDraft(it)
                error=null;notice="已选择「${profile.displayName}」"
                if(pager.currentPage==1)scope.launch{pager.animateScrollToPage(0)}
            }.onFailure {error=it.message?:"无法应用队伍配置"}
        }
        val active=task?.optString("status") in setOf("waiting","running","recovering","paused")
        val presets=remember{CruisePresets(store)}
        if(front && showPresets)CruisePresetDialog(presets,profiles,active||busy,draft,{showPresets=false},{name->
            runCatching {
                val team=profiles.firstOrNull{it.id==draft.profile&&CruiseTeamBinding.real(it)}
                requireNotNull(team){"请先选择要绑定的队伍"}
                CruiseTeams.resolve(team)
                val saved=presets.save(name,team.id,draft.policy,nextPlan,System.currentTimeMillis())
                draft=CruisePresetSelection.apply(this@CruiseWorkspace,saved,profiles)
            }.fold({showPresets=false;notice="任务配置已单独保存";null},{it.message?:"配置未保存，请检查任务设置"})
        },{preset->
            if(!active&&!busy)runCatching{CruisePresetSelection.apply(this@CruiseWorkspace,preset,profiles)}.onSuccess {
                draft=it;showPresets=false;notice="已载入下次任务，尚未开始巡航"
            }.onFailure {error=it.message?:"无法载入任务配置";showPresets=false}
        },{preset,team->
            runCatching {
                val bound=CruisePresetSelection.withTeam(CruisePresetSelection.Draft(
                    preset.profile,preset.policy,preset.plan,preset.id),team)
                presets.save(preset.name,bound.profile,bound.policy,bound.plan,System.currentTimeMillis(),preset.id)
            }.fold({null},{it.message?:"无法绑定队伍"})
        })
        var plannedStart by remember {mutableStateOf<Triple<String,AutomationPlan,Boolean>?>(null)}
        fun beginCruise() {
            val (frozenPolicy,frozen,exit)=plannedStart?:return
            plannedStart=null
            if(busy)return
            scope.launch {
            busy=true
            runCatching {withContext(Dispatchers.IO){CruiseService.begin(this@CruiseWorkspace,frozenPolicy,frozen,exitAfter=exit)}}
                .onSuccess {
                    val id=CruiseService.snapshot(this@CruiseWorkspace)?.optString("id")
                    if(!id.isNullOrBlank()) {
                        if(!inGame)startActivity(CruiseLaunch.intent(this@CruiseWorkspace,id))
                        close()
                    }
                }.onFailure {error=it.message?:"无法开始巡航"}
            busy=false
        }}
        val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){ granted ->
            if(granted)beginCruise() else {plannedStart=null;error="允许通知后即可开始，暂停和结束按钮会显示在通知中。"}
        }
        fun launchDraft(readOnly:Boolean,exit:Boolean=false) {
            val reviewedLimit=settlementLimit
            if(!readOnly)settlementLimit=0
            if(!settings.enabled){error="请先启用巡航";return}
            runCatching {
                val plan=if(readOnly)CruisePlanSettings(mirror=true,hard=nextPlan.hard,battle=false).plan(selected)
                    else nextPlan.plan(selected)
                CruiseSettlementConsent.freeze(plan,reviewedLimit,readOnly)
            }.onSuccess {
                plannedStart=Triple(policy,it,!readOnly&&exit)
                if(android.os.Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                    permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                else beginCruise()
            }.onFailure{error=it.message?:"无法开始巡航"}
        }
        val reads=remember { java.util.concurrent.atomic.AtomicLong() }
        suspend fun refresh(reconcile:Boolean=false) {
            val request=reads.incrementAndGet()
            val revision=draftRevision
            val base=draft
            val result=withContext(Dispatchers.IO) {
                val names=FormationNameCatalog.parse(runtime.read("formation-names.json")?.optJSONObject("catalog"))
                if(reconcile) {
                    runCatching{RetiredCruiseData.clear(filesDir)}
                    runCatching{CruiseInventory.syncWithNames(this@CruiseWorkspace,names)}
                } else store.recoverNames(names)
                Triple(names,store.profiles(),runtime.read("daily-catalog.json")) to CruisePresetSelection.load(this@CruiseWorkspace)
            }
            if(request!=reads.get())return
            nameCatalog=result.first.first
            profiles=result.first.second
            dailyCatalog=result.first.third
            val loaded=result.second
            if(revision==draftRevision && draft==base) {
                draft=loaded
                if(loaded.profile!=null&&profiles.none{it.id==loaded.profile&&CruiseTeamBinding.real(it)}) {
                    saveDraft(loaded.copy(profile=null))
                }
            }
            profilesLoaded=true
            localPlanReady=true
        }
        var backupMenu by rememberSaveable {mutableStateOf(false)}
        LibraryBackupPicker(store,profiles.count{it.kind!=AalcImportKind.ThemeWeights},profilesLoaded&&!busy&&!active,backupMenu,
            {backupMenu=false},{busy=it;if(it){error=null;notice=null}},{error=it},{notice=it},{refresh()})
        suspend fun syncSavedTeams():Int=withContext(Dispatchers.IO) {
            store.syncGameTeams(requireNotNull(runtime.savedGameTeams()) {"还没有保存的游戏编队"})
        }
        if(!inlinePage)CruiseTeamChangeReminder(front && editor==null && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),resumed) {
            scope.launch {refresh()}
        }
        LaunchedEffect(notice) {notice?.let{snackbar.showSnackbar(it,duration=SnackbarDuration.Short);notice=null}}
        fun requestSync(daily:Boolean) {
            if(!inGame) {
                startActivity(if(daily)CruiseLaunch.catalogIntent(this) else CruiseLaunch.syncIntent(this))
                return
            }
            if(busy)return
            busy=true
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { CruiseService.beginSync(this@CruiseWorkspace,catalog=daily) } }
                    .onSuccess{notice=if(daily)"正在读取采光关卡" else "正在同步编队"}
                    .onFailure{error=it.message?:"暂时无法同步"}
                busy=false
            }
        }
        fun applyOrder(plan:JSONObject?=null,profile:AutomationProfile?=null) {
            if(!enabled){error="请先启用巡航";return}
            if(active||busy)return
            busy=true
            scope.launch {
                try {
                    val key=withContext(Dispatchers.IO) {
                        if(profile!=null)CruiseService.syncBoundTeam(this@CruiseWorkspace,profile.id)
                        else CruiseService.beginSync(this@CruiseWorkspace,order=requireNotNull(plan))
                    }
                    orderDialog=false;pushTeam=null
                    if(!inGame)startActivity(CruiseLaunch.intent(this@CruiseWorkspace,key))
                    notice=if(profile!=null)"正在核对当前游戏编队" else "正在核对游戏编队顺序"
                }catch(cancelled:kotlinx.coroutines.CancellationException){throw cancelled}
                catch(e:Exception){
                    orderDialog=false;pushTeam=null
                    error=e.message?:"同步未完成，请重新读取游戏编队"
                }
                finally{busy=false}
            }
        }
        if(front && !active && orderDialog)DeckOrderDialog(profiles,swapSource,!busy,
            close={orderDialog=false},local={sequence->
                if(!busy){
                    busy=true
                    scope.launch {
                        runCatching{withContext(Dispatchers.IO){store.saveLocalOrder(sequence)}}
                            .onSuccess{orderDialog=false;notice="本机顺序已更新";refresh()}
                            .onFailure{orderDialog=false;error="队伍已变动，请重新调整"}
                        busy=false
                    }
                }
            },send={applyOrder(plan=it)})
        if(front && !active)pushTeam?.let{target->
            BybusDialog(onDismissRequest={if(!busy)pushTeam=null},title={Text("同步到游戏")},
                text={Text(when {
                    target.configuration.optBoolean("_gameCreatePending")->"在游戏中为「${target.displayName}」查找空栏。已有相同队伍时，由你选择是否沿用。"
                    target.configuration.has(CruiseTeamChanges.RESTORE)->"将「${target.displayName}」的阵容、E.G.O 和出战顺序写回原编队。若游戏中已有其他改动，会先停下核对。"
                    else->"核对原编队并同步「${target.displayName}」的游戏名称。"
                })},
                confirmButton={TextButton({applyOrder(profile=target)},enabled=!busy){Text("同步此队")}},
                dismissButton={TextButton({pushTeam=null},enabled=!busy){Text("稍后")}})
        }
        fun cancelDailyRead(){requestDailyRead=false;if(quickDraft!=null)quickSetup=true}
        fun clearQuickDraft(){quickDraft=null;settings.preferences.edit().remove("quick_setup_draft").apply()}
        if(front && requestDailyRead)BybusDialog(guide="daily", onDismissRequest=::cancelDailyRead,title={Text("读取采光关卡")},
            text={Text("进入游戏读取已解锁关卡、名称与连续运行上限，完成后自动返回。不会开始战斗或消耗模块。")},
            confirmButton={TextButton({requestDailyRead=false;requestSync(true)}){Text("开始读取")}},
            dismissButton={TextButton(::cancelDailyRead){Text("取消")}})
        if(front && requestTeamRefresh) BybusDialog(guide="teams", onDismissRequest={requestTeamRefresh=false},
            title={Text("同步队伍")},text={
                Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    Text("从游戏读取阵容、名称和队伍顺序，会更新本机排序。")
                    if(profiles.count{CruiseDeckOrder.slot(it)!=null}>=2)
                        OutlinedButton({requestTeamRefresh=false;swapSource=null;orderDialog=true},Modifier.fillMaxWidth()){
                            Text("调整本机顺序并同步到游戏")
                        }
                }
            },
            confirmButton={TextButton({requestTeamRefresh=false;requestSync(false)}){Text("从游戏读取")}},
            dismissButton={TextButton({requestTeamRefresh=false}){Text("取消")}})
        // A swipe must not cancel the read that is about to paint its target. A
        // reconciled inventory or an edit always wins over the read-only preview.
        // Paint and edit the saved next run independently of Unity, portrait
        // decoding and roster reconciliation. Never write an empty placeholder.
        LaunchedEffect(enabled,inlinePage,front || enabled) {
            if(previewFinished || (!enabled && !front))return@LaunchedEffect
            val revision=draftRevision
            val result=withContext(Dispatchers.IO) {
                runCatching {CruisePresetSelection.load(this@CruiseWorkspace) to store.previewProfiles()}.getOrNull()
            }
            if(result!=null && !profilesLoaded) {
                profiles=result.second
                if(revision==draftRevision)draft=result.first
                localPlanReady=true
            }
            previewFinished=true
        }
        LaunchedEffect(front,resumed,enabled,previewFinished) {
            if(!front || !previewFinished)return@LaunchedEffect
            runCatching {refresh(reconcile=enabled)}.onFailure {
                currentCoroutineContext().ensureActive()
                error="保存的配置无法读取"
            }
        }
        LaunchedEffect(front,task?.optString("id"),task?.optString("status"),resumed) {
            if(!front)return@LaunchedEffect
            val completed=task?:return@LaunchedEffect
            if((completed.optBoolean("syncOnly") || inGame && completed.optBoolean("catalogOnly")) &&
                (completed.optString("status")=="done" || completed.optBoolean("orderInterrupted")) &&
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && teamEdits.current==null) {
                val receipt=completed.optString("id")
                if(receipt.isNotBlank() && receipt!=settings.preferences.getString("last_roster_receipt","")) {
                    runCatching{refresh()}.onSuccess {
                        notice=completed.optString("label")
                        settings.preferences.edit().putString("last_roster_receipt",receipt).apply()
                    }
                }
            }
        }
        LaunchedEffect(tabRequestSerial) {if(tabRequestSerial>0)pager.animateScrollToPage(CruisePaging.fromRoute(requestedTab))}
        LaunchedEffect(pager.settledPage){error=null}
        androidx.activity.compose.BackHandler(front && inlinePage && editor==null &&
            pager.currentPage!=CruisePaging.fromRoute(requestedTab)) {
            scope.launch { pager.animateScrollToPage(CruisePaging.fromRoute(requestedTab)) }
        }
        LaunchedEffect(requestedEditProfile,profilesLoaded,pager.currentPage) {
            val profileId=requestedEditProfile?:return@LaunchedEffect
            if(!profilesLoaded||pager.currentPage!=1)return@LaunchedEffect
            if(teamEdits.current!=null){consumeProfile();return@LaunchedEffect}
            val unfinished=withContext(Dispatchers.IO){CruiseRecovery.unfinished(CruiseService.snapshot(this@CruiseWorkspace))}
            // Consuming this route changes the LaunchedEffect key. Do it
            // after the last suspension so it cannot cancel its own editor.
            consumeProfile()
            val profile=profiles.firstOrNull{it.id==profileId&&CruiseTeamBinding.real(it)}
            when {
                unfinished -> error="当前巡航未结束，可以先查看队伍库"
                profile==null -> error="找不到要编辑的队伍"
                else -> editTeam(profile)
            }
        }
        // Keep the warm quick page's task state current without polling an
        // off-screen page or waiting behind the game/portrait inventory query.
        LaunchedEffect(front,enabled,pager.settledPage,resumed) {
            if(!enabled){task=null;return@LaunchedEffect}
            if(!front && !inlinePage)return@LaunchedEffect
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                val directory=filesDir.toPath().resolve("automation-runtime")
                val reader=CruiseUiReader(directory.resolve("cruise.json"))
                val records=CruiseUiReader(directory.resolve(CruiseHistory.FILE),trackTask=false)
                while(true) {
                    val revision=CruiseUiSignal.revision
                    val previous=task
                    val statusTab=front && pager.settledPage==3
                    val update=withContext(Dispatchers.IO) {runCatching {
                        val run=reader.current(previous) {
                            val raw=if(front)CruiseService.snapshot(this@CruiseWorkspace) else runtime.read("cruise.json")
                            val compact=raw?.let(CruiseProgress::uiSnapshot)
                            if(previous?.toString()==compact?.toString())previous else compact
                        }
                        // The day can change even if the history file does not.
                        val today=if(statusTab)CruiseHistory.page(records.current{runtime.read(CruiseHistory.FILE)},run) else null
                        run to today
                    }.getOrNull()}
                    if(CruiseUiSignal.revision!=revision)continue
                    if(update!=null){
                        if(task===previous && previous!==update.first)task=update.first
                        update.second?.let{if(history!=it)history=it}
                    }
                    CruiseUiSignal.awaitChange(revision,if(front)1200L else 0L)
                }
            }
        }
        LaunchedEffect(front,pager.settledPage,resumed,enabled,previewFinished) {
            if(!front || !previewFinished)return@LaunchedEffect
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                val inventoryReader=CruiseUiReader(filesDir.toPath().resolve("automation-runtime/inventory.json"),trackTask=false)
                while(true) {
                    if(teamEdits.current==null && !pager.isScrollInProgress) {
                        val previous=inventory
                        val runningTask=task!=null
                        val update=withContext(Dispatchers.IO) {runCatching {
                            val running=inGame || (runningTask && gameRuntime.hasRunningGame())
                            val latest=inventoryReader.current(previous) {
                                val fresh=CruiseInventory.load(this@CruiseWorkspace)
                                if(previous?.toString()==fresh?.toString())previous else fresh
                            }
                            running to (if(previous===latest)null else latest to CruiseInventory.portraits(latest))
                        }.getOrNull()}
                        if(update!=null) {
                            gameRunning=update.first
                            update.second?.let{inventory=it.first;portraits=it.second}
                        }
                    }
                    delay(1800)
                }
            }
        }
        val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri->
            if(uri!=null)scope.launch {busy=true;error=null
                runCatching {withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.use { input->
                        val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
                        while(true){val n=input.read(buffer);if(n<0)break
                            require(out.size()+n<=AalcImport.MAX_BYTES){"配置文件超过 1 MB"};out.write(buffer,0,n)}
                        importer.read(out.toByteArray())
                    }?:throw IllegalArgumentException("无法打开配置")
                }}.onSuccess {preview=it}.onFailure {error=it.message};busy=false
            }
        }
        val currentTask:@Composable (JSONObject)->Unit={ current ->
            val step=remember(current){current.optJSONObject("plan")?.let{
                runCatching{AutomationPlan.parse(it).steps.getOrNull(current.optInt("planStep"))}.getOrNull()
            }}
            val id=current.optString("id")
            CruiseTicketCard(current,gameRunning,busy,
                onPause={CruiseService.pause(this@CruiseWorkspace,"已暂停",expectedId=id)},
                onGame=::returnToGame,onEnd={pendingEnd=id},
                review={scope.launch {
                    val now=withContext(Dispatchers.IO){CruiseService.snapshot(this@CruiseWorkspace)}
                    if(now!=null&&now.optString("id")==id&&now.optString("status")=="paused"&&
                        (now.has(CruiseTeamChanges.TASK)||now.has("teamDuplicate")))review=now
                    else error="任务已变化，请核对当前状态"
                }},
                onExit=if(!CruiseCompletion.editable(current))null else {value->
                    scope.launch {
                        val updated=withContext(Dispatchers.IO){CruiseService.setExitAfter(this@CruiseWorkspace,id,value)}
                        if(!updated)error="任务已变化，请核对当前状态"
                    }
                },
                onObserve=if(current.optString("status")=="paused"&&step?.job==AutomationJob.Mirror)
                    {{observationTask=id to MirrorStrategy.parse(step.options.optJSONObject("strategy"))}} else null)
        }
        CompositionLocalProvider(LocalCruiseInventory provides inventory,LocalTeamPortraits provides portraits,LocalDeckFront provides front) {
        if(front)observationTask?.let{edit->CruiseObservationPicker(edit.second,{observationTask=null}){value->
            scope.launch {runCatching{withContext(Dispatchers.IO){CruiseService.updateObservation(this@CruiseWorkspace,edit.first,value)}}
                .onSuccess{notice="观测设置已更新"}.onFailure{error=it.message}}
        }}
        Surface(Modifier.fillMaxSize().quickPageBoundary(pager,front && inlinePage && !inGame && editor==null),color=C.Background,contentColor=C.Ink) {
            BoxWithConstraints(Modifier.fillMaxSize().then(if(inlinePage)Modifier else Modifier.safeDrawingPadding()),contentAlignment=Alignment.TopCenter) {
                val wide=maxWidth>=840.dp && maxWidth>maxHeight && LocalDensity.current.fontScale<=1.3f
                val gutter=if(inlinePage)0.dp else if(maxWidth<400.dp)16.dp else 24.dp
                val compactTitle=maxWidth<340.dp || LocalDensity.current.fontScale>1.2f
                Column(Modifier.widthIn(max=if(wide)1040.dp else 700.dp).fillMaxSize()) {
                    Column(Modifier.fillMaxWidth().padding(horizontal=gutter)) {
                    val master:@Composable RowScope.()->Unit={
                        if(!compactTitle)
                            Text("总开关",style=MaterialTheme.typography.bodyMedium,color=C.Muted,modifier=Modifier.padding(end=8.dp))
                        Switch(enabled,{on->
                            if(on && !settings.acknowledged)risk=true else settings.enabled=on
                        },modifier=Modifier.semantics{contentDescription="巡航总开关"})
                    }
                    val lesson=when(pager.currentPage){1->"teams";2->"helm";3->"run";else->"cruise"}
                    val guideReady=front && !pager.isScrollInProgress && pager.currentPage==pager.settledPage &&
                        !busy && !showPresets && editor==null && !backupMenu && !requestDailyRead && !requestTeamRefresh
                    if(inGame)CruiseHeader("巡航与领航",close,lesson,autoGuide=guideReady)
                    else if(inlinePage)Row(Modifier.fillMaxWidth().heightIn(min=50.dp),verticalAlignment=Alignment.CenterVertically) {
                        ControlText("巡航与领航",Modifier.weight(1f),style=if(compactTitle)MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
                        com.example.limbuszhcn.GuideButton(lesson,automatic=guideReady)
                        master()
                    } else CruiseHeader("巡航与领航",close,lesson,autoGuide=guideReady,actions=master)
                    DeckTabs(listOf("任务","队伍","领航","状态"),pager.currentPage,
                        position={pager.currentPage+pager.currentPageOffsetFraction}) { index ->
                        scope.launch { pager.animateScrollToPage(index,animationSpec=tween(230,easing=com.example.limbuszhcn.ui.theme.CraftEase)) }
                    }
                    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth().padding(top=10.dp))
                    error?.let {Text(it,color=C.Error,style=MaterialTheme.typography.bodyMedium,modifier=Modifier.padding(vertical=10.dp))}
                    }
                    HorizontalPager(pager,Modifier.weight(1f).fillMaxWidth(),verticalAlignment=Alignment.Top,
                        pageSpacing=10.dp,beyondViewportPageCount=0,userScrollEnabled=front,
                        flingBehavior=PagerDefaults.flingBehavior(state=pager,snapPositionalThreshold=.25f)) { page->
                        CompositionLocalProvider(LocalVisitVisible provides (LocalVisitVisible.current && front &&
                            pager.settledPage==page && !pager.isScrollInProgress)) {
                        Box(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter) {
                        if(page==1)CruiseLibraryPage(library,selected,profilesLoaded && (library.source===profiles || (library.source.isEmpty() && profiles.isEmpty())) && !active&&!busy,wide,
                            inset=gutter,inFront=front && pager.settledPage==1,onBackup={backupMenu=true},
                            reorder={swapSource=it;orderDialog=true},push={pushTeam=it},
                            onCreate={if(!active && !busy)teamEdits.open(CruiseLoadouts.fresh(),CruisePlanSettings())},
                            onSelect={profile->
                                if(profile.kind==AalcImportKind.ThemeWeights) {
                                    val chosen=profiles.firstOrNull{it.id==selected&&it.kind!=AalcImportKind.ThemeWeights}
                                    if(chosen==null)error="请先选择要配置的队伍" else scope.launch {
                                        busy=true
                                        runCatching {withContext(Dispatchers.IO) {
                                            val plan=nextPlan.copy(strategy=MirrorThemeImport.apply(nextPlan.strategy,profile.configuration))
                                            store.update(chosen.id,chosen.name,CruiseTeams.resolve(chosen),plan,
                                                rosterBase=CruiseTeams.displayCode(CruiseTeams.resolve(chosen)).ifBlank { null }) to plan
                                        }}.onSuccess {(_,plan)->
                                            saveDraft(draft.copy(plan=plan))
                                            refresh();error=null;notice="卡包优先级已保存到「${chosen.displayName}」"
                                        }.onFailure{error=it.message}
                                        busy=false
                                    }
                                } else selectProfile(profile)
                            } ,onDelete={pendingDelete=it},canImport=profilesLoaded && !busy,importing=importingPost,onImport=::importPost,onFile={picker.launch(arrayOf("*/*"))},onCode={weights=it;code="";codeError=null;codeDialog=true},
                            onExport={exportProfile=it},onEdit=::editTeam,onRemark={remarkProfile=it},onGameSync={scope.launch {
                                    if(enabled && gameRunning==true){requestTeamRefresh=true;return@launch}
                                    busy=true
                                    runCatching{syncSavedTeams()}.onSuccess{count->notice="已载入 $count 支保存的编队";refresh()}
                                        .onFailure{if(enabled)requestTeamRefresh=true else error="还没有保存的编队，请启用巡航后读取"}
                                    busy=false
                                }},onGameRefresh={if(enabled)requestTeamRefresh=true else error="请先启用巡航"},onClear={clearTeams=true})
                        else LazyVerticalGrid(columns=GridCells.Fixed(if(wide)2 else 1),modifier=Modifier.fillMaxSize(),
                             contentPadding=PaddingValues(gutter,12.dp,gutter,24.dp),verticalArrangement=Arrangement.spacedBy(12.dp),horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                            when(page) {
                                0->{
                                    if(active)item("current",span={GridItemSpan(maxLineSpan)}) {task?.let{currentTask(it)}}
                                    if(!active)item("team",span={GridItemSpan(maxLineSpan)}) {
                                        TaskTeamStrip(selectedTeam, localPlanReady && !busy, choose = { scope.launch { pager.animateScrollToPage(1) } },
                                            configure = { quickSetup = true }, presets = { showPresets = true }, edit = { selectedTeam?.let { editTeam(it) } },
                                            save = { chooseTaskTeam = true }, load = {
                                                importPrompt=false;reuseTeam=false
                                                selectedTeam?.let { importedTasks=CruiseTeams.attachedTask(it,policy) }
                                            })
                                    }
                                    if(!active)cruiseTaskOptions(nextPlan,localPlanReady && !busy,dailyCatalog,{if(enabled)requestDailyRead=true else error="请先启用巡航"},
                                        settlementLimit,{settlementLimit=it},{launchDraft(true)},
                                        members,teamHelm,teamSkips,{mirrorPage=it}, {observations=true}) {
                                        saveDraft(draft.copy(plan=it))
                                    }
                                    if(!active)item("plan-summary",span={GridItemSpan(maxLineSpan)}){
                                        var show by rememberSaveable {mutableStateOf(false)}
                                        DeckGroup {
                                            DeckRow(CruiseIcon.Plans,"执行顺序",expanded=show){show=!show}
                                            DeckDetail(show){
                                                if(nextPlan.mirror && (nextPlan.missions||nextPlan.pass||nextPlan.mail)) {
                                                    ToggleOption("镜像迷宫前先领奖",nextPlan.rewardsBeforeMirror,localPlanReady&&!busy) {
                                                        saveDraft(draft.copy(plan=draft.plan.copy(rewardsBeforeMirror=it)))
                                                    }
                                                }
                                                CruisePlanSummary(nextPlan)
                                            }
                                        }
                                    }
                                    if(active && task?.has("plan")==true)item("run",span={GridItemSpan(maxLineSpan)}){
                                        val frozen=remember(task){task?.optJSONObject("plan")?.let{runCatching{AutomationPlan.parse(it)}.getOrNull()}}
                                        if(frozen!=null){
                                            var show by rememberSaveable {mutableStateOf(false)}
                                            DeckGroup {
                                                DeckRow(CruiseIcon.Plans,"执行顺序",expanded=show){show=!show}
                                                DeckDetail(show){CruisePlanSummary(frozen)}
                                            }
                                        }
                                    }
                                }
                                2 -> {
                                    item("helm",span={GridItemSpan(maxLineSpan)}) {
                                        GlobalHelm(nextPlan.battleOptions,teamHelm,members,
                                            localPlanReady && !active && !busy,
                                            policy,{saveDraft(draft.copy(policy=it))},selectedTeam?.displayName, selectedTeam?.let { team -> { directEgo:Boolean ->
                                                editTeam(team)
                                                teamEdits.current?.apply { this.page=2;this.openEgo=directEgo }
                                            } },detected=CruiseProgress.currentScene(task)) {
                                            saveDraft(draft.copy(plan=nextPlan.copy(battleOptions=it)))
                                        }
                                    }
                                }
                                3->{
                                    item("current-task",span={GridItemSpan(maxLineSpan)}) {
                                        if(active)task?.let{currentTask(it)} else CruiseHero(enabled,false,task)
                                    }
                                    if(!active) history.previous?.let { last ->
                                        item("last_result") { CruiseLastResultCard(last) }
                                    }
                                    item("floating_controls") {CruiseDisplaySettings()}
                                    if(task?.has("plan")==true && (active || history.previous == null))item("earnings"){CruisePanel {
                                        SectionTitle(CruiseIcon.Rewards,"本次收益")
                                        val earnings=remember(task){CruiseEarnings.summary(task!!)}
                                        if(earnings.isEmpty()&&!task!!.has("latestStarlight"))Text("暂无已确认的奖励",color=C.Muted,style=MaterialTheme.typography.bodyMedium)
                                        earnings.forEach{(name,value)->
                                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                                Text(name,modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                                                Text(value,style=MaterialTheme.typography.titleSmall,color=C.Accent)
                                            }
                                        }
                                        if(task!!.has("latestStarlight"))Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                                            Text("本轮结算后星芒",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                                            Text(task!!.getInt("latestStarlight").toString(),style=MaterialTheme.typography.titleSmall,color=C.Accent)
                                        }
                                        if(task!!.optLong("observationSpent")>0)Text("观测已用 ${task!!.optLong("observationSpent")} 星芒",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                                    }}
                                    if(active) history.previous?.let { last ->
                                        item("last_result") { CruiseLastResultCard(last) }
                                    }
                                    item("history"){CruiseHistoryCard(history)}
                                }
                            }
                        }
                        }
                        }
                    }
                }
                SnackbarHost(snackbar,Modifier.align(Alignment.BottomCenter).widthIn(max=480.dp).padding(16.dp)) {data->
                    Snackbar(data,shape=RoundedCornerShape(16.dp),containerColor=C.Ink,contentColor=C.Panel)
                }
            }
        }
        if(!front)return@CompositionLocalProvider
        if(risk)CruiseRiskDialog({risk=false}){settings.acknowledged=true;settings.enabled=true;risk=false}
        remarkProfile?.let {profile->CruiseRemarkDialog(profile,busy,{remarkProfile=null}){value->scope.launch {
            busy=true
            runCatching{withContext(Dispatchers.IO){store.updateRemark(profile.id,value)}}.onSuccess {
                remarkProfile=null;refresh();notice="备注已保存"
            }.onFailure{error=it.message?:"无法保存备注"}
            busy=false
        }}}
        editor?.let {editing->
            CruiseTeamEditor(editing,busy,{teamEdits.close(editing)},nameCatalog){name,team,plan->
                if(!busy && teamEdits.current===editing) {
                    busy=true
                    scope.launch {
                        val id=editing.profile.id
                        runCatching {withContext(Dispatchers.IO){
                            if(editing.creating)store.createTeam(team,plan)
                            else store.update(id,name,team,plan,nameCatalog,
                                editing.startingCode.takeIf { it.isNotBlank() })
                        }}.onSuccess { saved->
                            // Invalidate a roster read that started before the file commit.
                            reads.incrementAndGet()
                            profiles=if(editing.creating)profiles+saved else profiles.map { if(it.id==id)saved else it }
                            if(draft.profile==id)saveDraft(draft.copy(plan=plan))
                            teamEdits.close(editing)
                            refresh()
                            if(editing.creating)selectProfile(saved)
                            if(!editing.creating && saved.configuration.has(CruiseTeamChanges.RESTORE) &&
                                !CruiseTeamBinding.sameCode(editing.startingCode,CruiseTeams.gameCode(saved)))pushTeam=saved
                            notice=if(editing.creating)"队伍已创建，下一次同步时核对空位"
                                else if(saved.configuration.has(CruiseTeamChanges.RESTORE))"修改已保存，同步时核对原编队"
                                else if(saved.configuration.has("_pendingGameNameParts"))"已保存，可在队伍菜单里同步到游戏" else "队伍配置已保存"
                        }.onFailure{editing.error.value=it.message?:"无法保存配置"}
                        busy=false
                    }
                }
            }
        }
        MirrorEditorPage(mirrorPage,nextPlan,teamSkips,{mirrorPage=null}){saveDraft(draft.copy(plan=it))}
        if(!active && !busy && observations) CruiseObservationPicker(nextPlan.strategy,{observations=false}) {
            saveDraft(draft.copy(plan=nextPlan.copy(strategy=it)))
        }
        if(!active && !busy && quickSetup)CruiseQuickSetup(onDismiss={quickSetup=false;clearQuickDraft()},initial=nextPlan,
            recovered=quickDraft,onApply={plan->
            saveDraft(draft.copy(plan=CruiseTeams.effective(selectedTeam,plan)))
            quickSetup=false;clearQuickDraft();error=null;notice="已保存到下次任务"
        })
        if(chooseTaskTeam)SaveTeamTaskDialog(profiles,draft,{chooseTaskTeam=false}) {id->
            chooseTaskTeam=false
            if(!active&&!busy) {
                busy=true
                val snapshot=draft
                scope.launch {
                    runCatching{withContext(Dispatchers.IO){store.saveTask(id,snapshot)}}.onSuccess{updated->
                        profiles=profiles.map{if(it.id==id)updated else it}
                        notice="任务已保存到「"+updated.displayName+"」"
                    }.onFailure{error=it.message?:"无法保存任务"}
                    busy=false
                }
            }
        }
        importedTasks?.let {incoming->
            val target=profiles.firstOrNull{it.id==incoming.profile}
            LoadTeamTaskDialog(target?.displayName, incoming.plan.summary(), importPrompt, reuseTeam,
                enabled = !active && !busy, dismiss = { importedTasks = null }) {
                val team = target ?: return@LoadTeamTaskDialog
                importedTasks=null;busy=true
                val replace=reuseTeam
                val choices=importedTeam
                scope.launch {
                    runCatching {
                        if(replace) {
                            val updated=withContext(Dispatchers.IO){store.acceptSharedTask(team,incoming,choices)}
                            profiles=profiles.map{if(it.id==team.id)updated else it}
                        }
                        saveDraft(incoming);clearQuickDraft()
                    }.onSuccess { notice="已载入「"+team.displayName+"」的任务";error=null }
                        .onFailure {error=it.message?:"无法载入任务"}
                    busy=false
                }
            }
        }
        if(clearTeams)BybusDialog(onDismissRequest={clearTeams=false},title={Text("清空 BYBUS 队伍？")},
            text={Text("只移除 BYBUS 保存的队伍与同步记录。游戏内编队、账号和下载资源会保留。")},
            confirmButton={TextButton({scope.launch {
                busy=true
                runCatching {withContext(Dispatchers.IO){runtime.forgetTeams();store.clearTeams()}}.onSuccess {
                    saveDraft(draft.copy(profile=null))
                    clearTeams=false;refresh();notice="队伍已清空"
                }.onFailure{error=it.message?:"无法清空队伍，请重试"}
                busy=false
            }}){Text("清空队伍",color=C.Error)}},dismissButton={TextButton({clearTeams=false}){Text("取消")}})
        exportProfile?.let{profile->
            var copying by remember(profile.id) { mutableStateOf(false) }
            var online by remember(profile.id){mutableStateOf(false)}
            var useCurrent by remember(profile.id){mutableStateOf(false)}
            val hasChoice=remember(profile,selected,nextPlan,policy) {
                profile.id==selected && profile.kind!=AalcImportKind.ThemeWeights && runCatching {
                    CruiseTeams.attachedTask(profile,policy)?.let { it.plan!=nextPlan || it.policy!=policy }==true
                }.getOrDefault(false)
            }
            var communityDraft by remember(profile.id) { mutableStateOf<CommunityTeamDraft?>(null) }
            fun shareSource()=CruiseTeams.share(profile,selected,nextPlan,policy,
                HelmDefaults.read(this@CruiseWorkspace),hasChoice && useCurrent)
            fun export(aalc:Boolean):CruiseExport {
                val source=shareSource()
                return CruiseConfigExport.build(profile,source.plan,source.policy,aalc)
            }
            var shortCode by remember(profile.id){mutableStateOf<String?>(null)}
            var shareError by remember(profile.id){mutableStateOf<String?>(null)}
            fun copyCode(kind:ShortShareKind,label:String,success:String,build:()->String) {
                if(copying)return
                val document=runCatching(build).getOrElse{shareError=it.message;return}
                error=null;notice=null;shareError=null;copying=true
                scope.launch {
                    try {
                        val code=withContext(Dispatchers.Default){
                            val raw=CruiseShareCode.encode(document)
                            if(online)raw else CruiseShareCode.forClipboard(raw)
                        }
                        if(online) {
                            shortCode=withContext(Dispatchers.IO){CruiseOnlineShare.local(applicationContext).publish(kind,code)}
                            return@launch
                        }
                        val clipboard=requireNotNull(getSystemService(android.content.ClipboardManager::class.java))
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(label,code))
                        notice=success;exportProfile=null
                    } catch(cancelled:kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch(failure:Exception) { shareError=failure.message?:"无法生成配置码" }
                    finally { copying=false }
                }
            }
            val uploaded=shortCode
            val sharing=communityDraft
            if(sharing!=null)CruiseCommunityShare(sharing,{communityDraft=null},{exportProfile=null})
            else if(uploaded!=null)ShortCodeReady(uploaded){exportProfile=null}
            else BybusDialog(guide="team-share", onDismissRequest={if(!copying)exportProfile=null},title={Text("导出")},
            text={Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text(profile.displayName,style=MaterialTheme.typography.titleSmall)
                if(profile.kind!=AalcImportKind.ThemeWeights)
                    CruiseDialogChoice("复制游戏编队码",CruiseIcon.Crew,!copying) {
                        if(!copying) {
                            copying=true
                            shareError=null
                            scope.launch {
                                try {
                                    val latest=withContext(Dispatchers.IO) {
                                        store.previewProfiles().singleOrNull{it.id==profile.id}
                                    }
                                    copyGameRoster(this@CruiseWorkspace,requireNotNull(latest){"队伍已变动，请重新选择"})
                                    notice="游戏编队码已复制，可在游戏里选择位置粘贴"
                                    exportProfile=null
                                } catch(cancelled:kotlinx.coroutines.CancellationException){throw cancelled}
                                catch(failure:Exception){shareError=failure.message?:"无法复制游戏编队码"}
                                finally {copying=false}
                            }
                        }
                    }
                ShareMethod(online,!copying){online=it;shareError=null}
                if(hasChoice)ToggleOption(if(useCurrent)"导出当前任务" else "导出队伍已存任务",useCurrent,!copying){
                    useCurrent=it;shareError=null
                }
                if(profile.kind!=AalcImportKind.ThemeWeights)
                    CruiseDialogChoice("分享到社区",CruiseIcon.Signal,!copying) {
                        shareError=null
                        runCatching{CommunityTeamDraft.from(profile,shareSource())}
                            .onSuccess{communityDraft=it}
                            .onFailure{shareError=it.message?:"请先同步完整编队"}
                    }
                shareError?.let{Text(it,color=C.Error)}
                if(copying)Text(if(online)"正在生成在线短码…" else "正在生成配置码…",style=MaterialTheme.typography.bodySmall)
                if(profile.kind!=AalcImportKind.ThemeWeights)CruiseDialogChoice(if(online)"上传队伍与任务" else "复制完整配置码",CruiseIcon.Crew,!copying,primary=online){
                    copyCode(ShortShareKind.Team,"BYBUS 巡航配置","完整配置码已复制") {
                        export(false).text
                    }
                }
                if(!online && profile.kind!=AalcImportKind.ThemeWeights)listOf(false,true).forEach{aalc->CruiseDialogChoice(if(aalc)"队伍文件（AALC）" else "完整配置文件（BYBUS）",if(aalc)CruiseIcon.Export else CruiseIcon.Plans,!copying){
                    error=null;notice=null
                    runCatching{export(aalc).also(exportDraft::save)}.onSuccess {
                        preparedExport=it;exportProfile=null
                        if(it.warnings.isEmpty())exportPicker.launch(it.name)else exportWarnings=true
                    }.onFailure{error=it.message;exportProfile=null}
                }}
                CruiseDialogChoice(if(online)"仅上传主题权重" else "复制主题权重码",CruiseIcon.Library,!copying){
                    copyCode(ShortShareKind.Theme,"BYBUS 主题权重","主题权重码已复制") {
                        val strategy=if(profile.kind==AalcImportKind.ThemeWeights)MirrorThemeImport.apply(MirrorStrategy(),profile.configuration)
                            else CruiseTeams.exportPlan(profile,selected,nextPlan).strategy
                        CruiseThemeExport.build(profile.displayName,strategy,false).text
                    }
                }
                if(!online)listOf(true).forEach{aalc->CruiseDialogChoice("主题权重文件（AALC）",CruiseIcon.Library,!copying){
                    error=null;notice=null
                    runCatching {
                        val strategy=if(profile.kind==AalcImportKind.ThemeWeights)MirrorThemeImport.apply(MirrorStrategy(),profile.configuration)
                            else CruiseTeams.exportPlan(profile,selected,nextPlan).strategy
                        CruiseThemeExport.build(profile.displayName,strategy,aalc).also(exportDraft::save)
                    }.onSuccess{preparedExport=it;exportProfile=null;if(it.warnings.isEmpty())exportPicker.launch(it.name)else exportWarnings=true}
                        .onFailure{error=it.message;exportProfile=null}
                }}
            }},confirmButton={TextButton({exportProfile=null},Modifier.bybusTrailingAction(),enabled=!copying){Text("取消")}})}
        if(exportWarnings)BybusDialog(guide="team-share", onDismissRequest={exportWarnings=false;preparedExport=null;exportDraft.clear()},title={Text("导出前请留意")},
            text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)){preparedExport?.warnings?.forEach{Text(it,style=MaterialTheme.typography.bodyMedium)}}},
            confirmButton={TextButton({exportWarnings=false;preparedExport?.let{exportPicker.launch(it.name)}}){Text("继续导出")}},
            dismissButton={TextButton({exportWarnings=false;preparedExport=null;exportDraft.clear()}){Text("取消")}})
        if(pendingEnd!=null)BybusDialog(onDismissRequest={pendingEnd=null},title={Text("结束本次巡航？")},
            text={Text("游戏会保持当前页面，队伍和配置仍会保留。")},
            confirmButton={TextButton({CruiseService.endDisplayed(this@CruiseWorkspace,pendingEnd);pendingEnd=null}){Text("结束巡航",Modifier.guideTarget("结束巡航"),color=C.Error)}},
            dismissButton={TextButton({pendingEnd=null}){Text("取消")}})
        preview?.let previewBlock@{ result->
            val checked=remember(result,profiles){runCatching {
                if(result.data.has(CruiseBench.KEY))CruiseBench.validate(result.data)
                val model=AalcTeamTemplate.preparePreview(result)
                model to if(model.template==null)AutomationImportIdentity.duplicate(profiles,result) else null
            }}
            checked.exceptionOrNull()?.let { failure ->
                BybusDialog(guide="team-import", onDismissRequest={preview=null},title={Text("无法导入")},
                    text={Text(failure.message?:"请检查编队码和出战顺序")},
                    confirmButton={TextButton({preview=null}){Text("知道了")}})
                return@previewBlock
            }
            if(result!==benchReviewed && result.data.has(CruiseBench.KEY)) {
                CruiseBenchPicker(result.data,CruiseBench.active(result.data).toList(),true,{preview=null}){ids->
                    val adjusted=result.copy(data=CruiseBench.withPool(result.data,ids))
                    benchReviewed=adjusted
                    preview=adjusted
                }
                return@previewBlock
            }
            val (model,duplicate)=checked.getOrThrow()
            // A paused transfer still owns its slot. Let the user inspect the
            // actual import (including bench eligibility) without re-binding it.
            if(active) {
                BybusDialog(guide="team-import", onDismissRequest={preview=null},title={Text("预览导入配置")},text={
                    Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        Text("当前巡航任务已保留。结束任务后可保存这份配置。",color=C.Muted)
                        val count=CruiseBench.ids(result.data).size
                        if(count>0)Text("星光替补 · "+count+" 个人格",color=C.Accent)
                        CruiseImportPreview(result,model)
                    }
                },confirmButton={TextButton({preview=null}){Text("关闭预览")}})
                return@previewBlock
            }
            val template=model.template
            if(template!=null) {
                ImportTeamStrategyDialog(template,profiles,busy,active,dismiss={preview=null},
                    sync={preview=null;requestTeamRefresh=true},withCode={preview=it}) {target->
                    if(!busy&&!active) {
                        busy=true
                        val current=draft
                        scope.launch {
                            runCatching {withContext(Dispatchers.IO){
                                val updated=store.applyTemplate(target,template,current)
                                updated to runCatching{template.taskOffer(updated)}
                            }}.onSuccess { (team,offer)->
                                profiles=profiles.map{if(it.id==team.id)team else it}
                                saveDraft(current.copy(profile=team.id,plan=CruiseTeams.selectPlan(team,current.plan),presetId=null))
                                clearQuickDraft()
                                error=null
                                notice="已将策略应用到「${team.displayName}」"
                                offer.onSuccess{if(it!=null){importPrompt=true;reuseTeam=true;importedTeam=null;importedTasks=it}}
                                    .onFailure{error="已保存策略，附带任务无法载入"}
                            }.onFailure {error=it.message?:"无法导入策略"}
                            preview=null
                            busy=false
                        }
                    }
                }
                return@previewBlock
            }
            fun saveImport(forceNew:Boolean) {if(busy)return;busy=true;scope.launch {
                runCatching {withContext(Dispatchers.IO){
                    val saved=store.import(result,forceNew=forceNew)
                    saved to runCatching{CruiseTeams.importOffer(saved,result)}
                }}.onSuccess {(it,offer)->
                    refresh();preview=null
                    if(it.kind!=AalcImportKind.ThemeWeights) {
                        offer.onSuccess { incoming->
                            if(incoming!=null) {
                                importPrompt=true;reuseTeam=duplicate!=null&&!forceNew
                                importedTeam=if(reuseTeam&&result.data.has("_bybus_plan"))result.data else null
                                importedTasks=incoming
                            } else selectProfile(it)
                        }.onFailure { error="队伍已保存，附带任务无法载入" }
                    }
                    notice=if(duplicate!=null&&!forceNew)"已沿用「${it.displayName}」" else "已导入「${it.displayName}」"
                }.onFailure {error=it.message?:"导入失败，请检查队伍数据";preview=null}
                busy=false
            }}
            if(duplicate!=null)CruiseDuplicateDialog(duplicate.displayName,busy=busy,dismiss={if(!busy)preview=null},reuse={saveImport(false)},create={saveImport(true)})
            else BybusDialog(guide="team-import", onDismissRequest={preview=null},title={Text("确认导入",Modifier.guideTarget("确认导入"))},text={CruiseImportPreview(result,model)},
                confirmButton={TextButton({saveImport(false)},enabled=!busy){Text("导入")}},dismissButton={TextButton({preview=null}){Text("取消")}})
        }
        when {
            review!=null->CruiseReview(CruiseShelf.taskChange(review!!),review,{review=null},error={error=it})
            !busy->PendingTeamChoice(task,dismissedDuplicate,{dismissedDuplicate=it},::returnToGame,{error=it})
        }
        if(codeDialog)BybusDialog(guide="team-import", onDismissRequest={if(!busy)codeDialog=false},title={Text(if(weights)"主题包分享码" else "导入编队")},
            text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(code,{if(it.length<=AalcImport.MAX_BYTES){code=it;codeError=null}},Modifier.fillMaxWidth().guideTarget("粘贴编队码"),minLines=2,maxLines=4,
                    enabled=!busy,isError=codeError!=null,textStyle=MaterialTheme.typography.bodyMedium,shape=RoundedCornerShape(16.dp),
                    placeholder={Text(if(weights)"粘贴主题权重码或 BB- 短码" else "粘贴编队码、BYBUS 码或 BB- 短码",style=MaterialTheme.typography.bodyMedium)})
                if(CruiseOnlineShare.isOnline(code))Text("继续后从 bybus.org 读取配置，确认前不会保存。",color=C.Muted)
                codeError?.let{Text(it,style=MaterialTheme.typography.bodyMedium,color=C.Error)}
            }},
            confirmButton={TextButton(enabled=code.isNotBlank()&&!busy,onClick={busy=true;scope.launch {
                runCatching {withContext(Dispatchers.IO){CruiseOnlineShare().preview(importer,code,weights)}}
                    .onSuccess {preview=it;codeDialog=false;codeError=null}.onFailure {codeError=it.message}
                busy=false
            }}){Text(if(busy)"正在读取" else "继续")}},dismissButton={TextButton({codeDialog=false},enabled=!busy){Text("取消")}})
        pendingDelete?.let {profile->BybusDialog(onDismissRequest={pendingDelete=null},title={Text("删除这份配置？")},text={Text(profile.displayName)},
            confirmButton={TextButton({scope.launch {withContext(Dispatchers.IO){store.delete(profile.id)}
                if(draft.profile==profile.id)saveDraft(draft.copy(profile=null));refresh();pendingDelete=null}}){Text("删除",color=C.Error)}},
            dismissButton={TextButton({pendingDelete=null}){Text("取消")}})}
    }
    }

@Composable internal fun CruisePanel(modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit) {
    Surface(modifier.fillMaxWidth(),color=C.Panel,shape=RoundedCornerShape(18.dp)) {
        androidx.compose.runtime.CompositionLocalProvider(com.example.limbuszhcn.ui.theme.LocalPanelInset provides 16.dp) {
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
        }
    }
}
@Composable internal fun CruiseActionPair(first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit) {
    val scale=LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if(maxWidth<(260f*scale).dp)Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            first(Modifier.fillMaxWidth());second(Modifier.fillMaxWidth())
        } else Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            first(Modifier.weight(1f));second(Modifier.weight(1f))
        }
    }
}
@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun CruiseTaskControls(paused:Boolean,onPause:()->Unit,onReturn:()->Unit,onEnd:()->Unit,gameRunning:Boolean?=null) {
    CruiseActionPair({sizing->FilledTonalButton(if(paused)onReturn else onPause,sizing.heightIn(min=48.dp),enabled=!paused||gameRunning!=null){
        Text(if(paused)CruiseRecovery.gameAction(gameRunning) else "暂停",modifier=Modifier.fillMaxWidth(),textAlign=androidx.compose.ui.text.style.TextAlign.Center,style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.Medium,maxLines=1,softWrap=false)
    }},{sizing->OutlinedButton(onEnd,sizing.heightIn(min=48.dp)){Text("结束",modifier=Modifier.fillMaxWidth(),textAlign=androidx.compose.ui.text.style.TextAlign.Center,style=MaterialTheme.typography.bodyMedium,color=C.Error,maxLines=1)}})
}
@Composable internal fun SectionTitle(icon:CruiseIcon,title:String,subtitle:String?=null) {
    Row(Modifier.guideTarget(title),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        CruiseIconTile(icon)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Text(title,style=MaterialTheme.typography.titleMedium)
            subtitle?.let {Text(it,style=MaterialTheme.typography.bodySmall,color=C.Muted)}
        }
    }
}
@Composable private fun CruiseHero(enabled:Boolean,active:Boolean,task:JSONObject?) {
    val running=active&&task?.optString("status")!="paused"
    val completed=enabled&&!active&&task?.optString("status")=="done"
    val orderStopped=enabled&&!active&&task?.optBoolean("orderInterrupted")==true
    val rotation=if(running)rememberInfiniteTransition(label="巡航状态").animateFloat(0f,360f,
        infiniteRepeatable(tween(9000,easing=LinearEasing)),label="指南针") else null
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(C.AccentSoft,C.Panel)))) {
        Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(C.Background.copy(alpha=.7f)),contentAlignment=Alignment.Center) {
                CruiseGlyph(if(completed)CruiseIcon.Check else if(active&&!running)CruiseIcon.Pause else CruiseIcon.Compass,C.Accent,Modifier.size(25.dp).graphicsLayer {rotationZ=rotation?.value?:0f})
            }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                AnimatedContent(if(active)if(running)"巡航运行中" else "巡航已暂停" else if(completed)"巡航已完成" else if(orderStopped)"队伍顺序未同步" else if(enabled)"准备出发" else "巡航未启用",label="巡航标题") {
                    Text(it,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
                }
                if(active)task?.let(CruiseProgress::location)?.let {
                    Text(it,style=MaterialTheme.typography.titleMedium,color=C.Accent)
                }
                if(active||completed||orderStopped)task?.optString("label")?.takeIf{it.isNotBlank()}?.let {
                    Text(it,style=MaterialTheme.typography.bodySmall,color=C.Muted)
                }
            }
        }
    }
}
