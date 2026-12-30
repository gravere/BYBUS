package com.example.limbuszhcn

import android.os.Bundle
import android.os.ResultReceiver
import android.view.Surface
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.lody.virtual.client.automation.LimbusEmbedded as Link
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Exercise the real home/TextureView with a local frame producer, never a user login. */
class PreviewReturnDeviceTest {
    @Suppress("DEPRECATION")
    @Test fun onlyLatestTicketReturnsToPortraitOnce() {
        assumeTrue(android.os.Build.HARDWARE in setOf("ranchu","goldfish"))
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val app=instrumentation.targetContext
        val frames=LinkedBlockingQueue<Long>()
        val requests=LinkedBlockingQueue<Long>()
        val replies=java.util.concurrent.ConcurrentHashMap<Long,ResultReceiver>()
        val producer=object:ResultReceiver(null) {
            override fun onReceiveResult(code:Int,data:Bundle?) {
                val id=data?.getLong(Link.TICKET) ?:return
                when(code) {
                    Link.ATTACH->{
                        assertTrue(data.getBoolean(Link.PORTRAIT))
                        val reply=requireNotNull(data.getParcelable<ResultReceiver>(Link.REPLY))
                        assertEquals(ResultReceiver::class.java,reply.javaClass)
                        replies[id]=reply
                        val surface=requireNotNull(data.getParcelable<Surface>(Link.VIEW))
                        val canvas=surface.lockCanvas(null)
                        try { canvas.drawColor(android.graphics.Color.DKGRAY) } finally { surface.unlockCanvasAndPost(canvas) }
                    }
                    Link.FRAME->frames.offer(id)
                    Link.REOPEN->requests.offer(id)
                }
            }
        }
        val intent=HomeDisplay.intent(app.packageName,Bundle().apply {
            putParcelable(Link.EXTRA,HomeDisplay.transport(producer))
            putInt("width",640);putInt("height",360)
            putBoolean("skip_legacy_migration",true)
        })
        ActivityScenario.launch<MainActivity>(intent).use {
            val ticket=requireNotNull(frames.poll(25,TimeUnit.SECONDS)){"No rendered home frame"}
            val reply=replies.getValue(ticket)
            fun signal(id:Long)=reply.send(Link.RETURNED,Bundle().apply{putLong(Link.TICKET,id)})
            signal(ticket-1)
            instrumentation.waitForIdleSync()
            assertTrue(requests.isEmpty())
            signal(ticket)
            assertEquals(ticket,requests.poll(5,TimeUnit.SECONDS))
            signal(ticket)
            instrumentation.waitForIdleSync()
            assertTrue(requests.isEmpty())
        }
    }
}
