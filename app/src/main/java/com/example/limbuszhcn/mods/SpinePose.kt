package com.example.limbuszhcn.mods

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

/** Bounded reader for multi-page, weighted Spine 4 skins. No script, event or gameplay tracks. */
internal class SpinePose(doc:JSONObject,atlas:String,skinName:String?,bodyPage:String?) {
    constructor(doc:JSONObject,atlas:String):this(doc,atlas,null,null)
    data class Draw(val uv:FloatArray,val triangles:ShortArray,val xy:FloatArray,val page:String)
    private data class Frame(val time:Float,val x:Float,val y:Float)
    private fun JSONObject.n(k:String,default:Double=0.0)=optDouble(k,default).toFloat().also{require(it.isFinite()&&abs(it)<1e6f)}
    private var end=0f
    private inner class Timeline(json:JSONArray?,scale:Boolean=false,angle:Boolean=false) {
        private val initial=if(scale)1.0 else 0.0
        private val keys=List((json?.length()?:0).also{require(it<=4000)}) { i->
            val k=json!!.getJSONObject(i)
            Frame(k.n("time"),if(angle)k.n("value",k.optDouble("angle",0.0)) else k.n("x",initial),k.n("y",initial))
        }
        init{end=max(end,keys.lastOrNull()?.time?:0f)}
        fun sample(t:Float,y:Boolean=false):Float {
            if(keys.isEmpty()||t<keys.first().time)return initial.toFloat()
            var lo=0;var hi=keys.lastIndex
            while(lo<hi){val m=(lo+hi+1)/2;if(keys[m].time<=t)lo=m else hi=m-1}
            val a=keys[lo];val b=keys.getOrNull(lo+1)?:a
            val f=if(b.time<=a.time)0f else (t-a.time)/(b.time-a.time)
            return if(y)a.y+(b.y-a.y)*f else a.x+(b.x-a.x)*f
        }
    }
    private val names=mutableMapOf<String,Int>()
    private val animations=doc.getJSONObject("animations")
    private val clip=animations.getJSONObject(animations.keys().asSequence().sorted().first())
    private inner class Joint(data:JSONObject,val parent:Int) {
        private val track=clip.optJSONObject("bones")?.optJSONObject(data.getString("name"))
        private val translation=Timeline(track?.optJSONArray("translate"))
        private val scaling=Timeline(track?.optJSONArray("scale"),scale=true)
        private val rotation=Timeline(track?.optJSONArray("rotate"),angle=true)
        private val x=data.n("x");private val y=data.n("y")
        private val sx=data.n("scaleX",1.0);private val sy=data.n("scaleY",1.0)
        private val r=data.n("rotation")
        var a=1f;var b=0f;var c=0f;var d=1f;var tx=0f;var ty=0f
        fun update(t:Float,p:Joint?) {
            val angle=(r+rotation.sample(t))*(PI/180).toFloat()
            val cos=cos(angle);val sin=sin(angle)
            val u=sx*scaling.sample(t);val v=sy*scaling.sample(t,true)
            val px=x+translation.sample(t);val py=y+translation.sample(t,true)
            if(p==null){tx=px;ty=py;a=cos*u;b=-sin*v;c=sin*u;d=cos*v}
            else {
                tx=p.tx+p.a*px+p.b*py;ty=p.ty+p.c*px+p.d*py
                a=(p.a*cos+p.b*sin)*u;b=(p.b*cos-p.a*sin)*v
                c=(p.c*cos+p.d*sin)*u;d=(p.d*cos-p.c*sin)*v
            }
        }
    }
    private val bones=doc.getJSONArray("bones").let { array->
        require(array.length() in 1..256)
        List(array.length()){i->
            val data=array.getJSONObject(i)
            val parent=if(i==0)-1 else names.getValue(data.getString("parent"))
            names[data.getString("name")]=i;Joint(data,parent)
        }
    }
    private data class Vertex(val bone:Int,val x:Float,val y:Float,val weight:Float)
    private data class Region(val page:String, val rect:List<Float>)
    private val bounds=buildMap<String,Region> {
        var page=""
        var region=""
        for(raw in atlas.lineSequence()){
            val line=raw.trim()
            if(line.endsWith(".png",true) && ':' !in line) {
                // Resolve only by declared name within this identity, never as a filesystem path.
                require(line.length<=160 && '/' !in line && '\\' !in line)
                page=line
                region=""
            } else if(line.isNotEmpty() && ':' !in line)region=line
            if(line.startsWith("bounds:")){
                val values=line.substringAfter(':').split(',').map{it.trim().toFloat()}
                require(values.size==4&&values.all {it.isFinite()&&it in 0f..8192f})
                require(region.isNotEmpty() && put(region,Region(page,values))==null)
            }
        }
    }
    private var total=0
    private inner class Attachment(v:JSONObject,key:String,bone:Int) {
        val command:Draw
        val weights:List<List<Vertex>>
        init{
            val region=bounds.getValue(v.optString("path",v.optString("name",key)))
            val rect=region.rect
            val source=v.optJSONArray("uvs")
            val n=if(source!=null)source.length()/2 else 4
            total+=n;require(n in 3..25000&&total<=30000)
            val uv=FloatArray(n*2){ i->
                val f=source?.getDouble(i)?.toFloat()?:floatArrayOf(0f,0f,1f,0f,1f,1f,0f,1f)[i]
                require(f.isFinite()&&f in -.01f..1.01f)
                rect[i%2]+f*rect[i%2+2]
            }
            val indices=if(source!=null){
                val tri=v.getJSONArray("triangles");require(tri.length() in 3..150000&&tri.length()%3==0)
                ShortArray(tri.length()){i->tri.getInt(i).also {require(it in 0 until n)}.toShort()}
            }else shortArrayOf(0,1,2,2,3,0)
            command=Draw(uv,indices,FloatArray(uv.size),region.page)
            val verts=v.optJSONArray("vertices")
            var at=0
            fun value()=verts!!.getDouble(at++).toFloat().also {require(it.isFinite()&&abs(it)<100000f)}
            weights=List(n){i->
                if(verts==null) {
                    val x=v.n("width")*(if(i in 1..2).5f else -.5f)*v.n("scaleX",1.0)
                    val y=v.n("height")*(if(i<2).5f else -.5f)*v.n("scaleY",1.0)
                    val r=v.n("rotation")*(PI/180).toFloat()
                    listOf(Vertex(bone,x*cos(r)-y*sin(r)+v.n("x"),x*sin(r)+y*cos(r)+v.n("y"),1f))
                }else if(verts.length()==n*2)listOf(Vertex(bone,value(),value(),1f))
                else List(verts.getInt(at++).also{require(it in 1..16)}){
                    Vertex(verts.getInt(at++).also{require(it in bones.indices)},value(),value(),value())
                }
            }
        }
        fun apply(){
            for(i in weights.indices){
                var x=0f;var y=0f
                for(v in weights[i]){val j=bones[v.bone];x+=(j.a*v.x+j.b*v.y+j.tx)*v.weight;y+=(j.c*v.x+j.d*v.y+j.ty)*v.weight}
                command.xy[i*2]=x;command.xy[i*2+1]=-y
            }
        }
    }
    private val meshes=buildList {
        val skins=doc.getJSONArray("skins")
        val available=(0 until skins.length()).map(skins::getJSONObject)
        val skin=if(skinName==null) available.firstNotNullOf { it.optJSONObject("attachments")?.takeIf { a->a.length()>0 } }
            else available.single { it.optString("name")==skinName }.getJSONObject("attachments")
        val slots=doc.getJSONArray("slots")
        require(slots.length()<=256)
        for(i in 0 until slots.length()){
            val s=slots.getJSONObject(i)
            val group=skin.optJSONObject(s.getString("name"))?:continue
            val key=s.optString("attachment").takeIf { group.has(it) }?:continue
            val data=group.getJSONObject(key)
            if(data.optString("type","region") !in setOf("mesh","region"))continue
            val attachment=Attachment(data,key,names.getValue(s.getString("bone")))
            if(bodyPage==null || attachment.command.page==bodyPage)add(attachment)
        }
        require(isNotEmpty())
    }
    val draws=meshes.map { it.command }
    val pages=draws.map { it.page }.distinct().also { require(it.size in 1..4) }
    val duration=end.coerceIn(.2f,60f)
    fun seek(seconds:Float) {
        for(b in bones)b.update(seconds%duration,bones.getOrNull(b.parent))
        for(m in meshes)m.apply()
    }
    init {seek(0f)}
}
