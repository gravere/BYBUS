package com.example.limbuszhcn

import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.net.InetAddress
import java.net.Socket
import java.util.UUID

/** A disposable emulator and a local worker with an empty, disposable D1 schema.
 * The bridge accepts only fixture users. It is never part of a BYBUS install. */
class PortalDeviceTest {
    @get:Rule val ui=createComposeRule()
    private val context=InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    @Test fun accountAndFeedbackRoundTrip() {
        assumeTrue(Build.HARDWARE in setOf("ranchu","goldfish"))
        val port=InstrumentationRegistry.getArguments().getString("portalTestPort")?.toIntOrNull()
        assumeTrue(port!=null && port in 20000..50000)
        val transport=PortalTransport {path,body,session->
            Socket(InetAddress.getByName("127.0.0.1"),requireNotNull(port)).use { client->
                client.soTimeout=45000
                val request=JSONObject().put("path",path).put("payload",body).put("session",session)
                client.getOutputStream().bufferedWriter().apply{write(request.toString());newLine();flush()}
                val reply=JSONObject(client.getInputStream().bufferedReader().readLine())
                val result=reply.getJSONObject("payload")
                if(!result.optBoolean("ok"))throw PortalError(reply.getInt("status"),"fixture $path")
                val headers=mapOf<String?,List<String>>("set-cookie" to listOf(reply.optString("cookie")))
                PortalResponse(result,PortalHttp.sessionCookie(headers))
            }
        }
        val api=PortalApi(transport)
        val store=PortalStorage(context,"bybus.test.session")
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
        val s=PortalSession(scope,store,api)
        val suffix=UUID.randomUUID().toString().take(8)
        val email="qa-$suffix@example.invalid"
        val secret=UUID.randomUUID().toString()
        try {
            store.clear()
            ui.setContent {
                LimbusZhCNTheme {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        PortalContent(s,true,LauncherUiState(),{},{})
                    }
                }
            }
            fun awaitDone() {
                ui.waitUntil(timeoutMillis=55000){s.ready&&s.idle}
                ui.waitForIdle()
                assertFalse(s.message,s.issue)
            }
            fun tap(label:String)=ui.onNodeWithText(label).performScrollTo().performClick()
            fun set(index:Int,value:String)=ui.onAllNodes(hasSetTextAction())[index].performScrollTo().performTextReplacement(value)
            awaitDone()
            tap("注册")
            set(0,"试运行$suffix");set(1,email)
            tap("发送验证码"); awaitDone()
            set(2,"314159");set(3,secret)
            tap("注册并登录");awaitDone()
            val registered=requireNotNull(s.user)
            val restored=requireNotNull(store.read())
            assertEquals(registered,api.me(restored))
            assertFalse(context.noBackupFilesDir.resolve("bybus.test.session").readBytes().toString(Charsets.UTF_8).contains(restored))
            ui.runOnIdle{s.logout()};awaitDone()
            assertNull(store.read())
            assertNull(s.user)
            assertEquals(401,runCatching{api.me(restored)}.exceptionOrNull().let{(it as? PortalError)?.status})
            set(0,email);set(1,secret)
            ui.onAllNodesWithText("登录").onLast().performScrollTo().performClick()
            awaitDone()
            assertEquals(registered.id,s.user?.id)
            set(1,"测试机巡航暂停后页面状态延迟")
            tap("提交并上传诊断包");awaitDone()
            val ticket=s.history.single()
            assertTrue(ticket.size in 1..2*1024*1024)
            assertEquals("bug",ticket.kind)
            assertEquals("cruise",ticket.category)
            assertTrue(ticket.device.isNotBlank())
            tap("撤回反馈")
            ui.onNodeWithText("取消").performClick()
            assertEquals("new",s.history.single().status)
            tap("撤回反馈")
            ui.onNodeWithText("确认撤回").performClick()
            awaitDone()
            ui.runOnIdle{s.records(true)};awaitDone()
            val withdrawn=s.history.single()
            assertEquals("withdrawn",withdrawn.status)
            assertEquals(0,withdrawn.size);assertEquals("",withdrawn.message)
            ui.runOnIdle{s.logout()};awaitDone()
            assertTrue(s.history.isEmpty())
        }finally{scope.cancel();store.clear()}
    }
}
