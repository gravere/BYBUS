package com.example.limbuszhcn

import com.example.limbuszhcn.container.RuntimeLaunchStatus
import com.example.limbuszhcn.container.DesktopAvailability
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.CancellationException

class LaunchProblemsTest {
    @Test fun onlyAnObservedFreshInterruptionCanBecomeASecondChanceAlert(){
        val t=1234567L
        val report=RuntimeLaunchStatus(startedAtMillis=t,earlyGameExit=true,launchInterrupted=true)
        val problem=LaunchProblems.interrupted(report,false,t+10,0)
        assertNotNull(problem)
        assertEquals(t,problem!!.historyTime)
        assertNull(LaunchProblems.interrupted(report,true,t+10,0))
        assertNull(LaunchProblems.interrupted(report,false,t+10,t))
        assertNull(LaunchProblems.interrupted(report,false,t-1,0))
        assertNull(LaunchProblems.interrupted(report,false,t+LaunchProblems.MAX_AGE+1,0))
        assertNull(LaunchProblems.interrupted(report.copy(earlyGameExit=false),false,t+10,0))
        assertNull(LaunchProblems.interrupted(report.copy(startedAtMillis=null),false,t+10,0))
    }

    @Test fun explicitRetryIsTypedAndNeverDisplaysUntrustedExceptionData(){
        val secret="example.invalid/secret?token=private"
        val network=LaunchProblems.failed(14,1,IOException(secret,UnknownHostException(secret)))!!
        assertEquals(StartAction.Retry,network.action)
        assertTrue(network.reason.contains("网络"))
        assertFalse(network.toString().contains("private"))
        assertNull(LaunchProblems.failed(5,1,CancellationException()))
        assertEquals(StartAction.Update,LaunchProblems.failed(6,0,IllegalStateException("不兼容"))!!.action)
        assertEquals(StartAction.Import,LaunchProblems.failed(7,0,IllegalStateException("未安装游戏"))!!.action)
        assertEquals(StartAction.OriginalText,LaunchProblems.failed(8,2,IllegalStateException("启动超时"),true)!!.action)
        assertTrue(LaunchProblems.failed(9,1,IOException("ENOSPC"))!!.reason.contains("空间"))
        assertTrue(LaunchProblems.failed(10,2,IllegalStateException("游戏未及时打开"))!!.reason.contains("超时"))
        assertFalse(LaunchProblems.failed(10,2,IllegalStateException("signal 9"))!!.reason.contains("内存"))
    }

    @Test fun accountRecoveryDoesNotOverrideARunningSessionOrReopenAfterDismissal(){
        val status=RuntimeLaunchStatus(100,launchInterrupted=true,googleReturnExit=true)
        val issue=LaunchProblems.interrupted(status,false,200,0)!!
        assertEquals(StartAction.Google,issue.action)
        assertFalse(issue.reason.contains("登录成功"))
        assertNull(LaunchProblems.interrupted(status,true,200,0))
        assertNull(LaunchProblems.interrupted(status,false,200,issue.historyTime))
    }

    @Test fun unavailableAndArchivedDesktopHaveSeparateRecoveryFromEngineErrors() {
        val disabled=LaunchProblems.installation(1,DesktopAvailability.Disabled,false)
        assertTrue(disabled.title.contains("已停用"))
        assertTrue(disabled.hint.contains("启用"))
        assertFalse(LaunchProblems.installation(1,DesktopAvailability.Disabled,true).title.contains("停用"))
        assertTrue(LaunchProblems.installation(2,DesktopAvailability.Unavailable,false).title.contains("无法读取"))
        for(cause in listOf("桌面原版已由系统归档","已找到桌面原版","当前系统空间未找到可用的原版"))
            assertEquals(StartAction.Import,LaunchProblems.failed(5,0,IllegalStateException(cause))!!.action)
    }

    @Test fun displayAndHostHaveSeparateActions(){
        assertEquals(StartAction.Check,LaunchProblems.host(99,true).action)
        assertEquals(StartAction.Connect,LaunchProblems.embedded(99,false).action)
        assertEquals(StartAction.Return,LaunchProblems.embedded(99,true).action)
        assertNotEquals(LaunchProblems.host(99).id,LaunchProblems.embedded(99,true).id)
    }

    @Test fun independentCopyCanDifferFromTheDesktopWithoutSilentlySwitchingSources(){
        val message=LaunchProblems.sourceHint(true,514,509)!!
        assertTrue(message.contains("b514") && message.contains("b509") && message.contains("较旧"))
        assertNull(LaunchProblems.sourceHint(false,514,509))
        assertNull(LaunchProblems.sourceHint(true,514,null))
        assertNull(LaunchProblems.sourceHint(true,514,514))
        assertEquals(StartAction.Update,LaunchProblems.failed(90,2,IllegalStateException("signal 9"))!!.action)
        assertEquals(StartAction.Update,LaunchProblems.interrupted(
            RuntimeLaunchStatus(startedAtMillis=99,earlyGameExit=true),false,200,0)!!.action)
    }

    @Test fun noLocalPackShowsImportWithoutExposingTheUnderlyingUrl() {
        val result=LaunchProblems.failed(7,1,IllegalStateException("更新连接失败；本地汉化未通过完整校验",
            IllegalStateException("没有通过完整校验的本地汉化包，请联网后重试")))!!
        assertTrue(result.translationImport && result.networkHelp)
        assertTrue(result.hint.contains("导入"))
        assertEquals(StartAction.Retry,result.action)
        assertFalse(LaunchProblems.failed(8,2,java.net.SocketTimeoutException())!!.translationImport)
    }

}
