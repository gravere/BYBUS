package com.example.limbuszhcn

import android.app.PendingIntent
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.net.Uri
import android.util.AtomicFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

internal enum class DesktopIconStyle(val label: String, val alias: String, val drawable: Int) {
    Default("深绿", "LauncherDefault", R.mipmap.ic_launcher),
    Light("浅色", "LauncherLight", R.mipmap.ic_launcher_light),
    Dark("深色", "LauncherDark", R.mipmap.ic_launcher_dark),
    Wordmark("横排文字", "LauncherWordmark", R.mipmap.ic_launcher_wordmark),
    StackedWordmark("双行文字", "LauncherStackedWordmark", R.mipmap.ic_launcher_stacked_wordmark),
    Locomotive("火车头", "LauncherLocomotive", R.mipmap.ic_launcher_locomotive),
    FullLogo("组合标志", "LauncherFullLogo", R.mipmap.ic_launcher_full_logo);
    fun component(context: Context) = ComponentName(context.packageName, "com.example.limbuszhcn.$alias")
}

/** Built-in aliases change the application entry; personal images use a separately identified pinned shortcut. */
internal class DesktopIcons(private val context: Context) {
    private val pm = context.packageManager
    private val shortcuts get() = context.getSystemService(ShortcutManager::class.java)
    private val directory get() = File(context.filesDir, "desktop-icon").apply { mkdirs() }
    private val pinned get() = File(directory, "pinned.png")
    val images get() = DesktopImageStore(directory)
    val preferences get() = context.getSharedPreferences("desktop-icon", Context.MODE_PRIVATE)
    val pinSupported get() = shortcuts?.isRequestPinShortcutSupported == true

    fun customName(): String = preferences.getString("custom_name", null)?.takeIf { it.isNotBlank() } ?: "BYBUS"

    fun renameCustom(raw: String) = synchronized(LOCK) {
        val name = raw.trim()
        require(name.codePointCount(0, name.length) in 1..24 && name.none {
            Character.isISOControl(it) || it == '\u2028' || it == '\u2029'
        }) { "请输入 1–24 个字的桌面名称" }
        if (isCustomPinned()) {
            val bitmap = if (pinned.exists()) AtomicFile(pinned).openRead().use { BitmapFactory.decodeStream(it) } else null
            check(requireNotNull(shortcuts).updateShortcuts(listOf(shortcut(bitmap, selected(), name)))) {
                "桌面名称暂时无法更新，请稍后重试"
            }
            shortcuts?.enableShortcuts(listOf(CUSTOM_ID))
        }
        preferences.edit().putString("custom_name", name).apply()
    }

    fun selected(): DesktopIconStyle = DesktopIconStyle.entries.firstOrNull(::enabled) ?: DesktopIconStyle.Default
    private fun enabled(style: DesktopIconStyle): Boolean = when (pm.getComponentEnabledSetting(style.component(context))) {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> style == DesktopIconStyle.Default
        else -> false
    }

