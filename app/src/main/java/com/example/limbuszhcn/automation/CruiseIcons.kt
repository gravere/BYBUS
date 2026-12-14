package com.example.limbuszhcn.automation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

internal enum class CruiseIcon { Compass, Daily, Maze, Energy, Rewards, Crew, Plans, Library, Shop, Fusion, Signal, Import, Search, Check, Pause, End, Start, Trash, More, Export, Sync, Edit, Music }

/** Cruise-specific 24dp geometry. Kept vector-native for every screen density. */
@Composable internal fun CruiseGlyph(icon:CruiseIcon,color:Color=C.Accent,modifier:Modifier=Modifier.size(24.dp)) {
    Canvas(modifier) {
        val side=minOf(size.width,size.height)
        val stroke=Stroke(1.65f,cap=StrokeCap.Round,join=StrokeJoin.Round)
        fun path(vararg points:Float) {val p=Path();p.moveTo(points[0],points[1]);var i=2;while(i<points.size){p.lineTo(points[i],points[i+1]);i+=2};drawPath(p,color,style=stroke)}
        scale(side/24f,side/24f,pivot=androidx.compose.ui.geometry.Offset.Zero) {
            when(icon) {
                CruiseIcon.Compass->{drawCircle(color,9f,androidx.compose.ui.geometry.Offset(12f,12f),style=stroke);path(16f,8f,13.5f,13.5f,8f,16f,10.5f,10.5f,16f,8f)}
                CruiseIcon.Daily->{path(5f,5f,19f,5f,19f,21f,5f,21f,5f,5f);path(8f,3f,8f,7f);path(16f,3f,16f,7f);path(5f,10f,19f,10f);path(8f,15f,11f,18f,16f,13f)}
                CruiseIcon.Maze->{path(3f,7f,3f,3f,21f,3f,21f,21f,13f,21f);path(3f,11f,3f,21f,9f,21f,9f,15f,15f,15f,15f,9f,9f,9f,9f,3f);path(3f,15f,5f,15f);path(15f,21f,15f,19f)}
                CruiseIcon.Energy->{path(14f,2f,5f,14f,11f,14f,10f,22f,19f,10f,13f,10f,14f,2f)}
                CruiseIcon.Rewards->{path(4f,9f,20f,9f,20f,21f,4f,21f,4f,9f);path(3f,9f,3f,6f,21f,6f,21f,9f);path(12f,6f,12f,21f);path(12f,6f,7f,2f,5f,4f,8f,6f);path(12f,6f,17f,2f,19f,4f,16f,6f)}
                CruiseIcon.Crew->{path(7f,3f,17f,3f,17f,21f,7f,21f,7f,3f);drawCircle(color,2.4f,androidx.compose.ui.geometry.Offset(12f,8f),style=stroke);path(9f,16f,9f,14f,15f,14f,15f,16f);path(3f,6f,3f,18f);path(21f,6f,21f,18f)}
                CruiseIcon.Plans->{path(10f,5f,21f,5f);path(10f,12f,21f,12f);path(10f,19f,21f,19f);path(2.5f,5f,4f,6.5f,6.5f,3.5f);path(2.5f,12f,4f,13.5f,6.5f,10.5f);drawCircle(color,1.2f,androidx.compose.ui.geometry.Offset(4.5f,19f),style=stroke)}
                CruiseIcon.Library->{path(4f,3f,9f,3f,9f,21f,4f,21f,4f,3f);path(12f,4f,17f,3f,21f,20f,16f,21f,12f,4f);path(4f,16f,9f,16f);path(15f,16f,20f,15f)}
                CruiseIcon.Shop->{path(4f,9f,5f,3f,19f,3f,20f,9f,4f,9f);path(5f,12f,5f,21f,19f,21f,19f,12f);path(9f,21f,9f,15f,15f,15f,15f,21f);path(9f,3f,9f,9f);path(15f,3f,15f,9f)}
                CruiseIcon.Fusion->{path(3f,5f,7f,9f,12f,14f,17f,9f,21f,5f);path(3f,5f,8f,5f,8f,10f);path(21f,5f,16f,5f,16f,10f);path(12f,14f,17f,19f,12f,23f,7f,19f,12f,14f)}
                CruiseIcon.Signal->{drawCircle(color,9f,androidx.compose.ui.geometry.Offset(12f,12f),style=stroke);path(5f,12f,8f,12f,10f,8f,13f,16f,16f,12f,19f,12f)}
                CruiseIcon.Import->{path(4f,14f,4f,21f,20f,21f,20f,14f);path(12f,3f,12f,16f);path(8f,12f,12f,16f,16f,12f)}
                CruiseIcon.Search->{drawCircle(color,6.5f,androidx.compose.ui.geometry.Offset(10f,10f),style=stroke);path(15f,15f,21f,21f)}
                CruiseIcon.Check->path(4f,12f,9f,17f,20f,6f)
                CruiseIcon.Pause->{path(8f,5f,8f,19f);path(16f,5f,16f,19f)}
                CruiseIcon.End->path(6f,6f,18f,6f,18f,18f,6f,18f,6f,6f)
                CruiseIcon.Start->path(8f,4f,20f,12f,8f,20f,8f,4f)
                CruiseIcon.Trash->{path(4f,6f,20f,6f);path(9f,3f,15f,3f);path(6f,6f,7f,21f,17f,21f,18f,6f);path(10f,10f,10f,17f);path(14f,10f,14f,17f)}
                CruiseIcon.More->{listOf(5f,12f,19f).forEach{drawCircle(color,1.6f,androidx.compose.ui.geometry.Offset(it,12f))}}
                CruiseIcon.Export->{path(4f,14f,4f,21f,20f,21f,20f,14f);path(12f,16f,12f,3f);path(8f,7f,12f,3f,16f,7f)}
                CruiseIcon.Sync->{
                    // One open circular stroke, with a joined corner arrow. The wide
                    // opening stays legible in the library's 20dp text button.
                    val p=Path().apply {
                        moveTo(20.5f,15f)
                        cubicTo(19.25f,18.5f,16f,21f,12f,21f)
                        cubicTo(7f,21f,3f,17f,3f,12f)
                        cubicTo(3f,7f,7f,3f,12f,3f)
                        cubicTo(15.5f,3f,18.5f,5f,20f,8f)
                        lineTo(15f,8f)
                        moveTo(20f,8f);lineTo(20f,3f)
                    }
                    drawPath(p,color,style=stroke)
                }
                CruiseIcon.Music->{path(9f,17f,9f,6f,20f,3f,20f,14f);path(9f,9f,20f,6f);drawCircle(color,2.75f,androidx.compose.ui.geometry.Offset(6.25f,17.5f),style=stroke);drawCircle(color,2.75f,androidx.compose.ui.geometry.Offset(17.25f,14.5f),style=stroke)}
                CruiseIcon.Edit->{path(4f,16f,4f,21f,9f,21f,21f,9f,16f,4f,4f,16f);path(13f,7f,18f,12f)}
            }
        }
    }
}
@Composable internal fun CruiseIconTile(icon:CruiseIcon) {
    Box(Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(C.AccentSoft),contentAlignment=Alignment.Center){CruiseGlyph(icon)}
}
