package com.example.limbuszhcn.mods

import android.content.Context
import android.os.SystemClock
import com.example.limbuszhcn.container.AndroidContainerRuntimeFactory
import com.example.limbuszhcn.container.SessionSnapshot
import com.example.limbuszhcn.container.VirtualAppSession
import org.json.JSONObject
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The game only follows atomic pointers to complete, verified, private generations. */
internal data class ModLivePointer(
    val generation: String?, val valid: Boolean = true, val revision: String = "",
) {
    val key: String get() = if (valid) generation ?: "off" else "invalid"
    companion object {
        private val id = Regex("[a-f0-9]{64}")
        private val revisionPattern = Regex("[a-f0-9]{32}")
        fun stamp(pointer: JSONObject): JSONObject =
            pointer.put("revision", java.util.UUID.randomUUID().toString().replace("-", ""))

        fun read(root: Path): ModLivePointer = try {
            val path = root.resolve("active.json")
            if (!Files.exists(path, NOFOLLOW_LINKS)) ModLivePointer(null)
            else {
                require(Files.isRegularFile(path, NOFOLLOW_LINKS) && Files.size(path) in 1..4096)
                val pointer = ModStore.readObject(path)
                require(pointer.optInt("schema") == 1 && pointer.opt("enabled") is Boolean)
                val active = if (pointer.getBoolean("enabled")) pointer.getString("generation") else null
                require(active == null || id.matches(active))
                val revision = if (pointer.has("revision")) pointer.getString("revision") else ""
                require(!pointer.has("revision") || revisionPattern.matches(revision))
                ModLivePointer(active, revision = revision)
            }
        } catch (_: Exception) { ModLivePointer(null, false) }
    }
}

/** One reader per guest. An in-flight read keeps its generation, even during a switch. */
internal class ModLiveGeneration(
    private val root: Path,
    private val load: (Path) -> ModRuntime = ModRuntime::openGeneration,
) {
    data class Selection(val key: String, val runtime: ModRuntime?, val accepted: Boolean, val epoch: Long = 0, val revision: String = "") {
        val portraitReceiptToken: String get() = "$key:$epoch"
    }
    @Volatile var selection = Selection("off", null, true)
        private set
    private var rejected: ModLivePointer? = null

    @Synchronized fun refresh(): Selection {
        val wanted = ModLivePointer.read(root)
        val key = wanted.key
        val sameContent = wanted.valid && key == selection.key && selection.accepted
        if (sameContent && wanted.revision == selection.revision) {
            rejected = null
            return selection
        }
        if (wanted == rejected) return selection
        val candidate = if (!wanted.valid) null else if (sameContent) selection
        else if (wanted.generation == null)
            Selection("off", null, true)
        else runCatching {
            Selection(key, load(root.resolve("generations").resolve(wanted.generation)), true)
        }.getOrNull()
        // Large bundles may take time to validate. Never publish an older
        // snapshot after a newer selection was requested during validation.
        if (ModLivePointer.read(root) != wanted) return selection
        if (candidate != null) {
            selection = candidate.copy(epoch = selection.epoch + 1, revision = wanted.revision)
            rejected = null
        } else {
            rejected = wanted
            selection = Selection(key, null, false, selection.epoch + 1, wanted.revision)
        }
        return selection
    }
}

/** Draws from older frames cannot acknowledge a newer or re-selected generation. */
internal class ModPortraitReceipt {
    private data class Snapshot(val token: String, val status: String)
    @Volatile private var last: Snapshot? = null

    fun record(wire: String, currentToken: String) {
        if (wire.length > 270) return
        val token = wire.substringBefore('|')
        if (token != currentToken) return
        val status = wire.substringAfter('|', "")
        if (status in states || status.startsWith("diag:") && status.length <= 180)
            last = Snapshot(token, status)
    }

    fun statusFor(token: String): String = last?.takeIf { it.token == token }?.status.orEmpty()

    companion object {
        private val states = setOf("waiting", "binding", "applied", "restored", "unsupported",
            "decode", "busy", "detail-applied", "detail-restored", "detail-waiting", "detail-unsupported")
    }
}

