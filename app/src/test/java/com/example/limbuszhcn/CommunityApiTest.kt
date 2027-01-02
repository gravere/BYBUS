package com.example.limbuszhcn

import org.json.*
import org.junit.Assert.*
import org.junit.Test

class CommunityApiTest {
    @Test fun levelAndAppointmentBoundaries() {
        val special=setOf("眼线","爪牙","首脑")
        for(level in -1..125){
            val role=communityRank("trainee",level)
            assertTrue(role !in special)
            val index=(level.coerceIn(1,100)-1)/10
            assertEquals(if(index==9)"特色收尾人" else "${9-index}阶收尾人",role)
        }
        assertEquals("眼线",communityRank("translator",999))
        assertEquals("爪牙",communityRank("navigator",1))
        assertEquals("首脑",communityRank("conductor",1))
        assertFalse(PortalUser("id","A","","fixer_color",100).admin)
        assertFalse(PortalUser("id","A","","navigator",1).admin)
    }
    @Test fun fixedRoutesAndAccountIsolation(){
        listOf("admin/users","admin/email-test","https://bybus.org/api/community/summary",
            "dm/../friends","dm/x%2Fadmin","dm/x?view=app&before=-1","dm/x?view=app&before=0",
            "dm/threads?view=app","dm/unread/read","dm/x/read?next=2","posts?receipt=1&admin=1",
            "admin/contacts?offset=0&q=OK&other=true").forEach{assertFalse(it,CommunityPaths.accepts(it))}
        listOf("community/summary","community/events?kind=posts&before=3","dm/user-1?view=app&before=4",
            "dm/threads","admin/email-status","admin/contacts?offset=0&q=%E4%B8%AD","posts?receipt=1")
            .forEach{assertTrue(it,CommunityPaths.accepts(it))}
        assertFalse(communityWebLink(PortalHttp.SITE+"/configs/../admin"))
        assertFalse(communityWebLink(PortalHttp.SITE+".invalid/configs/page"))
        assertTrue(communityWebLink(PortalHttp.SITE+"/configs/team_18"))
        val api=CommunityApi(PortalTransport{path,_,_ ->
            assertEquals("community/summary",path)
            PortalResponse(JSONObject("""{"owner":"z","likes":1,"comments":3,"feedback":2,"unread":4,"incoming":1,"latest":77,"newestEvent":9}"""))
        })
        assertTrue(runCatching{api.summary("fixture","b")}.isFailure)
        val summary=api.summary("fixture","z")
        assertEquals(11,summary.total)
        assertEquals(4,summary.activity)
        assertEquals("77/9/",summary.mark)
        assertFalse(summary.overview.contains("77"))
    }
    @Test fun oneChatCannotMixWithAnotherOrConsumeALateMessage(){
        val requests=mutableListOf<String>()
        val api=CommunityApi{path,body,_->
            requests+=path
            require(CommunityPaths.accepts(path))
            if(body==null)PortalResponse(JSONObject("""{"next":40,"messages":[
                {"id":57,"sender_id":"x","recipient_id":"y","body":"out"},
                {"id":51,"sender_id":"y","recipient_id":"x","body":"in"},
                {"id":90,"sender_id":"z","recipient_id":"x","body":"unrelated"},
                {"id":92,"sender_id":"x","recipient_id":"z","body":"unrelated"}]}"""))
            else {
                assertEquals(51,body.getInt("through"))
                PortalResponse(JSONObject())
            }
        }
        val result=api.messages("account","x","y",87)
        assertEquals(listOf("in","out"),result.rows.map{it.body})
        assertEquals(listOf(false,true),result.rows.map{it.mine})
        assertEquals(40L,result.next)
        api.receipt("account","y",result.rows.first().id)
        assertEquals(listOf("dm/y?view=app&before=87","dm/y/read"),requests)
        assertTrue(runCatching{api.send("account","y","   ")}.isFailure)
        assertTrue(runCatching{api.receipt("account","y",0)}.isFailure)
    }
    @Test fun providerLabelsAreSummariesAndResponsesStrictlyScoped(){
        val api=CommunityApi{path,body,_->
            val data=when {
                path=="admin/email-status"->"""{"providers":[{"label":"Mailjet","state":"ready","sentToday":9,"hourlyLimit":50},{"label":"Other","state":"unconfigured"}]}"""
                path=="admin/bot-status"->"""{"configured":true,"groups":[{"label":"交流群","last_reply":"2027-01-01T00:15:00Z"}]}"""
                path.startsWith("admin/contacts?")->{
                    assertFalse(path.contains(" "))
                    assertTrue(path.contains("%26"))
                    """{"people":[{"id":"u_1","username":"甲"},{"id":"../bad","username":"乙"}]}"""
                }
                path=="community/read"->{
                    assertEquals(listOf(1,2),body!!.getJSONArray("ids").let{listOf(it.getInt(0),it.getInt(1))})
                    "{}"
                }
                else->"""{"items":[{"id":3,"kind":"like","actor":"甲","post_id":"post1","read_at":null},
                    {"id":5,"kind":"feedback","feedback_id":7,"status":"fixed","read_at":"yesterday"}]}"""
            }
            PortalResponse(JSONObject(data))
        }
        assertEquals(50,api.channels("k").single().hourly)
        assertEquals("交流群",api.bot("k")!!.single().label)
        assertEquals("u_1",api.directory("k",true,"  李 & 新 ").rows.single().id)
        assertEquals("甲 赞了你的配置",api.events("k",false).rows.single().title)
        assertEquals("反馈 #7 · 已修复",api.events("k",true).rows.single().title)
        assertFalse(api.events("k",true).rows.single().unread)
        api.mark("k",listOf(1,2,1))
        assertTrue(runCatching{api.mark("k",(1L..41L).toList())}.isFailure)
    }
    @Test fun blindReceiptCannotOpenForeignUrl(){
        val api=CommunityApi{_,_,_->PortalResponse(JSONObject().put("postId","../../admin"))}
        assertTrue(runCatching{api.publish("k",JSONObject())}.isFailure)
    }
}
