package com.example.limbuszhcn.container

import java.nio.file.Files
import kotlin.io.path.readText
import kotlin.io.path.writeText
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EarlyGameExitTest {
    @get:Rule val folder = TemporaryFolder()
    private val root get() = folder.root.toPath().resolve("translation-index")
    private val started get() = Files.getLastModifiedTime(root.resolve("launch.request")).toMillis()
    private fun launch(state: String = "index_loaded", version: Long = 300): RuntimeReceipt {
        val receipt = RuntimeReceipt(root)
        receipt.beginLaunch(version)
        val request = root.resolve("launch.request").readText().trim()
        root.resolve("runtime-state.properties").writeText(
            "request=$request\npid=42\nstate=$state\nfontState=pending")
        return receipt
    }

    private fun signal() = GameProcessExit(42, started + 16000, "signal", true, 300, 2, 9)

    @Test fun onlyCorrelatedGoogleReturnsOfferAccountRecovery() {
        val receipt=launch("hooks_installed")
        val id=root.resolve("launch.request").readText().trim()
        val log=root.resolve("google-auth-state.log")
        val end=GameProcessExit(42,started+186000,"signal",true,300,2,11)
        fun line(t:Long,pid:Int,event:String,result:Int=0) =
            "time=${started+t} pid=$pid request=$id event=$event result=$result present=1\n"
        fun pair(t:Long)=line(t,6,"BRIDGE_START")+line(t+2000,6,"BRIDGE_RESULT",-1)
        fun detected(text:String,exit:GameProcessExit=end):Boolean {
            log.writeText(text)
            return receipt.status(findExit={exit}).googleReturnExit
        }
        val one=pair(171000)
        val repeated=pair(96000)+pair(103000)+pair(159000)+one
        assertTrue(detected(repeated))
        assertFalse(detected(one))
        assertTrue(detected(one+line(174000,42,"PLAYER_FOCUSED")))
        assertFalse(detected(one+line(174000,99,"PLAYER_FOCUSED")))
        assertFalse(detected(repeated.replace(id,"stale")))
        assertFalse(detected(repeated+line(183000,6,"BRIDGE_START")))
        assertFalse(detected(repeated+line(183000,6,"BRIDGE_START")+line(184000,6,"BRIDGE_RESULT")))
        for(other in listOf(end.copy(status=9),end.copy(reason=10),end.copy(gameCheckpoint=false),
            end.copy(versionCode=301),end.copy(pid=43),end.copy(timestamp=started+204000)))assertFalse(detected(repeated,other))
        assertFalse(detected(repeated+"x".repeat(33000)))
    }

    @Test fun exitAfterActivityAcknowledgementOverridesStaleRunningFlag() {
        val receipt = launch()
        var exited = false
        val result = confirmGameHandoff(
            { receipt.status(findExit = { if (exited) signal() else null }) },
            { true }, { exited = true })
        assertFalse(result.first)
        assertTrue(result.second.launchInterrupted && result.second.earlyGameExit)
        assertFalse(result.second.awaitingGame)
        assertEquals("signal",result.second.issue)
    }

    @Test fun successfulFlowAndLateExitAreNotClassifiedAsStartupFailure() {
        val receipt = launch("hooks_installed")
        assertTrue(confirmGameHandoff({ receipt.status() }, { true }, { fail() }).first)
        assertFalse(receipt.status(findExit = { signal() }).earlyGameExit)
    }

    @Test fun staleUnidentifiedAndDifferentExitsNeverOfferFallback() {
        val receipt = launch()
        val event = signal()
        for (bad in listOf(event.copy(pid=1), event.copy(timestamp=started-1),
            event.copy(timestamp=started+30001),event.copy(gameCheckpoint=false),
            event.copy(versionCode=null), event.copy(versionCode=299),
            event.copy(reason=3),event.copy(status=11))) {
            assertFalse(receipt.status(findExit = { bad }).earlyGameExit)
        }
    }

    @Test fun independentLaunchOrOfficialErrorTakesPriority() {
        val receipt = launch()
        val old = signal()
        val result = receipt.status(findExit = { launch(version=301); old })
        assertFalse(result.earlyGameExit)
        val current = launch()
        val withCode = current.status({ _,_,_ -> listOf("50048") },{ signal().copy(timestamp=System.currentTimeMillis()) })
        assertFalse(withCode.earlyGameExit)
        assertTrue(withCode.issue.orEmpty().contains("50048"))
    }
}
