package com.example.limbuszhcn

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.pow

internal enum class BrandStyle(val title: String, val enter: Int) {
    Dots("点阵开机",860), Slash("斜切冲入",720), Bounce("几何弹落",900), Still("关闭",0);
    val dissolve get() = enter + 580
    val orbit get() = dissolve + 540
    val duration get() = if (this == Still) 0 else orbit + 520
}

internal object PassModel {
    const val pullThreshold=26
    // A Presentation can post an initial clear before the first game draw.
    // Wait for both time and fresh buffers. Never infer game activity from a still.
    fun splitFramesReady(frames:Int,elapsedMs:Long)=frames>=3 && elapsedMs>=120L
    fun canPresentPending(paperAtRest:Boolean,tutorial:Boolean,firstHome:Boolean,locked:Boolean):Boolean =
        paperAtRest && !tutorial && !firstHome && !locked
    fun nextStyle(previous:BrandStyle?,random:kotlin.random.Random=kotlin.random.Random.Default):BrandStyle =
        listOf(BrandStyle.Dots,BrandStyle.Slash,BrandStyle.Bounce).filterNot {it==previous}.random(random)
    fun tablet(shortSideDp:Int)=shortSideDp>=600
    fun travel(horizontal:Boolean,distance:Float)=if(horizontal)distance to 0f else 0f to distance
    fun pullReady(dx:Float,dy:Float,threshold:Float)=dy>=threshold && dy>kotlin.math.abs(dx)

    fun ripple(p:Float,rise:Float,decay:Float):Float {
        val t=(p/rise).coerceIn(0f,1f)
        return t*t*(3f-2f*t)*(1f-p.coerceIn(0f,1f)).pow(decay)
    }

    // Fractions are local to a subtask. Resets inside one stage must not rewind the rail.
    fun progress(previous:Float,stage:Int,fraction:Float?,frame:Boolean):Float {
        if(frame)return 1f
        val current=fraction?.takeIf{it.isFinite()}?.coerceIn(0f,1f)
        if(stage !in 0..2)return current?:0f
        val reached=(stage+(current?:0f))/3f
        return maxOf(previous,reached).coerceIn(0f,1f)
    }

    // A shader compilation or the Unity surface handoff may skip several
    // vsyncs. Advance only a short visual step after that gap, in either direction.
    fun transitionStep(current:Float,goal:Float,nanos:Long,scale:Float):Float {
        if(!scale.isFinite()||scale<=0f)return goal
        val amount=nanos.coerceIn(0L,32_000_000L).toFloat()/(780_000_000f*scale)
        return if(goal>current)minOf(goal,current+amount) else maxOf(goal,current-amount)
    }
    fun tabOffset(widths:List<Int>,selected:Int,gap:Int,viewport:Int,current:Int,limit:Int):Int {
        if(selected !in widths.indices || viewport<1 || widths.any{it<1})return current
        val start=widths.take(selected).sum()+gap*selected
        val end=start+widths[selected]
        val inset=gap*2
        return if(start<current+inset || end>current+viewport-inset)
            ((start+end-viewport)/2).coerceIn(0,maxOf(0,limit)) else current
    }

    // Fade the incoming layers in sequence while the perforated ticket is still leaving.
    fun range(t:Float,start:Float,end:Float)=((t-start)/(end-start)).coerceIn(0f,1f)
    private fun dissolve(t:Float)=t*t*(3f-2f*t)
    // Paint the view behind the ticket before the separation exposes it.
    // The same sampled curves run backwards when the ticket rejoins.
    const val paperEnd=.76f
    fun paperOpacity(t:Float)=1f-dissolve(range(t,.22f,paperEnd))
    fun screenOpacity(t:Float)=dissolve(range(t,.015f,.35f))
    fun controlOpacity(t:Float)=dissolve(range(t,.07f,.47f))
    fun seamProgress(t:Float)=range(t,.06f,.86f)

    fun railReveal(elapsed:Float,style:BrandStyle):Float {
        if(style==BrandStyle.Still)return 1f
        val t=(elapsed-style.dissolve)/(style.duration-style.dissolve)
        return 1f-(1f-((t-.50f)/.42f).coerceIn(0f,1f)).pow(5)
    }

    fun paperFeed(t:Float):Float = when {
        t<.10f -> .04f+.9f*t.coerceAtLeast(0f)
        t<.36f -> .13f+.23f*(t-.10f)/.26f
        t<.64f -> .36f+.36f*(t-.36f)/.28f
        t<.90f -> .72f+.24f*(t-.64f)/.26f
        t<1f -> .96f+.4f*(t-.90f)
        else -> 1f
    }

    fun percent(translated: Long?, total: Long?): String {
        if (translated==null || total==null || total<=0 || translated<0 || translated>total) return "—"
        if (translated==total) return "100%"
        val value = translated.toDouble()/total*100
        return when {
            value >= 99.995 -> ">99.99%"
            value > 0 && value < .005 -> "<0.01%"
            value >= 99.95 || value > 0 && value < .05 -> String.format(Locale.ROOT,"%.2f%%",value)
            else -> String.format(Locale.ROOT,"%.1f%%",value)
        }
    }

    fun date(value: String?): String {
        if (value.isNullOrBlank()) return "—"
        if (value.length !in setOf(8,10) || !value.all(Char::isDigit)) return value
        val day = runCatching { LocalDate.parse(value.take(8), DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull() ?: return value
        return day.format(DateTimeFormatter.ofPattern("MM.dd",Locale.ROOT))
    }

    fun time(millis: Long?, launch: Boolean = false, zone: ZoneId = ZoneId.systemDefault(),
             today: LocalDate = LocalDate.now(zone)): String {
        if (millis == null || millis <= 0L) return if (launch) "尚未启动" else "—"
        val local = Instant.ofEpochMilli(millis).atZone(zone)
        return local.format(DateTimeFormatter.ofPattern(when {
            launch && local.toLocalDate() == today -> "'今天' HH:mm"
            local.year != today.year -> "yyyy/MM/dd"
            else -> "MM/dd HH:mm"
        },Locale.CHINA))
    }

    fun sync(local: String?, remote: String?, current: Boolean, checking: Boolean, stale: Boolean): String = when {
        !current -> "未启用"
        checking -> "校验中"
        stale -> "上次记录"
        local.isNullOrBlank() -> "待准备"
        remote.isNullOrBlank() -> "待检查"
        local == remote -> "已同步"
        local.toLongOrNull() == null || remote.toLongOrNull() == null -> "版本不同"
        local.toLong() < remote.toLong() -> "可更新"
        else -> "本地较新"
    }
}
