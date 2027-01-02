package com.example.limbuszhcn.automation

import com.example.limbuszhcn.LocalGuideReview

import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import androidx.compose.ui.Modifier
import androidx.compose.runtime.Composable
import com.example.limbuszhcn.LocalGamePanel
import com.example.limbuszhcn.Push
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

/** Match the actual window to the full-screen composition; content applies safe insets once. */
@Composable internal fun CruiseFullScreenDialog(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val review=LocalGuideReview.current
    val deck=LocalGamePanel.current
    if(deck!=null) {
        deck.Push(onDismiss,content)
        return
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.let {
                WindowCompat.setDecorFitsSystemWindows(it, false)
                val attributes = it.attributes
                // Some OEMs retain TYPE_APPLICATION's default fitted status-bar rectangle,
                // while Compose measures full display height. Do not hide the clipped row
                // with an arbitrary spacer: remove that second fit at the window boundary.
                if (Build.VERSION.SDK_INT >= 30) attributes.setFitInsetsTypes(0)
                if (Build.VERSION.SDK_INT >= 28) attributes.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                attributes.dimAmount = 0f
                it.attributes = attributes
                it.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                it.statusBarColor = android.graphics.Color.TRANSPARENT
                it.navigationBarColor = android.graphics.Color.TRANSPARENT
                WindowCompat.getInsetsController(it, it.decorView).apply {
                    isAppearanceLightStatusBars = true
                    isAppearanceLightNavigationBars = true
                }
            }
        }
        Box(Modifier.fillMaxSize().background(C.Background)) {
            if(review==null) {
                androidx.compose.runtime.CompositionLocalProvider(com.example.limbuszhcn.LocalVisitScope provides "editor"){
                    content()
                }
                com.example.limbuszhcn.CommunityCompanion(monitor=false)
                CruiseShelfHost()
            } else {
                androidx.compose.runtime.CompositionLocalProvider(LocalGuideReview provides null) {
                    content()
                    com.example.limbuszhcn.FeatureTour(com.example.limbuszhcn.GuideBook.find(review.topic),
                        close=review.close)
                }
            }
        }
    }
}