/** Native reports only named stages against the exact selection it inspected. */
internal class ModVoiceQaReceipt {
    private data class Snapshot(val token: String, val status: String)
    @Volatile private var last: Snapshot? = null

    fun record(wire: String, currentToken: String) {
        if (wire.length > 140 || wire.substringBefore('|') != currentToken) return
        val status = wire.substringAfter('|', "")
        if (status in states) last = Snapshot(currentToken, status)
    }
    fun statusFor(token: String): String = last?.takeIf { it.token == token }?.status.orEmpty()

    companion object {
        private val states = setOf("unselected", "binding", "bind-signature", "bind-span",
            "bind-branch", "bind-failed", "bind-pinvoke-span", "bind-pinvoke-branch",
            "awaiting-pinvoke", "pinvoke-observed-stock", "armed-pinvoke", "wrong-thread", "not-ready", "not-focused",
            "core-unavailable", "sample-open", "armed", "non-one-shot", "bus-group",
            "mixer-await-stock", "mixer-parent", "mixer-enumerate", "mixer-ambiguous",
            "mixer-bank-list", "mixer-bank-count", "mixer-bank-entry", "mixer-bus-count", "mixer-bus-list",
            "mixer-no-bus", "mixer-ancestor-neutral", "mixer-ancestor-nonneutral", "mixer-ancestor-controls-unproven", "mixer-lock", "mixer-ready", "mixer-unavailable", "mixer-changed",
            "event-state", "event-volume", "play-stage", "mute-failed", "original-failed",
            "unpause-failed", "committed", "interrupted", "restored")
    }
}

internal fun modReceiptGamePid(snapshot: SessionSnapshot): Int? =
    (snapshot.pids - snapshot.servicePids).singleOrNull()?.takeIf { it > 0 && snapshot.resumableTasks.isNotEmpty() }

private fun recentModReceiptForGame(receipt: JSONObject?, now: Long, gamePid: Int): Boolean =
    gamePid > 0 && receipt?.optInt("schema") == 2 && receipt.optInt("pid") == gamePid &&
        receipt.optLong("elapsed", -1).let { it in 1L..now && now - it <= 9_000L }

internal fun isCurrentModReceipt(receipt: JSONObject?, pointer: ModLivePointer, now: Long, gamePid: Int): Boolean =
    recentModReceiptForGame(receipt, now, gamePid) && receipt!!.optString("key") == pointer.key &&
        receipt.optString("revision") == pointer.revision

/** Validated selection receipts do not attest to any Unity asset having been drawn. */
internal fun modReceiptPendingState(receipt: JSONObject?, pointer: ModLivePointer, now: Long, gamePid: Int): ModLiveState? {
    if (!pointer.valid) return ModLiveState(false, "无法读取已保存的 Mod 选择，尚未确认当前游戏资源")
    if (!recentModReceiptForGame(receipt, now, gamePid))
        return ModLiveState(false, if (pointer.generation == null) "当前游戏进程尚未确认停用，不代表已还原"
            else "已保存选择，等待当前游戏进程确认")
    if (!isCurrentModReceipt(receipt, pointer, now, gamePid)) return ModLiveState(true, "等待游戏同步…")
    val current = requireNotNull(receipt)
    if (!current.optBoolean("accepted"))
        return ModLiveState(false, "新资源校验失败；已载入的资源不一定还原，请重启游戏后检查")
    val restart = listOfNotNull(
        "战斗资源".takeIf { current.optBoolean("battleRestartRequired") },
        "语音资源".takeIf { current.optBoolean("voiceRestartRequired") },
        "动画或整包资源".takeIf { current.optBoolean("sceneRestartRequired") },
    )
    return if (restart.isNotEmpty()) ModLiveState(false,
        "${restart.joinToString("、")}的选择已保存；需退出并重新启动游戏后核对，重进战斗不会切换这些资源")
    else null
}

