package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Raw game definition table only; not a record of owned or currently obtainable gifts. */
internal object CruiseGiftRegistryDiagnostics {
    private const val MAX_ROWS=1500
    private val keywords=setOf("None","Combustion","Laceration","Vibration","Burst","Sinking",
        "Breath","Charge","Slash","Penetrate","Hit","Random")
    private val statuses=setOf("unready","stabilizing","reading","invalid","raw")
    private val reasons=setOf("dungeon","dungeons","list","changed","signature","row","keyword_or_duplicate")

    private fun integer(value:Any?):Int? = when(value) {
        is Int -> value
        is Long -> value.takeIf{it in Int.MIN_VALUE..Int.MAX_VALUE}?.toInt()
        else -> null
    }

    const val CACHE_FILE="mirror-gift-registry.json"
    private const val CACHE_AGE_MS=15*60_000L

    /** Explicit export validates both source identity/freshness and every raw row again. */
    fun export(frame:JSONObject?,saved:JSONObject?,observer:JSONObject?,now:Long):JSONObject? {
        val pid=integer(observer?.opt("pid"))?.takeIf{it>0}
        val live=pid!=null&&frame?.optString("status")=="observing"&&integer(frame.opt("pid"))==pid&&
            frame.optLong("capturedElapsed")>0&&now-frame.optLong("capturedElapsed") in 0..5000&&
            !frame.optBoolean("truncated")
        val summary=capture(frame)
        val cached=saved?.optJSONObject("registry")
        val captured=saved?.optLong("capturedElapsed")?:0
        val subsequentSameGuestFrame=pid!=null&&integer(frame?.opt("pid"))==pid&&
            (frame?.optLong("capturedElapsed")?:0)>=captured
        if(pid!=null&&saved?.optInt("schema")==1&&integer(saved.opt("pid"))==pid&&
            captured>0&&now-captured in 0..CACHE_AGE_MS&&cached?.optString("status")=="raw"&&
            (!subsequentSameGuestFrame||summary==null||
                (summary.optString("status")=="raw"&&summary.optInt("dungeon")==cached.optInt("dungeon")))) {
            sanitize(cached,includeRows=true)?.takeIf{it.has("rows")}?.let{
                return it.put("source","same_guest_cache").put("capturedElapsed",captured)
            }
        }
        return if(live)capture(frame,includeRows=true) else summary?.let{
            if(it.optString("status")=="raw")it.put("status","unready").put("reason","stale_capture") else it
        }
    }

    fun capture(frame:JSONObject?,includeRows:Boolean=false):JSONObject? {
        val models=frame?.optJSONArray("models")?:return null
        val registry=(0 until minOf(models.length(),512)).mapNotNull(models::optJSONObject)
            .singleOrNull{it.optString("type")=="Cruise.RawMirrorGiftRegistry"}?:return null
        return sanitize(registry,includeRows)
    }

    private fun sanitize(registry:JSONObject,includeRows:Boolean):JSONObject? {
        if(registry.optString("type")!="Cruise.RawMirrorGiftRegistry")return null
        val status=registry.optString("status").takeIf{it in statuses}?:return null
        val dungeon=integer(registry.opt("dungeon"))?.takeIf{it>=0}?:return null
        val count=integer(registry.opt("count"))?.takeIf{it in 0..MAX_ROWS}?:return null
        val scanned=integer(registry.opt("scanned"))?.takeIf{it in 0..count}?:return null
        val safe=JSONObject().put("status",status).put("scope","raw_static_definitions")
            .put("dungeon",dungeon).put("count",count).put("scanned",scanned)
        registry.optString("reason").takeIf{it in reasons}?.let{safe.put("reason",it)}
        if(status!="raw"||!includeRows)return safe

        val input=registry.optJSONArray("rows")
        fun invalid()=safe.put("status","invalid").put("reason","malformed_export")
        if(dungeon==0||count==0||scanned!=count||input?.length()!=count)return invalid()
        val rows=JSONArray()
        var previousId=0
        for(i in 0 until count) {
            val row=input.optJSONArray(i)?.takeIf{it.length()==4}?:return invalid()
            val id=integer(row.opt(0))?.takeIf{it>previousId}?:return invalid()
            val tier=integer(row.opt(1))?.takeIf{it in 0..64}?:return invalid()
            val keyword=(row.opt(2) as? String)?.takeIf{it in keywords}?:return invalid()
            val ex=row.opt(3) as? Boolean?:return invalid()
            rows.put(JSONArray().put(id).put(tier).put(keyword).put(ex))
            previousId=id
        }
        return safe.put("rows",rows)
    }
}
