package com.example.limbuszhcn

import com.example.limbuszhcn.selfupdate.AppUpdateStorageException
import com.example.limbuszhcn.selfupdate.UpdateHttpException
import java.io.IOException
import java.net.*
import java.util.concurrent.CancellationException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.*
import org.junit.Test

class NetworkPartnerTest {
    @Test fun knownNetworkCausesOnly() {
        val failures=listOf(UnknownHostException("private.example"),SocketTimeoutException(),
            NoRouteToHostException(), ConnectException(), SocketException("Connection reset"),
            IOException("网络不可用"), UpdateHttpException(504))
        for (failure in failures) {
            val issue=checkNotNull(LaunchProblems.failed(1,2,IOException("outer",failure)))
            assertTrue(failure.javaClass.name,issue.networkHelp)
            assertEquals(StartAction.Retry,issue.action)
            assertFalse((issue.hint+issue.reason).contains("private.example"))
        }
        assertEquals(StartAction.OriginalText,LaunchProblems.failed(2,1,SocketTimeoutException(),true)!!.action)
    }

    @Test fun neverSuggestConnectivityForUnrelatedFailuresOrRestrictions() {
        for(error in listOf(IOException("无法连接内嵌画面"),IllegalStateException("签名校验失败"),
            IllegalStateException("APK 版本无效"),IOException("ENOSPC"),IllegalStateException("启动超时"),
            SSLHandshakeException("certificate"), UpdateHttpException(403),UpdateHttpException(429,30_000),
            UpdateHttpException(404),UpdateHttpException(502,60_000),SecurityException(),
            AppUpdateStorageException(ConnectException()))) {
            assertFalse(error.javaClass.name, LaunchProblems.failed(3,2,error)!!.networkHelp)
        }
        assertNull(LaunchProblems.failed(3,2,CancellationException()))
        assertFalse(LaunchProblems.embedded(2,false).networkHelp)
        assertFalse(LaunchProblems.host(1,true).networkHelp)
    }

    @Test fun oldErrorSurvivesReadOnlyRefreshButNotTheNextTask() {
        val a=LauncherUiState(failed=true,message="network",networkFailure=true)
        val b=a.beginOperation("refresh",true).finishOperation("ready",false,true)
        assertTrue(b.networkFailure)
        assertEquals("network",b.message)
        val c=b.beginOperation("install",false).finishOperation("out of space",true,false)
        assertFalse(c.networkFailure)
    }

    @Test fun copyIsProductScopedAndTheGuideIsSearchable() {
        val url=URI(NetworkPartner.URL)
        assertEquals("https",url.scheme)
        assertEquals("www.et001.com",url.host)
        assertNull(url.rawQuery)
        assertNull(url.rawUserInfo)
        assertEquals(NetworkPartner.PAGE,GuideRoutes.panels[NetworkPartner.PAGE])
        assertEquals(NetworkPartner.NAME,GuideBook.find(NetworkPartner.PAGE).title)
        assertTrue(GuideBook.search("外星仔",false,false).any{it.key==NetworkPartner.PAGE})
        val guide = GuideBook.find(NetworkPartner.PAGE)
        assertEquals(guide.steps, NetworkPartner.steps)
        assertTrue(guide.steps.first().contains("本地游戏"))
        assertTrue(guide.steps[1].contains("滑动玩游戏"))
        assertTrue(guide.steps.last().contains("汉化包启动"))
        assertTrue(guide.steps.all { it.length <= 18 })
        PartnerTip.entries.forEach {
            assertTrue(it.text.contains("BYBUS"))
            assertTrue(it.text.contains("外星仔"))
            assertFalse(it.text.contains("GitHub",ignoreCase=true))
        }
    }
}
