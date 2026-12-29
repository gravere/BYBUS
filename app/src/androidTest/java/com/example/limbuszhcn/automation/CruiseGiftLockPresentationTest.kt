package com.example.limbuszhcn.automation

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File

class CruiseGiftLockPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun illustratedCardShowsArtworkAndReflectsSelection() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = 99000123
        val cached = File(File(context.cacheDir, "cruise-art").apply { mkdirs() }, TeamArtwork.giftKey(id,"fixture")+".webp")
        check(cached.createNewFile())
        try {
            val art = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
            try {
                art.eraseColor(Color.BLUE)
                cached.outputStream().use { check(art.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally {
                art.recycle()
            }
            val gift = CruiseGift(id, "测试饰品图片", "", "fixture", "None", 4)
            val locked = mutableStateOf(false)
            compose.setContent {
                LimbusZhCNTheme {
                    CruiseGiftSelectionGrid(Modifier.fillMaxSize()) {
                        item(id) {
                            CruiseSelectableGiftCard(gift, locked.value, true, "已锁定",
                                onClick = { locked.value = !locked.value },
                                modifier = Modifier.testTag("gift-lock-card-fixture"))
                        }
                    }
                }
            }
            compose.waitUntil(5_000) {
                compose.onAllNodesWithContentDescription(gift.name, useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithContentDescription(gift.name, useUnmergedTree = true).assertIsDisplayed()
            val card = compose.onNodeWithTag("gift-lock-card-fixture")
            card.assertIsNotSelected().performClick()
            card.assertIsSelected()
            compose.onNodeWithText("已锁定", useUnmergedTree = true).assertIsDisplayed()
            card.performClick().assertIsNotSelected()
        } finally {
            cached.delete()
        }
    }

    @Test fun removingAnUnlistedLockSavesOnlyAfterConfirmation() {
        val unknown = 99000456
        var saved: Set<Int>? = null
        compose.setContent {
            LimbusZhCNTheme {
                CruiseGiftLockPicker(setOf(unknown), onDismiss = {}, onSave = { saved = it })
            }
        }
        compose.onNodeWithTag("gift-lock-search").performTextReplacement(unknown.toString())
        compose.onNodeWithTag("gift-lock-grid").performScrollToKey(unknown)
        compose.onNodeWithTag("gift-lock-card-$unknown").assertIsSelected().performClick()
        compose.runOnIdle { assertEquals(null, saved) }
        compose.onNodeWithText("保存").performClick()
        compose.runOnIdle { assertEquals(emptySet<Int>(), saved) }
    }
}
