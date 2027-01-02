package com.example.limbuszhcn

import com.example.limbuszhcn.update.GameOffer

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import com.example.limbuszhcn.ui.theme.PressKind
import com.example.limbuszhcn.ui.theme.craftPress
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.limbuszhcn.tracking.ProjectTrackingState
import com.example.limbuszhcn.tracking.ProjectSource
import com.example.limbuszhcn.update.GameUpdateSource
import kotlinx.coroutines.delay
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@OptIn(ExperimentalMaterial3Api::class,ExperimentalLayoutApi::class)
@Composable
internal fun LauncherScreen(
    state: LauncherUiState,
    projectState: ProjectTrackingState,
    appUpdateState: com.example.limbuszhcn.selfupdate.AppUpdateState,
    visible: Boolean,
    onCheckAppUpdate: () -> Unit,
    onDownloadAppUpdate: () -> Unit,
    onInstallAppUpdate: () -> Unit,
    onCancelAppUpdate: () -> Unit,
    onOpenAppRelease: () -> Unit,
    onLaunch: () -> Unit,
    onRefresh: () -> Unit,
    onUpdate: () -> Unit,
    onCheckGameUpdate: () -> Unit,
    onSelectGameSource: (GameUpdateSource) -> Unit,
    onOpenGamePage: (String) -> Unit,
    onOpenInstallSource: () -> Unit,
    onImportGame: () -> Unit,
    onInstallGame: () -> Unit,
    onCancelGameInstall: () -> Unit,
    onChangeGameMode: (Boolean) -> Unit = {},
    onImportPrivate: () -> Unit = {},
    onRepair: () -> Unit = {},
    onClearGameResources: () -> Unit = {},
    onMigration: () -> Unit,
    onExport: () -> Unit,
    onSettings: () -> Unit,
    onGoogleSettings: () -> Unit,
    onCheckGooglePayment: () -> Unit = {},
    onEnableGooglePayment: () -> Unit = {},
    onRefreshProject: () -> Unit,
    onSelectProjectSource: (ProjectSource) -> Unit,
    onOpenLink: (String) -> Unit,
    translationActions: TranslationActions = TranslationActions(),
    homeProjectSourceId: String? = null,
    onHomeProjectSource: (String?) -> Unit = {},
    onDismissAiCancellation: () -> Unit = {},
    onConfirmAiCancellation: () -> Unit = {},
    onAutomaticAppUpdates: (Boolean) -> Unit = {},
    dismissSheetsRequest: String? = null,
    communityRequest: Long = 0L,
    onDismissRootImport: () -> Unit = {},
    onContinueRootLaunch: () -> Unit = {},
    onCheckIndependent: () -> Unit = {},
    onDownloadIndependent: (GameOffer) -> Unit = {},
    onCancelIndependent: () -> Unit = {},
    onSwitchAccount:(com.example.limbuszhcn.container.ProfileAction)->Unit={},
    onRemoveIndependent:(Long)->Unit={},
    homeGame:HomeGame?=null,
    onAcknowledgeProblem:(LaunchProblem)->Unit={},
    onTicketReturn:suspend (Boolean)->Boolean={false}
) {
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    val portal=portalModel()
    val inbox=portal.inbox
    CommunityMonitor(portal,visible,sheet=="community"||inbox.floating)
    var consumedCommunityRequest by rememberSaveable {mutableLongStateOf(0L)}
    var parentSheets by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var confirmation by rememberSaveable { mutableStateOf<ConfirmedOperation?>(null) }
    var confirmZeroSource by rememberSaveable { mutableStateOf(false) }
    var requestedAiScope by remember { mutableStateOf<com.example.limbuszhcn.translation.AiScope?>(null) }
    var requestedAiEntries by remember { mutableStateOf<com.example.limbuszhcn.translation.AiEntryRequest?>(null) }
    var requestedCoverage by remember { mutableStateOf<com.example.limbuszhcn.translation.CoverageRequest?>(null) }
    var handledUpdatesRequest by rememberSaveable { mutableLongStateOf(0L) }
    var handledAiTaskRequest by rememberSaveable { mutableLongStateOf(0L) }
    var handledPreparationRequest by rememberSaveable { mutableLongStateOf(0L) }
    var hideAiLaunchProgress by remember { mutableStateOf(false) }
    var handledDismissRequest by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(dismissSheetsRequest) {
        if(dismissSheetsRequest!=null && dismissSheetsRequest!=handledDismissRequest) {
            handledDismissRequest=dismissSheetsRequest
            sheet=null;parentSheets=emptyList();confirmation=null;confirmZeroSource=false
            requestedAiScope=null;requestedAiEntries=null;requestedCoverage=null
        }
    }
    LaunchedEffect(state.aiPreparingLaunch) { if (!state.aiPreparingLaunch) hideAiLaunchProgress = false }
    LaunchedEffect(state.resourcePreparationRequest) {
        if (state.resourcePreparationRequest > 0 && state.resourcePreparationRequest != handledPreparationRequest) {
            handledPreparationRequest = state.resourcePreparationRequest
            parentSheets = emptyList()
            sheet = "resource-preparation"
        }
    }
    LaunchedEffect(state.updatesRequest) {
        if (state.updatesRequest > 0 && state.updatesRequest != handledUpdatesRequest) {
            handledUpdatesRequest = state.updatesRequest
            parentSheets = emptyList()
            sheet = "updates"
        }
    }
    // A game-requested update is a new check, even when a previous offer was cached.
    // Wait for cold-start detection; never initiate a download, switch or game exit here.
    var checkedGameRequest by rememberSaveable { mutableStateOf(0L) }
    LaunchedEffect(sheet, state.busy, state.gameRequestedCheck, state.independent) {
        val request=state.gameRequestedCheck
        if(sheet=="updates" && request>0 && request==state.updatesRequest && checkedGameRequest!=request &&
            !state.busy && state.container!=null) {
            checkedGameRequest=request
            if(state.independent && !state.gameInstallPending && state.gameInstallReview==null)onCheckIndependent()
        }
    }
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(state.aiTaskRequest) {
        if (state.aiTaskRequest > 0 && state.aiTaskRequest != handledAiTaskRequest) {
            handledAiTaskRequest = state.aiTaskRequest
            requestedAiScope = null; requestedAiEntries = null; requestedCoverage = null
            parentSheets = emptyList()
            sheet = "ai-translation"
        }
    }
    fun open(page: String) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        parentSheets = emptyList()
        sheet = page
    }
    fun openChild(page: String) {
        if(page=="community")inbox.expanded()
        if(page in parentSheets)parentSheets=parentSheets.take(parentSheets.indexOf(page))
        else sheet?.let { parentSheets = parentSheets + it }
        sheet=page
    }
    LaunchedEffect(communityRequest) {
        if(communityRequest>0L && communityRequest!=consumedCommunityRequest){
            consumedCommunityRequest=communityRequest
            inbox.resizing(ChatSize.Closed)
            inbox.initial()
            open("community")
        }
    }
    fun openPartner() {
        if (sheet == NetworkPartner.PAGE) return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        openChild(NetworkPartner.PAGE)
    }
    fun close() {
        if(sheet=="community")inbox.resizing(ChatSize.Closed)
        parentSheets=emptyList();sheet=null
    }
    fun smallChat() {
        parentSheets=emptyList();sheet=null
        inbox.resizing(ChatSize.Small)
    }
    fun openTask() {
        val destination = state.taskDestination()
        if (destination == "migration") onMigration() else {
            requestedAiScope = null
            requestedAiEntries = null
            requestedCoverage = null
            open(destination)
        }
    }
    fun openCoverage() {
        if (state.coverage.report != null || !state.canInspectCoverage) openChild("coverage")
        else if (!state.coverage.loading) translationActions.inspectCoverage()
    }
    fun openAiEntries(id: String?) {
        requestedAiScope = null; requestedAiEntries = null; requestedCoverage = null
        if (sheet != "ai-entries") openChild("ai-entries")
        translationActions.inspectAiEntries(id, false)
    }

    val context=androidx.compose.ui.platform.LocalContext.current
    val homePrefs=remember(context){context.getSharedPreferences("home_experience",android.content.Context.MODE_PRIVATE)}
    // Keep the chosen artwork across a configuration change. Only a fresh launch or
    // an explicit replay selects a new design. The idle state never draws a new lot.
    val visits=LocalFirstVisits.current
    val fx=rememberSaveable(saver=androidx.compose.runtime.saveable.listSaver<HomeFx,String>(
        save={listOf(it.style.name,it.silk.name,it.tour.toString())},
        restore={saved->HomeFx(homePrefs,::close,BrandStyle.entries.firstOrNull{it.name==saved.getOrNull(0)},
            Silk.entries.firstOrNull{it.name==saved.getOrNull(1)}).apply{
                tour=saved.getOrNull(2)?.toIntOrNull()?:-1
                if(visits!=null)first=tour<0 && !visits.seen(FirstVisits.HOME)
            }}
    )){HomeFx(homePrefs,::close).apply{if(visits!=null)first= !visits.seen(FirstVisits.HOME)}}
    var reviewLesson by rememberSaveable{mutableStateOf<String?>(null)}
    LaunchedEffect(reviewLesson){
        fx.teachingTabs=reviewLesson=="quick"
        fx.teachingTicket=reviewLesson=="game" || reviewLesson=="floating"
    }
    val review:(GuideEntry)->Boolean={entry->
        val key=entry.key
        when {
            key=="home" -> {fx.teach();true}
            key in setOf("quick","game","floating") -> {
                close();reviewLesson=key;true
            }
            key in GuideRoutes.panels -> {
                val target=GuideRoutes.panels.getValue(key)
                if(target!=sheet)openChild(target)
                reviewLesson=key;true
            }
            BuildConfig.CRUISE_AVAILABLE && entry.group in setOf("战斗领航","巡航与编队","镜像迷宫") -> {
                val route=GuideRoutes.workspace(entry)
                context.startActivity(android.content.Intent(context,com.example.limbuszhcn.automation.AutomationActivity::class.java)
                    .putExtra("tab",route).putExtra("lesson",key))
                true
            }
            else->false
        }
    }
    val launchWhenReady=rememberTicketLaunch(fx,state,onLaunch,onTicketReturn)
    var queueLaunch by remember { mutableStateOf(false) }
    LaunchedEffect(queueLaunch,state.busy,visible,fx.home,homeGame,sheet) {
        if(queueLaunch) {
            if(!visible || !fx.home || homeGame!=null || sheet!=null || (state.busy && !state.probing))queueLaunch=false
            else if(!state.busy) {
                queueLaunch=false
                if(state.canResumeGame || state.launchReady())launchWhenReady()
                else open("status")
            }
        }
    }
    val startTicket:()->Unit={if(state.probing)queueLaunch=true else launchWhenReady()}
    // A running process can precede the first embedded frame. Keep the same button and
    // timeline through that hand-off, but do not hold a failed/normal launch hostage.
    var attaching by remember { mutableStateOf(false) }
    LaunchedEffect(fx.portrait,state.busy,state.launchStep,state.failed,homeGame) {
        when {
            !fx.portrait || state.failed || homeGame!=null -> attaching=false
            state.busy -> attaching=state.launchStep==2
            attaching -> { kotlinx.coroutines.delay(5500);attaching=false }
        }
    }
    val holding=(homeGame!=null || attaching && fx.portrait && state.canResumeGame) && !state.failed
    val presented=if(launchWhenReady.preparing)
        state.copy(busy=true,launchStep= -1,stage="核对巡航任务",workProgress=WorkProgress())
    else if(homeGame?.returning==true)
        state.copy(busy=false,launchStep= -1,canResumeGame=!homeGame.ending).ticketPresentation()
        else if(holding && (!state.busy || state.probing))
        state.copy(busy=true,launchStep=2,stage="连接游戏画面",workProgress=WorkProgress())
        else state.ticketPresentation()
    androidx.compose.runtime.SideEffect { fx.useProfile(state.accounts?.active) }
    val currentFailure=state.launchProblem
    val previewFailure=homeGame?.displayProblem
    val warning=if(!visible || state.busy || state.importReview!=null || state.aiUpstreamOffer!=null ||
        state.aiCancelPrompt!=null || state.rootImportOffer || state.gameInstallConfirmation!=null ||
        state.gameInstallReview!=null || confirmation!=null || confirmZeroSource || reviewLesson!=null)null
        else currentFailure ?: previewFailure
    val guideAllowed=warning==null && homeGame==null && sheet==null && !state.busy && !fx.locked && !state.rootImportOffer && state.importReview==null &&
        state.aiCancelPrompt==null && state.aiUpstreamOffer==null && confirmation==null && !confirmZeroSource
    HomeAnimations(fx,visible,guideAllowed)
    TicketReadiness(fx,visible,homeGame)
    if(guideAllowed && visible && fx.tour>=0 && visits!=null){
        SideEffect { visits.mark(FirstVisits.HOME); fx.first=false }
    }
    LaunchedEffect(homeGame,homeGame?.split) {
        if(homeGame!=null) {
            fx.tour= -1
            fx.clock.snapTo(fx.style.duration.toFloat())
            homeGame.reveal(fx.style!=BrandStyle.Still)
        }
    }
    val visitsAllowed=visible && warning==null && reviewLesson==null && fx.tour<0 &&
        !fx.locked && !state.busy && !state.rootImportOffer && state.importReview==null &&
        state.aiCancelPrompt==null && state.aiUpstreamOffer==null && confirmation==null && !confirmZeroSource
    CompositionLocalProvider(LocalHomeFx provides fx,LocalLessonRoute provides review,
        LocalVisitVisible provides visitsAllowed, LocalPartnerPage provides ::openPartner) {
    val night=C.Background.luminance()<.5f
    Surface(Modifier.fillMaxSize(), color=if(night)C.Background else Color(0xfff5f6f2)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            if(homeGame?.split==true) {
                key(homeGame) { homeGame.Player(handleBack=visible && warning==null) }
                CommunityCompanion(monitor=false)
                return@BoxWithConstraints
            }
            // Use the space allocated to this window, including split screen.
            // Large text needs a wider column, not a smaller font.
            // While the guest takes focus Android can hide the system bars
            // for a few frames. Reserve their stable bounds through both legs.
            val homeInsets = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout).asPaddingValues()
            val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
            val usableWidth=(maxWidth-homeInsets.calculateLeftPadding(direction)-homeInsets.calculateRightPadding(direction)).value.coerceAtLeast(1f)
            val usableHeight=(maxHeight-homeInsets.calculateTopPadding()-homeInsets.calculateBottomPadding()).value.coerceAtLeast(1f)
            val layout=LauncherLayout.calculate(usableWidth,usableHeight,LocalDensity.current.fontScale)
            val workspace=WorkspaceGeometry.forWindow(usableWidth,usableHeight,LocalDensity.current.fontScale)
            val homeScroll = rememberScrollState()
            val playerDensity = LocalDensity.current
            val ticketWidth=((minOf(maxOf(layout.contentMaxWidth,workspace.width),usableWidth)-2*layout.margin).coerceAtLeast(1f)*playerDensity.density)
            val railFrame=Modifier.widthIn(max=layout.contentMaxWidth.dp).fillMaxWidth().padding(horizontal=layout.margin.dp)
            val footer: @Composable (String) -> Unit = { active -> when (active) {
                "app-update" -> if (appUpdateState.publicChannel) AppUpdateControls(appUpdateState, state, onDownloadAppUpdate, onInstallAppUpdate, onCancelAppUpdate, layout.detailPadding.dp)
                "translation" -> TranslationUpdateControls(state, {
                    val selected = state.sources.selected
                    if (selected.kind == "ai" && (selected.independent || selected.baseId != null && selected.baseId != "zero"))
                        openAiEntries(selected.id)
                    else if (selected.kind == "ai") onUpdate() else confirmation = ConfirmedOperation.Translation
                }, layout.detailPadding.dp)
                "project" -> if (!state.sources.selected.isOfficial) UpdateActionCard(null, Glyph.Translation,
                    busy = false, description = "选择都市零协会汉化", progressDescription = "",
                    horizontalPadding = layout.detailPadding.dp, action = "使用此汉化源",
                    actionEnabled = !state.busy, onAction = { confirmZeroSource = true })
            } }
            val body: @Composable (String) -> Unit = { active ->
                if (active=="community") {
                    CommunityPane(portal,::openChild,onOpenLink)
                } else if (active == NetworkPartner.PAGE) {
                    PartnerPage(onOpenLink)
                } else if (active == "mods") {
                    com.example.limbuszhcn.mods.ModsEntry()
                } else if (active == "coverage") {
                    TranslationCoveragePane(state, translationActions.inspectCoverage, translationActions.coverageEntries,
                        onTranslate = { scope -> requestedAiScope = scope; requestedAiEntries = null; requestedCoverage = null; openChild("ai-translation") },
                        readCount = translationActions.coverageCount, onSelected = { request ->
                            requestedAiScope = null; requestedAiEntries = null; requestedCoverage = request; openChild("ai-translation")
                        })
                } else if (active == "game-orientation") {
                    GameOrientationPane()
                } else if (active == "desktop-icon") {
                    DesktopIconPane()
                } else if (active == "portal" || active == "feedback") {
                    PortalPane(active=="feedback", state, ::openChild, onOpenLink)
                } else if (active == "repair") {
                    RepairPane(state, { confirmation = ConfirmedOperation.Repair }, onExport)
                } else if (active == "clear-data") {
                    ClearDataPane(state) { confirmation = ConfirmedOperation.ClearResources }
                } else if (active == "google") {
                    GooglePaymentPane(state, onCheckGooglePayment, onEnableGooglePayment,
                        onSettings = { onGoogleSettings() })
                } else if (active == "resource-preparation") {
                    ResourcePreparationPane(state, onCheck = onLaunch, onImport = onMigration)
                } else if (active == "project") {
                    ProjectDetails(projectState, onRefreshProject, onSelectProjectSource, onOpenLink,
                        launcher=state, onUpdate={if(state.sources.selected.isOfficial)confirmation=ConfirmedOperation.Translation else openChild("translation")},
                        onManage={openChild("translation")}, onCoverage=::openCoverage)
                } else if(active=="game-accounts") {
                    Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
                        GameAccountsPane(state,onSwitchAccount)
                        DetailActionSection("服务与权限") {
                            SheetAction(Glyph.Account,"Google 账号与付款",!state.busy,navigation=true) {
                                openChild("google")
                                onCheckGooglePayment()
                            }
                            DetailActionDivider()
                            SheetAction(Glyph.Battery,"后台运行",navigation=true) { close(); onSettings() }
                        }
                    }
                } else if (active == "updates") {
                    GameUpdatesPane(state, onCheckGameUpdate, onSelectGameSource, onOpenGamePage,
                        onOpenInstallSource, onImportGame, onInstallGame, onCancelGameInstall, onChangeGameMode, onImportPrivate,
                        onCheckIndependent, onDownloadIndependent, onCancelIndependent,onRemoveIndependent)
                } else if (active == "app-update") {
                    AppUpdatesPane(appUpdateState, onCheckAppUpdate, onOpenAppRelease, onAutomaticAppUpdates)
                } else if (active == "translation") {
                    TranslationSourcesPane(state, translationActions, onProject = { openChild("project") }, onCoverage = ::openCoverage,
                        onBaseUpdate = { id -> translationActions.inspectBaseUpdate(id); openChild("ai-base-update") }) {
                        requestedAiScope = null; requestedAiEntries = null; requestedCoverage = null; openChild("ai-translation")
                    }
                } else if (active == "ai-translation") {
                    AiTranslationPane(state, translationActions, onCoverage = ::openCoverage, requestedScope = requestedAiScope,
                        requestedEntries = requestedAiEntries, onEntries = ::openAiEntries, requestedCoverage = requestedCoverage)
                } else if (active == "ai-base-update") {
                    AiBaseUpdatePane(state, translationActions)
                } else if (active == "ai-entries") {
                    AiEntriesPane(state, translationActions, onBaseUpdate = { id -> translationActions.inspectBaseUpdate(id); openChild("ai-base-update") }) { request ->
                        requestedAiScope = null; requestedAiEntries = request; requestedCoverage = null; openChild("ai-translation")
                    }
                } else {
                    LauncherDetails(active, state, onGameStore = { openChild("updates") },
                        appUpdateAvailable = appUpdateState.updateAvailable, onSection = ::openChild, onLink = onOpenLink,
                        onAppUpdate = { openChild("app-update"); onCheckAppUpdate() },
                        onTranslation = { openChild("translation") },
                        onAi = { requestedAiScope = null; requestedAiEntries = null; openChild("ai-translation") },
                        onCoverage = ::openCoverage, onProject = { openChild("project") },
                        onMigration = onMigration, onRepair = { openChild("repair") },
                        onClearData = { openChild("clear-data") },
                        onDesktopIcon = { openChild("desktop-icon") },
                        onGameOrientation = { openChild("game-orientation") },
                        onExport = { close(); onExport() }, onSettings = { close(); onSettings() },
                        onGoogleSettings = { openChild("google"); onCheckGooglePayment() },
                        onRefresh = { if (active != "status") close(); onRefresh() }, onAbout = { openChild("about") })
                }
            }
            Column(Modifier.fillMaxSize().align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(C.Accent.copy(.035f),Color.Transparent,Color.Transparent)))
                .padding(homeInsets)
                .then(if (sheet != null || fx.tour>=0) Modifier.clearAndSetSemantics { } else Modifier),horizontalAlignment=Alignment.CenterHorizontally) {
                LauncherPager(homeScroll, sheet != null || warning!=null || reviewLesson!=null || fx.tour>=0, { open("tools") }, { open("about") }, game=homeGame,account=state.accounts?.active,geometry=workspace,railFrame=railFrame,
                    migrationAllowed=!state.busy && !state.probing && !state.canResumeGame && homeGame==null &&
                        !state.gameInstallPending && !state.ai.hasPendingTask, onMigrated=onRefresh,
                    onCommunity={if(sheet==null && fx.tour<0){inbox.expanded();open("community")}}, settings = {
                    val press=remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                    Box(Modifier.size(36.dp).spot("tools").guideTarget("设置与工具").craftPress(PressKind.Icon,source=press)
                        .clickable(interactionSource=press,indication=null,role=Role.Button){open("tools")}.semantics {
                            contentDescription="设置与工具"
                            if(appUpdateState.updateAvailable)stateDescription="有 BYBUS 新版本"
                        },contentAlignment=Alignment.Center) {
                        LauncherGlyph(Glyph.Settings,C.Accent,Modifier.size(19.dp))
                        if(appUpdateState.updateAvailable)UpdateDot(Modifier.align(Alignment.TopEnd).padding(5.dp))
                    }
                }, home = {
                    val bodyHeight = maxHeight
                    val run: @Composable (Modifier) -> Unit = { modifier ->
                        Column(modifier,horizontalAlignment=Alignment.CenterHorizontally) {
                            PrimaryAction(presented,startTicket,onRefresh,
                                onDetails={ if (state.busy || state.ai.hasPendingTask) openTask() else open(if (state.failed) "error" else "status") },
                                animated=visible && fx.home && sheet==null,attached=homeGame?.firstFrameReady==true && !homeGame.returning,holding=launchWhenReady.preparing || (holding && homeGame?.returning!=true),
                                onUpdates={ open("updates");onCheckGameUpdate() })
                        }
                    }
                    if(homeGame!=null) {
                        key(homeGame) {
                            CompositionLocalProvider(LocalDensity provides playerDensity) {
                                Box(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter) {
                                    Box(Modifier.widthIn(max=workspace.width.dp).fillMaxSize().padding(horizontal=workspace.margin.dp)) {
                                        val controls=remember(playerDensity,workspace.scale) {
                                            androidx.compose.ui.unit.Density(playerDensity.density*workspace.scale,playerDensity.fontScale)
                                        }
                                        CompositionLocalProvider(LocalDensity provides controls) {
                                            homeGame.Player(sheet==null && fx.home)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (homeGame?.entered!=true) {
                        val bodyPixels=with(LocalDensity.current){bodyHeight.toPx()}
                        val paperDensity=if(workspace.ticketScale>1f) androidx.compose.ui.unit.Density(
                            playerDensity.density*workspace.ticketScale,playerDensity.fontScale) else LocalDensity.current
                        CompositionLocalProvider(LocalDensity provides paperDensity) {
                            val paperWidth=with(LocalDensity.current){ticketWidth.toDp()}
                            val split=PassModel.tablet(androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp) && paperWidth>=606.dp
                            Column(Modifier.align(Alignment.TopCenter).widthIn(max=paperWidth).fillMaxSize().verticalScroll(homeScroll).heightIn(min=with(LocalDensity.current){bodyPixels.toDp()}),
                                horizontalAlignment=Alignment.CenterHorizontally,
                                verticalArrangement=if(split)Arrangement.Center else Arrangement.Top) {
                                Box(Modifier.widthIn(max=if(split)940.dp else if(layout.centeredDetails)468.dp else 340.dp).fillMaxWidth()) {
                                    HomeTicket(presented,projectState,homeProjectSourceId,onHomeProjectSource,
                                        status={open("status")},project={open("project")},sources={open("translation")},
                                        ai={id->open("translation");openAiEntries(id)},refresh=onRefreshProject,
                                        ready=state.launchReady(),split=split,game=homeGame,reviewing=launchWhenReady.covering,primary=run)
                                }
                            }
                        }
                        if(homeGame!=null)Box(Modifier.matchParentSize().pointerInput(homeGame) {
                            awaitPointerEventScope {
                                while(true)awaitPointerEvent().changes.forEach { it.consume() }
                            }
                        })
                    }
                }, pageBody = body, footer = footer)
            }
            if(visible && homeGame==null && sheet==null && warning==null && reviewLesson==null)
                IntroSkipTarget(fx)
            sheet?.let { page ->
                LauncherDetailSurface(layout, page, onDismiss = ::close,
                    compactContent = (page == "project" && projectState.loading && (if (projectState.source == com.example.limbuszhcn.tracking.ProjectSource.GitHub) projectState.github.snapshot == null else projectState.paratranz.snapshot == null)) ||
                        (page == "ai-entries" && state.ai.library.loading && state.ai.library.report == null) ||
                        (page == "coverage" && state.coverage.loading && state.coverage.report == null) || page == "ai-base-update",
                    communityTitle=if(inbox.page==InboxPage.Thread)inbox.peer?.name?:"私信" else inbox.heading,
                    minimize=if(page=="community" && portal.session.user!=null)::smallChat else null,
                    onBack = if(page=="community" && inbox.isChild)inbox::back else
                        parentSheets.lastOrNull()?.let { parent -> { sheet = parent; parentSheets = parentSheets.dropLast(1) } },
                    navigation = { active ->
                        val sections = listOf("translation", "coverage", "ai-translation", "project")
                        if (active in sections && parentSheets.lastOrNull() == "tools") {
                            Box(Modifier.padding(horizontal = layout.detailPadding.dp, vertical = 8.dp)) {
                                SourceTabs(sections, active, { when (it) {
                                    "translation" -> "来源"; "coverage" -> "覆盖"; "ai-translation" -> "AI"; else -> "项目"
                                } }, "汉化中心", { target ->
                                    requestedAiScope = null; requestedAiEntries = null; requestedCoverage = null
                                    sheet = target
                                })
                            }
                        }
                    }, footer = footer, content = body)
            }
            if(sheet!="community") {
                CommunityDock(portal.session,inbox,
                    visible && warning==null && reviewLesson==null && fx.tour<0 && !fx.locked &&
                        confirmation==null && !state.busy && !confirmZeroSource,
                    homeGame!=null,expand={openChild("community")},
                    open={target->inbox.resizing(ChatSize.Edge);openChild(target)},link=onOpenLink)
            }
            if(guideAllowed && visible) GuidedHome(fx)
            reviewLesson?.let{lesson->
                if(visible) {
                    val prep=GuideRoutes.beforeLaunch(lesson)
                    if(prep!=null && homeGame==null) {
                        if(fx.home)FeatureTour(GuideBook.find(lesson).copy(steps=prep),ticket=true){reviewLesson=null}
                    } else LauncherReview(lesson){reviewLesson=null}
                }
            }
        }
    }
    }
    // Keep the launch warning pending while its optional networking page is open.
    warning?.takeUnless { sheet == NetworkPartner.PAGE }?.let {problem->
        val source=if(state.runtimeStatus.earlyGameExit && problem.action==StartAction.Update)
            LaunchProblems.sourceHint(state.independent,state.installedVersion,state.desktopVersion) else null
        LaunchProblemDialog(if(source!=null)problem.copy(hint=source) else problem,openPartner=::openPartner,close={
            if(currentFailure!=null)onAcknowledgeProblem(problem) else homeGame?.acknowledgeDisplay(problem.id)
        },retry={
            when(problem.action){
                StartAction.Retry->{close();startTicket()}
                StartAction.Check->{open("status");onRefresh()}
                StartAction.Google->{open("google");onCheckGooglePayment()}
                StartAction.Update,StartAction.Import->{open("updates");onCheckGameUpdate()}
                StartAction.OriginalText->open("ai-entries")
                StartAction.Connect,StartAction.Return->homeGame?.retryDisplay(problem.id)
            }
        },repair={
            if(problem.translationImport) {
                open("translation")
                translationActions.import(null)
            } else open("repair")
        },feedback={open("feedback")})
    }
    state.importReview?.takeIf { !state.busy }?.let { review ->
        ImportCoverageDialog(review) { choice ->
            translationActions.chooseImportFill(choice)
            if (choice == com.example.limbuszhcn.translation.ImportFillChoice.Ai) {
                requestedAiScope = com.example.limbuszhcn.translation.AiScope.Missing
                requestedAiEntries = null; requestedCoverage = null; open("ai-translation")
            }
        }
    }
    state.aiUpstreamOffer?.let { offer ->
        AiUpstreamDialog(offer, state.ai.hasKey, !state.busy && !state.ai.settingsBusy,
            translationActions.chooseAiUpdate, { translationActions.chooseAiUpdate(null); requestedAiScope = null; open("ai-translation") })
    }
    state.aiCancelPrompt?.let { request ->
        LaunchedEffect(request, state.ai.running, state.ai.task?.id) {
            if (!request.matches(com.example.limbuszhcn.translation.AiTaskService.activeSessionId(), state.ai.task?.id)) onDismissAiCancellation()
        }
        AiTaskCancelDialog(onDismissAiCancellation, onConfirmAiCancellation,
            state.ai.task?.phase != com.example.limbuszhcn.translation.AiTaskPhase.Applying)
    }
    if (state.aiPreparingLaunch && !hideAiLaunchProgress) AiLaunchProgressDialog(state, translationActions.pauseAi) {
        hideAiLaunchProgress = true
        openTask()
    }
    if (confirmZeroSource) TranslationSourceSwitchDialog(com.example.limbuszhcn.translation.TranslationSources.OFFICIAL,
        !state.busy, { confirmZeroSource = false }) {
        confirmZeroSource = false
        translationActions.select("zero")
    }
    if (state.rootImportOffer) BybusDialog(guide="resource-preparation", onDismissRequest = onDismissRootImport,
        title = { Text("可以导入原版资源") },
        text = { Text("检测到 Root 环境。若原版已下载资源，可到「数据迁移」授权导入，减少重复下载。此提醒只显示一次。") },
        confirmButton = { TextButton(enabled = !state.busy, onClick = {
            onDismissRootImport()
            onMigration()
        }) { Text("去导入") } },
        dismissButton = { TextButton(enabled = !state.busy, onClick = onContinueRootLaunch) { Text("继续启动") } })
    confirmation?.let { operation ->
        OperationConfirmation(operation, enabled = !state.busy, onDismiss = { confirmation = null }) {
            confirmation = null
            if (!state.busy) when (operation) {
                ConfirmedOperation.Repair -> onRepair()
                ConfirmedOperation.ClearResources -> onClearGameResources()
                ConfirmedOperation.Translation -> onUpdate()
                else -> Unit
            }
        }
    }
}

// Keep the first and final frames local. The launcher also owns every settings
// page and the import flows, none of which depend on the paper moving.
@Composable
private fun TicketReadiness(fx:HomeFx,visible:Boolean,homeGame:HomeGame?) {
    val pendingRail=com.example.limbuszhcn.automation.LocalPendingCruise.current ?: return
    val ticketReady=PassModel.canPresentPending(fx.paperAtRest,fx.tour>=0,fx.first && fx.home,fx.locked)
    LaunchedEffect(pendingRail,fx.replay,ticketReady,visible,homeGame) {
        pendingRail.ticketReady=false
        if(!visible || !ticketReady || homeGame!=null)return@LaunchedEffect
        // The strips finish over the last tenth of the same ticket clock.
        // A restored composition must also submit its settled layout first.
        withFrameNanos{}
        if(android.animation.ValueAnimator.areAnimatorsEnabled())delay(90L)
        pendingRail.ticketReady=true
    }
}

internal fun LauncherUiState.launchReady()=container?.available==true && installedVersion!=null &&
    compatibility?.isSupported==true && nativeCompatibilityIssue==null

internal fun LauncherUiState.installationHint()=when {
    container==null -> "检测中"
    !independent && desktopDisabled -> "已停用"
    !independent && desktopArchived -> "已归档"
    !independent && desktopCopyOnly -> "可创建副本"
    !container.available || (!independent && desktopUnavailable) -> "待重新检测"
    else -> "等待安装"
}

internal fun LauncherUiState.readiness(ready:Boolean)=when {
    busy -> "正在准备"
    failed -> "需要检查"
    resourcePreparation!=null -> "待准备资源"
    canResumeGame -> "运行中"
    ready -> "已就绪"
    container==null -> "检测中"
    installedVersion==null -> installationHint()
    else -> "需要检查"
}

@Composable
private fun InstallationCard(state: LauncherUiState, upstreamTag: String?, modifier: Modifier,
                             onClick: () -> Unit) {
    val ready = state.launchReady()
    HomeSummaryCard(onClick, modifier) {
        SummaryHeading(Glyph.Progress,"运行状态",state.readiness(ready),ready)
        Spacer(Modifier.height(16.dp))
        InstallationRow(Glyph.Bus, if (state.independent) "游戏 · 独立副本" else "游戏",
            when { state.container == null -> "正在检测"; state.installedVersion == null -> state.installationHint();
                else -> state.installedVersionName ?: state.installedVersion.toString() },
            if (state.gameUpdate.newerSources(state.installedVersionName).isNotEmpty()) "有新版" else null)
        HorizontalDivider(Modifier.padding(start = 32.dp, top = 12.dp, bottom = 12.dp), color = C.Line)
        InstallationRow(Glyph.Translation, "本地汉化", state.translationLabel
            ?: if (state.resourcePreparation != null) "汉化尚未就绪" else "启动时准备汉化",
            if (state.sources.selected.isOfficial && (upstreamTag?.toLongOrNull() ?: 0L) >
                (state.translation?.version?.toLongOrNull() ?: Long.MAX_VALUE)) "待更新" else null)
    }
}

@Composable
private fun InstallationRow(icon: Glyph, title: String, value: String, status: String? = null,
                            action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        LauncherGlyph(icon, C.Muted, Modifier.size(20.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = C.Muted, style = MaterialTheme.typography.bodySmall)
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
        status?.let { Text(it, color = C.Accent, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.widthIn(max = 72.dp)) }
        action()
    }
}

@Composable
internal fun PrimaryAction(state: LauncherUiState, onLaunch: () -> Unit, onRefresh: () -> Unit, onDetails: () -> Unit, animated: Boolean, attached:Boolean=false, holding:Boolean=false, onUpdates: () -> Unit = onDetails) {
    val seconds = operationSeconds(state)
    val aiOperation = state.ai.running || state.taskPage == "ai-translation"
    val aiElapsed = aiElapsedMillis(state.ai.progress, state.ai.running)
    val feedback = rememberOperationFeedback(state)
    val missing = state.container?.available == true && state.installedVersion == null
    val canLaunch = state.container?.available == true && state.installedVersion != null &&
        state.compatibility?.isSupported == true && state.nativeCompatibilityIssue == null
    val needsDetection = state.container?.available != true
    val action = when {
        state.busy -> when (state.launchStep) {
            0 -> LaunchAction.Prepare; 1 -> LaunchAction.Translate; 2 -> LaunchAction.Starting; else -> LaunchAction.Working
        }
        state.canResumeGame -> LaunchAction.Resume
        state.container == null && !state.failed -> LaunchAction.Launch
        missing -> LaunchAction.GetGame
        needsDetection -> LaunchAction.Detect
        state.compatibility?.isSupported == false -> LaunchAction.DeviceStatus
        state.nativeCompatibilityIssue != null -> LaunchAction.NativeStatus
        !canLaunch -> LaunchAction.Status
        state.resourcePreparation != null -> LaunchAction.Resources
        state.failed -> LaunchAction.Retry
        else -> LaunchAction.Launch
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        LaunchButton(action, enabled = !holding, attached=attached,
            step = state.launchStep, animated = animated, feedback = feedback,
            status = if (state.busy && aiOperation) com.example.limbuszhcn.translation.compactAiTaskLabel(state.stage)
                else if (state.busy) state.stage else feedback?.title.orEmpty(), progressFraction = state.workProgress.fraction,
            progressText = if (!state.busy) "" else if (aiOperation) {
                val duration = com.example.limbuszhcn.translation.formatTaskDuration(if (state.ai.running) aiElapsed else seconds * 1000)
                if (state.workProgress.total > 0) "${state.workProgress.done}/${state.workProgress.total} · $duration" else duration
            } else (if (state.workProgress.total > 0)
                "${state.workProgress.done}/${state.workProgress.total} · ${((state.workProgress.fraction ?: 0f) * 100).toInt()}%"
                else if (state.launchStep in 0..2) "第 ${state.launchStep + 1}/3 步" else "处理中") + " · ${seconds}秒",
            onClick = { when { state.busy -> onDetails(); state.canResumeGame || state.container==null && !state.failed -> onLaunch(); missing -> onUpdates(); needsDetection -> onRefresh(); canLaunch -> onLaunch(); else -> onDetails() } })
        if (state.runtimeStatus.earlyGameExit && !state.busy && !state.canResumeGame &&
            !state.gameInstallPending && state.gameInstallReview == null) {
            OriginalGameRecovery(state, onUpdates)
        }
        if (!state.busy && state.ai.hasPendingTask) TextButton(onClick = onDetails) {
            Text("翻译已暂停 · 查看任务", style = MaterialTheme.typography.bodySmall)
        }
        if (state.failed && !state.busy) {
            TextButton(onClick = onDetails, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
                LauncherGlyph(Glyph.Info, C.Error, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("查看失败原因", color = C.Error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun rememberOperationFeedback(state: LauncherUiState): OperationFeedback? {
    var feedback by remember { mutableStateOf<OperationFeedback?>(null) }
    var wasBusy by remember { mutableStateOf(false) }
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(state.busy, state.failed) {
        val finished = wasBusy && !state.busy
        wasBusy = state.busy
        feedback = null
        if (finished && !state.failed) {
            feedback = completedOperationFeedback(state.stage)
            if (feedback != null) {
                delay(accessibility?.calculateRecommendedTimeoutMillis(4000L,
                    containsIcons = true, containsText = true, containsControls = false) ?: 4000L)
                feedback = null
            }
        }
    }
    return feedback.takeUnless { state.busy || state.failed }
}
