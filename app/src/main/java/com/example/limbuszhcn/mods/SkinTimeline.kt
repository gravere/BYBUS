package com.example.limbuszhcn.mods

import com.example.limbuszhcn.mods.UnityArchive.ObjectInfo
import com.example.limbuszhcn.mods.UnityArchive.Source
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Read the reachable, local animation graph. Retained AnimationClips in a
 * controller (and tracks with a stale m_Parent) are not evidence of playback.
 * No executable components or Unity objects are imported. */
internal object SkinTimeline {
    const val BODY = "__timeline_body"
    data class Part(val clip:Long, val start:Double, val duration:Double, val offset:Double,
                    val speed:Double, val hold:Boolean)
    data class Sequence(val name:String, val parts:List<Part>)
    data class Rule(val timeline:String,val from:Float,val until:Float,val sprite:Long)

    // Limit additional work to the reachable subgraphs of this bundle.
    private class Graph(val src:Source) {
        private val roots=src.table.trees.map { it?.hasRootField("m_Tracks")==true }
        private val playables=src.table.trees.map { it?.hasRootField("m_Clip")==true }
        private val clips=mutableMapOf<Long,Long>()
        private var bytes=0L
        private var visited=0
        private fun bytes(obj:ObjectInfo):ByteArray {
            require(obj.size in 1..1048576 && ++visited<=16384)
            bytes+=obj.size
            require(bytes<=32L*1024*1024)
            return src.bytes(obj)
        }
        fun roots()=src.table.objects.filter { it.classId==114 && roots[it.type] }.also { require(it.size<=256) }
        private fun ByteBuffer.local(i:Int):Long = if(getInt(i)==0)getLong(i+4) else 0
        private fun asset(id:Long):Long=clips.getOrPut(id) {
            val o=src.objects[id]?:return@getOrPut 0L
            if(o.classId!=114||!playables[o.type])return@getOrPut 0L
            val raw=bytes(o)
            val f=src.table.trees[o.type]!!.fields(raw,true)
            val r=f.getValue("m_Clip")
            if(r.last-r.first!=11)return@getOrPut 0L
            val target=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).local(r.first)
            if(src.objects[target]?.classId==74)target else 0L
        }
        fun read(root:ObjectInfo,includeMuted:Boolean):Sequence {
            val result=mutableListOf<Part>()
            val seen=hashSetOf<Long>()
            var title=""
            fun walk(o:ObjectInfo,depth:Int) {
                require(depth<16 && o.classId==114 && seen.add(o.pathId))
                val raw=bytes(o)
                val b=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                val fields=mutableMapOf<String,MutableList<Int>>()
                val f=src.table.trees[o.type]!!.fields(raw,true) { k,r ->
                    when(k) {
                        "m_Asset","m_Start","m_Duration","m_ClipIn","m_TimeScale","m_PostExtrapolationMode" ->
                            fields.getOrPut(k){ arrayListOf() }.add(r.first)
                    }
                }
                if(depth==0) {
                    val r=f.getValue("m_Name")
                    val n=b.getInt(r.first)
                    if(n !in 1..180 || n>r.last-r.first-3)return
                    title=String(raw,r.first+4,n,Charsets.UTF_8)
                } else if(!includeMuted && f["m_Muted"]?.let { b.get(it.first).toInt()!=0 }==true)return
                val list=f[if(depth==0)"m_Tracks" else "m_Children"]
                if(list!=null) {
                    val count=b.getInt(list.first)
                    require(count in 0..512 && list.last-list.first+1==4+count*12)
                    repeat(count) {
                        val id=b.local(list.first+4+12*it)
                        if(id!=0L)walk(src.objects.getValue(id),depth+1)
                    }
                }
                val clips=f["m_Clips"]?:return
                val count=b.getInt(clips.first)
                require(count in 0..512)
                if(fields["m_Asset"]?.size!=count)return
                repeat(count) { i ->
                    fun at(k:String):Int {
                        val v=fields.getValue(k)
                        require(v.size==count && v[i] in clips)
                        return v[i]
                    }
                    val id=asset(b.local(at("m_Asset")))
                    if(id!=0L) {
                        val start=b.getDouble(at("m_Start"))
                        val duration=b.getDouble(at("m_Duration"))
                        val offset=b.getDouble(at("m_ClipIn"))
                        val scale=b.getDouble(at("m_TimeScale"))
                        val hold=fields.containsKey("m_PostExtrapolationMode") && b.getInt(at("m_PostExtrapolationMode"))==1
                        require(start in -1e-6..3600.0 && duration in 1e-6..3600.0 &&
                            offset in -1e-6..3600.0 && scale in 1e-5..1000.0 && result.size<2048)
                        result.add(Part(id,start.coerceAtLeast(0.0),duration,offset.coerceAtLeast(0.0),scale,hold))
                    }
                }
            }
            walk(root,0)
            return Sequence(title,result)
        }
    }

    fun scenes(before:Source,after:Source,owned:Set<Long>):List<Pair<Sequence,Sequence>> {
        val original=Graph(before)
        val update=Graph(after)
        val stock=original.roots().associateBy { it.pathId }
        return update.roots().mapNotNull { o ->
            val old=stock[o.pathId] ?: return@mapNotNull null
            val a=original.read(old,true)
            if(!SpriteMotion.clipName.matches(a.name)||a.parts.none { it.clip in owned })return@mapNotNull null
            val b=update.read(o,false)
            if(b.name!=a.name || b.parts.isEmpty())null else a to b
        }
    }

    /** For ordinary Animator playback outside a Timeline, a retained clip may
     * only redirect to its own unique sibling. If any live track still uses
     * the original, leave it alone. Never select a phase by order or by ID. */
    fun redirects(scenes:List<Pair<Sequence,Sequence>>,names:Map<Long,String>):Map<Long,Long> {
        val live=scenes.flatMapTo(hashSetOf()) { it.second.parts.map(Part::clip) }
        val votes=mutableMapOf<Long,MutableSet<Long>>()
        for((stock,edited) in scenes) {
            val prior=stock.parts.mapTo(hashSetOf(),Part::clip)
            val active=edited.parts.mapTo(hashSetOf(),Part::clip)
            for (id in prior) {
                val name=names[id]?:continue
                if(id in live || !name.substringAfterLast('_').matches(skill))continue
                val variants=active.filter { next -> next in prior && names[next]?.let {
                    it.substringAfterLast('_')==name.substringAfterLast('_') &&
                    (it.startsWith(name.substringBeforeLast('_')+"_") || name.startsWith(it.substringBeforeLast('_')+"_"))
                }==true }
                if(variants.isNotEmpty())votes.getOrPut(id){linkedSetOf()}.addAll(variants)
            }
        }
        return votes.mapNotNull { (id,v) -> v.singleOrNull()?.let { id to it } }.toMap()
    }
    private val skill=Regex("S[0-9]{1,3}")
    fun hasVariants(names:Collection<String>):Boolean = names.map { it.substringAfterLast('_') }
        .filter { skill.matches(it) }.groupingBy { it }.eachCount().values.any { it>1 }

    data class Curve(val length:Double, val keys:List<SpriteMotion.Key>)

    // Convert body curves only. Separate trails can share the name and start
    // time of a body. Fold identical parallel tracks, reject disagreeing ones.
    fun project(scene:Sequence, read:(Long)->Curve?):List<Rule> {
        val parts=scene.parts.distinct().mapNotNull { part -> read(part.clip)?.let { part to it } }
            .sortedBy { it.first.start }
        if(parts.isEmpty())return emptyList()
        val start=parts.first().first.start
        val end=parts.last().first.run { this.start+duration }
        if(end-start<1e-5)return emptyList()
        val out=mutableListOf<Rule>()
        fun emit(a:Double,b:Double,id:Long) {
            if(id==0L || b-a<1e-7)return
            val low=((a-start)/(end-start)).coerceIn(0.0,1.0).toFloat()
            val high=((b-start)/(end-start)).coerceIn(0.0,1.0).toFloat()
            if(high-low<1e-6f)return
            val last=out.lastOrNull()
            if(last!=null && last.sprite==id && last.until==low)out[out.lastIndex]=last.copy(until=high)
            else out.add(Rule(scene.name,low,high,id))
            require(out.size<=2048)
        }
        for((i,entry) in parts.withIndex()) {
            val (part,curve)=entry
            val next=parts.getOrNull(i+1)?.first?.start ?: end
            if(next<part.start+part.duration-1e-5)return emptyList()
            val stop=minOf(next,part.start+part.duration)
            val keys=curve.keys
            fun at(t:Float)=part.start+(t*curve.length-part.offset)/part.speed
            for((j,k) in keys.withIndex()) {
                val a=maxOf(part.start,at(k.at))
                val b=minOf(stop,keys.getOrNull(j+1)?.let { at(it.at) } ?: stop)
                emit(a,b,k.sprite)
            }
            if(part.hold && next>stop) {
                val held=keys.lastOrNull { at(it.at)<=stop+1e-7 }
                if(held!=null)emit(stop,next,held.sprite)
            }
        }
        return out
    }
}
