package com.example.limbuszhcn

import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import android.view.WindowManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import java.net.InetAddress
import java.net.Socket
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Only a disposable emulator and the isolated local D1 test bridge. No real sessions or endpoints. */
class CommunityDeviceTest {
    @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val context=instrumentation.targetContext.applicationContext

    @Test fun inboxAndAdminDesk(){
        assumeTrue(Build.HARDWARE in setOf("ranchu","goldfish"))
        val args=InstrumentationRegistry.getArguments()
        val port=args.getString("communityTestPort")?.toIntOrNull()
        assumeTrue(port!=null && port in 20000..50000)
        val transport=PortalTransport {path,body,session->
            Socket(InetAddress.getByName("127.0.0.1"),requireNotNull(port)).use { client->
                client.soTimeout=18000
                val request=JSONObject().put("path",path).put("payload",body).put("session",session)
                client.getOutputStream().bufferedWriter().apply{write(request.toString());newLine();flush()}
                val reply=JSONObject(client.getInputStream().bufferedReader().readLine())
                val data=reply.getJSONObject("payload")
                if(!data.optBoolean("ok"))throw PortalError(reply.getInt("status"),"fixture $path")
                PortalResponse(data)
            }
        }
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
        val store=PortalStorage(context,"community.test.session")
        val s=PortalSession(scope,store,PortalApi(transport))
        val box=CommunityController(scope,s,CommunityApi(transport))
        fun await(condition:()->Boolean) {
            ui.waitUntil(timeoutMillis=42000){condition() || box.issue.isNotEmpty() || s.issue}
            ui.waitForIdle()
            assertTrue(s.message,!s.issue)
            assertEquals("",box.issue)
        }
        fun shoot(name:String){
            if(args.getString("captures")!="1")return
            ui.waitForIdle()
            val screen=instrumentation.uiAutomation.takeScreenshot()?:error("screen unavailable")
            context.getExternalFilesDir(null)!!.resolve("qa-$name.png").outputStream().use {
                screen.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
            }
            screen.recycle()
        }
        fun useFixture(id:String) {
            val token=transport.request("fixture/"+id,null,null).result.getString("fixture")
            store.write(token)
            ui.runOnIdle{s.enter(false)}
            await{s.user?.id==id && s.idle}
            ui.runOnIdle{box.account(id);box.switch(InboxPage.Chats);box.poll()}
            await{!box.busy}
        }
        try {
            store.clear()
            // Match the launcher's real window ownership. The default test Activity can
            // pan the entire screen above the IME, masking the actual chat geometry.
            ui.runOnUiThread {
                ui.activity.enableEdgeToEdge()
                ui.activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            }
            ui.setContent {
                LimbusZhCNTheme {
                    BoxWithConstraints(Modifier.fillMaxSize()){
                        val layout=LauncherLayout.calculate(maxWidth.value,maxHeight.value,LocalDensity.current.fontScale)
                        var full by remember{mutableStateOf(true)}
                        if(full)LauncherDetailSurface(layout,"community",onDismiss={},
                            onBack=if(box.isChild)box::back else null,
                            communityTitle=box.heading,minimize={box.resizing(ChatSize.Small);full=false}) {
                            CommunityContent(s,box,{},{})
                        } else CommunityDock(s,box,true,false,
                            expand={box.expanded();full=true},open={},link={})
                    }
                }
            }
            fun visible(label:String,frame:String) {
                try { ui.waitUntil(14000){ui.onNodeWithText(label).isDisplayed()} }
                finally {shoot(frame)}
            }
            useFixture("staff")
            assertTrue(s.user!!.admin)
            ui.onNodeWithText("服务状态").performClick()
            await{box.channels.isNotEmpty() && !box.busy}
            ui.onNodeWithText("Mailjet").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("交流群").performScrollTo().assertIsDisplayed()
            assertTrue(box.groups!!.first().reply.isNotBlank())
            shoot("services")
            ui.onNodeWithContentDescription("返回上一页").performClick()
            ui.onNodeWithText("联系用户").performClick()
            await{box.people.rows.isNotEmpty()&&!box.busy}
            ui.onNodeWithText("昵称或用户 ID").performTextInput("成员")
            await{box.people.rows.size==1&&!box.busy}
            ui.onNodeWithText("成员样本").performClick()
            await{box.page==InboxPage.Thread&&!box.busy}
            ui.onNodeWithTag("message-draft").performTextInput("本地联调私信")
            ui.onNodeWithTag("send-message").performClick()
            await{box.messages.rows.any{it.body=="本地联调私信"}&&!box.writing}
            assertTrue(box.messages.rows.last().mine)
            visible("本地联调私信","sent")
            useFixture("member")
            await{box.summary.total>=4 && box.threads.isNotEmpty()}
            assertEquals(1,box.summary.messages)
            assertEquals("5阶收尾人",s.user!!.badge)
            ui.onNodeWithText("服务状态").assertDoesNotExist()
            ui.onNodeWithText("联系用户").assertDoesNotExist()
            shoot("inbox")
            ui.onNodeWithText("本地联调私信").performClick()
            await{box.summary.messages==0 && box.messages.rows.size==1}
            ui.onNodeWithContentDescription("缩小聊天").performClick()
            ui.onNodeWithTag("community-mini").assertIsDisplayed()
            ui.onNodeWithTag("message-draft").performTextInput("收到，感谢")
            ui.onNodeWithContentDescription("收起到侧边").performClick()
            ui.onNodeWithTag("community-edge").assertIsDisplayed()
            shoot("edge")
            ui.onNodeWithTag("community-edge").performClick()
            ui.onNodeWithTag("message-draft").assertTextContains("收到，感谢")
            ui.onNodeWithTag("send-message").performClick()
            await{box.messages.rows.size==2&&!box.writing}
            visible("收到，感谢","mini")
            ui.onNodeWithContentDescription("展开聊天").performClick()
            visible("收到，感谢","conversation")
            ui.onNodeWithContentDescription("返回上一页").performClick()
            ui.onNodeWithText("互动").performClick()
            await{box.events.rows.size==2 && !box.busy}
            shoot("activity")
            ui.onNodeWithText("标记 2 条已读").performClick()
            await{box.summary.activity==0&&!box.writing}
            assertEquals(1,box.summary.feedback)
            ui.onNodeWithText("反馈").performClick()
            await{box.events.rows.size==1 && !box.busy}
            ui.onNodeWithText("已修复",substring=true).assertIsDisplayed()
            shoot("feedback")
            ui.onNodeWithText("标记 1 条已读").performClick()
            await{box.summary.feedback==0 && !box.writing}
            ui.onNodeWithText("好友").performClick()
            await{box.friends.accepted.isNotEmpty()&&!box.busy}
            ui.onNodeWithText("好友样本").performClick()
            await{box.peer?.id=="friend"&&!box.busy}
            ui.onNodeWithTag("message-draft").performTextInput("仅测试好友")
            ui.onNodeWithTag("send-message").performClick()
            await{box.messages.rows.lastOrNull()?.body=="仅测试好友"}
            ui.runOnIdle{box.account(null)}
            assertTrue(box.threads.isEmpty()&&box.messages.rows.isEmpty()&&box.events.rows.isEmpty())
            assertTrue(box.groups==null&&box.channels.isEmpty()&&box.summary.total==0)
        } finally {scope.cancel();store.clear()}
    }
}
