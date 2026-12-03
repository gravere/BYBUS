package com.example.limbuszhcn.automation

import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.example.limbuszhcn.EndAlignedPopupPosition
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable internal fun CruiseMenu(expanded:Boolean,dismiss:()->Unit,content:@Composable ColumnScope.()->Unit) {
    val visible=remember{Animatable(0f)}
    LaunchedEffect(expanded){visible.animateTo(if(expanded)1f else 0f,tween(if(expanded)150 else 100))}
    if(!expanded&&visible.value==0f)return
    val config=LocalConfiguration.current
    val gap=with(LocalDensity.current){8.dp.roundToPx()}
    val width=(240f*LocalDensity.current.fontScale.coerceIn(1f,1.3f)).coerceAtMost((config.screenWidthDp-40).toFloat()).dp
    Popup(remember(gap){EndAlignedPopupPosition(gap)},onDismissRequest=dismiss,properties=PopupProperties(focusable=true)) {
        Box(Modifier.padding(8.dp).graphicsLayer{alpha=visible.value;translationY=-3.dp.toPx()*(1f-visible.value)}) {
            Surface(Modifier.width(width),shape=RoundedCornerShape(18.dp),color=C.Panel,tonalElevation=0.dp,shadowElevation=5.dp,
                border=BorderStroke(1.dp,C.Line.copy(alpha=.45f))) {
                Column(Modifier.heightIn(max=minOf(360,config.screenHeightDp-80).coerceAtLeast(120).dp).verticalScroll(rememberScrollState()).padding(vertical=6.dp)) {
                    ProvideTextStyle(MaterialTheme.typography.bodyMedium){content()}
                }
            }
        }
    }
}
