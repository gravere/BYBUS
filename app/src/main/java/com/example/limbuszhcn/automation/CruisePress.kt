package com.example.limbuszhcn.automation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.flow.collectLatest

internal val LocalPanelInset = staticCompositionLocalOf { 0.dp }

/** The pressed region and tap target share the row bounds, including the panel gutters.
 * Keep the original content alignment. Nested switches and menus consume their own taps. */
internal fun Modifier.cruisePress(
    enabled: Boolean = true, panelRow: Boolean = false, role: Role = Role.Button,
    checked: Boolean? = null, onClickLabel: String? = null, onClick: () -> Unit
): Modifier = composed {
    val edge = if (panelRow) LocalPanelInset.current else 0.dp
    val source = remember { MutableInteractionSource() }
    val tint = C.Accent
    val opacity = remember(enabled) { Animatable(0f) }
    LaunchedEffect(source, enabled) {
        if (!enabled) return@LaunchedEffect
        source.interactions.collectLatest { interaction ->
            when (interaction) {
                is PressInteraction.Press -> opacity.animateTo(.15f, tween(85))
                is PressInteraction.Release -> {
                    if (opacity.value < .08f) opacity.animateTo(.10f, tween(45))
                    opacity.animateTo(0f, tween(170))
                }
                is PressInteraction.Cancel -> opacity.animateTo(0f, tween(85))
            }
        }
    }
    val hit = when {
        checked == null -> Modifier.clickable(source, null, enabled, onClickLabel, role, onClick)
        role == Role.Switch -> Modifier.toggleable(checked, source, null, enabled, role) { onClick() }
        else -> Modifier.selectable(checked, source, null, enabled, role, onClick)
    }
    val expand = if (edge.value == 0f) Modifier else Modifier.layout { measurable, constraints ->
        val px = edge.roundToPx()
        val row = measurable.measure(constraints.offset(horizontal = 2 * px))
        layout((row.width - 2 * px).coerceAtLeast(0), row.height) { row.placeRelative(-px, 0) }
    }
    then(expand).drawWithContent {
        drawContent()
        if (opacity.value > 0f) drawRoundRect(tint.copy(alpha = opacity.value), cornerRadius = CornerRadius(15.dp.toPx()))
    }.then(hit).padding(horizontal = edge, vertical = if (panelRow) 6.dp else 0.dp)
}
