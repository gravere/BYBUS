package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import com.example.limbuszhcn.ui.theme.rowPress
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.*
import com.example.limbuszhcn.ui.theme.LauncherColors as C

internal class CruiseSettings(private val context: Context) {
    val preferences = context.applicationContext.getSharedPreferences("cruise", Context.MODE_PRIVATE)
    var enabled: Boolean
        get() = preferences.getBoolean("enabled", false)
        set(value) {
            CruiseRuntimeGate.write(context, value)
            preferences.edit().putBoolean("enabled", value).apply()
            if(value) CruiseService.keepEnabled(context) else {
                val prefs=context.applicationContext.getSharedPreferences("home_experience",Context.MODE_PRIVATE)
                val clear=prefs.edit()
                prefs.all.keys.filter{it.startsWith("ticket_cruise:")}.forEach{clear.remove(it)}
                clear.apply()
                CruiseService.end(context)
            }
        }
    var acknowledged: Boolean
        get() = preferences.getBoolean("risk_acknowledged", false)
        set(value) { preferences.edit().putBoolean("risk_acknowledged", value).apply() }
    var selected: String?
        get() = preferences.getString("selected_profile", null)
        set(value) { preferences.edit().putString("selected_profile", value).apply() }
}

@Composable internal fun rememberCruiseEnabled(): Boolean {
    val context = LocalContext.current
    val settings = remember(context) { CruiseSettings(context) }
    var enabled by remember { mutableStateOf(settings.enabled) }
    DisposableEffect(settings) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "enabled") enabled = settings.enabled
        }
        settings.preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { settings.preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return enabled
}

@Composable internal fun CruiseRiskDialog(onDismiss: () -> Unit, onEnable: () -> Unit) {
    EnableRiskDialog("启用巡航",
        "自动操作可能违反游戏规则，并带来账号限制或封禁风险。请自行判断，相关账号风险由你承担。启用后仍需手动开始任务。",
        onDismiss, onEnable)
}

@Composable internal fun CruiseEntryRow(label:String) {
    val context = LocalContext.current
    val settings = remember { CruiseSettings(context) }
    val enabled = rememberCruiseEnabled()
    var confirm by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().rowPress { context.startActivity(Intent(context, AutomationActivity::class.java)) }
        .heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconTile(Glyph.Cruise)
            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            LauncherGlyph(Glyph.Chevron, C.Muted, Modifier.size(17.dp))
        }
        Switch(checked = enabled, onCheckedChange = { on ->
            if (on && !settings.acknowledged) confirm = true
            else settings.enabled = on
        }, modifier = Modifier.padding(end = 16.dp))
    }
    if (confirm) CruiseRiskDialog({ confirm = false }) {
        settings.acknowledged = true; settings.enabled = true; confirm = false
    }
}

@Composable internal fun CruiseHeader(title:String,onBack:()->Unit,
    lesson:String=com.example.limbuszhcn.GuideBook.workspace(title),autoGuide:Boolean=true,
    actions:@Composable RowScope.()->Unit={}) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow=maxWidth<360.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale>1.16f
        Row(Modifier.fillMaxWidth().padding(vertical=if(narrow)4.dp else 8.dp),
            verticalAlignment=Alignment.CenterVertically) {
            ActionIconButton(Glyph.Chevron,"返回上一页",onBack,rotation=180f,
                modifier=Modifier.clip(CircleShape).background(C.Panel))
            ControlText(title,Modifier.weight(1f).guideTarget(title).guideTarget("页面标题").padding(horizontal=if(narrow)5.dp else 10.dp).semantics {heading()},
                style=if(narrow)MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
            com.example.limbuszhcn.GuideButton(lesson,automatic=autoGuide)
            actions()
        }
    }
}
