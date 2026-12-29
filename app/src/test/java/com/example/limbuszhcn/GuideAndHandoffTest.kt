package com.example.limbuszhcn

import com.example.limbuszhcn.automation.AutomationStore
import com.example.limbuszhcn.automation.CruiseUiSignal
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class GuideAndHandoffTest {
    @Test fun everyQuickPageAndToolHasAThreeStepReplay() {
        val guides=GuideBook.entries
        assertEquals(guides.size,guides.map{it.key}.distinct().size)
        assertEquals(guides.size,guides.map{it.title}.distinct().size)
        guides.forEach { page->
            assertEquals(page.title,3,page.steps.distinct().size)
            assertTrue(page.title,page.steps.none{it.isBlank()})
            assertTrue(page in GuideBook.search(page.title,true,true))
        }
        LauncherPage.entries.forEach {page-> assertNotEquals("tools",GuideBook.quick(page));GuideBook.find(GuideBook.quick(page))}
        listOf("tools","maintenance","accounts","game-accounts","mods","status","error","project","coverage",
            "updates","app-update","translation","ai-translation","ai-entries","ai-base-update","clear-data",
            "repair","resource-preparation","google","desktop-icon","game-orientation","portal","feedback","about")
            .forEach{assertEquals(it,GuideBook.find(GuideBook.detail(it)).key)}
        listOf("指定 E.G.O","E.G.O 规则","逐层制约","购买优先级","逐件强化","镜像迷宫饰品图鉴",
            "目标合成","守备触发饰品","E.G.O 饰品锁定","饰品观测","饰品优先级","新建队伍",
            "队伍配置","出战顺序","生效卡包","分层商店","主题卡包","画面设置","快捷任务",
            "选择人格","选择目标状态","选择自身状态","本队规则","全局规则","修改规则","修改快捷任务",
            "Mod 与背景音乐","背景音乐","我的模组","数据迁移","确认导入的星光替补","选择星光替补").forEach {
                assertNotEquals(it,"tools",GuideBook.workspace(it))
                GuideBook.find(GuideBook.workspace(it))
            }
        val lite=GuideBook.search("",false,false).map{it.key}
        assertFalse(lite.any{it in setOf("cruise","helm","mods","floating","music","fonts")})
        assertTrue("反馈" in GuideBook.search("反馈",true,true).first().title)
    }
    @Test fun missedFramesNeverTeleportEitherTicketHalf() {
        for(goal in listOf(0f,1f)) {
            var p=1f-goal
            for(i in 0..65) {
                val q=PassModel.transitionStep(p,goal,if(i==12)900_000_000L else 16_666_666L,1f)
                assertTrue(kotlin.math.abs(q-p)<.042f)
                assertTrue(q in 0f..1f && (q-p)*(2*goal-1)>=0)
                p=q
            }
            assertEquals(goal,p,0f)
        }
        assertEquals(1f,PassModel.transitionStep(0f,1f,0,0f),0f)
    }
    @Test fun selectedTabRemainsFullyVisibleIncludingAllGaps() {
        val widths=listOf(155,135,188,144,166,160,116,101,133,116,121)
        for(gap in 1..12)for(view in listOf(252,410,602,902)) {
            val max=widths.sum()+widths.lastIndex*gap-view
            var scroll=0
            for(i in widths.indices+widths.indices.reversed()){
                scroll=PassModel.tabOffset(widths,i,gap,view,scroll,max)
                val start=widths.take(i).sum()+i*gap
                assertTrue(scroll<=start && scroll+view>=start+widths[i])
            }
        }
    }
    @Test fun onlyCommittedTransitionsWakeTheWarmTaskReader() {
        val storage=Files.createTempDirectory("cruise-signal").toFile()
        try {
            val store=AutomationStore(storage)
            val row=JSONObject().put("schema",1).put("id","sample").put("status","running")
            store.write("cruise.json",row)
            val seen=CruiseUiSignal.revision
            store.write("cruise.json",row.put("label","正在选招"))
            assertEquals(seen,CruiseUiSignal.revision)
            store.write("cruise.json",row.put("status","paused"))
            runBlocking {withTimeout(350){CruiseUiSignal.awaitChange(seen)}}
            assertEquals("paused",store.read("cruise.json")?.optString("status"))
            val next=CruiseUiSignal.revision
            store.write("cruise.json",row.put("status","running"))
            assertNotEquals(next,CruiseUiSignal.revision)
        } finally{storage.deleteRecursively()}
    }
}
