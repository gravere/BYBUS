package com.example.limbuszhcn.mods

import java.nio.ByteBuffer
import org.json.JSONArray
import org.json.JSONObject

/** A clip's PPtr map is a shared reference pool, not a timeline. Only compare
 * curves of the same SpriteRenderer path, at the same point in the action.
 * Reject layouts whose scalar channel offsets cannot be proved. */
internal object SpriteMotion {
    data class Key(val at:Float,val sprite:Long)
    data class Span(val clip:String,val from:Float,val until:Float,val source:Long,val target:Long)
    val clipName=Regex("[a-zA-Z0-9_ .(),~+-]{1,180}")
    fun decode(b:ByteBuffer,bindings:IntRange,stream:IntRange,refs:List<Long>,start:Float,stop:Float):Map<Int,List<Key>> {
        require(start.isFinite() && stop.isFinite() && stop>start && refs.size in 1..512)
        val n=b.getInt(bindings.first)
        require(n in 1..512 && bindings.last-bindings.first+1==4+28*n)
        val words=b.getInt(stream.first)
        require(words in 2..262144 && stream.last-stream.first+1==8+words*4)
        val end=stream.first+4+words*4
        val continuous=b.getShort(end).toInt() and 65535
        val discrete=b.getShort(end+2).toInt() and 65535
        val streamed=continuous+discrete
        require(streamed in 1..(4 * n))
        val paths=mutableSetOf<Int>()
        val slots=mutableMapOf<Int,Int>()
        var channel = 0
        repeat(n) { binding ->
            val at=bindings.first+4+binding*28
            val type=b.getInt(at+20)
            // A Transform binding occupies several scalar curves. The index
            // stored in a streamed sample counts scalars, not bindings.
            if (channel == streamed) {
                // Non-streamed constants can follow the last sprite channel.
                // Never infer a renderer key from an unparsed reference curve.
                require(type == 4 || type == 224 || (type == 114 || type == 120) && b.get(at + 25).toInt() == 0)
                return@repeat
            }
            if (type == 4 || type == 224) {
                val width = when (b.getInt(at + 4)) {
                    1, 3, 4 -> 3 // position, scale, Euler rotation
                    2 -> 4       // quaternion
                    else -> throw IllegalArgumentException("未知的变换曲线类型")
                }
                require(b.get(at + 25).toInt() == 0 && channel + width <= continuous)
                channel += width
                return@repeat
            }
            if(type==212 && b.get(at+25).toInt()==1 && b.get(at+24).toInt()==23 &&
                b.getInt(at+4)==0 && b.getInt(at+8)==0 && b.getLong(at+12)==0L) {
                val path=b.getInt(at)
                require(paths.add(path))
                slots[channel]=path
            }
            channel++
        }
        require(channel == streamed)
        val result=mutableMapOf<Int,MutableList<Key>>()
        var cursor=stream.first+4
        while(cursor<end) {
            require(cursor+8<=end)
            val time=b.getFloat(cursor)
            val count=b.getInt(cursor+4)
            cursor+=8
            // Unity terminates the streamed curves with an empty +infinity
            // key. No non-finite timestamp may carry a sample.
            if (time==Float.POSITIVE_INFINITY && count==0 && cursor==end) break
            require(time.isFinite() && count in 0..streamed && cursor+count*20<=end)
            repeat(count) {
                val channel=b.getInt(cursor)
                val value=b.getFloat(cursor+16)
                cursor+=20
                require(channel in 0 until streamed)
                val path=slots[channel]
                if(path!=null && time<=stop) {
                    val index=value.toInt()
                    require(index in refs.indices && value==index.toFloat())
                    val at=(time.coerceAtLeast(start)-start)/(stop-start)
                    val keys=result.getOrPut(path){mutableListOf()}
                    require(keys.isEmpty()||keys.last().at<=at)
                    if(keys.lastOrNull()?.at==at)keys.removeAt(keys.lastIndex)
                    keys.add(Key(at,refs[index]))
                    require(keys.size<=1024)
                }
            }
        }
        return result
    }

    /** Controllers from different prefabs may animate shadows or emitters with
     * the same pose names. Only the explicitly bound body drives this renderer.
     * The animator paths are resolved separately on the two hierarchies. */
    fun redirectedBody(
        clip: String, before: Map<Int,List<Key>>, after: Map<Int,List<Key>>,
        originalBody: Int?, replacementBody: Int?
    ): List<Span> {
        fun select(curves: Map<Int,List<Key>>, body: Int?): List<Key> {
            if (body != null) return curves[body].orEmpty()
            return curves.values.singleOrNull().orEmpty()
        }
        return intersect(clip, select(before, originalBody), select(after, replacementBody), true)
    }

