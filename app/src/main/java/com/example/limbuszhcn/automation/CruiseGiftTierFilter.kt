package com.example.limbuszhcn.automation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal fun giftTierFilterOptions(
    maximumTier:Int=5,includeSpecial:Boolean=false,includeUnknown:Boolean=false
):List<Int?> = listOf(null)+(1..maximumTier).toList()+
    (if(includeSpecial)listOf(-1)else emptyList())+(if(includeUnknown)listOf(0)else emptyList())

/** Filter by the game's base gift tier, not the + / ++ enhancement level. */
@Composable internal fun CruiseGiftTierFilter(
    selectedTier:Int?,onSelect:(Int?)->Unit,includeSpecial:Boolean=false,includeUnknown:Boolean=false,maximumTier:Int=5
) {
    val tiers=giftTierFilterOptions(maximumTier,includeSpecial,includeUnknown)
    LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        items(tiers){tier->
            FilterChip(selectedTier==tier,{onSelect(tier)},modifier=Modifier.testTag("gift-tier-${tier?:"all"}"),
                label={Text(CruiseGiftCatalog.tierLabel(tier))})
        }
    }
}
