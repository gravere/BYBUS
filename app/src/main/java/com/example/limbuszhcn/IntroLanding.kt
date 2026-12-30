package com.example.limbuszhcn

import kotlin.math.roundToInt

/** A single, short handoff from the frame on screen. Keep the original velocity
 * at the join and come to rest at the end, without replaying unused keyframes.
 * All values are read at draw time from the same animation clock. */
internal class IntroLanding private constructor(private val style:BrandStyle, private val from:Float) {
    private val remaining=style.duration-from
    private val initial=from/style.duration
    val duration=(240-40*ramp((from-700f)/360f)).roundToInt().coerceAtMost(remaining.toInt())
    val feedTabsTogether=initial<.90f

    private fun fraction(clock:Float)=((clock-from)/remaining).coerceIn(0f,1f)

    // Quintic Hermite with zero acceleration at each end, one initial tangent
    // and no terminal velocity. A stale frame cannot move the mask backwards.
    private fun settle(t:Float,value:Float,tangent:Float):Float {
        val s=1-t
        val base=t*t*t*(10f+t*(6f*t-15f))
        val carry=t*s*s*s*(1f+3f*t)
        return (value+(1-value)*base+tangent.coerceIn(0f,1-value)*carry).coerceIn(value,1f)
    }
    fun progress(clock:Float)=settle(fraction(clock),initial,duration.toFloat()/style.duration)

    // The lower ends of the strips follow the moving cut. On a tablet the
    // same edge travels rightwards, with no separate vertical strip reveal.
    fun edge(clock:Float,bodyFraction:Float):Float {
        val slope=when {
            initial<.10f -> .9f
            initial<.36f -> .23f/.26f
            initial<.64f -> .36f/.28f
            initial<.90f -> .24f/.26f
            else -> .4f
        }
        return settle(fraction(clock),bodyFraction*PassModel.paperFeed(initial),
            bodyFraction*slope*duration/style.duration)
    }

    // Carry the live letter shapes briefly in their original direction. Never
    // rush dots, flying strands or the bounce through the rest of the sequence.
    fun artTime(clock:Float):Float {
        val u=fraction(clock).coerceAtMost(.62f)
        return from+duration*u*(1f-u/1.24f)
    }
    // The word and tab labels occupy the same pixels. Bring in the glass
    // first. Once the normal wipe is over only the left-hand ribbon remains.
    private val wordOnAxis=from<style.dissolve+WORD_WIPE_MS
    fun ink(clock:Float)=1-ramp(fraction(clock)/(if(wordOnAxis)WORD_END else .65f))
    fun labels(clock:Float)=if(wordOnAxis)ramp((fraction(clock)-WORD_END)/.39f) else 1f
    fun mark(clock:Float)=1-ink(clock)
    fun rail(clock:Float):Float {
        val live=PassModel.railReveal(artTime(clock),style)
        return live+(1f-live)*ramp((fraction(clock)-.12f)/.70f)
    }

    companion object {
        const val WORD_WIPE_MS=440f
        private const val WORD_END=.54f
        private fun ramp(x:Float):Float {
            val t=x.coerceIn(0f,1f)
            return t*t*(3f-2f*t)
        }

        fun at(style:BrandStyle,elapsed:Float):IntroLanding? {
            if(!elapsed.isFinite() || elapsed<0f || style.duration-elapsed<=120f)return null
            return IntroLanding(style,elapsed)
        }
    }
}
