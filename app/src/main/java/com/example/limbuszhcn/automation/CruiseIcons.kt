package com.example.limbuszhcn.automation

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.CraftGlyph
import com.example.limbuszhcn.CraftIcon
import com.example.limbuszhcn.MineralTile
import com.example.limbuszhcn.ui.theme.LauncherColors as C

internal enum class CruiseIcon { Compass, Daily, Maze, Energy, Rewards, Crew, Plans, Library, Shop, Fusion, Signal, Import, Search, Check, Pause, End, Start, Trash, More, Export, Sync, Edit, Music }

private fun CruiseIcon.art(): CraftIcon = when(this) {
    CruiseIcon.Compass -> CraftIcon.Compass
    CruiseIcon.Daily -> CraftIcon.Daily
    CruiseIcon.Maze -> CraftIcon.Maze
    CruiseIcon.Energy -> CraftIcon.Energy
    CruiseIcon.Rewards -> CraftIcon.Rewards
    CruiseIcon.Crew -> CraftIcon.Crew
    CruiseIcon.Plans -> CraftIcon.Plans
    CruiseIcon.Library -> CraftIcon.Library
    CruiseIcon.Shop -> CraftIcon.Store
    CruiseIcon.Fusion -> CraftIcon.Rewards
    CruiseIcon.Signal -> CraftIcon.Signal
    CruiseIcon.Import -> CraftIcon.Import
    CruiseIcon.Search -> CraftIcon.Search
    CruiseIcon.Check -> CraftIcon.Check
    CruiseIcon.Pause -> CraftIcon.Pause
    CruiseIcon.End -> CraftIcon.StopSq
    CruiseIcon.Start -> CraftIcon.Play
    CruiseIcon.Trash -> CraftIcon.Del
    CruiseIcon.More -> CraftIcon.More
    CruiseIcon.Export -> CraftIcon.Export
    CruiseIcon.Sync -> CraftIcon.CruiseSync
    CruiseIcon.Edit -> CraftIcon.Edit
    CruiseIcon.Music -> CraftIcon.Music
}

@Composable internal fun CruiseGlyph(icon:CruiseIcon,color:Color=C.Accent,modifier:Modifier=Modifier.size(24.dp)) =
    CraftGlyph(icon.art(),color,modifier)

@Composable internal fun CruiseIconTile(icon:CruiseIcon) = MineralTile(icon.art(),Modifier.size(42.dp))
