package com.example.limbuszhcn.automation

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.staggeredgrid.*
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
    private val store by lazy { AutomationStore(File(filesDir,"automation")) }
    private val runtime by lazy { AutomationStore(File(filesDir,"automation-runtime")) }
    private val settings by lazy { CruiseSettings(this) }
    private val importer by lazy { AalcImport(JSONObject(assets.open("automation/aalc-v1.6.2-schema.json").bufferedReader().use { it.readText() })) }
    private var resumed by mutableIntStateOf(0)
    private var requestedTab by mutableIntStateOf(0)
    private var tabRequestSerial by mutableIntStateOf(0)
    private var showPresets by mutableStateOf(false)
    private val teamEdits by viewModels<CruiseTeamEdits>()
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
        setContent { LimbusZhCNTheme { Content() } }
    }
    override fun onResume() {
        super.onResume();resumed++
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
        requestedTab=if(requestedEditProfile!=null)1 else intent.getIntExtra("tab",defaultTab).coerceIn(0,2)
        showPresets=requestedEditProfile==null&&intent.getBooleanExtra("presets",false)
    }
    private fun observe(minutes:Int)=runtime.write("observe.json",JSONObject().put("schema",1)
        .put("untilElapsed",if(minutes>0)SystemClock.elapsedRealtime()+minutes*60_000L else 0))
    private val gameRuntime by lazy {com.example.limbuszhcn.container.AndroidContainerRuntimeFactory.create(applicationContext,filesDir.toPath().resolve("container-workspace"))}
    private fun returnToGame() {lifecycleScope.launch {
        val task=withContext(Dispatchers.IO){CruiseService.snapshot(this@AutomationActivity)}
        if(CruiseRecovery.unfinished(task)) {
            startActivity(CruiseLaunch.gameIntent(this@AutomationActivity,requireNotNull(task).getString("id")))
            finish()
        }
    }}

    @OptIn(ExperimentalFoundationApi::class,ExperimentalLayoutApi::class)
    @Composable private fun Content() {
        val scope=rememberCoroutineScope()
        val pager=rememberPagerState(initialPage=if(requestedTab==2)3 else requestedTab){4}
        val enabled=rememberCruiseEnabled()
        var profiles by remember {mutableStateOf(emptyList<AutomationProfile>())}
        var profilesLoaded by remember {mutableStateOf(false)}
        var draft by remember {mutableStateOf(CruisePresetSelection.load(this@AutomationActivity))}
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
                if(CruisePresetSelection.affectsDraft(key))draft=CruisePresetSelection.load(this@AutomationActivity)
            }
            settings.preferences.registerOnSharedPreferenceChangeListener(listener)
            onDispose { settings.preferences.unregisterOnSharedPreferenceChangeListener(listener) }
        }
        fun saveDraft(value:CruisePresetSelection.Draft) {
            draft=CruisePresetSelection.saveDraft(this@AutomationActivity,value)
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
        var clearTeams by remember {mutableStateOf(false)}
        var dailyCatalog by remember {mutableStateOf<JSONObject?>(null)}
        var requestDailyRead by remember {mutableStateOf(false)}
        val snackbar=remember {SnackbarHostState()}
        var nameCatalog by remember {mutableStateOf<FormationNameCatalog?>(null)}
        var pendingDelete by remember {mutableStateOf<AutomationProfile?>(null)}
        val editor=teamEdits.current
        fun editTeam(profile:AutomationProfile) {
            teamEdits.open(profile,CruiseTeams.editorPlan(profile,selected,nextPlan))
        }
        var remarkProfile by remember {mutableStateOf<AutomationProfile?>(null)}
        var pendingEnd by remember {mutableStateOf(false)}
        var codeDialog by remember {mutableStateOf(false)}
        var code by rememberSaveable {mutableStateOf("")}
        var weights by remember {mutableStateOf(false)}
        var busy by remember {mutableStateOf(false)}
        var history by remember {mutableStateOf<List<CruiseHistory.Entry>>(emptyList())}
        var task by remember {mutableStateOf<JSONObject?>(null)}
        var gameRunning by remember {mutableStateOf<Boolean?>(null)}
        var risk by remember {mutableStateOf(false)}
        var query by rememberSaveable {mutableStateOf("")}
        var category by rememberSaveable {mutableStateOf("全部")}
        var confirmPlan by remember(draft,nextPlan) {mutableStateOf(false)}
        var observationTask by remember {mutableStateOf<Pair<String,MirrorStrategy>?>(null)}
        var quickDraft by remember {mutableStateOf(runCatching {
            settings.preferences.getString("quick_setup_draft",null)?.let{CruisePlanSettings.parse(JSONObject(it))}
        }.getOrNull())}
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
                error=null;notice=null
            }.onFailure {error=it.message?:"无法应用队伍配置"}
        }
        val active=task?.optString("status") in setOf("waiting","running","recovering","paused")
        val presets=remember{CruisePresets(store)}
        if(showPresets)CruisePresetDialog(presets,profiles,active||busy,draft,{showPresets=false},{name->
            runCatching {
                val team=profiles.firstOrNull{it.id==draft.profile&&CruiseTeamBinding.real(it)}
                requireNotNull(team){"请先选择要绑定的队伍"}
                CruiseTeams.resolve(team)
                val saved=presets.save(name,team.id,draft.policy,nextPlan,System.currentTimeMillis())
                draft=CruisePresetSelection.apply(this@AutomationActivity,saved,profiles)
            }.fold({showPresets=false;notice="任务配置已单独保存";null},{it.message?:"配置未保存，请检查任务设置"})
        },{preset->
            if(!active&&!busy)runCatching{CruisePresetSelection.apply(this@AutomationActivity,preset,profiles)}.onSuccess {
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
            runCatching {withContext(Dispatchers.IO){CruiseService.begin(this@AutomationActivity,frozenPolicy,frozen,exitAfter=exit)}}
                .onSuccess {
                    val id=CruiseService.snapshot(this@AutomationActivity)?.optString("id")
                    if(!id.isNullOrBlank()) {
                        startActivity(CruiseLaunch.intent(this@AutomationActivity,id));finish()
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
        suspend fun refresh() {
            nameCatalog=withContext(Dispatchers.IO){FormationNameCatalog.parse(runtime.read("formation-names.json")?.optJSONObject("catalog"))}
            withContext(Dispatchers.IO){store.recoverNames(nameCatalog)}
            profiles=withContext(Dispatchers.IO){store.profiles()};profilesLoaded=true
            draft=CruisePresetSelection.load(this@AutomationActivity)
            if(draft.profile!=null&&profiles.none{it.id==draft.profile&&CruiseTeamBinding.real(it)}) {
                saveDraft(draft.copy(profile=null))
            }
            dailyCatalog=withContext(Dispatchers.IO){runtime.read("daily-catalog.json")}
        }
        var backupMenu by rememberSaveable {mutableStateOf(false)}
        LibraryBackupPicker(store,profiles.count{it.kind!=AalcImportKind.ThemeWeights},profilesLoaded&&!busy&&!active,backupMenu,
            {backupMenu=false},{busy=it;if(it){error=null;notice=null}},{error=it},{notice=it},{refresh()})
        suspend fun syncSavedTeams():Int=withContext(Dispatchers.IO) {
            store.syncGameTeams(requireNotNull(runtime.savedGameTeams()) {"还没有保存的游戏编队"})
        }
        CruiseTeamChangeReminder(editor==null && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),resumed) {
            scope.launch {refresh()}
        }
        LaunchedEffect(notice) {notice?.let{snackbar.showSnackbar(it,duration=SnackbarDuration.Short);notice=null}}
        fun cancelDailyRead(){requestDailyRead=false;if(quickDraft!=null)quickSetup=true}
        fun keepQuickDraft(plan:CruisePlanSettings){
            quickDraft=plan;settings.preferences.edit().putString("quick_setup_draft",plan.json().toString()).apply()
            quickSetup=false;requestDailyRead=true
        }
        fun clearQuickDraft(){quickDraft=null;settings.preferences.edit().remove("quick_setup_draft").apply()}
        if(requestDailyRead)BybusDialog(onDismissRequest=::cancelDailyRead,title={Text("读取采光关卡")},
            text={Text("进入游戏读取已解锁关卡、名称与连续运行上限，完成后自动返回。不会开始战斗或消耗模块。")},
            confirmButton={TextButton({requestDailyRead=false;startActivity(CruiseLaunch.catalogIntent(this@AutomationActivity))}){Text("开始读取")}},
            dismissButton={TextButton(::cancelDailyRead){Text("取消")}})
        if(requestTeamRefresh) BybusDialog(onDismissRequest={requestTeamRefresh=false},
            title={Text("读取游戏编队")},text={Text("读取游戏编队与名称后返回队伍页，游戏保留在后台。")},
            confirmButton={TextButton({requestTeamRefresh=false;startActivity(CruiseLaunch.syncIntent(this@AutomationActivity))}){Text("开始同步")}},
            dismissButton={TextButton({requestTeamRefresh=false}){Text("取消")}})
        LaunchedEffect(resumed) {
            withContext(Dispatchers.IO){runCatching{RetiredCruiseData.clear(filesDir)}}
            withContext(Dispatchers.IO){runCatching{CruiseInventory.syncLocal(this@AutomationActivity)}}
            runCatching {refresh()}.onFailure {error="保存的配置无法读取"}
            // Only the running service can complete a manual sync. A saved file may
            // predate the user's edit even when the activity has just resumed.

        }
        LaunchedEffect(task?.optString("id"),task?.optString("status"),resumed) {
            val completed=task?:return@LaunchedEffect
            if(completed.optBoolean("syncOnly") && completed.optString("status")=="done" &&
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
        LaunchedEffect(tabRequestSerial) {if(tabRequestSerial>0)pager.animateScrollToPage(if(requestedTab==2)3 else requestedTab)}
        LaunchedEffect(pager.currentPage){error=null;notice=null}
        LaunchedEffect(requestedEditProfile,profilesLoaded,pager.currentPage) {
            val profileId=requestedEditProfile?:return@LaunchedEffect
            if(!profilesLoaded||pager.currentPage!=1)return@LaunchedEffect
            requestedEditProfile=null
            intent.removeExtra("edit_profile")
            if(teamEdits.current!=null)return@LaunchedEffect
            val unfinished=withContext(Dispatchers.IO){CruiseRecovery.unfinished(CruiseService.snapshot(this@AutomationActivity))}
            val profile=profiles.firstOrNull{it.id==profileId&&CruiseTeamBinding.real(it)}
            when {
                unfinished -> error="当前巡航未结束，可以先查看队伍库"
                profile==null -> error="找不到要编辑的队伍"
                else -> editTeam(profile)
            }
        }
        LaunchedEffect(pager.currentPage) {while(true) {
            if(teamEdits.current==null && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !pager.isScrollInProgress) {
                val previous=inventory
                val update=withContext(Dispatchers.IO) {
                    val latest=CruiseInventory.load(this@AutomationActivity)
                    if(previous?.toString()==latest?.toString())null else latest to CruiseInventory.portraits(latest)
                }
                if(update!=null){inventory=update.first;portraits=update.second}
                val previousTask=task
                withContext(Dispatchers.IO) {runCatching {
                    val run=CruiseService.snapshot(this@AutomationActivity)?.let(CruiseProgress::uiSnapshot)
                    val today=if(pager.currentPage==3)CruiseHistory.today(runtime.read(CruiseHistory.FILE)) else history
                    Triple(today,if(previousTask?.toString()==run?.toString())previousTask else run,if(run!=null)gameRuntime.hasRunningGame() else false)
                }}.onSuccess {(today,run,running)->
                    gameRunning=running
                    if(history!=today)history=today
                    if(task===previousTask&&previousTask!==run)task=run
                }
            }
            delay(1400)
        }}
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
        CompositionLocalProvider(LocalCruiseInventory provides inventory,LocalTeamPortraits provides portraits) {
        observationTask?.let{edit->CruiseObservationPicker(edit.second,{observationTask=null}){value->
            scope.launch {runCatching{withContext(Dispatchers.IO){CruiseService.updateObservation(this@AutomationActivity,edit.first,value)}}
                .onSuccess{notice="观测设置已更新"}.onFailure{error=it.message}}
        }}
        Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
                val wide=maxWidth>=840.dp && maxWidth>maxHeight && LocalDensity.current.fontScale<=1.3f
                val gutter=if(maxWidth<400.dp)16.dp else 24.dp
                Column(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxWidth().padding(horizontal=gutter)) {
                    CruiseHeader("巡航",{finish()}) {Switch(enabled,{on->
                        if(on&&!settings.acknowledged)risk=true
                        else {settings.enabled=on;if(!on)CruiseService.end(this@AutomationActivity)}
                    })}
                    CruiseTabs(listOf("任务" to CruiseIcon.Plans,"队伍" to CruiseIcon.Crew,"状态" to CruiseIcon.Signal),
                        if(pager.currentPage==3)2 else minOf(pager.currentPage,1)){scope.launch {pager.animateScrollToPage(if(it==2)3 else it)}}
                    if(task?.has("teamDuplicate")==true&&dismissedDuplicate!=null)FilledTonalButton({dismissedDuplicate=null},Modifier.fillMaxWidth()){Text("处理重复编队")}
                    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth().padding(top=10.dp))
                    error?.let {Text(it,color=C.Error,style=MaterialTheme.typography.bodyMedium,modifier=Modifier.padding(vertical=10.dp))}
                    }
                    if(pager.currentPage in 1..2)CruiseLibraryTabs(
                        position={pager.currentPage-1+pager.currentPageOffsetFraction},
                        onTab={scope.launch{pager.animateScrollToPage(it+1)}})
                    HorizontalPager(pager,Modifier.weight(1f).fillMaxWidth(),verticalAlignment=Alignment.Top,
                        pageSpacing=0.dp,beyondBoundsPageCount=0,
                        flingBehavior=PagerDefaults.flingBehavior(state=pager,snapPositionalThreshold=.25f)) { page->
                        Box(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter) {
                        if(page==1||page==2)CruiseLibraryPage(profiles,selected,!active&&!busy,wide,
                            selectedTab=page-1,onBackup={backupMenu=true},
                            onSelect={profile->
                                if(profile.kind==AalcImportKind.ThemeWeights) {
                                    val chosen=profiles.firstOrNull{it.id==selected&&it.kind!=AalcImportKind.ThemeWeights}
                                    if(chosen==null)error="请先选择要配置的队伍" else scope.launch {
                                        busy=true
                                        runCatching {withContext(Dispatchers.IO) {
                                            val plan=nextPlan.copy(strategy=MirrorThemeImport.apply(nextPlan.strategy,profile.configuration))
                                            store.update(chosen.id,chosen.name,CruiseTeams.resolve(chosen),plan) to plan
                                        }}.onSuccess {(_,plan)->
                                            saveDraft(draft.copy(plan=plan))
                                            refresh();error=null;notice="卡包优先级已保存到「${chosen.displayName}」"
                                        }.onFailure{error=it.message}
                                        busy=false
                                    }
                                } else selectProfile(profile)
                            } ,onDelete={pendingDelete=it},canImport=!busy,importing=importingPost,onImport=::importPost,onFile={picker.launch(arrayOf("*/*"))},onCode={weights=it;code="";codeError=null;codeDialog=true},
                            onExport={exportProfile=it},onEdit=::editTeam,onRemark={remarkProfile=it},onGameSync={scope.launch {
                                    if(enabled && gameRunning==true){requestTeamRefresh=true;return@launch}
                                    busy=true
                                    runCatching{syncSavedTeams()}.onSuccess{count->notice="已载入 $count 支保存的编队";refresh()}
                                        .onFailure{if(enabled)requestTeamRefresh=true else error="还没有保存的编队，请启用巡航后读取"}
                                    busy=false
                                }},onGameRefresh={if(enabled)requestTeamRefresh=true else error="请先启用巡航"},onClear={clearTeams=true})
                        else LazyVerticalStaggeredGrid(columns=StaggeredGridCells.Fixed(if(wide)2 else 1),modifier=Modifier.fillMaxSize(),
                             contentPadding=PaddingValues(16.dp,16.dp,16.dp,28.dp),verticalItemSpacing=14.dp,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                            when(page) {
                                0->{
                                    item("hero",span=StaggeredGridItemSpan.FullLine) {CruiseHero(enabled,active,task)}
                                    item("presets",span=StaggeredGridItemSpan.FullLine) {
                                        FilledTonalButton({showPresets=true},Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp),contentPadding=PaddingValues(16.dp)) {
                                            CruiseGlyph(CruiseIcon.Plans,C.Accent,Modifier.size(22.dp));Spacer(Modifier.width(12.dp))
                                            Text("我的任务配置",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                                            Text("保存 / 切换",style=MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                    if(!active)item("setup",span=StaggeredGridItemSpan.FullLine) {
                                        CruiseStartSteps(profiles.any{it.id==selected&&CruiseTeamBinding.real(it)},!busy,
                                            {scope.launch{pager.animateScrollToPage(1)}},{quickSetup=true},{
                                                runCatching {CruiseTeams.resolve(profiles.firstOrNull{it.id==selected});nextPlan.plan(selected)}
                                                    .onSuccess{if(enabled)confirmPlan=true else error="请先启用巡航"}.onFailure{error=it.message}
                                            })
                                    }
                                    cruiseTaskOptions(nextPlan,!active&&!busy,wide,dailyCatalog,{if(enabled)requestDailyRead=true else error="请先启用巡航"},
                                        settlementLimit,{settlementLimit=it},{launchDraft(true)},
                                        members,teamHelm,selectedTeam?.let{team->{editTeam(team)}},teamSkips,{mirrorPage=it}) {
                                        saveDraft(draft.copy(plan=it))
                                    }
                                    item("run"){CruisePanel {
                                        SectionTitle(CruiseIcon.Compass,"本次巡航")
                                        val frozen=if(active)task?.optJSONObject("plan")?.let{runCatching{AutomationPlan.parse(it)}.getOrNull()} else null
                                        if(frozen!=null)CruisePlanSummary(frozen) else CruisePlanSummary(nextPlan)
                                        SourceTabs(listOf("winrate","damage"),if(active)task?.optString("policy",policy)?:policy else policy,{if(it=="winrate")"胜率优先" else "伤害优先"},"战斗方式",{if(!active)saveDraft(draft.copy(policy=it))})
                                        if(active) {
                                            Text(task?.optString("label").orEmpty(),color=C.Muted,style=MaterialTheme.typography.bodyMedium)
                                            CruiseContinueButton(task)
                                            CruiseActionPair({sizing->FilledTonalButton({returnToGame()},sizing,enabled=gameRunning!=null){Text(CruiseRecovery.gameAction(gameRunning))}},
                                                {sizing->OutlinedButton({pendingEnd=true},sizing){Text("结束",color=C.Error)}})
                                        } else Button(onClick={
                                            runCatching {CruiseTeams.resolve(profiles.firstOrNull{it.id==selected});nextPlan.plan(selected)}.onSuccess {confirmPlan=true}.onFailure {error=it.message}
                                        },enabled=enabled&&!busy&&profiles.any{it.id==selected&&it.kind!=AalcImportKind.ThemeWeights},modifier=Modifier.fillMaxWidth().heightIn(min=50.dp)) {
                                            CruiseGlyph(CruiseIcon.Start,C.OnPrimary,Modifier.size(18.dp));Spacer(Modifier.width(10.dp));Text(if(profiles.none{it.id==selected&&it.kind!=AalcImportKind.ThemeWeights})"请先选择队伍" else "开始巡航")
                                        }
                                    }
                                    }
                                    val chosen=profiles.firstOrNull {it.id==selected}
                                    item("team"){CruisePanel {
                                        SectionTitle(CruiseIcon.Crew,"队伍与策略")
                                        if(chosen!=null) {
                                            TeamArtStrip(chosen)
                                            CruiseTeamHeading(chosen)
                                            CruiseTeamActions(chosen,!active&&!busy,edit={editTeam(chosen)},
                                                manage={scope.launch{pager.animateScrollToPage(1)}},save={chooseTaskTeam=true},
                                                load={
                                                    importPrompt=false;reuseTeam=false
                                                    importedTasks=CruiseTeams.attachedTask(chosen,policy)
                                                })
                                        } else {
                                            Text("尚未选择队伍",color=C.Muted,style=MaterialTheme.typography.bodyMedium)
                                            FilledTonalButton({scope.launch {pager.animateScrollToPage(1)}},Modifier.fillMaxWidth().heightIn(min=48.dp)) {
                                                Text("选择队伍",style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.Medium)
                                            }
                                        }
                                    }
                                    }
                                }
                                3->{
                                    item("hero",span=StaggeredGridItemSpan.FullLine) {CruiseHero(enabled,active,task)}
                                    if(active)item("current-task"){CruisePanel {
                                        SectionTitle(CruiseIcon.Signal,"当前任务")
                                        Text(task?.optString("label").orEmpty(),style=MaterialTheme.typography.titleMedium)
                                        if(task?.optString("status")=="paused"&&task?.optBoolean("popupPaused")==true)
                                            task?.optJSONObject("popupLast")?.optString("description")?.takeIf{it.isNotBlank()}?.let {
                                                Text(it.replace(Regex("<[^>]*>"),""),style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                                            }
                                        Text(task?.let{CruisePlanRunner.progress(it)}?:"已进行 "+(task?.optInt("turns")?:0)+" 个回合",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                                        if(task?.has("plan")==true)Text("已用模块 ${task?.optInt("modulesUsed")?:0} · 狂气 ${task?.optInt("lunacyUsed")?:0}",style=MaterialTheme.typography.bodySmall,color=C.Muted)
                                        CruiseContinueButton(task)
                                        task?.takeIf(CruiseCompletion::editable)?.let { current->
                                            ToggleOption("本次完成后关闭 BYBUS",current.optBoolean(CruiseCompletion.EXIT),!busy){value->
                                                scope.launch {
                                                    val updated=withContext(Dispatchers.IO) {
                                                        CruiseService.setExitAfter(this@AutomationActivity,current.getString("id"),value)
                                                    }
                                                    if(!updated)error="任务已变化，请核对当前状态"
                                                }
                                            }
                                        }
                                        CruiseTaskControls(task?.optString("status")=="paused",
                                            {CruiseService.pause(this@AutomationActivity,"已暂停")},::returnToGame,{pendingEnd=true},gameRunning)
                                        val step=task?.optJSONObject("plan")?.let{runCatching{AutomationPlan.parse(it).steps.getOrNull(task!!.optInt("planStep"))}.getOrNull()}
                                        if(task?.optString("status")=="paused"&&step?.job==AutomationJob.Mirror)
                                            OutlinedButton({observationTask=task!!.getString("id") to MirrorStrategy.parse(step.options.optJSONObject("strategy"))},Modifier.fillMaxWidth()) {Text("调整饰品观测")}
                                    }
                                    }
                                    item("floating_controls") {CruiseDisplaySettings()}
                                    if(task?.has("plan")==true)item("earnings"){CruisePanel {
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
                                    item("history"){CruiseHistoryCard(history)}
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
                        runCatching {withContext(Dispatchers.IO){store.update(id,name,team,plan,nameCatalog)}}.onSuccess {
                            if(draft.profile==id)saveDraft(draft.copy(plan=plan))
                            teamEdits.close(editing)
                            refresh()
                            notice=if(it.configuration.has("_pendingGameNameParts"))"已保存，下次启动游戏时同步名称" else "队伍配置已保存"
                        }.onFailure{editing.error.value=it.message?:"无法保存配置"}
                        busy=false
                    }
                }
            }
        }
        MirrorEditorPage(mirrorPage,nextPlan,teamSkips,{mirrorPage=null}){saveDraft(draft.copy(plan=it))}
        if(quickSetup)CruiseQuickSetup(onDismiss={quickSetup=false;clearQuickDraft()},initial=quickDraft?:nextPlan,catalog=dailyCatalog,
            restored=quickDraft!=null||CruisePresetSelection.hasSaved(this@AutomationActivity),
            members=members,teamHelm=teamHelm,teamSkips=teamSkips,onReadCatalog=::keepQuickDraft,onApply={plan->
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
            fun export(aalc:Boolean):CruiseExport {
                val source=CruiseTeams.share(profile,selected,nextPlan,policy,
                    HelmDefaults.read(this@AutomationActivity),hasChoice && useCurrent)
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
            if(uploaded!=null)ShortCodeReady(uploaded){exportProfile=null}
            else BybusDialog(onDismissRequest={if(!copying)exportProfile=null},title={Text("导出")},
            text={Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text(profile.displayName,style=MaterialTheme.typography.titleSmall)
                ShareMethod(online,!copying){online=it;shareError=null}
                if(hasChoice)ToggleOption(if(useCurrent)"导出当前任务" else "导出队伍已存任务",useCurrent,!copying){
                    useCurrent=it;shareError=null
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
        if(exportWarnings)BybusDialog(onDismissRequest={exportWarnings=false;preparedExport=null;exportDraft.clear()},title={Text("导出前请留意")},
            text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)){preparedExport?.warnings?.forEach{Text(it,style=MaterialTheme.typography.bodyMedium)}}},
            confirmButton={TextButton({exportWarnings=false;preparedExport?.let{exportPicker.launch(it.name)}}){Text("继续导出")}},
            dismissButton={TextButton({exportWarnings=false;preparedExport=null;exportDraft.clear()}){Text("取消")}})
        if(confirmPlan) {
            var openingWarning by remember {mutableStateOf<String?>(null)}
            LaunchedEffect(nextPlan,selected) {
                openingWarning=if(nextPlan.mirror&&!nextPlan.strategy.spendStartStarlight)withContext(Dispatchers.IO) {
                    val frame=CruiseFrame.read(runtime.read("snapshot.json"),SystemClock.elapsedRealtime())
                    CruiseStartBuffs.startupWarning(frame,nextPlan.strategy)
                } else null
            }
            CruiseStartDialog(nextPlan,profiles.firstOrNull{it.id==selected},inventory,
                dismiss={settlementLimit=0;confirmPlan=false},start={exit->confirmPlan=false;launchDraft(false,exit)},
                openingWarning=openingWarning,settlementLimit=settlementLimit,onLimit={settlementLimit=it})
        }
        if(pendingEnd)BybusDialog(onDismissRequest={pendingEnd=false},title={Text("结束本次巡航？")},
            text={Text("游戏会保持当前页面，队伍和配置仍会保留。")},
            confirmButton={TextButton({CruiseService.end(this@AutomationActivity);pendingEnd=false}){Text("结束巡航",color=C.Error)}},
            dismissButton={TextButton({pendingEnd=false}){Text("取消")}})
        preview?.let previewBlock@{ result->
            val checked=remember(result,profiles){runCatching {
                if(result.data.has(CruiseBench.KEY))CruiseBench.validate(result.data)
                val model=AalcTeamTemplate.preparePreview(result)
                model to if(model.template==null)AutomationImportIdentity.duplicate(profiles,result) else null
            }}
            checked.exceptionOrNull()?.let { failure ->
                BybusDialog(onDismissRequest={preview=null},title={Text("无法导入")},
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
                BybusDialog(onDismissRequest={preview=null},title={Text("预览导入配置")},text={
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
            else BybusDialog(onDismissRequest={preview=null},title={Text("确认导入")},text={CruiseImportPreview(result,model)},
                confirmButton={TextButton({saveImport(false)},enabled=!busy){Text("导入")}},dismissButton={TextButton({preview=null}){Text("取消")}})
        }
        task?.takeIf{it.optString("status")=="paused"}?.optJSONObject("teamDuplicate")?.let { question->
            val token=task!!.optString("id")+":"+question.optString("request",question.optString("profile"))
            if(dismissedDuplicate!=token) {
                val rows=question.getJSONArray("matches")
                fun choose(slot:Int?) {if(busy)return;busy=true;scope.launch {
                    runCatching{withContext(Dispatchers.IO){CruiseService.chooseDuplicate(this@AutomationActivity,task!!.getString("id"),question.getString("profile"),slot)}}
                        .onSuccess{dismissedDuplicate=token;returnToGame()}.onFailure{error=it.message}
                    busy=false
                }}
                CruiseDuplicateDialog(question.optString("name"),true,(0 until rows.length()).map{rows.getJSONObject(it).let{r->r.getInt("id") to r.optString("name")}},
                    busy=busy,dismiss={if(!busy)dismissedDuplicate=token},reuse={choose(it)},create={choose(null)})
            }
        }
        if(codeDialog)BybusDialog(onDismissRequest={if(!busy)codeDialog=false},title={Text(if(weights)"主题包分享码" else "导入编队")},
            text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(code,{if(it.length<=AalcImport.MAX_BYTES){code=it;codeError=null}},Modifier.fillMaxWidth(),minLines=2,maxLines=4,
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
    companion object {const val ACTION="io.github.gravere.bybus.AUTOMATION"}
}

@Composable internal fun CruisePanel(modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit) {
    Surface(modifier.fillMaxWidth(),color=C.Panel,shape=RoundedCornerShape(24.dp)) {
        androidx.compose.runtime.CompositionLocalProvider(com.example.limbuszhcn.ui.theme.LocalPanelInset provides 20.dp) {
            Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp),content=content)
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
        Text(if(paused)CruiseRecovery.gameAction(gameRunning) else "暂停",modifier=Modifier.fillMaxWidth().basicMarquee(iterations=Int.MAX_VALUE),textAlign=androidx.compose.ui.text.style.TextAlign.Center,style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.Medium,maxLines=1,softWrap=false)
    }},{sizing->OutlinedButton(onEnd,sizing.heightIn(min=48.dp)){Text("结束",modifier=Modifier.fillMaxWidth(),textAlign=androidx.compose.ui.text.style.TextAlign.Center,style=MaterialTheme.typography.bodyMedium,color=C.Error,maxLines=1)}})
}
@Composable internal fun SectionTitle(icon:CruiseIcon,title:String,subtitle:String?=null) {
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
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
    val rotation=if(running)rememberInfiniteTransition(label="巡航状态").animateFloat(0f,360f,
        infiniteRepeatable(tween(9000,easing=LinearEasing)),label="指南针") else null
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(C.AccentSoft,C.Panel)))) {
        Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(C.Background.copy(alpha=.7f)),contentAlignment=Alignment.Center) {
                CruiseGlyph(if(completed)CruiseIcon.Check else if(active&&!running)CruiseIcon.Pause else CruiseIcon.Compass,C.Accent,Modifier.size(25.dp).graphicsLayer {rotationZ=rotation?.value?:0f})
            }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                AnimatedContent(if(active)if(running)"巡航运行中" else "巡航已暂停" else if(completed)"巡航已完成" else if(enabled)"准备出发" else "巡航未启用",label="巡航标题") {
                    Text(it,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
                }
                if(active)task?.let(CruiseProgress::location)?.let {
                    Text(it,style=MaterialTheme.typography.titleMedium,color=C.Accent)
                }
                if(active||completed)task?.optString("label")?.takeIf{it.isNotBlank()}?.let {
                    Text(it,style=MaterialTheme.typography.bodySmall,color=C.Muted)
                }
            }
        }
    }
}