internal fun modSavedSelectionMessage(item: ModStore.Package, on: Boolean): String {
    val choice = if (on) "已保存选用「${item.name}」" else "已保存停用「${item.name}」"
    return if (item.kinds.any { it in setOf(ModStore.Kind.APPEARANCE, ModStore.Kind.BUNDLE, ModStore.Kind.BANK) })
        "$choice。下次读取使用新资源，正在播放的内容会保留到结束。"
    else "$choice。游戏加载状态可在悬浮窗查看。"
}

internal class ModLiveGuest(private val root: Path, private val pid: Int) {
    private val loader = ModLiveGeneration(root)
    private val battleQa = com.example.limbuszhcn.BuildConfig.LOCAL_COMPLETE_BUNDLE_QA
    private val routes = ModReadRoutes(loader.refresh(),battleQa)
    fun resolveVoiceBank(path:String):String? = routes.voice(path)
    val hasAppearances get()=current?.hasAppearances==true
    fun resolveAppearance(path:String):String? = routes.appearance(path)
    fun resolveCacheRead(path:String):String? = routes.cached(path)
    val current: ModRuntime? get() = routes.active.runtime
    fun resolveBundle(path:String):String? = routes.bundle(path)
    private fun allowPortraitSource(path: String, active: ModRuntime?): Boolean =
        active?.hasSceneBundleAt(path.replace('\\','/'))!=true

    private var targetOwner:ModRuntime? = null
    private var cachedTargets:String? = null
    @Synchronized private fun portraitTargets(active: ModRuntime?): String? {
        if(targetOwner!==active) {
            cachedTargets=active?.portraitTargetShapes { allowPortraitSource(it, active) }
            targetOwner=active
        }
        return cachedTargets
    }

    val portraitKey: String? get() = routes.active.state.let {
        if (!portraitTargets(it.runtime).isNullOrEmpty()) it.key else null
    }
    fun portraitTargets(): String? = portraitTargets(current)
    fun portrait(name: String, width: Int, height: Int, raw: Boolean, cachedOnly: Boolean = false): String? {
        val active = current
        return active?.portrait(name, width, height, raw, cachedOnly) { allowPortraitSource(it, active) }
    }
    private val portraitReceipt = ModPortraitReceipt()
    private var sentPortraitReport = ""
    private val voiceReceipt = ModVoiceQaReceipt()
    private var sentVoiceReport = ""
    private var sentSidecarReport = ""
    private val sidecarReceipt = ModBattleSidecarReceipt()
    fun battleSidecarSelection(): String = routes.active.state.let {
        it.portraitReceiptToken + "|" + it.runtime?.battleSidecarQa().orEmpty()
    }
    fun reportBattleSidecarQa(wire: String) = sidecarReceipt.record(wire, portraitReceiptToken())
    fun voiceQaSelection(): String = routes.active.state.let { state ->
        state.portraitReceiptToken + "|" + state.runtime?.voiceSampleQa().orEmpty()
    }
    fun reportVoiceQa(wire: String) = voiceReceipt.record(wire, portraitReceiptToken())
    fun detailPortrait(): String? = current?.detailPortrait()
    fun portraitReceiptToken(): String = routes.active.state.portraitReceiptToken
    fun reportPortrait(wire: String) = portraitReceipt.record(wire, portraitReceiptToken())
    // Fixed numeric counters travel with the existing generation receipt. Never
    // access external storage or enqueue an I/O job from the render callback.
    @Volatile private var frameStats: Pair<String,String>? = null
    fun reportFrames(value:String) {
        val token=portraitReceiptToken()
        if(value==frameStats?.second && token==frameStats?.first)return
        if(validStats(value))frameStats=token to value
    }
    @Volatile private var effects: Pair<String,String>? = null
    fun reportEffects(wire: String) {
        val token=portraitReceiptToken()
        val payload=ModEffectsReceipt.currentPayload(wire,token) ?: return
        effects = token to payload
    }
    private var reported: ModLiveGeneration.Selection? = null
    private var lastReceipt = 0L
    private var sentAppearanceCount = -1
    private var sentVoiceCount = -1
    private var sentBundleCount = -1