    fun select(style: DesktopIconStyle) = synchronized(LOCK) {
        val previous = selected()
        val states = DesktopIconStyle.entries.associateWith { pm.getComponentEnabledSetting(it.component(context)) }
        try {
            // Enable first. MainActivity itself is never disabled, so old explicit intents keep working.
            if (shortcuts?.pinnedShortcuts?.any { it.id == CUSTOM_ID } == true) {
                set(style, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
                reattachCustom(style)
            }
            applyStates(style)
            preferences.edit().putString("style", style.name).apply()
        } catch (error: Exception) {
            runCatching { set(previous, PackageManager.COMPONENT_ENABLED_STATE_ENABLED); reattachCustom(previous) }
            states.forEach { (item, state) -> runCatching { set(item, state) } }
            if (DesktopIconStyle.entries.none(::enabled)) runCatching { set(DesktopIconStyle.Default, PackageManager.COMPONENT_ENABLED_STATE_ENABLED) }
            throw IllegalStateException("桌面图标未能切换，原启动入口已保留", error)
        }
    }

    private fun set(style: DesktopIconStyle, value: Int) =
        pm.setComponentEnabledSetting(style.component(context), value, PackageManager.DONT_KILL_APP)

    private fun applyStates(style: DesktopIconStyle) {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            pm.setComponentEnabledSettings(DesktopIconStyle.entries.map {
                PackageManager.ComponentEnabledSetting(it.component(context),
                    if (it == style) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP)
            })
        } else {
            set(style, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
            DesktopIconStyle.entries.filter { it != style }.forEach { set(it, PackageManager.COMPONENT_ENABLED_STATE_DISABLED) }
        }
    }

    fun repairEntry() {
        val active = DesktopIconStyle.entries.filter(::enabled)
        if (active.isEmpty()) set(DesktopIconStyle.Default, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
        else if (active.size > 1) {
            val selected = active.firstOrNull { it.name == preferences.getString("style", null) } ?: active.first()
            reattachCustom(selected)
            applyStates(selected)
        }
    }

    fun readCustom(): Bitmap? = images.current()?.bitmap()

    fun importImage(uri: Uri): Bitmap {
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                require(output.size() + n <= 16 * 1024 * 1024) { "请选择不超过 16 MB 的图片" }
                output.write(buffer, 0, n)
            }
            output.toByteArray()
        } ?: error("无法读取所选图片")
        val png = com.example.limbuszhcn.translation.TranslationIcon.normalize(bytes, 384)
        images.import(png)
        return requireNotNull(readCustom()) { "图片读取失败" }
    }

