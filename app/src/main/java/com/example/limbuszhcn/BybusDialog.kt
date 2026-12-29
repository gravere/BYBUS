package com.example.limbuszhcn

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.example.limbuszhcn.ui.theme.LauncherColors as C

/** Shared bounded prompt: body scrolls independently; equally sized action areas stay visible. */
@Composable
internal fun BybusDialog(onDismissRequest: () -> Unit, confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier, dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null, title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null, shape: Shape = RoundedCornerShape(26.dp),
    containerColor: Color = C.Panel, properties: DialogProperties = DialogProperties(), destructive: Boolean = false, guide:String? = null) {
    val deck = LocalGamePanel.current
    val body: @Composable (Modifier, Boolean) -> Unit = { bounds, inline ->
        Surface(bounds,
            shape = shape, color = containerColor, tonalElevation = 0.dp) {
            Column(Modifier.padding(if (inline) 14.dp else 20.dp), verticalArrangement = Arrangement.spacedBy(if (inline) 10.dp else 16.dp)) {
                icon?.let { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { it() } }
                title?.let { heading->
                    ProvideTextStyle(MaterialTheme.typography.titleMedium) {
                        if(guide==null) heading() else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                            Box(Modifier.weight(1f).guideTarget("弹窗标题")){heading()}
                            // A consent, warning or destructive confirmation must keep its own focus.
                            GuideButton(guide,automatic=!destructive && guide in setOf("quick","background","backup",
                                "team-task","team-share","team-import","rule-share","preset","ai-price","ai-key","local-source","start"),
                                visit="dialog/$guide")
                        }
                    }
                }
                text?.let {
                    Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())) {
                        ProvideTextStyle(MaterialTheme.typography.bodyMedium) { it() }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).guideTarget("确认操作").heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                        MaterialTheme(colorScheme = if (destructive) MaterialTheme.colorScheme.copy(primary = C.Error) else MaterialTheme.colorScheme) {
                            ProvideTextStyle(MaterialTheme.typography.labelLarge) { confirmButton() }
                        }
                    }
                    dismissButton?.let { Box(Modifier.weight(1f).heightIn(min = 48.dp), contentAlignment = Alignment.Center) { it() } }
                }
            }
        }
    }
    if (deck != null && properties.securePolicy != androidx.compose.ui.window.SecureFlagPolicy.SecureOn) {
        deck.Push(if (properties.dismissOnBackPress) onDismissRequest else null) {
            body(modifier.fillMaxSize(), true)
        }
        return
    }
    val maxHeight = (LocalConfiguration.current.screenHeightDp * .86f).dp
    Dialog(onDismissRequest, DialogProperties(dismissOnBackPress = properties.dismissOnBackPress,
        dismissOnClickOutside = properties.dismissOnClickOutside, securePolicy = properties.securePolicy,
        usePlatformDefaultWidth = false, decorFitsSystemWindows = properties.decorFitsSystemWindows)) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.apply {
                setDimAmount(.22f)
                setWindowAnimations(R.style.BybusDialogAnimation)
            }
        }
        body(modifier.padding(24.dp).widthIn(max = 480.dp).fillMaxWidth().heightIn(max = maxHeight), false)
        val review=LocalGuideReview.current
        if(review!=null && review.topic==guide)FeatureTour(GuideBook.find(review.topic),close=review.close)
    }
}

/** Risk acknowledgements need more space than the adjacent two-character
 * cancel action. Measure the real label at the current system font scale. */
@Composable
internal fun EnableRiskDialog(title: String, message: String, onDismiss: () -> Unit, onEnable: () -> Unit) {
    BybusDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(message) },
        confirmButton = {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val measurer = rememberTextMeasurer()
                val density = LocalDensity.current
                val style = MaterialTheme.typography.labelLarge
                fun widthOf(label: String) = with(density) {
                    measurer.measure(label, style, softWrap = false, maxLines = 1).size.width.toDp() + 28.dp
                }
                val full = "知晓风险并启用"
                val label = when {
                    widthOf(full) <= maxWidth -> full
                    widthOf("确认启用") <= maxWidth -> "确认启用"
                    else -> "启用"
                }
                val cancelWidth = maxOf(80.dp, widthOf("取消"))
                val stack = widthOf(label) + cancelWidth + 10.dp > maxWidth
                val confirm: @Composable (Modifier) -> Unit  =  { modifier ->
                    Button(onClick = onEnable, modifier = modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        shape = RoundedCornerShape(16.dp)) {
                        Text(label, style = style, maxLines = 1, softWrap = false)
                    }
                }
                val cancel: @Composable (Modifier) -> Unit  =  { modifier ->
                    TextButton(onClick = onDismiss, modifier = modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
                        Text("取消", style = style, maxLines = 1, softWrap = false)
                    }
                }
                if (stack) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                        confirm(Modifier.fillMaxWidth())
                        cancel(Modifier.width(cancelWidth))
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        confirm(Modifier.weight(1f))
                        cancel(Modifier.width(cancelWidth))
                    }
                }
            }
        })
}

/** For dialogs whose primary choices are in the content, keep the footer action at the trailing edge. */
internal fun Modifier.bybusTrailingAction() =
    fillMaxWidth().wrapContentWidth(Alignment.End).widthIn(min = 104.dp).heightIn(min = 48.dp)
