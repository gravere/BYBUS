package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Cross-check only the twelve game-supplied slots. A strategy's deployment,
 * yesterday's inventory and illustration availability never determine membership. */
internal object EquippedRoster {
    private data class Receipt(val raw:String,val ids:List<Int>,val verified:String?)
    // One most recent observation per slot. Repeated battle frames do not inflate
    // dozens of identical gzip streams. No account data leaves this process.
    private val last=arrayOfNulls<Receipt>(40)

    @Synchronized private fun verify(slot:Int,raw:String,ids:List<Int>):String? {
        last[slot]?.takeIf{it.raw==raw && it.ids==ids}?.let{return it.verified}
        val team=(FormationCode.read(raw) as? FormationRead.Known)?.formation ?: return null
        if(team.members.any{it.identity!=0 && it.identity!=ids[it.sinner-1]})return null
        val code=if(team.members.none{it.identity==0})raw else {
            val filled=team.copy(members=team.members.map{it.copy(identity=ids[it.sinner-1])})
            if(!filled.usable)return null
            FormationCode.write(filled)
        }
        last[slot]=Receipt(raw,ids,code)
        return code
    }

    /** Raw data stays in the private snapshot. Never rewrite unknown formats or
     * disagreeing IDs. Those slots are withheld from both restoration and sync. */
    fun check(rows:JSONArray?) {
        if(rows==null || rows.length() !in 1..40)return
        for(i in 0 until rows.length()) {
            val row=rows.optJSONObject(i)?:continue
            val equipped=row.optJSONArray("equippedIds")?:continue
            val slot=row.optInt("id",-1)
            if(slot !in last.indices || row.has("rosterCheck"))continue
            val raw=row.optString("code")
            val ids=if(equipped.length()==12) List(12){equipped.optInt(it)} else emptyList()
            val valid=ids.size==12 && ids.indices.all{ids[it]/100==101+it && ids[it]%100!=0}
            val code=if(valid)verify(slot,raw,ids)else null
            when(code) {
                null -> {
                    row.put("rosterCheck","conflict").put("empty",false)
                    row.remove("code")
                }
                raw -> row.put("rosterCheck","confirmed")
                else -> row.put("rosterCheck","filled").put("code",code).put("empty",false)
            }
        }
    }
}
