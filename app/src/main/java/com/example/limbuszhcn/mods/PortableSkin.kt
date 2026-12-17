package com.example.limbuszhcn.mods

import com.example.limbuszhcn.mods.ModStore.Kind
import com.example.limbuszhcn.mods.UnityArchive.ObjectInfo
import com.example.limbuszhcn.mods.UnityArchive.Source
import org.json.JSONObject
import org.json.JSONArray
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Read the installed and rollback bundles as data. The rollback file is a
 * reference for the stock AnimationClip -> Sprite links, never installed.
 * No desktop shaders, scripts, timings or object graphs enter the game.
 */
internal object PortableSkin {
    private const val TEXTURE = 28
    private const val CLIP = 74
    private const val SPRITE = 213
    private const val ATLAS = 687078895
    private val unit = Regex("1(?:0[1-9]|1[0-2])[0-9]{2}")
    private val frameName = Regex("[A-Za-z0-9_.,~ -]{1,116}")
    private data class Sprite(val ref: Long, val name: String, val key: List<Long>, val atlas: Long,
                              val w: Int, val h: Int, val x: Float, val y: Float, val ppu: Float, val texture: Long)
    private data class Region(val page: Long, val left: Int, val bottom: Int, val w: Int, val h: Int,
                              val dx: Int, val dy: Int, val rotation: Int, val tight: Boolean)
    private data class Pixels(val w: Int, val h: Int, val data: ByteArray)
    private data class Frame(val old: Sprite, val sprite: Sprite, val region: Region)