    fun pair(clip:String,before:Map<Int,List<Key>>,after:Map<Int,List<Key>>):List<Span> {
        if(!clipName.matches(clip))return emptyList()
        return before.flatMap { (path,old) ->
            intersect(clip, old, after[path].orEmpty(), false)
        }
    }

    private fun intersect(clip:String,old:List<Key>,next:List<Key>,redirected:Boolean):List<Span> {
        if(!clipName.matches(clip))return emptyList()
        val out=mutableListOf<Span>()
        var i=0
        var j=0
        while(i<old.size && j<next.size) {
            val a=old[i]
            val b=next[j]
            val from=maxOf(a.at,b.at)
            val ae=old.getOrNull(i+1)?.at?:1f
            val be=next.getOrNull(j+1)?.at?:1f
            val until=minOf(ae,be)
            if(a.sprite!=0L && b.sprite!=0L && (redirected || a.sprite!=b.sprite) && until>from)
                out+=Span(clip,from,until,a.sprite,b.sprite)
            if(ae<=be)i++
            if(be<=ae)j++
        }
        return out
    }

    // Runtime lookup has no renderer path. Two paths that disagree about the
    // picture at any instant cannot be represented by a single body renderer.
    fun verifyIntervals(tracks:JSONArray) {
        require(tracks.length() in 1..8192)
        val byAction=(0 until tracks.length()).map { tracks.getJSONArray(it) }
            .groupBy { it.getString(0) to it.getString(1) }
        for((key,rows) in byAction) {
            var end=0.0
            var image=""
            for(row in rows.sortedBy { it.getDouble(2) }) {
                val from=row.getDouble(2)
                val until=row.getDouble(3)
                require(from.isFinite() && until<=1.0 && from>=0 && until>from)
                val next=row.getString(4)
                require(from>=end || image==next) { "动作「${key.second}」有重叠且互斥的画面" }
                end=maxOf(end,until)
                image=next
            }
        }
    }

    /** Restrict requests to generated keys inside the same unit. No file or
     * renderer path from a manifest is accepted. */
    class Resolver(style:JSONObject) {
        private data class Rule(val from:Double,val until:Double,val key:String)
        private val rules=mutableMapOf<Pair<String,String>,MutableList<Rule>>()
        private val byClip=mutableMapOf<String,MutableList<Rule>>()
        val poses get()=rules.keys.map{it.first}.distinct()
        val clips get()=rules.keys.filter{it.first!=SkinTimeline.BODY}.map{it.second}.distinct()
        init {
            val tracks=style.optJSONArray("motionTracks") ?: JSONArray()
            require(tracks.length()<=8192)
            val keyPattern=Regex("motion_[0-9]{1,4}")
            for(i in 0 until tracks.length()) {
                val row=tracks.getJSONArray(i)
                val name=row.getString(0)
                val clip=row.getString(1)
                val from=row.getDouble(2)
                val until=row.getDouble(3)
                val key=row.getString(4)
                require(clipName.matches(name) && clipName.matches(clip) && keyPattern.matches(key) &&
                    from in 0.0..1.0 && until in 0.0..1.0 && until>from)
                val rule=Rule(from,until,key)
                rules.getOrPut(name to clip){mutableListOf()}.add(rule)
                byClip.getOrPut(clip){mutableListOf()}.add(rule)
            }
            byClip.values.forEach { it.sortBy(Rule::from) }
        }
        // Prefetch hints only. A hint never authorizes a sprite substitution.
        fun upcoming(clip:String,time:Double):List<String> {
            if(!time.isFinite()||time !in 0.0..1.0)return emptyList()
            return byClip[clip].orEmpty().asSequence().filter { it.from>time }
                .map { it.key }.distinct().take(4).toList()
        }
        fun resolve(pose:String,clip:String,time:Double):String? {
            if(!time.isFinite() || time<0.0)return null
            val t=time.coerceAtMost(1.0)
            var found:String?=null
            val track=rules[pose to clip]?:return null
            for(row in track) {
                if(t<row.from || (t>=row.until && !(t==1.0 && row.until==1.0)))continue
                if(found!=null && found!=row.key)return null
                found=row.key
            }
            if(found!=null || pose==SkinTimeline.BODY)return found
            // Animator and SpriteRenderer evaluate on opposite sides of a
            // sample boundary. Only use the adjacent edge of the *observed*
            // sprite in this clip. A gap between two different frames stays
            // unresolved. Never carry a pose between clips or units.
            for(row in track) {
                val gap=if(t<row.from)row.from-t else t-row.until
                if(gap !in 0.0..minOf(1.0/60.0,(row.until-row.from)*0.5))continue
                if(found!=null&&found!=row.key)return null
                found=row.key
            }
            return found
        }
    }
}
