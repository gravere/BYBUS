package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Only actual theme choices count. The picker may still show the previous cleared floor. */
internal object CruiseDifficulty {
    fun from(o:JSONObject):Int {
        if(!o.has("hardFromFloor"))return 0
        // CruiseJsonImport returns Long even for a shared floor such as 3.
        // Android preferences and in-memory plans use Int. Reject coercion and wraparound.
        fun exact(key:String,default:Int):Int = when(val v=o.opt(key)) {
            null -> default
            is Int -> v
            is Long -> v.toInt().also { require(it.toLong()==v) { "转困难设置超出范围" } }
            else -> throw IllegalArgumentException("转困难设置必须为整数")
        }
        val start=exact("hardFromFloor",0)
        val end=exact("endFloor",5)
        require(start==0 || (o.opt("hard")==false && end in 2..5 && start in 2..end &&
            exact("weeklyBonus",0) in 0..1)) { "转困难层数或周常次数无效" }
        return start
    }
    fun hardAt(all:Boolean,start:Int,floor:Int)=all||start>0&&floor>=start
    fun matches(o:JSONObject,run:JSONObject):Boolean {
        val start=from(o)
        val hard=run.opt("hard") as? Boolean?:return false
        if(start==0)return hard==o.optBoolean("hard") &&
            !(o.optInt("endFloor")>5&&run.opt("hardAllFloors")==false&&run.optBoolean("cleared"))
        val floor=run.optInt("floor",-1)+1
        if(floor !in 1..o.optInt("endFloor",5)||run.optBoolean("infinity"))return false
        // Before the next pack is chosen the save can already have advanced its floor index.
        val previous=run.optInt("clearedFloor",-1)+1
        val active=if(run.optInt("theme",-1)==0&&previous==floor-1)previous else floor
        return hard==hardAt(false,start,active)
    }
}