    private fun tick() {
        val state = loader.refresh()
        if(closed.get())return
        val old=routes.active
        val route=routes.publish(state)
        if(state!=reported && (route.runtime?.requestedSheetNodes?:0)>0) runCatching {
            val rt=requireNotNull(route.runtime)
            android.util.Log.i("BybusMods","particle sheet prepared nodes="+rt.sheetNodes+"/"+rt.requestedSheetNodes+
                " bundles="+rt.sheetCount)
        }
        if(old.runtime?.hasAppearances!=route.runtime?.hasAppearances)onRoutesChanged?.invoke()
        val now = SystemClock.elapsedRealtime()
        val count=route.appearanceReads
        val banks=route.voiceReads
        val bundles=route.bundleReads
        val report = portraitReceipt.statusFor(state.portraitReceiptToken)
        val voiceQa = if (LocalModQaFlags.voice)
            voiceReceipt.statusFor(state.portraitReceiptToken) else ""
        val sidecar = if (LocalModQaFlags.battleSidecar)
            sidecarReceipt.statusFor(state.portraitReceiptToken) else ""
        if (reported != state || banks!=sentVoiceCount || bundles!=sentBundleCount || count!=sentAppearanceCount || report!=sentPortraitReport || voiceQa!=sentVoiceReport ||
            sidecar!=sentSidecarReport || now - lastReceipt >= 4_000L) {
            ModStore.writeJson(root.resolve(RECEIPT), JSONObject().put("schema", 2)
                .put("pid", pid).put("key", state.key).put("revision", state.revision)
                .put("accepted", state.accepted).put("portrait",report)
                .put("appearanceRequests",count).put("appearanceResources",route.runtime?.appearanceCount?:0)
                .put("particleSheetReads",route.runtime?.sheetReads?:0).put("particleSheets",route.runtime?.sheetCount?:0)
                .put("frames",frameStats?.takeIf { it.first==state.portraitReceiptToken }?.second)
                .put("effects",effects?.takeIf { it.first == state.portraitReceiptToken }?.second)
                .apply { if (LocalModQaFlags.voice) {
                    put("voiceQaSelected", state.runtime?.voiceSampleQa() != null)
                    put("voiceQa", voiceQa)
                } }
                .apply { if (LocalModQaFlags.battleSidecar) {
                    put("sidecarSelected", state.runtime?.battleSidecarQa() != null)
                    put("sidecarQa", sidecar)
                } }
                .put("voiceFiles",route.runtime?.bankCount?:0).put("voiceReads",banks)
                .put("bundleFiles",route.runtime?.bundleCount?:0).put("bundleReads",bundles)
                .put("elapsed", now))
            sentAppearanceCount=count
            sentVoiceCount=banks
            sentBundleCount=bundles
            sentPortraitReport=report
            sentVoiceReport=voiceQa
            sentSidecarReport=sidecar
            if (reported != state)
                android.util.Log.i("BybusMods", "runtime_generation=${state.key.take(12)} accepted=${state.accepted} pid=$pid")
            reported = state
            lastReceipt = now
        }
    }

    private val closed=java.util.concurrent.atomic.AtomicBoolean()
    val isClosed get()=closed.get()
    private val pending=java.util.concurrent.atomic.AtomicBoolean()
    private var onRoutesChanged:(()->Unit)?=null
    private var onClosed:(()->Unit)?=null
    private val worker=Executors.newSingleThreadScheduledExecutor { fn ->
        Thread(fn,"BYBUS-Mod-Reload").apply { isDaemon=true;priority=Thread.MIN_PRIORITY }
    }
    fun close() {
        if(closed.compareAndSet(false,true))worker.shutdown()
    }
    private fun checkGate() {
        if(closed.get())return
        if(!ExtensionGate.MODS.enabled(root.parent)) {
            close()
            onClosed?.invoke()
            return
        }
        runCatching { tick() }
    }
    fun invalidate() {
        if(!closed.get() && pending.compareAndSet(false,true))try {
            worker.execute { pending.set(false);checkGate() }
        }catch(_:java.util.concurrent.RejectedExecutionException){pending.set(false)}
    }
    fun start(onChanged:()->Unit={},onClosed:()->Unit) {
        this.onRoutesChanged=onChanged
        this.onClosed=onClosed
        worker.scheduleWithFixedDelay(::checkGate,0L,900L,TimeUnit.MILLISECONDS)
    }
    companion object { const val RECEIPT = "live-receipt.json" }
}

