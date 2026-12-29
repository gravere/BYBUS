package com.example.limbuszhcn.automation

import com.example.limbuszhcn.mods.ExtensionGate
import com.example.limbuszhcn.mods.changeExtension

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.example.limbuszhcn.mods.ModActivation
import com.example.limbuszhcn.mods.ModLiveControls
import com.example.limbuszhcn.mods.ModStore
import java.util.concurrent.Executors

/** The switch is saved selection, never a claim that Unity reloaded an existing asset. */
internal class CruiseOverlayMods(
    context: Context,
    private val back: () -> Unit,
) : LinearLayout(context) {
    private val controls by lazy { ModLiveControls(context.applicationContext) }
    private val main = Handler(Looper.getMainLooper())
    private val ink = Color.rgb(30, 73, 60)
    private val muted = Color.rgb(82, 103, 94)
    private val warning = Color.rgb(162, 59, 52)
    private val status = label("正在读取 Mod…", 13f, muted)
    private val rows = LinearLayout(context).apply { orientation = VERTICAL }
    private var busy = false
    private var refreshing = false
    private var lastError: String? = null
    private var lastRows: List<Row>? = null
    private var lastReadAt = 0L
    private val poll = Runnable(::refresh)
    private val buttons = mutableMapOf<ExtensionGate,TextView>()
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    private fun label(value: String, size: Float, color: Int = ink) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color)
        includeFontPadding = false
        gravity = Gravity.CENTER_VERTICAL
    }
    private fun surface(color: Int) = GradientDrawable().apply {
        cornerRadius = dp(14).toFloat()
        setColor(color)
    }
    private data class Row(val id: String, val title: String, val types: String, val selected: Boolean, val supported: Boolean)
    private fun toRow(p: ModStore.Package): Row {
        val kinds = p.kinds
        val categories = kinds.map { kind ->
            when (kind) {
                ModStore.Kind.TEXT,ModStore.Kind.LOCALE,ModStore.Kind.SHARED -> "文本"
                ModStore.Kind.VOICE -> "音频"
                ModStore.Kind.FRAME,ModStore.Kind.SPINE,ModStore.Kind.FX -> "战斗"
                ModStore.Kind.STYLE,ModStore.Kind.PORTRAIT -> "外观"
                ModStore.Kind.OBJECT, ModStore.Kind.BUNDLE, ModStore.Kind.APPEARANCE -> "外观"
                ModStore.Kind.BANK, ModStore.Kind.WAVE -> "音频"
                ModStore.Kind.FONT -> "字体 · 重新排版时切换"
                ModStore.Kind.PLUGIN -> "插件"
            }
        }.distinct().joinToString(" / ")
        return Row(p.id, p.name, categories, p.enabled,
            p.assets.isNotEmpty() && p.assets.none {
                it.kind == ModStore.Kind.PLUGIN ||
                    it.kind == ModStore.Kind.WAVE && !com.example.limbuszhcn.mods.AudioModImport.playable(it.target) &&
                        !com.example.limbuszhcn.mods.VoiceSampleQaProfile.matches(it)
            })
    }

    init {
        orientation = VERTICAL
        val toolbar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, dp(6), 0)
        }
        toolbar.addView(CruiseOverlayButton(context, "left", "返回巡航菜单", back), LayoutParams(dp(48), dp(48)))
        toolbar.addView(label("Mod 与背景音乐", 15f).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }, LayoutParams(0, -2, 1f))
        toolbar.tutorial("mods")
        addView(toolbar, LayoutParams(-1, -2))
        val actions=LinearLayout(context).apply { orientation=HORIZONTAL }
        for(gate in ExtensionGate.entries) {
            val button=label("",13f).apply {
                tag=if(gate==ExtensionGate.MODS)"tour/模组开关" else "tour/音乐开关"
                OverlayPaper.feedback(this)
                gravity=Gravity.CENTER
                setOnClickListener {
                    if(!busy && gate.enabled(context.filesDir.toPath())) {
                        val ok=changeExtension(context,gate,false)
                        lastError=if(ok)null else "关闭失败，请重试"
                        if(ok && gate==ExtensionGate.MODS) { rows.removeAllViews(); lastRows=null }
                        refresh()
                    }
                }
            }
            buttons[gate]=button
            actions.addView(button,LayoutParams(0,dp(48),1f).apply{setMargins(dp(4),0,dp(4),dp(6))})
        }
        addView(actions,LayoutParams(-1,-2))
        addView(status.apply {
            tag="tour/模组状态"
            setPadding(dp(8), dp(6), dp(8), dp(6))
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
        }, LayoutParams(-1, -2))
        addView(OverlayScroll(context).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            addView(rows, ViewGroup.LayoutParams(-1, -2))
        }, LayoutParams(-1, 0, 1f))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refresh()
    }

    override fun onDetachedFromWindow() {
        main.removeCallbacks(poll)
        super.onDetachedFromWindow()
    }

    private fun refresh() {
        main.removeCallbacks(poll)
        if (!isAttachedToWindow || refreshing || busy) return
        if (!isShown) {
            main.postDelayed(poll, 1300L)
            return
        }
        for ((gate,button) in buttons) {
            val enabled=gate.enabled(context.filesDir.toPath())
            if(button.tag!=enabled) {
                button.tag=enabled
                button.isEnabled=enabled
                button.text=if(enabled)"关闭 "+gate.label else gate.label+"已关闭"
                button.setTextColor(if(enabled)ink else muted)
                button.background=surface(if(enabled)OverlayPaper.Mint else OverlayPaper.Tile)
            }
        }
        if(!ExtensionGate.MODS.enabled(context.filesDir.toPath())) {
            if(lastRows!=null){ rows.removeAllViews();lastRows=null }
            showStatus(lastError?:"如需重新启用，请打开 BYBUS 设置。",lastError!=null)
            return
        }
        refreshing = true
        // Reconcile the runtime regularly without opening every package manifest on each tick.
        val at = SystemClock.elapsedRealtime()
        val cached = lastRows?.takeIf { at - lastReadAt < 6000L }
        worker.execute {
            val result = runCatching { (cached ?: controls.list().map(::toRow)) to controls.runtimeState() }
            main.post {
                refreshing = false
                if (isAttachedToWindow && !busy) {
                    if(!ExtensionGate.MODS.enabled(context.filesDir.toPath())) { refresh(); return@post }
                    result.onSuccess { (items, state) ->
                        if (cached == null) lastReadAt = at
                        render(items)
                        showStatus(lastError ?: state.message.ifBlank {
                            if (state.syncing) "正在同步 Mod…" else "已选用 ${items.count { it.selected }} 个 Mod"
                        }, lastError != null)
                    }.onFailure {
                        showStatus("未能读取 Mod 状态，稍后重试。", true)
                    }
                    main.postDelayed(poll, 1300L)
                }
            }
        }
    }

    private fun showStatus(value: String, error: Boolean = false) {
        if (status.text.toString() != value) status.text = value
        status.setTextColor(if (error) warning else muted)
    }

    private fun render(items: List<Row>) {
        if (lastRows == items) return
        lastRows = items
        rows.removeAllViews()
        if (items.isEmpty()) {
            rows.addView(label("暂无 Mod。请在 BYBUS 的 Mod 页面导入。", 13f, muted).apply {
                setPadding(dp(8), dp(12), dp(8), dp(12))
            }, LayoutParams(-1, -2))
            return
        }
        items.forEach { item ->
            val panel = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(58)
                setPadding(dp(10), dp(8), dp(8), dp(8))
                background = surface(0x0D1E493C)
            }
            val words = LinearLayout(context).apply { orientation = VERTICAL }
            words.addView(label(item.title, 14f).apply {
                setSingleLine(false)
                ellipsize = null
                setHorizontallyScrolling(false)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }, LayoutParams(-1, -2))
            val mode = when {
                !item.supported -> "暂不支持加载"
                item.selected -> "已选用 · 后续加载"
                else -> "未选用"
            }
            words.addView(label(listOf(item.types, mode).filter(String::isNotBlank).joinToString(" · "), 11f, muted).apply {
                setPadding(0, dp(4), 0, 0)
                maxLines = 2
            }, LayoutParams(-1, -2))
            panel.addView(words, LayoutParams(0, -2, 1f))
            panel.addView(Switch(context).apply {
                isChecked = item.selected
                isEnabled = !busy && (item.supported || item.selected)
                contentDescription = item.title
                minimumHeight = dp(48)
                val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
                thumbTintList = ColorStateList(states, intArrayOf(ink, 0xFF87958B.toInt()))
                trackTintList = ColorStateList(states, intArrayOf(0xFFAAC9B8.toInt(), 0xFFC7D0C8.toInt()))
                setOnClickListener {
                    // Do not visually acknowledge a change until it is saved and read back.
                    isChecked = item.selected
                    choose(item)
                }
            }, LayoutParams(-2, dp(48)))
            rows.addView(panel, LayoutParams(-1, -2).apply {
                setMargins(dp(4), dp(4), dp(4), dp(4))
            })
        }
    }

    private fun choose(item: Row) {
        if (busy || (!item.supported && !item.selected)) return
        busy = true
        lastError = null
        showStatus("正在核对并保存 Mod 选择…")
        val visibleRows = lastRows.orEmpty()
        lastRows = null
        render(visibleRows)
        worker.execute {
            val result = runCatching { controls.setEnabled(item.id, !item.selected) }
            main.post {
                busy = false
                lastRows = null
                lastError = when (val error = result.exceptionOrNull()) {
                    null -> null
                    is ModActivation.Blocked -> error.message?.take(180) ?: "此 Mod 尚未通过兼容检查。"
                    else -> "Mod 选择未更改。请在 Mod 页面查看兼容性。"
                }
                if (isAttachedToWindow) refresh()
            }
        }
    }

    companion object {
        private val worker = Executors.newSingleThreadExecutor { work ->
            Thread(work, "BybusOverlayMods").apply { isDaemon = true }
        }
    }
}
