package com.example.limbuszhcn.automation

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable internal fun CruiseDisplaySettings() {
    val context=LocalContext.current
    val prefs=remember {CruiseSettings(context).preferences}
    var show by remember {mutableStateOf(prefs.getBoolean("overlay_enabled",true))}
    var allowed by remember {mutableStateOf(Settings.canDrawOverlays(context))}
    var opacity by remember {mutableFloatStateOf(prefs.getFloat("overlay_opacity",.92f))}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){
        allowed=Settings.canDrawOverlays(context)
    }
    CruisePanel {
        SectionTitle(CruiseIcon.Compass,"巡航状态条")
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text("游戏内显示",Modifier.weight(1f),style=MaterialTheme.typography.bodyLarge)
            Switch(show&&allowed,{on->show=on;prefs.edit().putBoolean("overlay_enabled",on).apply()
                if(on&&!allowed)permission.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:${context.packageName}")))})
        }
        if(show&&allowed) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text("不透明度",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                Text("${(opacity*100).toInt()}%",style=MaterialTheme.typography.labelLarge)
            }
            Slider(opacity,{opacity=it},valueRange=.35f..1f,
                onValueChangeFinished={prefs.edit().putFloat("overlay_opacity",opacity).apply()})
            Text("拖动文字区域贴边，横竖自动切换。",style=MaterialTheme.typography.bodySmall)
        }
    }
}