private val framePattern = Regex("[0-9]{1,10}(,[0-9]{1,10}){18}")
internal fun validStats(raw:String):Boolean = raw.length in 37..208 && framePattern.matches(raw)

// Capture only the numeric counters from the last acknowledged generation.
// A host restart can leave an older receipt. Label the PID and receipt time;
// never present it as proof the current game or selection is running.
internal fun lastSkinFrameReport(root: Path): String? = runCatching {
    val file=root.resolve(ModLiveGuest.RECEIPT)
    if(!Files.isRegularFile(file,NOFOLLOW_LINKS)||Files.size(file) !in 1L..65536L)return null
    val receipt=ModStore.readObject(file)
    if(receipt.optInt("schema")!=2||!receipt.optBoolean("accepted"))return null
    val pid=receipt.optInt("pid")
    val elapsed=receipt.optLong("elapsed",-1)
    val wire=receipt.optString("frames")
    if(pid<=0||elapsed<0||!validStats(wire))return null
    val counts=wire.split(',').map{ it.toLong().also { n->require(n in 0..0xffffffffL) } }
    val fields=listOf("generations","sameGenerationRefreshes","draws","matches","unresolved",
        "surfaceReuses","invisible","preloaded","consumed","maxUploadMs","missing",
        "attachFailures","bodySamples","bodyBound","reasonFlags","timelineFlags","directed")
    buildString {
        appendLine("source=last-accepted-receipt pid=$pid receiptUptimeMs=$elapsed")
        // The remaining two values are asset tags and are not exported.
        fields.forEachIndexed { i,label -> appendLine("$label=${counts[i]}") }
    }
}.getOrNull()

internal fun appearanceReadHint(receipt:JSONObject):String? {
    val resources=receipt.optInt("appearanceResources")
    val requested=receipt.optInt("appearanceRequests",-1)
    if(resources !in 1..4096 || requested !in 0..resources)return null
    return if(requested==0)"等待游戏读取 $resources 份外观资源"
        else "已向游戏提供 $requested / $resources 份外观资源"
}

internal fun resourceReadSummary(receipt:JSONObject):String? {
    fun summary(title:String,total:Int,count:Int):String? {
        if(total !in 1..4096 || count !in 0..total)return null
        return if(count==0)"$title · 等待游戏读取" else "$title · 已提供 $count / $total"
    }
    return listOfNotNull(
        summary("资源包",receipt.optInt("bundleFiles"),receipt.optInt("bundleReads",-1)),
        summary("语音",receipt.optInt("voiceFiles"),receipt.optInt("voiceReads",-1))
    ).joinToString("　").ifBlank{null}
}

internal data class ModLiveState(val syncing: Boolean, val message: String)

