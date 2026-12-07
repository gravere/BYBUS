package com.example.limbuszhcn.automation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

/** The illustrated selection layout shared by observation and per-team gift locking. */
@Composable
internal fun CruiseGiftSelectionGrid(modifier: Modifier, content: LazyGridScope.() -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(128.dp),
        modifier = modifier,
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CruiseSelectableGiftCard(
    gift: CruiseGift,
    selected: Boolean,
    enabled: Boolean,
    selectedLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    footer: @Composable () -> Unit = {},
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (selected) C.AccentSoft else C.Panel,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) C.Accent else C.Line),
    ) {
        Column(
            modifier.selectable(selected = selected, enabled = enabled, onClick = onClick).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier.fillMaxWidth().heightIn(max = 150.dp).aspectRatio(1f),
                contentAlignment = Alignment.TopEnd,
            ) {
                CruiseGiftPicture(gift, Modifier.fillMaxSize().padding(8.dp))
                if (selected) Surface(color = C.Accent, shape = RoundedCornerShape(8.dp)) {
                    Text(selectedLabel, Modifier.padding(5.dp), color = C.OnPrimary,
                        style = MaterialTheme.typography.labelSmall)
                }
            }
            Text(gift.name, Modifier.fillMaxWidth().basicMarquee(iterations = Int.MAX_VALUE),
                style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
            Text("${gift.tierLabel} · #${gift.id}", style = MaterialTheme.typography.labelSmall, color = C.Muted)
            footer()
        }
    }
}
