package com.example.limbuszhcn

import com.example.limbuszhcn.container.RuntimeLaunchStatus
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
}