/** The launcher and overlay publish through the same transactional compiler. */
internal class ModLiveControls(context: Context) {
    private var lastEffects=""
    private var lastFrames=""
    private val app = context.applicationContext
    private val store = ModStore(app.filesDir.toPath().resolve("mods"))
    private val runtime by lazy { AndroidContainerRuntimeFactory.create(app,app.filesDir.toPath().resolve("container-workspace")) }
    fun list(): List<ModStore.Package> = store.list()
    fun setEnabled(id: String, enabled: Boolean): ModActivation.Result {
        check(ExtensionGate.MODS.enabled(store.root.parent)) { "Mod 已关闭" }
        if(store.list().any { it.id==id && it.font!=null }) {
            store.changeSelection({store.select(id,enabled)}) { GameFonts.stageLive(store) }
            return ModActivation.Result(0,0,emptyList(),null)
        }
        var result: ModActivation.Result? = null
        store.changeSelection({store.select(id,enabled)}) {
            result = ModActivation(store).prepareLocal { runtime.storage().resourceMigrationRoots() }
        }
        return checkNotNull(result)
    }
    fun runtimeState(): ModLiveState {
        val pointer = ModLivePointer.read(store.root)
        val key = pointer.key
        val receipt = runCatching { ModStore.readObject(store.root.resolve(ModLiveGuest.RECEIPT)) }.getOrNull()
        // ModLiveGuest runs in the main game process, not an ancillary guest.
        // Confirm the same live PID, rather than any running task plus a recent
        // receipt from a process that just exited with the same selection.
        val pid = runCatching { modReceiptGamePid(VirtualAppSession(app).snapshot()) }.getOrNull()
            ?: return ModLiveState(false, "未确认当前游戏进程，启动游戏后检查已保存的选择")
        if (ModLivePointer.read(store.root) != pointer) return ModLiveState(true, "等待游戏同步…")
        val now = SystemClock.elapsedRealtime()
        modReceiptPendingState(receipt, pointer, now, pid)?.let { return it }
        val acknowledged = requireNotNull(receipt)
        // Read only a fresh receipt of this exact process, when the user opens
        // the Mod overlay. No filenames, identifiers or in-game text.
        val frames=acknowledged.optString("frames")
        if(validStats(frames) && lastFrames!=frames) {
            android.util.Log.i("BybusMods","render pid=$pid counters=$frames")
            lastFrames=frames
        }
        if (LocalModQaFlags.voice && acknowledged.optBoolean("voiceQaSelected")) {
            val voiceQa = acknowledged.optString("voiceQa").ifEmpty { "no-native-poll" }
            return ModLiveState(false, "游戏已同步；语音只读诊断：$voiceQa")
        }
        if (LocalModQaFlags.battleSidecar && acknowledged.optBoolean("sidecarSelected")) {
            val sidecar = acknowledged.optString("sidecarQa").ifEmpty { "no-native-poll" }
            return ModLiveState(false, "游戏已同步；隔离包诊断：$sidecar")
        }
        val fx=acknowledged.optString("effects")
        if(ModEffectsReceipt.valid(fx) && fx!=lastEffects){
            lastEffects=fx
            android.util.Log.i("BybusMods","fx owners,matched,bound,gradients,textures,drawn=$fx")
        }
        ModEffectsReceipt.exactStatus(fx)?.let { return ModLiveState(false,it) }
        val info=acknowledged.optString("portrait")
        if(key!="off"&&info.startsWith("diag:"))return ModLiveState(false,"立绘诊断："+info.removePrefix("diag:"))
        if(key!="off" && acknowledged.optInt("voiceFiles")==0 && info in setOf("","waiting","restored")) {
            appearanceReadHint(acknowledged)?.let { return ModLiveState(false,it) }
        }
        val description=when(info) {
            // The receipt is a component readback, not confirmation of pixels
            // drawn by the current view (notably the animated detail portrait).
            "applied" -> if(key!="off") "游戏已同步；已提交立绘替换，部分详情页可能仍显示原图" else "已同步停用选择，尚未确认还原"
            "restored" -> if(key=="off") "游戏已同步关闭；已提交还原" else "游戏已同步；等待新立绘"
            "waiting" -> if(key!="off") "游戏已同步；等待对应立绘显示" else "已同步停用选择，尚未确认还原"
            "unsupported","decode" -> if(key!="off") "选择已同步；当前画面未能热刷新，尚未确认生效" else "已同步停用选择，尚未确认还原"
            "detail-applied" -> if(key!="off") "详情页换皮已应用" else "正在恢复原图"
            "detail-restored" -> "详情页已恢复原图"
            "detail-waiting" -> "已选用，等待对应人格详情页"
            "detail-unsupported" -> "当前详情页不满足热切换条件"
            "busy" -> "游戏已同步；离开战斗后再刷新立绘"
            else -> if(key=="off") "游戏已同步关闭；已加载内容不会强制卸载" else "选择已同步；等待游戏实际读取，尚未确认生效"
        }
        return ModLiveState(false,resourceReadSummary(acknowledged) ?: description)
    }
}