    // Some launchers deduplicate by activity + label, not shortcut ID. Keep the custom
    // entry distinct from the preset application entry, without hiding either of them.
    internal fun shortcut(bitmap: Bitmap?, style: DesktopIconStyle, name: String = customName()) = ShortcutInfo.Builder(context, CUSTOM_ID)
        .setShortLabel(name)
        .setLongLabel(name)
        .setActivity(style.component(context))
        .setIcon(if (bitmap == null) Icon.createWithResource(context, style.drawable) else Icon.createWithBitmap(bitmap))
        .setIntent(Intent(context, MainActivity::class.java).setAction(CUSTOM_DESKTOP_ACTION)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
        .build()

    fun requestCustom(): String = synchronized(LOCK) {
        check(pinSupported) { "当前桌面不支持添加自定义图标，可以使用上面的内置样式" }
        val source = requireNotNull(images.current()) { "请先选择图片" }
        val image = requireNotNull(source.bitmap()) { "图片读取失败，请重新选择" }
        val manager = requireNotNull(shortcuts)
        val entry = shortcut(image, selected())
        val alreadyPinned = manager.pinnedShortcuts.any { it.id == CUSTOM_ID }
        if (alreadyPinned) {
            check(manager.updateShortcuts(listOf(entry))) { "桌面暂时无法更新图标，请稍后重试" }
            manager.enableShortcuts(listOf(CUSTOM_ID))
            atomicWrite(pinned, source.file.readBytes())
            preferences.edit().putString("applied_image", source.id).remove("pending_request")
                .remove("pending_image").putLong("pinned_at", System.currentTimeMillis()).apply()
            "已更新桌面上的自选图标"
        } else {
            // Some OEM launchers silently discard a new entry with the app's label.
            // Only the initial add request needs a distinct label; after confirmation
            // update this same shortcut to the name the user chose, including BYBUS.
            val initialName = customName().let { name ->
                if (name == pm.getApplicationLabel(context.applicationInfo).toString()) "$name · 自选" else name
            }
            val token = UUID.randomUUID().toString()
            preferences.edit().putString("pending_request", token).putString("pending_image", source.id)
                .putLong("requested_at", System.currentTimeMillis()).commit()
            val callback = PendingIntent.getBroadcast(context, 742,
                Intent(context, DesktopIconReceiver::class.java).setAction(PINNED_ACTION)
                    .setData(Uri.parse("bybus://desktop-pin/$token")).putExtra("request", token),
                PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE)
            if (!manager.requestPinShortcut(shortcut(image, selected(), initialName), callback.intentSender)) {
                preferences.edit().remove("pending_request").remove("pending_image").apply()
                callback.cancel()
                error("桌面未接受添加请求，请检查桌面设置")
            }
            if (preferences.contains("pending_request")) "等待桌面确认添加" else "自选图标已添加到桌面"
        }
    }

    fun isCustomPinned() = shortcuts?.pinnedShortcuts?.any { it.id == CUSTOM_ID } == true

    fun confirmPin(token: String?) = synchronized(LOCK) {
        // A delayed confirmation must never restore a picture the user has since cleared/deleted.
        if (token == null || token != preferences.getString("pending_request", null)) {
            reattachCustom(selected())
            return@synchronized
        }
        val source = preferences.getString("pending_image", null)?.let(images::find)
        if (source == null) { restorePreset(); return@synchronized }
        atomicWrite(pinned, source.file.readBytes())
        reattachCustom(selected())
        preferences.edit().putString("applied_image", source.id).remove("pending_request")
            .remove("pending_image").putLong("pinned_at", System.currentTimeMillis()).apply()
    }

    fun clearCustom() = synchronized(LOCK) {
        images.history()
        restorePreset()
        images.clear()
    }

    fun deleteImage(id: String) = synchronized(LOCK) {
        val legacyApplied = isCustomPinned() && pinned.isFile && pinned.length() <= 2 * 1024 * 1024 &&
            images.find(id)?.file?.readBytes()?.contentEquals(pinned.readBytes()) == true
        if (images.current()?.id == id || legacyApplied || preferences.getString("applied_image", null) == id ||
            preferences.getString("pending_image", null) == id) restorePreset()
        images.delete(id)
    }

    private fun restorePreset() {
        val manager = shortcuts
        if (isCustomPinned()) {
            check(requireNotNull(manager).updateShortcuts(listOf(shortcut(null, selected())))) { "桌面图标恢复失败，请稍后重试" }
            manager.enableShortcuts(listOf(CUSTOM_ID))
        }
        AtomicFile(pinned).delete()
        preferences.edit().remove("applied_image").remove("pending_request").remove("pending_image")
            .remove("pinned_at").apply()
    }

    private fun reattachCustom(style: DesktopIconStyle) {
        val manager = shortcuts ?: return
        if (manager.pinnedShortcuts.none { it.id == CUSTOM_ID }) return
        val bitmap = if (pinned.exists()) AtomicFile(pinned).openRead().use { BitmapFactory.decodeStream(it) } else null
        check(manager.updateShortcuts(listOf(shortcut(bitmap, style)))) { "自定义桌面入口暂时无法更新" }
        manager.enableShortcuts(listOf(CUSTOM_ID))
    }

    private fun atomicWrite(file: File, bytes: ByteArray) {
        val atomic = AtomicFile(file)
        val output = atomic.startWrite()
        try { output.write(bytes); atomic.finishWrite(output) }
        catch (error: Throwable) { atomic.failWrite(output); throw error }
    }

    companion object {
        private val LOCK = Any()
        const val CUSTOM_ID = "bybus_custom_desktop"
        const val PINNED_ACTION = "io.github.gravere.bybus.DESKTOP_ICON_PINNED"
    }
}

class DesktopIconReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val icons = DesktopIcons(context)
        when (intent.action) {
            Intent.ACTION_MY_PACKAGE_REPLACED -> runCatching { icons.repairEntry() }
            DesktopIcons.PINNED_ACTION -> {
                val pending = goAsync()
                java.util.concurrent.Executors.newSingleThreadExecutor().let { executor -> executor.execute {
                    try { icons.confirmPin(intent.getStringExtra("request")) }
                    catch (error: Exception) { android.util.Log.w("BybusDesktopIcon", "Pin confirmation failed", error) }
                    finally { pending.finish(); executor.shutdown() }
                } }
            }
        }
    }
}
