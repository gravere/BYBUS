package com.example.limbuszhcn

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.selfupdate.*
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class AppUpdateFreshnessUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun refreshStatusAndVersionHistoryRemainReadable() {
        val release = AppRelease("v1.0.134-build.190", "v1.0.134", 190, 26, "a".repeat(64),
            ReleaseAsset(1, AppReleases.APK, 120_000_000), "- 修复：及时获取汉化更新\n- 优化：教程文字排版")
        var state by mutableStateOf(AppUpdateState(187, checked = true, release = release,
            checkedAtMillis = 1_795_900_000_000, history = listOf(
                AppVersionNotes(189, "v1.0.133", "- 修复：Google 登录返回"),
                AppVersionNotes(188, "v1.0.132", "- 修复：启动时意外退出"),
                AppVersionNotes(187, "v1.0.131", "- 修复：旧版内容"))))
        var checks = 0
        compose.setContent { LimbusZhCNTheme { Surface(Modifier.fillMaxSize()) {
            val c = LocalConfiguration.current
            LauncherDetailSurface(LauncherLayout.calculate(c.screenWidthDp.toFloat(), c.screenHeightDp.toFloat(), LocalDensity.current.fontScale),
                "app-update", {}) {
                AppUpdatesPane(state, { checks++; state = state.copy(networkChecking = true) }, {})
            }
        } } }
        compose.onNodeWithText("已连接 GitHub", substring = true).assertIsDisplayed()
        capture("updates-online")
        compose.onNodeWithText("v1.0.132").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("v1.0.131").assertDoesNotExist()
        compose.onNodeWithContentDescription("检查应用更新").performScrollTo().performClick()
        assertEquals(1, checks)
        compose.onNodeWithText("正在连接 GitHub").assertIsDisplayed()
        compose.runOnIdle { state = state.copy(networkChecking = false, networkFailed = true) }
        compose.onNodeWithText("连接失败 · 显示上次结果").assertIsDisplayed()
        capture("updates-offline")
        compose.onNodeWithContentDescription("检查应用更新").performClick()
        assertEquals(2, checks)
    }

    private fun capture(name: String) {
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        android.os.SystemClock.sleep(300) // Wait for the rendered frame, not only the semantics tree.
        val i = InstrumentationRegistry.getInstrumentation()
        val mode = InstrumentationRegistry.getArguments().getString("screen", "phone")
        val dir = File(i.targetContext.getExternalFilesDir(null), "freshness-ui").apply { mkdirs() }
        val image = i.uiAutomation.takeScreenshot()
        File(dir, "$mode-$name.png").outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
    }
}
