package com.example.limbuszhcn

import com.example.limbuszhcn.ui.theme.PressKind
import com.example.limbuszhcn.ui.theme.craftPress

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable
internal fun HomeSummaryCard(onClick: () -> Unit, modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit) {
    Surface(onClick = onClick, modifier = modifier, color = C.Panel, contentColor = C.Ink,
        shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), content = content)
    }
}

@Composable
internal fun SummaryHeading(icon: Glyph, title: String, status: String? = null, ready: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        LauncherGlyph(icon, C.Accent, Modifier.size(20.dp))
        ControlText(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).guideTarget(title))
        status?.let {
            Text(it, color = if (ready) C.Accent else C.Muted, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.widthIn(max = 96.dp))
        }
        LauncherGlyph(Glyph.Chevron, C.Muted, Modifier.size(14.dp))
    }
}

@Composable
internal fun IconTile(icon: Glyph, accent: Boolean = false, modifier: Modifier = Modifier) {
    val art=icon.art()
    if (art!=null) MineralTile(art,modifier.size(36.dp),accent)
    else Box(modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(C.AccentSoft), contentAlignment=Alignment.Center) {
        LauncherGlyph(icon, C.Accent, Modifier.size(20.dp))
    }
}

/** Fixed targets and one shared treatment for every source chooser. */
@Composable
internal fun <T> SourceTabs(options: List<T>, selected: T, label: (T) -> String, description: String,
    onSelect: (T) -> Unit, trackColor: Color = C.Background) {
    Row(Modifier.fillMaxWidth().guideTarget(description).height(IntrinsicSize.Min).clip(RoundedCornerShape(16.dp))
        .background(trackColor).padding(4.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { option ->
            val active = option == selected
            val background by animateColorAsState(if (active) C.AccentSoft else trackColor, tween(180), label = "source background")
            val foreground by animateColorAsState(if (active) C.Accent else C.Muted, tween(180), label = "source label")
            Box(Modifier.weight(1f).fillMaxHeight().guideTarget(label(option)).craftPress(PressKind.Chip,shape=RoundedCornerShape(12.dp)).background(background)
                .selectable(active,remember { androidx.compose.foundation.interaction.MutableInteractionSource() },null,role=Role.Tab) { if (!active) onSelect(option) }
                .semantics {
                    contentDescription = "$description：${label(option)}"
                    stateDescription = if (active) "已选择" else "未选择"
                }
                .heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                ControlText(label(option), color = foreground, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

internal enum class Glyph {
    Mark, Bus, Settings, Battery, Account, Arrow, Chevron, Refresh, File, Stop, Globe, Play, Music, External, Check, Close, Info,
    Upgrade, Gamepad, Sync, Apps, Translation, ReleaseTag, Folder, Store, Progress, BookOpen, Import,
    Search, Enter, Shield, Repair, Delete, Ai, Image, Edit, Export, More, Pin, Cruise, Team, Pause, Rotate, Community, Bell, QuietBell, Heart, Send
}

internal fun Glyph.art(): CraftIcon? = when(this) {
    Glyph.Bus -> CraftIcon.Bus
    Glyph.Community -> CraftIcon.Letter
    Glyph.Bell -> CraftIcon.Bell
    Glyph.QuietBell -> CraftIcon.QuietBell
    Glyph.Heart -> CraftIcon.Heart
    Glyph.Send -> CraftIcon.Send
    Glyph.Settings -> CraftIcon.Settings
    Glyph.Battery -> CraftIcon.Battery
    Glyph.Account -> CraftIcon.Account
    Glyph.Chevron -> CraftIcon.Chevron
    Glyph.Refresh -> CraftIcon.Refresh
    Glyph.File -> CraftIcon.File
    Glyph.Stop -> CraftIcon.StopSq
    Glyph.Globe -> CraftIcon.Globe
    Glyph.Play -> CraftIcon.Play
    Glyph.Music -> CraftIcon.Music
    Glyph.External -> CraftIcon.External
    Glyph.Check -> CraftIcon.Check
    Glyph.Close -> CraftIcon.Close
    Glyph.Info -> CraftIcon.Info
    Glyph.Upgrade -> CraftIcon.Upgrade
    Glyph.Gamepad -> CraftIcon.Gamepad
    Glyph.Sync -> CraftIcon.Sync
    Glyph.Apps -> CraftIcon.Apps
    Glyph.Translation -> CraftIcon.Translation
    Glyph.ReleaseTag -> CraftIcon.Upgrade
    Glyph.Folder -> CraftIcon.Folder
    Glyph.Store -> CraftIcon.Store
    Glyph.Progress -> CraftIcon.Progress
    Glyph.BookOpen -> CraftIcon.Book
    Glyph.Import -> CraftIcon.Import
    Glyph.Search -> CraftIcon.Search
    Glyph.Repair -> CraftIcon.Repair
    Glyph.Delete -> CraftIcon.Del
    Glyph.Ai -> CraftIcon.Ai
    Glyph.Image -> CraftIcon.Image
    Glyph.Edit -> CraftIcon.Edit
    Glyph.Export -> CraftIcon.Export
    Glyph.More -> CraftIcon.More
    Glyph.Pin -> CraftIcon.Pin
    Glyph.Cruise -> CraftIcon.Compass
    Glyph.Team -> CraftIcon.Crew
    Glyph.Pause -> CraftIcon.Pause
    Glyph.Rotate -> CraftIcon.Rotate
    else -> null
}

@Composable
internal fun LauncherGlyph(glyph: Glyph, color: Color, modifier: Modifier = Modifier, description: String? = null) {
    val art = glyph.art()
    if (art != null) {
        CraftGlyph(art,color,modifier.defaultMinSize(minWidth=24.dp,minHeight=24.dp),description)
        return
    }
    val vector = if (glyph==Glyph.Mark) R.drawable.ic_bybus else null
    val painter = vector?.let { androidx.compose.ui.res.painterResource(it) }
    val canvas = modifier.defaultMinSize(minWidth = 24.dp, minHeight = 24.dp)
    Canvas(if (description != null) canvas.semantics { contentDescription = description; role = Role.Image } else canvas) {
        if (painter != null) {
            val side = minOf(size.width, size.height)
            if (side > 0f) withTransform({
                translate((size.width - side) / 2f, (size.height - side) / 2f)
            }) {
                // VectorPainter caches a raster: draw at the final pixel size, never
                // rasterize to the 24-unit design grid and then enlarge that bitmap.
                with(painter) { draw(Size(side, side), colorFilter = ColorFilter.tint(color)) }
            }
            return@Canvas
        }
        inGlyphViewport {
            val stroke = Stroke(1.65f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            fun line(x: Float, y: Float, x2: Float, y2: Float) = drawLine(color, Offset(x, y), Offset(x2, y2), strokeWidth = 1.65f, cap = StrokeCap.Round)
            fun path(vararg points: Float) {
                val p = Path().apply { moveTo(points[0], points[1]); for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1]) }
                drawPath(p, color, style = stroke)
            }
            when (glyph) {
                Glyph.Enter -> {
                    path(13f, 3.5f, 20f, 3.5f, 20f, 20.5f, 13f, 20.5f)
                    line(3.5f, 12f, 14.5f, 12f)
                    path(10.5f, 7.5f, 15f, 12f, 10.5f, 16.5f)
                }
                Glyph.Shield -> {
                    drawPath(Path().apply {
                        moveTo(12f, 2.5f); lineTo(20f, 6f); lineTo(20f, 11f)
                        cubicTo(20f, 16f, 16.5f, 19.5f, 12f, 22f)
                        cubicTo(7.5f, 19.5f, 4f, 16f, 4f, 11f)
                        lineTo(4f, 6f); close()
                    }, color, style = stroke)
                    line(12f, 7f, 12f, 12f); drawCircle(color, 1f, Offset(12f, 16f))
                }
                Glyph.Arrow -> { line(4f, 12f, 20f, 12f); path(14f, 6f, 20f, 12f, 14f, 18f) }
                else -> Unit
            }
        }
    }
}