    private fun ByteBuffer.local(at:Int):Long {
        require(getInt(at)==0)
        return getLong(at+4)
    }
    private fun ByteBuffer.key(at:Int) = listOf(getLong(at), getLong(at+8), getLong(at+16))
    private fun Source.fields(o:ObjectInfo, visit:((String,IntRange)->Unit)?=null): Pair<ByteBuffer,Map<String,IntRange>> {
        val bytes = bytes(o)
        val tree = requireNotNull(table.trees[o.type])
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN) to tree.fields(bytes,true,visit)
    }
    private fun Source.sprite(id:Long):Sprite {
        val obj = objects.getValue(id)
        require(obj.classId==SPRITE && obj.size<=1024*1024)
        val (b,f) = fields(obj)
        val rect=f.getValue("m_Rect").first
        val pivot=f.getValue("m_Pivot").first
        // Packed meshes can occupy a fractional rectangle. Retain the last
        // partially covered row and column when sizing the destination.
        val w=kotlin.math.ceil(b.getFloat(rect+8)).toInt()
        val h=kotlin.math.ceil(b.getFloat(rect+12)).toInt()
        val ppu=b.getFloat(f.getValue("m_PixelsToUnits").first)
        val x=b.getFloat(pivot);val y=b.getFloat(pivot+4)
        require(w in 32..2048 && h in 32..2048 &&
            ppu in 1f..10000f && x in -1f..2f && y in -1f..2f)
        val texture=if (b.getFloat(rect)==0f && b.getFloat(rect+4)==0f)
            f["m_RD"]?.takeIf{it.last-it.first>=11 && b.getInt(it.first)==0}?.let{b.local(it.first)}?:0L
            else 0L
        return Sprite(id,name(obj),b.key(f.getValue("m_RenderDataKey").first),
            b.local(f.getValue("m_SpriteAtlas").first),w,h,x,y,ppu,texture)
    }
    private fun Source.references(clip:ObjectInfo): List<Long> {
        require(clip.classId==CLIP && clip.size<=2*1024*1024)
        var mapping:IntRange?=null
        val (b,_) = fields(clip) { key,range -> if (key=="pptrCurveMapping") mapping=range }
        val span=mapping ?: return emptyList()
        val count=b.getInt(span.first)
        require(count in 0..512 && span.last-span.first+1 == 4+12*count)
        return List(count) { b.local(span.first+4+it*12) }
    }

    private fun Source.tracks(clip:ObjectInfo,refs:List<Long>):Map<Int,List<SpriteMotion.Key>> {
        val ranges=mutableMapOf<String,IntRange>()
        val (b,_)=fields(clip){name,span->
            if(name=="genericBindings" || name=="m_StreamedClip" || name=="m_StartTime" || name=="m_StopTime")
                require(ranges.put(name,span)==null)
        }
        return SpriteMotion.decode(b,ranges.getValue("genericBindings"),ranges.getValue("m_StreamedClip"),refs,
            b.getFloat(ranges.getValue("m_StartTime").first),b.getFloat(ranges.getValue("m_StopTime").first))
    }
    private fun Source.regions(id:Long): Map<List<Long>,Region> {
        val o=objects.getValue(id)
        require(o.classId==ATLAS && o.size<=4*1024*1024)
        val (b,f)=fields(o)
        val map=f.getValue("m_RenderDataMap")
        val count=b.getInt(map.first)
        // v22: each pair is a 24-byte Sprite key and 84 bytes of SpriteAtlasData.
        // The pair uses the shared type-tree string "data" on some platforms.
        require(count in 0..4096 && map.last-map.first+1==4+108*count)
        return (0 until count).associate { row ->
            val at=map.first+4+row*108
            require(b.getInt(at+104)==0 && b.local(at+36)==0L)
            val rect=at+48
            val flags=b.getInt(at+100)
            fun px(offset:Int) = b.getFloat(rect+offset).roundToInt().also { require(it in 0..8192) }
            b.key(at) to Region(b.local(at+24),px(0),px(4),px(8),px(12),px(16),px(20),flags shr 2 and 15,flags and 2==0)
        }
    }

    private fun Source.pixels(o:ObjectInfo,decoder:BlockDecoder):Pixels {
        require(o.classId==TEXTURE && o.size<=12*1024*1024)
        val (b,f)=fields(o)
        fun get(name:String)=b.getInt(f.getValue(name).first)
        val w=get("m_Width");val h=get("m_Height")
        require(w in 1..4096 && h in 1..4096 && w*h<=4194304 && get("m_MipCount")==1)
        val span=f.getValue("image data")
        val length=get("image data")
        require(length in 0..(span.last-span.first-3))
        val bytes=if(length>0)b.array().copyOfRange(span.first+4,span.first+4+length) else {
            val stream=f.getValue("m_StreamData")
            val at=stream.first
            require(stream.last-at>=15)
            val n=b.getInt(at+12)
            require(n in 1..1024 && at+15+n<=stream.last)
            texture(String(b.array(),at+16,n,Charsets.UTF_8),b.getLong(at),b.getInt(at+8))
        }
        val format=get("m_TextureFormat")
        val data=when(format) {
            4 -> bytes.also { require(it.size==w*h*4) }
            3 -> {
                require(bytes.size==w*h*3)
                val rgb=ByteArray(w*h*4)
                for(i in 0 until w*h) {
                    bytes.copyInto(rgb,i*4,i*3,i*3+3)
                    rgb[i*4+3]=(-1).toByte()
                }
                rgb
            }
            10,12,28,29 -> UnityTexture.decodeBlocks(bytes,w,h,1,format)
            34,in 45..59 -> {
                val block=if(format<48)4 else intArrayOf(4,5,6,8,10,12)[(format-48)%6]
                val stride=if(format<47)8 else 16
                require(bytes.size==((w+block-1)/block)*((h+block-1)/block)*stride)
                decoder.decode(bytes,w,h,format).also{require(it.size==w*h*4)}
            }
            else -> error("不支持的图集像素格式")
        }
        return Pixels(w,h,data)
    }
    private fun Pixels.crop(sprite:Sprite,r:Region):ByteArray {
        require(r.w>0 && r.h>0 && r.left+r.w<=w && r.bottom+r.h<=h &&
            r.dx+r.w<=sprite.w && r.dy+r.h<=sprite.h && r.rotation in 0..3)
        val out=ByteArray(sprite.w*sprite.h*4)
        for(y in 0 until r.h) for(x in 0 until r.w) {
            val sx=if (r.rotation and 1 != 0) r.w-1-x else x
            val sy=if (r.rotation and 2 != 0) r.h-1-y else y
            val p=((r.bottom+sy)*w+r.left+sx)*4
            data.copyInto(out,((r.dy+y)*sprite.w+r.dx+x)*4,p,p+4)
        }
        return out
    }

    // Tight-packed sprites share pixels inside their bounding rectangles.
    // Use the original render triangles after undoing atlas flips. Physics
    // outlines omit transparent edges and are not a substitute for the mesh.
    private fun Source.clipMesh(sprite:Sprite,rgba:ByteArray) {
        val spans=mutableMapOf<String,IntRange>()
        val (b,top)=fields(objects.getValue(sprite.ref)) { key,span ->
            when(key) {
                "m_SubMeshes","m_VertexCount","m_IndexBuffer","m_Channels","m_DataSize" ->
                    require(spans.put(key,span)==null)
            }
        }
        val render=top.getValue("m_RD")
        fun start(name:String,bytes:Int):Int {
            val range=spans.getValue(name)
            require(range.first in render && range.last in render && range.last-range.first+1>=bytes)
            return range.first
        }
        val sub=start("m_SubMeshes",28)
        val indices=start("m_IndexBuffer",4)
        val channels=start("m_Channels",8)
        val vertexCount=b.getInt(start("m_VertexCount",4))
        val positions=start("m_DataSize",4)
        val count=b.getInt(sub+8)
        // v22, one triangle list, local uint16 indices, position channel
        // float3 in stream zero. Ignore other streams, including dummy UVs.
        require(b.getInt(sub)==1 && b.getInt(sub+4)==0 && b.getInt(sub+12)==0 &&
            b.getInt(sub+16)==0 && b.getInt(sub+20)==0 && b.getInt(sub+24)==vertexCount)
        require(vertexCount in 3..4096 && count in 3..24576 && count%3==0 && b.getInt(indices)==2*count)
        start("m_IndexBuffer",4+2*count)
        val channelsCount=b.getInt(channels)
        require(channelsCount in 1..32 && b.getInt(channels+4)==0x03000000)
        start("m_Channels",4+4*channelsCount)
        for(i in 1 until channelsCount) {
            val at=channels+4+i*4
            require(b.get(at).toInt()!=0 || b.get(at+3).toInt()==0)
        }
        require(b.getInt(positions)>=12*vertexCount)
        start("m_DataSize",4+12*vertexCount)
        val xs=FloatArray(vertexCount)
        val ys=FloatArray(vertexCount)
        for(i in xs.indices) {
            xs[i]=b.getFloat(positions+4+i*12)*sprite.ppu+sprite.x*sprite.w
            ys[i]=b.getFloat(positions+8+i*12)*sprite.ppu+sprite.y*sprite.h
            require(xs[i] in -2f..sprite.w+2f && ys[i] in -2f..sprite.h+2f)
        }
        val triangles=IntArray(count){b.getShort(indices+4+it*2).toInt() and 65535}
        mask(rgba,sprite.w,sprite.h,xs,ys,triangles)
    }

    internal fun mask(rgba:ByteArray,w:Int,h:Int,x:FloatArray,y:FloatArray,indices:IntArray) {
        require(w in 1..2048 && h in 1..2048 && rgba.size==w*h*4)
        require(x.size==y.size && indices.size%3==0 && indices.all { it in x.indices })
        val covered=BooleanArray(w*h)
        var work=0L
        for(i in indices.indices step 3) {
            val a=indices[i];val b=indices[i+1];val c=indices[i+2]
            val first=minOf(y[a],y[b],y[c]).roundToInt().coerceAtLeast(0)
            val end=maxOf(y[a],y[b],y[c]).roundToInt().coerceAtMost(h)
            for(row in first until end) {
                val cy=row+0.5f
                var left=w.toFloat();var right=0f
                for(edge in 0..2) {
                    val u=indices[i+edge];val v=indices[i+(edge+1)%3]
                    if((y[u]>cy)==(y[v]>cy))continue
                    val crossing=x[u]+(x[v]-x[u])*(cy-y[u])/(y[v]-y[u])
                    left=minOf(left,crossing)
                    right=maxOf(right,crossing)
                }
                val lo=left.roundToInt().coerceAtLeast(0)
                val hi=right.roundToInt().coerceAtMost(w)
                if(hi<=lo)continue
                work+=hi-lo
                require(work<=w*h*4L)
                covered.fill(true,row*w+lo,row*w+hi)
            }
        }
        require(work>0)
        for(i in covered.indices)if(!covered[i]) {
            val pos=i*4
            rgba[pos]=0;rgba[pos+1]=0;rgba[pos+2]=0;rgba[pos+3]=0
        }
    }

    // A second common format retains every stock clip. Its AssetBundle
    // container redirects the original appearance path to a different prefab.
    // Follow only local references and only that prefab's own controller.
    private data class Binding(val id:String, val root:Long)
    private val appearance = Regex("""(?:.*/)?(1(?:0[1-9]|1[0-2])[0-9]{2})_[^/]+Appearance\.prefab""", RegexOption.IGNORE_CASE)
    private fun Source.bindings():Map<String,Binding> {
        val container=table.objects.singleOrNull { it.classId==142 && it.size<=4*1024*1024 } ?:return emptyMap()
        val (b,f)=fields(container)
        val span=f.getValue("m_Container")
        var at=span.first
        val n=b.getInt(at);at+=4
        require(n in 0..16384)
        val found=mutableMapOf<String,Binding>()
        repeat(n){
            val size=b.getInt(at);at+=4
            require(size in 0..2048 && at+size<=span.last)
            val key=String(b.array(),at,size,Charsets.UTF_8)
            at=(at+size+3) and -4
            require(at+19<=span.last)
            val ref=at+8
            at+=20
            val match=appearance.matchEntire(key)?:return@repeat
            if(b.getInt(ref)!=0)return@repeat
            val root=b.local(ref)
            if(objects[root]?.classId!=1)return@repeat
            val entry=Binding(match.groupValues[1],root)
            require(found.put(key,entry)?.let { it==entry }!=false)
        }
        require(at==span.last+1)
        return found
    }
    private fun Source.links(o:ObjectInfo,key:String):List<Long> {
        require(o.size in 1..(3*1024*1024))
        val (b,f)=fields(o)
        val span=f.getValue(key)
        val n=b.getInt(span.first)
        require(n in 1..512 && span.last-span.first+1==4+n*12)
        return List(n){b.local(span.first+4+12*it)}
    }
    private fun Source.controller(binding:Binding):ObjectInfo {
        val obj=objects.getValue(binding.root)
        val animator=links(obj,"m_Component").mapNotNull { objects[it] }.single { it.classId==95 }
        val (b,f)=fields(animator)
        require(b.local(f.getValue("m_GameObject").first)==binding.root)
        val controller=objects.getValue(b.local(f.getValue("m_Controller").first))
        require(controller.classId==91)
        return controller
    }
    private fun Source.motions(controller:ObjectInfo):Map<String,List<Long>> {
        return links(controller,"m_AnimationClips").distinct().mapNotNull { objects[it] }
            .filter { it.classId==CLIP }
            .groupBy { name(it).substringAfterLast('_').lowercase(java.util.Locale.ROOT) }
            .mapNotNull { (action,clips) ->
                val clip=clips.singleOrNull()?:return@mapNotNull null
                val frames=references(clip)
                if(action.isEmpty()||frames.isEmpty()||frames.any { objects[it]?.classId!=SPRITE }) null
                else action to frames
            }.toMap()
    }
    // Map a point on the renderer into the coordinate system of its appearance.
    // An enemy prefab can face the opposite way even when SpriteRenderer.flipX
    // is false. Packing flips, Transform signs and renderer flips are independent.
    internal data class Axes(val x:Float=1f,val y:Float=1f,val tx:Float=0f,val ty:Float=0f) {
        fun parent(sx:Float,sy:Float,px:Float,py:Float)=Axes(x*sx,y*sy,px+tx*sx,py+ty*sy)
        fun relativeTo(stock:Axes):Axes {
            require(listOf(stock.x,stock.y,x,y).all { kotlin.math.abs(it) in .001f..1024f })
            return Axes(x/stock.x,y/stock.y,(tx-stock.tx)/stock.x,(ty-stock.ty)/stock.y)
        }
        fun placement(w:Int,h:Int,ppu:Float,px:Float,py:Float):JSONObject? {
            val width=x*w/ppu
            val height=y*h/ppu
            if(kotlin.math.abs(width) !in .01f..96f || kotlin.math.abs(height) !in .01f..96f)return null
            val ax=px-tx/width
            val ay=py-ty/height
            if(ax !in -1f..2f || ay !in -1f..2f)return null
            return JSONObject().put("width",width).put("height",height).put("x",ax).put("y",ay)
        }
    }

    private data class BoundRenderer(val component:Long,val owner:Long,val axes:Axes)

    private fun Source.boundRenderer(root:Long,poses:Set<Long>,same:BoundRenderer?=null):BoundRenderer? {
        // The rig's explicit reference wins. Idle sprites with the same name
        // may belong to different forms, and the inspector pose may never play.
        val bodies=links(objects.getValue(root),"m_Component").mapNotNull { objects[it] }
            .filter { it.classId==114 && it.size in 1..131072 }.mapNotNull { component ->
                runCatching {
                    val (b,f)=fields(component)
                    require(b.local(f.getValue("m_GameObject").first)==root)
                    b.local(f.getValue("sprenderer_charactermotion").first).takeIf { objects[it]?.classId==212 }
                }.getOrNull()
            }.distinct()
        if(bodies.size>1)return null
        val body=bodies.singleOrNull()
        val renderers=table.objects.filter { it.classId==212 && it.size in 1..65536 && (body==null || body==it.pathId) }
        if(renderers.size>256)return null
        val matches=renderers.mapNotNull { render -> runCatching {
            if(same!=null && render.pathId!=same.component)return@runCatching null
            val (r,props)=fields(render)
            if(body==null && same==null && r.local(props.getValue("m_Sprite").first) !in poses)return@runCatching null
            fun sign(key:String)=if(r.get(props.getValue(key).first).toInt()==0) 1f else -1f
            var axes=Axes(sign("m_FlipX"),sign("m_FlipY"))
            val owner=r.local(props.getValue("m_GameObject").first)
            if(same!=null && owner!=same.owner)return@runCatching null
            var go=owner
            val components=links(objects.getValue(go),"m_Component")
            require(render.pathId in components)
            var transform=components.first()
            repeat(18) {
                val obj=objects.getValue(transform)
                require(obj.classId==4 && obj.size in 1..262144)
                val (b,fields)=fields(obj)
                require(b.local(fields.getValue("m_GameObject").first)==go)
                val q=fields.getValue("m_LocalRotation").first
                // Only flatten axis-aligned transforms. Never turn arbitrary
                // rotation or skew into an estimated horizontal flip.
                require((0..2).all { kotlin.math.abs(b.getFloat(q+4*it))<.0001f } &&
                    kotlin.math.abs(kotlin.math.abs(b.getFloat(q+12))-1f)<.0001f)
                val scale=fields.getValue("m_LocalScale").first
                val pos=fields.getValue("m_LocalPosition").first
                axes=axes.parent(b.getFloat(scale),b.getFloat(scale+4),b.getFloat(pos),b.getFloat(pos+4))
                if(go==root)return@runCatching BoundRenderer(render.pathId,owner,axes)
                transform=b.local(fields.getValue("m_Father").first)
                val parent=objects.getValue(transform)
                require(parent.classId==4 && parent.size in 1..262144)
                val (m,f)=fields(parent)
                go=m.local(f.getValue("m_GameObject").first)
            }
            null
        }.getOrNull() }
        return matches.singleOrNull()
    }

    // A skin may retain the prefab, controller and even its inspector sprite,
    // but change the renderer transform and animate different sprite references.
    // Resolve the body once in the stock hierarchy and compare that exact node.
    private fun sharedAxes(base:Source,mod:Source,id:String,originalPoses:Set<Long>):Axes? {
        if(originalPoses.isEmpty())return null
        val (path,stock)=base.bindings().entries.singleOrNull { it.value.id==id } ?: return null
        val replacement=mod.bindings()[path] ?: return null
        if(stock!=replacement || base.controller(stock).pathId!=mod.controller(replacement).pathId)return null
        val from=base.boundRenderer(stock.root,originalPoses) ?: return null
        val to=mod.boundRenderer(replacement.root,emptySet(),from) ?: return null
        return to.axes.relativeTo(from.axes)
    }

    // A different prefab is more than its sprite frames. Verify the actual
    // animator bindings, including movement, before retaining a mobile graph.
    internal fun redirectedUnit(base:Source,mod:Source):String {
        val before=base.bindings()
        val after=mod.bindings()
        require(before.keys==after.keys)
        val key=before.keys.single{before[it]!=after[it]}
        val old=before.getValue(key)
        val replacement=after.getValue(key)
        require(old.id==replacement.id && old.root!=replacement.root)
        // Compare controller clips, not the subset representable by a static
        // sprite. Auxiliary states (e.g. Special vs S4) are controller-specific.
        fun Source.actions(binding:Binding):Map<String,Long> {
            val clips=links(controller(binding),"m_AnimationClips").distinct().map{objects.getValue(it)}
            require(clips.all{it.classId==CLIP})
            val byAction=clips.groupBy{name(it).substringAfterLast('_').lowercase(java.util.Locale.ROOT)}
            return listOf("move","default","guard","damaged","s1","s2","s3").associateWith {
                byAction.getValue(it).single().pathId
            }
        }
        val actions=base.actions(old)
        val changed=mod.actions(replacement)
        require(actions["move"]!=changed["move"])
        return old.id
    }

    private data class Redirect(val id:String,val frames:Map<Long,Set<Long>>,val axes:Axes?)
    private fun redirect(base:Source,mod:Source):Redirect? {
        val before=base.bindings()
        if(before.isEmpty())return null
        val after=mod.bindings()
        // Some exporters leave the prefab and Animator in place and redirect
        // only the Animator's controller. Compare the two actual local routes.
        val routes=before.mapNotNull { (path,stock)->
            val replacement=after[path]?:return@mapNotNull null
            val old=base.controller(stock)
            val next=mod.controller(replacement)
            if(stock==replacement && old.pathId==next.pathId)null else Triple(stock to replacement,old,next)
        }
        val (route,old,next)=routes.singleOrNull()?:return null
        val (stock,replacement)=route
        val clips=mod.motions(next)
        val map=linkedMapOf<Long,MutableSet<Long>>()
        for((action,source) in base.motions(old)) {
            // A stock sprite may be held or reused at several keyframes.
            // Runtime lookup is by sprite, so assign exactly one pose to it.
            val target=clips[action]?.distinct()?:continue
            val poses=source.distinct()
            poses.forEachIndexed { i,frame ->
                // Keep the game's own motion duration, map the endpoints even
                // when the skin author supplied a different frame count.
                val slot=if(poses.size==1)0 else (i.toDouble()*(target.size-1)/(poses.size-1)).roundToInt()
                map.getOrPut(frame){linkedSetOf()}.add(target[slot])
            }
        }
        val axes=runCatching {
            val from=base.boundRenderer(stock.root,map.keys)?:return@runCatching null
            val to=mod.boundRenderer(replacement.root,clips.values.flatten().toSet())?:return@runCatching null
            to.axes.relativeTo(from.axes)
        }.getOrNull()
        return Redirect(stock.id,map,axes)
    }

    // Follow typed, local PPtrs only. Derive scopes from the original
    // hierarchy. No paths from the patch may choose a different prefab.
    private fun Source.nodePath(info: ObjectInfo): String {
        val names=ArrayDeque<String>()
        val (component,fields)=fields(info)
        var ref=component.local(fields.getValue("m_GameObject").first)
        repeat(18) {
            val go=objects.getValue(ref)
            require(go.classId==1 && go.size <= 65536)
            val (data,props)=fields(go)
            val name=props.getValue("m_Name").first
            val len=data.getInt(name)
            require(len in 1..95)
            val part=String(data.array(),name+4,len,Charsets.UTF_8)
            require(part.all { c -> c in ' '..'~' && c !in "/|\\\"" })
            names.addFirst(part)
            val list=props.getValue("m_Component").first
            require(data.getInt(list) in 1..512)
            val tr=objects.getValue(data.local(list+4))
            require(tr.classId==4 && tr.size <= 262144)
            val (transform,values)=fields(tr)
            val parent=transform.local(values.getValue("m_Father").first)
            if(parent==0L)return names.joinToString("/")
            val p=objects.getValue(parent)
            require(p.classId==4 && p.size<=262144)
            val (matrix,description)=fields(p)
            ref=matrix.local(description.getValue("m_GameObject").first)
        }
        error("特效层级过深")
    }

    private fun companionPatch(base: Source, mod: Source, changed: List<ObjectInfo>): JSONObject {
        val nodes=linkedMapOf<String,JSONObject>()
        val roots=linkedSetOf<String>()
        for(o in changed) {
            val original=base.objects.getValue(o.pathId)
            val path=base.nodePath(original)
            if(path!=mod.nodePath(o) || !path.startsWith("fx_",true) || '/' !in path)continue
            val old=base.bytes(original)
            val nested=hashMapOf<String,IntRange>()
            val scalars=mutableListOf<IntRange>()
            val (data,fields)=mod.fields(o){key,range->
                if(key=="scalar" && scalars.size<4096)scalars+=range
                if(key=="startSize" || key=="startSizeY")nested.putIfAbsent(key,range)
            }
            fun differs(span:IntRange)=span.any { old[it]!=data.get(it) }
            val patch=nodes[path] ?: JSONObject().put("path_suffix",path)
            if(o.classId==198) {
                val module=fields["InitialModule"]?:continue
                for((key,span) in nested) {
                    if(span.first !in module || !differs(span))continue
                    val value=scalars.singleOrNull{it.first in span && it.last-it.first==3}?:continue
                    if(!differs(value))continue
                    val size=data.getFloat(value.first)
                    if(size in 0.001f..64f)patch.put(if(key=="startSize")"start_size" else "start_size_y",size.toDouble())
                }
            } else {
                val span=fields["m_LocalPosition"]?:continue
                if(span.last-span.first==11 && differs(span)){
                    val pos=List(3){data.getFloat(span.first+it*4).toDouble()}
                    if(pos.all { it in -64.0..64.0 })patch.put("local_position",org.json.JSONArray(pos))
                }
            }
            if(patch.length()>1){
                nodes[path]=patch
                roots+=path.substringBefore('/')+".prefab"
            }
        }
        return JSONObject().put("scope_prefabs",org.json.JSONArray(roots))
            .put("node_overrides",org.json.JSONArray(nodes.values))
    }

    // A desktop installer can include small side bundles for the same
    // character. Accept them only after comparing both whole object tables.
    fun particleCompanion(root:Path, entry:InstallerBundles.Entry):JSONObject? {
        val rollback=entry.reference ?: return null
        val install=entry.path
        RandomAccessFile(root.resolve(install).toFile(),"r").use { modFile ->
            RandomAccessFile(root.resolve(rollback).toFile(),"r").use { baseFile ->
                val mod=Source(modFile)
                if(mod.table.platform !in setOf(5,19) || mod.table.version!=22)return null
                val base=Source(baseFile)
                if(base.table.platform!=mod.table.platform || base.table.version!=mod.table.version ||
                    base.objects.keys!=mod.objects.keys || mod.objects.values.none { it.classId==198 } ||
                    !mod.sameStreams(base))return null
                val changed=mutableListOf<ObjectInfo>()
                for(o in mod.table.objects.sortedBy { it.start }) {
                    val old=base.objects.getValue(o.pathId)
                    if(old.classId!=o.classId || old.size!=o.size || o.size>8*1024*1024)return null
                    if(!mod.bytes(o).contentEquals(base.bytes(old)))when(o.classId) {
                        198,4 -> { if(changed.size>=512)return null; changed+=o }
                        else -> return null
                    }
                }
                if(changed.none{it.classId==198})return null
                return runCatching { companionPatch(base,mod,changed) }.getOrElse { JSONObject() }
            }
        }
    }

    /** A mismatched or missing reference never authorizes substituting a
     * desktop resource wholesale into an unrelated Android cache entry. */
    fun interface BlockDecoder {
        fun decode(bytes:ByteArray,width:Int,height:Int,format:Int):ByteArray
    }
    fun read(root:Path, entry:InstallerBundles.Entry):List<SkinPack.Part> =
        AndroidBlockTextures().use { read(root,entry,it) }

    fun read(root:Path, entry:InstallerBundles.Entry, decoder:BlockDecoder): List<SkinPack.Part> {
        val rollback=entry.reference ?: return emptyList()
        val install=entry.path
        val output=mutableListOf<SkinPack.Part>()
        RandomAccessFile(root.resolve(install).toFile(),"r").use { modFile ->
            RandomAccessFile(root.resolve(rollback).toFile(),"r").use { baseFile ->
                val mod=Source(modFile)
                if(mod.table.platform !in setOf(5,13,19))return emptyList()
                val base=Source(baseFile)
                if (!base.table.little || !mod.table.little || mod.table.version!=22 ||
                    base.table.version!=mod.table.version || base.table.platform!=mod.table.platform) return emptyList()
                val changed=mod.table.objects.filter { o ->
                    o.classId==TEXTURE && o.size<=12*1024*1024 &&
                    base.objects[o.pathId]?.classId==TEXTURE
                }.mapNotNull { o ->
                    val name=mod.name(o)
                    if (!ModPortraitImage.validName.matches(name)) return@mapNotNull null
                    val stock=base.objects.getValue(o.pathId)
                    if (base.name(stock)!=name || mod.bytes(o).contentEquals(base.bytes(stock))) null else name to o
                }
                val redirected=runCatching{redirect(base,mod)}.getOrNull()
                val id=(changed.map{it.first.substringBefore('_')} + listOfNotNull(redirected?.id))
                    .distinct().singleOrNull() ?: return emptyList()
                if (!unit.matches(id) || changed.map { it.first }.distinct().size!=changed.size ||
                    redirected==null && changed.none { it.first=="${id}_normal" || it.first=="${id}_gacksung" }) return emptyList()
                var bytes=0L
                fun save(kind:Kind,key:String,png:ByteArray) {
                    bytes+=png.size
                    require(bytes<=128L*1024*1024)
                    val tmp=Files.createTempFile(root,"skin-", ".png")
                    Files.write(tmp,png)
                    output+=SkinPack.Part(kind,key,tmp)
                }
                for((name,o) in changed) {
                    val img=mod.pixels(o,decoder)
                    save(Kind.PORTRAIT,name,ModPortraitImage.png(img.data,0,img.w,img.h))
                }
                val styling=JSONObject()
                val tracks=JSONArray()
                val originalPoses=hashSetOf<Long>()
                val frames=collect(base,mod,id,redirected?.frames.orEmpty(),tracks,originalPoses)
                val axes=if(redirected!=null)redirected.axes else
                    runCatching { sharedAxes(base,mod,id,originalPoses) }.getOrNull() ?: Axes()
                for((page,group) in frames.entries.groupBy { it.value.region.page }) {
                    val objectInfo=mod.objects[page] ?: continue
                    val texture=runCatching { mod.pixels(objectInfo,decoder) }.getOrNull() ?: continue
                    for ((key,frame) in group) {
                        val target=frame.sprite
                        val original=frame.old
                        if(target.atlas==0L && (texture.w!=target.w || texture.h!=target.h))continue
                        val pixels=runCatching {
                            texture.crop(target,frame.region).also { if(frame.region.tight) mod.clipMesh(target,it) }
                        }.getOrNull() ?: continue
                        val zoom=max(target.w.toDouble()/original.w,target.h.toDouble()/original.h)*original.ppu/target.ppu
                        styling.put(key,JSONObject().put("scale",zoom).put("offset_x",(original.x-target.x)*original.w)
                            .put("offset_y",(original.y-target.y)*original.h)
                            .put("placement",axes?.placement(target.w,target.h,target.ppu,target.x,target.y)))
                        save(Kind.FRAME,"$id/$key.png",ModPortraitImage.png(pixels,0,target.w,target.h))
                    }
                }
                if(output.isEmpty())return emptyList()
                val style=Files.createTempFile(root,"style-", ".json")
                val resolved=JSONArray()
                for(i in 0 until tracks.length()) {
                    val row=tracks.getJSONArray(i)
                    if(styling.has(row.getString(4)))resolved.put(row)
                }
                ModStore.writeJson(style,JSONObject().put("frame",styling).put("portableVisuals",true)
                    .apply { if(resolved.length()>0)put("motionTracks",resolved) })
                output+=SkinPack.Part(Kind.STYLE,"$id/style.json",style)
            }
        }
        return output
    }

    private fun collect(base:Source,mod:Source,id:String,redirected:Map<Long,Set<Long>>,tracks:JSONArray,originalPoses:MutableSet<Long>):Map<String,Frame> {
        val spans=mutableMapOf<Long,MutableList<SpriteMotion.Span>>()
        var spanCount=0
        val mapped=linkedMapOf<Long,MutableSet<Long>>()
        for((key,value) in redirected)mapped[key]=value.toMutableSet()
        // Some appearances use standalone sprites; an atlas label cannot prove
        // ownership. Trace the actual prefab -> Animator -> controller -> clips.
        val owned=if(redirected.isNotEmpty())emptySet() else runCatching {
            val bindings=base.bindings().values.filter{it.id==id}.distinct()
            require(bindings.size<=16)
            bindings.flatMap { base.links(base.controller(it),"m_AnimationClips") }.toSet()
        }.getOrDefault(emptySet())
        if(redirected.isEmpty()) for (old in base.table.objects.filter {
            it.classId==CLIP && (owned.isEmpty() || it.pathId in owned)
        }.take(1024)) {
            val updated=mod.objects[old.pathId] ?: continue
            if (updated.classId!=CLIP || base.name(old)!=mod.name(updated)) continue
            val before=runCatching { base.references(old) }.getOrNull() ?: continue
            val after=runCatching { mod.references(updated) }.getOrNull() ?: continue
            if(before==after)continue
            val paired=runCatching {
                SpriteMotion.pair(base.name(old),base.tracks(old,before),mod.tracks(updated,after))
            }.getOrNull()
            if(paired!=null) {
                for(span in paired) {
                    require(++spanCount<=8192){"战斗动作关键帧过多"}
                    spans.getOrPut(span.source){mutableListOf()}.add(span)
                    mapped.getOrPut(span.source){linkedSetOf()}.add(span.target)
                }
                continue
            }
            // Without binding information only a single replacement is unambiguous.
            if(before.size!=1 || after.size!=1)continue
            before.zip(after).forEach { (a,b) ->
                if(a!=b && base.objects[a]?.classId==SPRITE && mod.objects[b]?.classId==SPRITE)
                    mapped.getOrPut(a){linkedSetOf()}.add(b)
            }
        }
        val atlases=mutableMapOf<Long,Map<List<Long>,Region>>()
        val byPose=linkedMapOf<String,MutableList<Frame>>()
        for ((oldId,choices) in mapped.entries.take(768)) {
            val old=runCatching { base.sprite(oldId) }.getOrNull() ?: continue
            if(!frameName.matches(old.name))continue
            if(old.atlas!=0L) {
                val stockAtlas=base.objects[old.atlas] ?: continue
                if(stockAtlas.classId!=ATLAS||!base.name(stockAtlas).startsWith("${id}_"))continue
            } else if((redirected.isEmpty() && owned.isEmpty()) || base.objects[old.texture]?.classId!=TEXTURE)continue
            for(newId in choices) {
                val replacement=runCatching { mod.sprite(newId) }.getOrNull() ?: continue
                val region=if (replacement.atlas==0L) {
                    if(mod.objects[replacement.texture]?.classId!=TEXTURE)continue
                    Region(replacement.texture,0,0,replacement.w,replacement.h,0,0,0,false)
                } else {
                    val page=atlases.getOrPut(replacement.atlas) { runCatching { mod.regions(replacement.atlas) }.getOrDefault(emptyMap()) }
                    page[replacement.key] ?: continue
                }
                originalPoses+=old.ref
                byPose.getOrPut(old.name){mutableListOf()}.add(Frame(old,replacement,region))
            }
        }
        // The renderer exposes a name, not a Unity path id. The same name can
        // belong to independent sprites on different forms of one character.
        val result=linkedMapOf<String,Frame>()
        for ((pose,frames) in byPose) {
            val alternatives=frames.groupBy { it.sprite.ref }
            if(alternatives.size==1) {
                result[pose]=frames.first()
                continue
            }
            for((target,variants) in alternatives) {
                val uses=variants.flatMap { spans[it.old.ref].orEmpty() }.filter { it.target==target }.distinct()
                if(uses.isEmpty())continue
                require(result.size<768)
                val key="motion_"+result.size
                require(key !in byPose)
                result[key]=variants.first()
                for(use in uses)tracks.put(JSONArray().put(pose).put(use.clip)
                    .put(use.from.toDouble()).put(use.until.toDouble()).put(key))
            }
        }
        return result
    }
}
