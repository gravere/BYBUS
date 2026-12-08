package com.example.limbuszhcn.automation

import org.junit.Assert.assertTrue
import org.junit.Test

class CruiseOverlayNoticeTest {
    @Test fun closeHintExplainsBothNotificationAndDisabledNotificationRecovery() {
        val notified=CruiseOverlayNotice.hiddenHint(true)
        assertTrue(notified.contains("系统通知")&&notified.contains("打开悬浮窗"))
        val disabled=CruiseOverlayNotice.hiddenHint(false)
        assertTrue(disabled.contains("系统通知未开启")&&disabled.contains("巡航显示设置"))
    }
}
