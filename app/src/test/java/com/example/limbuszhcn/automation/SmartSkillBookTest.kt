package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SmartSkillBookTest {
    private fun table(vararg rows:JSONObject)=JSONObject().put("dataList",JSONArray(rows.toList()))
    private fun entry(id:Int,title:String,name:String)=JSONObject().put("id",id).put("title",title).put("name",name)
    private fun skill(id:Int,vararg lines:String)=JSONObject().put("id",id)
        .put("levelList",JSONArray(lines.map{JSONObject().put("name","测试招式").put("desc",it)}))

    @Test fun newPairMatchesExactCompanionAcrossVersionsNotTitleAlone() {
        val names=table(entry(10180,"明日事务所\n收尾人","李箱"),entry(10382,"高级定制::\n黑派 裁缝","堂吉诃德"),
            entry(10845,"高级定制::红派 织工","以实玛利"))
        val text="[ComboSkill]：与<noparse>明日事务所</noparse> 收尾人 李箱的技能共鸣时"
        val skills=table(skill(1028101,text,text),skill(1028102,text.replace("李箱","梅菲")),
            skill(1028103,"尚未解锁",text),skill(1028104,"[ComboSkill]：明日事务所 收尾人 李箱"),
            skill(1028105,"[WhenUse] 消耗1层[BrandNewGauge]"))
        val entries=mapOf("Personalities.json" to names,"Skills_personality-02.json" to skills)
        val book=SmartSkillBook.decode(entries.keys.toList(),entries::getValue)
        assertEquals(setOf(10382),book.black)
        assertEquals(setOf(10845),book.red)
        assertEquals(10180,book.skills.getValue(1028101).partner)
        assertTrue(book.skills.getValue(1028102).unknown)
        assertTrue(book.skills.getValue(1028103).unknown)
        assertTrue(book.skills.getValue(1028105).unknown)
        assertFalse(book.skills.getValue(1028101).unknown)
        assertEquals(setOf(10180),book.skills.getValue(1028104).assists)
        assertEquals(0,book.skills.getValue(1028104).partner)
        names.getJSONArray("dataList").put(entry(10181,"明日事务所 收尾人","李箱"))
        assertTrue(SmartSkillBook.decode(entries.keys.toList(),entries::getValue).skills.getValue(1028101).unknown)
    }
    @Test fun noUptieLeakOrCollisionBetweenUpdates() {
        val same="[OnSucceedAttack] 对目标施加2层[Combustion]"
        val skills=table(skill(1028101,same,"[OnSucceedAttack] 对目标施加3层烧伤"),
            skill(1028102,"命中","[OnSucceedAttack] 对目标施加3层烧伤"),
            skill(1028103,"若目标的[Combustion]强度不低于5级"),
            skill(1028104,"[OnSucceedAttack] 对自身施加2层[Combustion]"))
        val key="Skills_personality-02.json"
        val book=SmartSkillBook.decode(listOf(key)){skills}
        val setup=book.skills.getValue(1028101).applies
        assertTrue(setup!=0)
        assertEquals(0,book.skills.getValue(1028102).applies)
        assertEquals(setup,book.skills.getValue(1028103).checks)
        assertEquals(0,book.skills.getValue(1028104).applies)
        val fresh=SmartSkillBook.decode(listOf(key)){table(skill(1028101,"新技能"))}
        assertEquals(0,fresh.skills.getValue(1028101).applies)
        val both=SmartSkillBook.decode(listOf(key,"Skills.json")){if(it==key)skills else table(skill(1028101,"新技能"))}
        assertFalse(both.skills.containsKey(1028101))
        assertTrue(SmartSkillBook.decode(listOf("Skills_Enemy.json")){error("wrong table")}.skills.isEmpty())
    }
    @Test fun newSkillIsPickedOnlyWhenSpecifiedAndAvailable() {
        val rule=SmartRule(identity=10281,move=SmartMove.Keep,specificSkill=1028109)
        val saved=SmartPolicy(true,listOf(rule))
        assertEquals(saved,SmartPolicy.parse(saved.json()))
        assertThrows(IllegalArgumentException::class.java){rule.copy(identity=10280)}
        val next=JSONObject().put("id",2).put("skill",1028109).put("tier",3)
        val hand=JSONArray().put(JSONObject().put("id",1).put("skill",1028101)).put(next)
        val slot=JSONObject().put("action",99).put("playable",true).put("identity",10281).put("unit",1)
            .put("picked",1).put("hand",hand)
        val b=JSONObject().put("round",1).put("turnKnown",true).put("defenseComplete",true)
            .put("defenseSlots",JSONArray().put(slot)).put("slotCount",1).put("tactics",true)
        assertTrue(SmartPlanner.plan(b,SmartPolicy(true)).isEmpty())
        assertEquals(2,SmartPlanner.plan(b,saved).single().control)
        next.put("allyRisk",true)
        assertTrue(SmartPlanner.plan(b,saved).isEmpty())
        next.remove("allyRisk")
        next.put("skill",1028108)
        assertTrue(SmartPlanner.plan(b,saved).isEmpty())
    }
}
