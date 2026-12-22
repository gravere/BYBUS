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
import java.util.concurrent.CancellationException
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Read the installed and rollback bundles as data. The rollback file is a
 * reference for the stock AnimationClip -> Sprite links, never installed.
 * No desktop shaders, scripts, timings or object graphs enter the game.
 */
internal object PortableSkin {
    /** Once a source route is recognized, losing one of its required pieces is
     * not an unsupported probe. Abort the whole staged import, never publish a
     * smaller portrait/frame subset as though conversion had completed. */
    internal class Incomplete(component: String, cause: Throwable? = null) :
        IllegalArgumentException("Mod 转换不完整：$component；未导入或启用任何部分。", cause)

    private inline fun <T> required(component: String, block: () -> T): T = try {
        block()
    } catch (e: Incomplete) {
        throw e
    } catch (e: Exception) {
        throw Incomplete(component, e)
    }

    internal fun requireCompleteFrames(expected: Set<String>, styling: JSONObject, tracks: JSONArray) {
        val actual = styling.keys().asSequence().toSet()
        if (actual != expected) throw Incomplete("战斗动作帧缺失或重复")
        if (tracks.length()>0) SpriteMotion.verifyIntervals(tracks)
        for (i in 0 until tracks.length()) {
            val row = tracks.getJSONArray(i)
            if (row.length() != 5 || row.getString(4) !in actual)
                throw Incomplete("战斗动作时间轴引用了未转换帧")
        }
    }

    /** A companion patch is exact only if every changed byte belongs to a
     * field the Android runtime actually applies. Scalars do not cover their
     * surrounding curve/mode flags; those must stay byte-identical. */
    internal fun requireCoveredChanges(before: ByteArray, after: ByteArray,
                                      covered: List<IntRange>, component: String) {
        if (before.size != after.size) throw Incomplete("$component 的对象长度改变")
        val mask = BooleanArray(before.size)
        for (span in covered) {
            if (span.isEmpty() || span.first < 0 || span.last >= mask.size)
                throw Incomplete("$component 的字段边界无效")
            for (i in span) mask[i] = true
        }
        if (before.indices.any { before[it] != after[it] && !mask[it] })
            throw Incomplete("$component 含当前转换器尚未支持的修改字段")
    }

    private const val TEXTURE = 28
    private const val CLIP = 74
    private const val SPRITE = 213
    private const val ATLAS = 687078895
    private val unit = Regex("1(?:0[1-9]|1[0-2])[0-9]{2}")
    private val frameName = Regex("[A-Za-z0-9_.,~ -]{1,116}")
    private data class Sprite(val ref: Long, val name: String, val key: List<Long>, val atlas: Long,
                              val w: Int, val h: Int, val x: Float, val y: Float, val ppu: Float, val texture: Long,
                              val left: Int, val bottom: Int)
    private data class Region(val page: Long, val left: Int, val bottom: Int, val w: Int, val h: Int,
                              val dx: Int, val dy: Int, val rotation: Int, val tight: Boolean)
    private data class Pixels(val w: Int, val h: Int, val data: ByteArray)
    private data class Frame(val old: Sprite, val sprite: Sprite, val region: Region)

    private fun ByteBuffer.local(at:Int):Long {
        require(getInt(at)==0)
        return getLong(at+4)
    }
    private fun ByteBuffer.key(at:Int) = listOf(getLong(at), getLong(at+8), getLong(at+16))
    private fun Source.fields(o:ObjectInfo, overlay:ByteArray?=null, visit:((String,IntRange)->Unit)?=null): Pair<ByteBuffer,Map<String,IntRange>> {
        val bytes = overlay ?: bytes(o)
        val tree = requireNotNull(table.trees[o.type])
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN) to tree.fields(bytes,true,visit)
    }
    private fun Source.row(id:Long, kind:Int, bytes:ByteArray?):ObjectInfo {
        val stock=objects[id]
        if(bytes==null) return requireNotNull(stock)
        require(stock==null || stock.classId==kind)
        val type=stock?.type ?: table.classes.indices.single { table.classes[it]==kind }
        return ObjectInfo(id,type,kind,0,bytes.size)
    }
    private fun Source.sprite(id:Long, data:ByteArray?=null):Sprite {
        val obj = row(id,SPRITE,data)
        require(obj.classId==SPRITE && obj.size<=1024*1024)
        val (b,f) = fields(obj,data)
        val rect=f.getValue("m_Rect").first
        val pivot=f.getValue("m_Pivot").first
        // Packed meshes can occupy a fractional rectangle. Retain the last
        // partially covered row and column when sizing the destination.
        val w=kotlin.math.ceil(b.getFloat(rect+8)).toInt()
        val h=kotlin.math.ceil(b.getFloat(rect+12)).toInt()
        val ppu=b.getFloat(f.getValue("m_PixelsToUnits").first)
        val x=b.getFloat(pivot);val y=b.getFloat(pivot+4)
        // Atlas frames may be a single thin strip. Only portraits require a
        // 32px minimum. The texture crop and pivot are checked independently.
        require(w in 1..2048 && h in 1..2048 &&
            PortableFrameCanvas.sourcePivot(w,ppu,x) && PortableFrameCanvas.sourcePivot(h,ppu,y))
        val texture=f["m_RD"]?.takeIf{it.last-it.first>=11 && b.getInt(it.first)==0}?.let{b.local(it.first)}?:0L
        fun origin(at:Int):Int {
            val value=b.getFloat(at)
            return value.toInt().takeIf { it in 0..4096 && it.toFloat()==value } ?: -1
        }
        return Sprite(id,if(data==null) name(obj) else "",b.key(f.getValue("m_RenderDataKey").first),
            b.local(f.getValue("m_SpriteAtlas").first),w,h,x,y,ppu,texture,origin(rect),origin(rect+4))
    }
    private fun Source.references(clip:ObjectInfo, data:ByteArray?=null): List<Long> {
        require(clip.classId==CLIP && clip.size<=2*1024*1024)
        var mapping:IntRange?=null
        val (b,_) = fields(clip,data) { key,range -> if (key=="pptrCurveMapping") { require(mapping==null); mapping=range } }
        val span=mapping ?: return emptyList()
        val count=b.getInt(span.first)
        require(count in 0..512 && span.last-span.first+1 == 4+12*count)
        return List(count) { b.local(span.first+4+it*12) }
    }

    private fun Source.tracks(clip:ObjectInfo,refs:List<Long>,data:ByteArray?=null):Map<Int,List<SpriteMotion.Key>> {
        val ranges=mutableMapOf<String,IntRange>()
        val (b,_)=fields(clip,data){name,span->
            if(name=="genericBindings" || name=="m_StreamedClip" || name=="m_StartTime" || name=="m_StopTime")
                require(ranges.put(name,span)==null)
        }
        return SpriteMotion.decode(b,ranges.getValue("genericBindings"),ranges.getValue("m_StreamedClip"),refs,
            b.getFloat(ranges.getValue("m_StartTime").first),b.getFloat(ranges.getValue("m_StopTime").first))
    }
    private fun Source.regions(id:Long,data:ByteArray?=null): Map<List<Long>,Region> {
        val o=row(id,ATLAS,data)
        require(o.classId==ATLAS && o.size<=4*1024*1024)
        val (b,f)=fields(o,data)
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

    private fun Source.pixels(o:ObjectInfo,decoder:BlockDecoder,overlay:ByteArray?=null):Pixels {
        require(o.classId==TEXTURE && o.size<=12*1024*1024)
        val (b,f)=fields(o,overlay)
        fun get(name:String)=b.getInt(f.getValue(name).first)
        val w=get("m_Width");val h=get("m_Height")
        require(w in 1..4096 && h in 1..4096 && w*h<=4194304 && get("m_MipCount")==1)
        val span=f.getValue("image data")
        val length=get("image data")
        require(length in 0..(span.last-span.first-3))
        val bytes=if(length>0)b.array().copyOfRange(span.first+4,span.first+4+length) else {
            require(overlay==null) { "图页引用了未提供的纹理流" }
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
    private fun Source.clipMesh(sprite:Sprite,rgba:ByteArray, data:ByteArray?=null) {
        val spans=mutableMapOf<String,IntRange>()
        val (b,top)=fields(row(sprite.ref,SPRITE,data),data) { key,span ->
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

    // A desktop object delta has no prefab of its own. Select the installed
    // actor through its controller, then read only clip data and sprite pixels.
    internal data class MotionOwner(val file:Path,val unit:String,val clips:Map<Long,String>)
    internal fun motionOwner(file:Path,names:Map<Long,String>): MotionOwner? =
        RandomAccessFile(file.toFile(),"r").use { input ->
            val src=Source(input)
            if(src.table.platform!=13 || !src.table.little || src.table.version!=22)return null
            val clips=names.filter { (id,name) ->
                src.objects[id]?.let { it.classId==CLIP && src.name(it)==name }==true
            }
            if(clips.size<3)return null
            val actors=src.bindings().values.distinct()
            val unit=actors.map { it.id }.distinct().singleOrNull() ?: return null
            if(actors.size>16)return null
            val controlled=actors.flatMap { src.links(src.controller(it),"m_AnimationClips") }.toSet()
            if(clips.keys.count { it in controlled }<3)return null
            MotionOwner(file,unit,clips)
        }

    internal data class Use(val pose:String,val span:SpriteMotion.Span)
    internal fun motionUses(owner:MotionOwner, files:Map<Long,Path>):List<Use> =
        RandomAccessFile(owner.file.toFile(),"r").use { input ->
            val src=Source(input)
            val result=mutableListOf<Use>()
            require(owner.clips.size<=512)
            for((id,clip) in owner.clips) {
                val old=src.objects.getValue(id)
                require(src.name(old)==clip)
                val data=files.getValue(id).limitedRead(2)
                val before=src.references(old)
                val after=src.references(old,data)
                if(before.isEmpty() && after.isEmpty())continue
                val a=src.tracks(old,before)
                val b=src.tracks(old,after,data)
                require(a.keys==b.keys && a.isNotEmpty()) { "动作渲染部位发生变化，无法匹配 $clip" }
                val spans=SpriteMotion.pair(clip,a,b)
                val targets=b.values.flatten().map { it.sprite }.filter { it!=0L && it in files }.toSet()
                val covered=spans.map { it.target }.toSet()
                require(covered.containsAll(targets)) { "动作 $clip 含未覆盖的画面" }
                for(span in spans) {
                    if(span.target !in files) {
                        require(src.objects[span.target]?.classId==SPRITE) { "动作 $clip 的目标精灵缺失" }
                        continue
                    }
                    val sprite=src.objects.getValue(span.source)
                    require(sprite.classId==SPRITE && result.size<8192)
                    result+=Use(src.name(sprite),span)
                }
            }
            result
        }

    private fun Path.limitedRead(mib:Int):ByteArray {
        require(Files.size(this) in 1..mib*1024L*1024)
        return Files.readAllBytes(this)
    }
    internal data class Cut(val png:ByteArray,val pivot:JSONObject)
    internal fun packedFrames(owner:MotionOwner,files:Map<Long,Path>,ids:Set<Long>,save:(Long,Cut)->Unit) {
        if(ids.isEmpty())return
        RandomAccessFile(owner.file.toFile(),"r").use { input ->
            val src=Source(input)
            val atlases=mutableMapOf<Long,Map<List<Long>,Region>>()
            val byPage=ids.map { id ->
                val sprite=src.sprite(id,files.getValue(id).limitedRead(1))
                require(sprite.atlas!=0L && atlases.size<128)
                val page=atlases.getOrPut(sprite.atlas) {
                    src.regions(sprite.atlas,files.getValue(sprite.atlas).limitedRead(4))
                }
                sprite to page.getValue(sprite.key)
            }.groupBy { it.second.page }
            for((page,images) in byPage) {
                val raw=files.getValue(page).limitedRead(12)
                val tex=src.pixels(src.row(page,TEXTURE,raw),BlockDecoder { _,_,_,_-> error("图集格式不支持") },raw)
                for((sprite,r) in images) {
                    val rgba=tex.crop(sprite,r)
                    if(r.tight)src.clipMesh(sprite,rgba,files.getValue(sprite.ref).limitedRead(1))
                    val pivot=requireNotNull(Axes().placement(sprite.w,sprite.h,sprite.ppu,sprite.x,sprite.y))
                    save(sprite.ref,Cut(ModPortraitImage.png(rgba,0,sprite.w,sprite.h),pivot))
                }
            }
        }
    }
    private data class Motion(val clip:ObjectInfo, val refs:List<Long>)
    private fun Source.motions(controller:ObjectInfo):Map<String,Motion> {
        return links(controller,"m_AnimationClips").distinct().mapNotNull { objects[it] }
            .filter { it.classId==CLIP }
            .groupBy { name(it).substringAfterLast('_').lowercase(java.util.Locale.ROOT) }
            .mapNotNull { (action,clips) ->
                val clip=clips.singleOrNull()?:return@mapNotNull null
                val frames=references(clip)
                if(action.isEmpty()||frames.isEmpty()||frames.any { it!=0L && objects[it]?.classId!=SPRITE }) null
                else action to Motion(clip, frames)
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
        fun requiresCanvas(w:Int,h:Int,ppu:Float,px:Float,py:Float):Boolean =
            (px-tx/(x*w/ppu)) !in -1f..2f || (py-ty/(y*h/ppu)) !in -1f..2f
        fun canvas(w:Int,h:Int,ppu:Float,px:Float,py:Float):PortableFrameCanvas? {
            val width=x*w/ppu
            val height=y*h/ppu
            val ax=px-tx/width
            val ay=py-ty/height
            return PortableFrameCanvas.fit(w,h,width.toDouble(),height.toDouble(),ax.toDouble(),ay.toDouble())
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

    private data class Redirect(val id:String,val frames:Map<Long,Set<Long>>,val axes:Axes?,
                                val originalRoot:Long,val replacementRoot:Long,val spans:List<SpriteMotion.Span>,
                                val unmatched:Set<String>)

    // Frame projection does not instantiate particle components. A renderer
    // attached to the replacement controller can be activated by an animation
    // even if its GameObject is inactive in the prefab snapshot.
    private fun Source.particleRoutes(root:Long):List<List<String>> {
        data class Step(val go:Long,val parent:Long?,val transform:Long?,val path:List<String>)
        val queue=ArrayDeque<Step>().apply{addLast(Step(root,null,null,emptyList()))}
        val visited=hashSetOf<Long>()
        val result=mutableListOf<List<String>>()
        while(queue.isNotEmpty()) {
            val step=queue.removeLast()
            require(visited.add(step.go) && visited.size<=2048 && step.path.size<=64)
            val go=objects.getValue(step.go)
            require(go.classId==1 && go.size in 1..65536)
            val components=links(go,"m_Component").filter{it!=0L}.map{objects.getValue(it)}
            require(components.map{it.pathId}.distinct().size==components.size)
            val transform=components.single{it.classId in setOf(4,224)}
            require(transform.size in 1..262144 && (step.transform==null || transform.pathId==step.transform))
            val (body,gof)=fields(go)
            val span=gof.getValue("m_Name")
            val length=body.getInt(span.first)
            require(length in 1..512 && span.first+4+length<=span.last+1)
            val name=String(body.array(),span.first+4,length,Charsets.UTF_8)
            require(name.none{it.isISOControl()||it=='\uFFFD'})
            // Exclude the root display name: an otherwise equal prefab may
            // legitimately use a different root name without adding a route.
            val path=if(step.parent==null)step.path else step.path+name
            for(component in components.filter{it.classId==198}) {
                require(component.size in 12..(3*1024*1024))
                val (data,properties)=fields(component)
                require(data.local(properties.getValue("m_GameObject").first)==step.go)
                result+=path
            }
            val (data,properties)=fields(transform)
            require(data.local(properties.getValue("m_GameObject").first)==step.go)
            if(step.parent!=null)require(data.local(properties.getValue("m_Father").first)==step.parent)
            val children=properties.getValue("m_Children")
            val count=data.getInt(children.first)
            require(count in 0..512 && children.last-children.first+1==4+12*count)
            require(queue.size+visited.size+count<=2048)
            repeat(count){ i ->
                val id=data.local(children.first+4+i*12)
                val child=objects.getValue(id)
                require(child.classId in setOf(4,224) && child.size in 1..262144)
                val (next,fields)=fields(child)
                queue.addLast(Step(next.local(fields.getValue("m_GameObject").first),transform.pathId,id,path))
            }
        }
        return result
    }

    internal fun requireNoLostParticleRoutes(stock:List<List<String>>,replacement:List<List<String>>) {
        val remaining=stock.groupingBy{it}.eachCount().toMutableMap()
        for(path in replacement) {
            val count=remaining[path]?:0
            if(count==0) {
                val route=path.joinToString("/").ifEmpty{"外观根节点"}.takeLast(200)
                throw Incomplete("替换战斗外观新增粒子节点 $route，仅转换图片不能保留该节点，请使用匹配的完整安卓版")
            }
            remaining[path]=count-1
        }
    }
    /** The desktop fallback produces only portraits, frame rasters and their
     * placements. It has no lossless route for TextAsset bodies (including
     * Spine atlas/skeleton records). Do not accept a flattened subset when
     * the paired author bundle actually changes these records. */
    private fun requireRetainedDesktopTextAssets(base:Source,mod:Source) {
        val before=base.objects.values.filter{it.classId==49}.associateBy{it.pathId}
        val after=mod.objects.values.filter{it.classId==49}.associateBy{it.pathId}
        fun incompatible():Nothing=throw Incomplete(
            "原 Mod 修改了文本或骨骼动画数据，当前裁片转换不能完整保留；需要匹配的完整安卓版")
        if(before.keys!=after.keys)incompatible()
        if(before.isEmpty())return
        val old=ByteArray(128*1024);val changed=ByteArray(old.size)
        for((id,a) in before) {
            val b=after.getValue(id)
            if(a.size!=b.size)incompatible()
            var at=0
            while(at<a.size) {
                val length=minOf(old.size,a.size-at)
                base.readObject(a,at,old,length);mod.readObject(b,at,changed,length)
                if((0 until length).any{old[it]!=changed[it]})incompatible()
                at+=length
            }
        }
    }

    /** This fallback emits pixels and frame styles, never an Android scene graph.
     * A whole Android appearance is accepted by AndroidAppearance before here.
     * Do not turn a failed whole-graph qualification into a successful partial skin. */
    internal fun androidTextureOnlyChanges(base:Source,mod:Source):Set<Long> {
        if(mod.table.platform!=13)return emptySet()
        val a=base.table;val b=mod.table
        val unsupported=linkedSetOf<String>()
        if(base.cabName!=mod.cabName)unsupported+="资源标识"
        if(!a.externalTable().contentEquals(b.externalTable()))unsupported+="资源依赖表"
        if(a.scriptReferences()!=b.scriptReferences())unsupported+="脚本引用表"
        if(a.classes!=b.classes || a.classes.indices.any { !b.sameTypeAt(a,it) })
            unsupported+="组件类型表"
        if(base.objects.keys!=mod.objects.keys)unsupported+="新增或缺失的对象组件"
        if(!base.sameStreams(mod))unsupported+="外置资源流"
        fun reject() {
            if(unsupported.isNotEmpty())throw Incomplete(
                "此 Android 整包尚未通过完整适配：${unsupported.joinToString("、")}。"+
                "不能降级为立绘或战斗裁片导入；需要保留全部组件的适配包。")
        }
        reject()
        val oldBytes=ByteArray(128*1024);val nextBytes=ByteArray(oldBytes.size)
        fun same(was:ObjectInfo,next:ObjectInfo):Boolean {
            if(was.classId!=next.classId || was.type!=next.type || was.size!=next.size)return false
            var at=0
            while(at<was.size) {
                val n=minOf(oldBytes.size,was.size-at)
                base.readObject(was,at,oldBytes,n);mod.readObject(next,at,nextBytes,n)
                if((0 until n).any { oldBytes[it]!=nextBytes[it] })return false
                at+=n
            }
            return true
        }
        val textures=linkedSetOf<Long>()
        for(was in a.objects.sortedBy { it.start }) {
            val next=mod.objects.getValue(was.pathId)
            if(same(was,next))continue
            if(was.classId==TEXTURE && next.classId==TEXTURE && was.type==next.type)
                textures+=next.pathId
            else unsupported+=when(next.classId) {
                1,4,224 -> "对象与变换层级"
                21 -> "材质"
                43 -> "网格"
                48 -> "着色器"
                49 -> "文本资源"
                74,91,95 -> "动画与控制器"
                114 -> "脚本或 Timeline 组件"
                142 -> "资源目录"
                198,199 -> "粒子与特效组件"
                212,213,687078895 -> "精灵与图集"
                else -> "组件类型 ${next.classId}"
            }
        }
        reject()
        return textures
    }

    /** A crop is never a substitute for its page, even if its bounding box
     * covers the whole page. Tight meshes, placement and other atlas uses
     * may discard pixels or refer to different source regions. */
    internal class AndroidTextureCoverage(private val required:Set<Long>) {
        private val savedWholePortraits=hashSetOf<Long>()
        fun recordWholePortrait(texture:Long,part:SkinPack.Part,width:Int,height:Int) {
            if(texture !in required || part.kind!=Kind.PORTRAIT ||
                SkinPixels.size(part.source,true)!=(width to height))
                throw Incomplete("未生成与原始纹理尺寸一致的完整立绘，战斗裁片不能代替整页纹理。")
            savedWholePortraits+=texture
        }
        fun requireComplete() {
            val missing=required-savedWholePortraits
            if(missing.isNotEmpty())throw Incomplete(
                "此 Android 整包还有 ${missing.size} 个已修改纹理未完整转换。"+
                "战斗裁片不能代替整页纹理，不能只导入已识别的素材。")
        }
    }

    /** PNG represents the full first-level pixels, not Texture2D metadata.
     * Require equal dimensions, format, sampling, mip and all other serialized
     * properties. An inline payload is the only span this fallback can consume. */
    private fun Source.requireAndroidPortraitPixelsOnly(base:Source,o:ObjectInfo,name:String) {
        val old=base.objects.getValue(o.pathId)
        if(old.size!=o.size || o.size>12*1024*1024)
            throw Incomplete("立绘 $name 的尺寸或纹理存储已改变，不能仅用 PNG 保留。")
        val (was,oldFields)=base.fields(old)
        val (next,newFields)=fields(o)
        val span=newFields.getValue("image data")
        val count=next.getInt(span.first)
        if(oldFields.getValue("image data")!=span || count !in 1..(span.last-span.first-3) ||
            was.getInt(span.first)!=count)
            throw Incomplete("立绘 $name 的内嵌像素范围不一致，需要整包适配。")
        val start=span.first+4;val end=start+count
        val a=was.array();val b=next.array()
        if((0 until start).any { a[it]!=b[it] } || (end until b.size).any { a[it]!=b[it] })
            throw Incomplete("立绘 $name 包含像素以外的纹理属性变化，不能仅用 PNG 保留。")
    }

    private fun Source.rendererPath(body:BoundRenderer?):Int? {
        if (body == null) return null
        // The Animator is on the prefab root. Unity stores the CRC32 of the
        // relative child path, excluding that root, in each generic binding.
        val path=nodePath(objects.getValue(body.component)).substringAfter('/', "")
        return java.util.zip.CRC32().apply { update(path.toByteArray(Charsets.UTF_8)) }.value.toInt()
    }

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
        val original=base.motions(old)
        val clips=mod.motions(next)
        val from=base.boundRenderer(stock.root,original.values.flatMap { it.refs }.toSet())
        val to=mod.boundRenderer(replacement.root,clips.values.flatMap { it.refs }.toSet())
        val oldBody=base.rendererPath(from)
        val newBody=mod.rendererPath(to)
        val map=linkedMapOf<Long,MutableSet<Long>>()
        val spans=mutableListOf<SpriteMotion.Span>()
        val unmatched=linkedSetOf<String>()
        for((action,motion) in original) {
            val name=base.name(motion.clip)
            val replacementClip=clips[action]
            if (replacementClip==null) {
                unmatched.add(name)
                continue
            }
            val aligned=SpriteMotion.redirectedBody(name,
                base.tracks(motion.clip,motion.refs),mod.tracks(replacementClip.clip,replacementClip.refs),
                oldBody,newBody)
            if (aligned.isEmpty()) unmatched.add(name)
            for (span in aligned) {
                require(spans.size<8192)
                map.getOrPut(span.source){linkedSetOf()}.add(span.target)
                spans.add(span)
            }
        }
        if (map.isEmpty()) throw Incomplete("未能从角色渲染器匹配到有效动作")
        val axes=if(from!=null && to!=null) runCatching{ to.axes.relativeTo(from.axes) }.getOrNull() else null
        return Redirect(stock.id,map,axes,stock.root,replacement.root,spans,unmatched)
    }

    // Follow typed, local PPtrs only. Derive scopes from the original
    // hierarchy. No paths from the patch may choose a different prefab.
    /** Same component, GameObject and complete owner-relative path on both
     * sides. An added particle system is never a template for a different node. */
    internal fun particleColors(base: Source, mod: Source, id: String): JSONArray {
        if (mod.table.platform !in setOf(5,19) || base.cabName != mod.cabName ||
            base.table.engine != mod.table.engine) return JSONArray()
        val matches = mod.table.objects.filter {
            it.classId == 198 && base.objects[it.pathId]?.classId == 198
        }
        if (matches.size > 2048 || matches.sumOf {
                it.size.toLong() + base.objects.getValue(it.pathId).size
            } > 96L * 1024 * 1024) return JSONArray()
        val rows = linkedMapOf<String, JSONObject?>()
        for (o in matches) {
            if (Thread.currentThread().isInterrupted) throw CancellationException()
            val old = base.objects.getValue(o.pathId)
            if (old.size !in 1..262144 || o.size !in 1..262144) continue
            val before = base.bytes(old)
            val after = mod.bytes(o)
            if (before.contentEquals(after)) continue
            val tree = base.table.trees[old.type] ?: continue
            val next = mod.table.trees[o.type] ?: continue
            try {
                val patch = PortableParticleColors.project(before,tree,after,next) ?: continue
                val path = mod.nodePath(o)
                if (!path.startsWith("${id}_") || !path.substringBefore('/').endsWith("Appearance") ||
                    path != base.nodePath(old)) continue
                val relative = path.substringAfter('/', "")
                if (relative.length !in 1..440 || '/' !in relative) continue
                rows[relative] = if (rows.containsKey(relative)) null else patch.put("path_suffix",relative)
            } catch (e: CancellationException) {
                throw e
            } catch (_: IllegalArgumentException) {
                // An unsupported type tree cannot authorize an override.
            } catch (_: NoSuchElementException) {
                // A missing transform is not evidence of an equivalent owner.
            }
        }
        val unique = rows.values.filterNotNull()
        if (unique.size > 512 || unique.sumOf { it.getString("path_suffix").length + 8 } > 120000) return JSONArray()
        return JSONArray(unique)
    }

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

    // These are Unity serialized MinMaxCurve constants, not renderer-scale
    // multipliers. Do not apply the legacy UI's 64x range to startSize.
    internal fun exactParticleCurve(oldMode:Int, oldMax:Float, oldMin:Float,
                                    mode:Int, max:Float, min:Float): JSONArray {
        if(oldMode !in setOf(0,3) || mode !in setOf(0,3) ||
            listOf(oldMax,oldMin,max,min).any { !it.isFinite() || it !in 0f..256f })
            throw Incomplete("粒子大小需要未支持的曲线模式或包含无效常量")
        return JSONArray(listOf(oldMode.toDouble(),oldMax.toDouble(),oldMin.toDouble(),
            mode.toDouble(),max.toDouble(),min.toDouble()))
    }
    internal fun exactParticleVector(old:List<Float>, value:List<Float>): JSONArray {
        if(old.size!=3 || value.size!=3 || (old+value).any { !it.isFinite() || it !in -64f..64f })
            throw Incomplete("粒子位置不是可完整还原的三维坐标")
        return JSONArray((old+value).map { it.toDouble() })
    }
    // Identical authored prefab variants may have the same named path. The
    // runtime visits each Transform, so their full per-GameObject recipes
    // must agree, not just the properties they happen to have in common.
    internal fun repeatedExactOwners(plans:Collection<JSONObject>):JSONObject {
        val rows=plans.map { p -> p.keys().asSequence().associateWith{p.getJSONArray(it).toString()} }
        if(rows.isEmpty() || rows.any{it.isEmpty()} || rows.distinct().size!=1)
            throw Incomplete("伴随粒子同名节点属于修改不同的对象，不能合并应用")
        return plans.first()
    }

    private data class ExactOwner(val fields:JSONObject=JSONObject(),val refs:MutableList<Long> = mutableListOf(),
                                  val classes:MutableSet<Int> = hashSetOf())

    private fun companionPatch(base: Source, mod: Source, changed: List<ObjectInfo>): JSONObject =
        required("伴随粒子资源无法完整转换") {
        val nodes=linkedMapOf<String,MutableMap<Long,ExactOwner>>()
        val roots=linkedSetOf<String>()
        for(o in changed) {
            val original=base.objects.getValue(o.pathId)
            val path=base.nodePath(original)
            if(path!=mod.nodePath(o) || !path.startsWith("fx_",true))
                throw Incomplete("伴随粒子对象 ${o.pathId} 无法绑定到原始特效节点：$path → ${mod.nodePath(o)}")
            val oldSpans=mutableListOf<Pair<String,IntRange>>()
            val spans=mutableListOf<Pair<String,IntRange>>()
            val (before,oldFields)=base.fields(original){key,span->oldSpans+=key to span}
            val (data,fields)=mod.fields(o){key,span->spans+=key to span}
            val old=before.array()
            val covered=mutableListOf<IntRange>()
            fun differs(span:IntRange)=span.any { old[it]!=data.get(it) }
            fun field(key:String,parent:IntRange):IntRange {
                val span=spans.singleOrNull { it.first==key && it.second.first in parent && it.second.last in parent }?.second
                    ?: throw Incomplete("伴随粒子 ${o.pathId} 缺少唯一字段 $key")
                if(oldSpans.singleOrNull { it.first==key && it.second.first in parent && it.second.last in parent }?.second!=span)
                    throw Incomplete("伴随粒子 ${o.pathId} 的 $key 原始与替换结构不一致")
                return span
            }
            val go=data.local(fields.getValue("m_GameObject").first)
            if(go==0L || go!=before.local(oldFields.getValue("m_GameObject").first))
                throw Incomplete("伴随粒子的所属对象发生变化")
            val owner=nodes.getOrPut(path){linkedMapOf()}.getOrPut(go){ExactOwner()}
            if(!owner.classes.add(o.classId))throw Incomplete("同一伴随粒子对象包含多个相同组件")
            val exact=owner.fields
            fun put(key:String,values:JSONArray) {
                if(exact.has(key) && exact.getJSONArray(key).toString()!=values.toString())
                    throw Incomplete("伴随粒子同名节点的 $key 修改互相冲突")
                exact.put(key,values)
            }
            fun vector(key:String,span:IntRange) {
                if(span.last-span.first!=11)throw Incomplete("伴随粒子 $key 的坐标字段长度不正确")
                if(!differs(span))return
                put(key,exactParticleVector(List(3){before.getFloat(span.first+it*4)},List(3){data.getFloat(span.first+it*4)}))
                covered+=span
            }
            if(o.classId==198) {
                val module=fields["InitialModule"] ?: throw Incomplete("伴随粒子缺少 InitialModule")
                if(oldFields["InitialModule"]!=module)throw Incomplete("伴随粒子初始模块结构不一致")
                for((source,key) in listOf("startSize" to "size_x","startSizeY" to "size_y","startSizeZ" to "size_z")) {
                    val span=field(source,module)
                    if(!differs(span))continue
                    val mode=field("minMaxState",span);val max=field("scalar",span);val min=field("minScalar",span)
                    if(listOf(mode,max,min).any{it.last-it.first!=3})throw Incomplete("伴随粒子 $source 的常量结构不正确")
                    put(key,exactParticleCurve(before.getInt(mode.first),before.getFloat(max.first),before.getFloat(min.first),
                        data.getInt(mode.first),data.getFloat(max.first),data.getFloat(min.first)))
                    covered+=listOf(mode,max,min)
                    // Curve keys/tangents are deliberately not covered: any
                    // changed curve data must fail instead of becoming constants.
                }
                val dimensions=field("size3D",module)
                val old3d=before.get(dimensions.first).toInt();val new3d=data.get(dimensions.first).toInt()
                if(old3d !in 0..1 || new3d !in 0..1)throw Incomplete("粒子 size3D 不是布尔值")
                if(exact.has("size_x")||exact.has("size_y")||exact.has("size_z")||old3d!=new3d) {
                    put("size_3d",JSONArray(listOf(old3d,new3d)))
                    covered+=dimensions.first..dimensions.first
                }
                fields["ShapeModule"]?.let { shape ->
                    if(oldFields["ShapeModule"]!=shape)throw Incomplete("伴随粒子形状模块结构不一致")
                    vector("shape_position",field("m_Position",shape))
                }
            } else {
                val span=fields["m_LocalPosition"] ?: throw Incomplete("伴随粒子变换缺少坐标")
                if(oldFields["m_LocalPosition"]!=span)throw Incomplete("伴随粒子变换结构不一致")
                vector("local_position",span)
            }
            requireCoveredChanges(old,data.array(),covered,"伴随粒子对象 ${o.pathId}")
            if(covered.isEmpty())throw Incomplete("伴随粒子对象 ${o.pathId} 没有可还原的修改")
            owner.refs+=o.pathId
            roots+=path.substringBefore('/')+".prefab"
        }
        if(nodes.isEmpty() || roots.isEmpty())throw Incomplete("伴随粒子资源没有生成任何有效节点")
        val stock=ParticleCompanionOwners.scan(base)
        val author=ParticleCompanionOwners.scan(mod)
        val overrides=nodes.map { (path,owners) ->
            val exact=repeatedExactOwners(owners.values.map{it.fields})
            val rule=companionRule(path,exact)
            val expected=owners.mapValues{it.value.refs.toSet()}
            stock.requireExact(rule,expected)
            author.requireExact(rule,expected)
            JSONObject().put("path_suffix",path)
                .put("particle_exact_v1",exact)
                .put("source_objects",JSONArray(owners.values.flatMap{it.refs}.map(Long::toString)))
        }
        JSONObject().put("scope_prefabs",JSONArray(roots)).put("node_overrides",JSONArray(overrides))
    }

    internal fun companionRule(path:String,exact:JSONObject)=ParticleCompanionOwners.Rule(
        path,exact.keys().asSequence().any{it!="local_position"},exact.has("local_position"))

    /** A path owned by one CAB must not pick up an unrelated node from any
     * other resource supplied by the installer. Scope prefabs are names,
     * not distinct runtime asset identities. */
    fun requireDisjointCompanionScopes(root:Path,entries:List<InstallerBundles.Entry>,
                                      patches:Map<InstallerBundles.Entry,JSONObject>) {
        if(patches.isEmpty())return
        required("无法核对伴随粒子与其他资源的路径边界") {
            require(entries.size<=32&&entries.containsAll(patches.keys))
            val rules=patches.mapValues{(_,patch)->
                val nodes=patch.getJSONArray("node_overrides")
                List(nodes.length()){
                    val node=nodes.getJSONObject(it)
                    companionRule(node.getString("path_suffix"),node.getJSONObject("particle_exact_v1"))
                }
            }
            for(entry in entries) {
                val foreign=rules.filterKeys{it!=entry}.values.flatten()
                if(foreign.isEmpty())continue
                val reference=requireNotNull(entry.reference)
                for(name in listOf(reference,entry.path))RandomAccessFile(root.resolve(name).toFile(),"r").use{file->
                    val graph=ParticleCompanionOwners.scan(Source(file))
                    for(rule in foreign)graph.requireExact(rule,emptyMap())
                }
            }
        }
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
                    base.cabName!=mod.cabName || base.objects.keys!=mod.objects.keys ||
                    mod.objects.values.none { it.classId==198 } || !mod.sameStreams(base) ||
                    !base.table.externalTable().contentEquals(mod.table.externalTable()) ||
                    base.table.scriptReferences()!=mod.table.scriptReferences() ||
                    base.table.engine!=mod.table.engine || base.fileEngine!=mod.fileEngine ||
                    !mod.table.sameVisualSchema(base.table))return null
                val changed=mutableListOf<ObjectInfo>()
                for(o in mod.table.objects.sortedBy { it.start }) {
                    val old=base.objects.getValue(o.pathId)
                    if(old.classId!=o.classId || old.type!=o.type || old.size!=o.size || o.size>8*1024*1024)return null
                    if(!mod.bytes(o).contentEquals(base.bytes(old)))when(o.classId) {
                        198,4 -> { if(changed.size>=512)return null; changed+=o }
                        else -> return null
                    }
                }
                if(changed.none{it.classId==198})return null
                return companionPatch(base,mod,changed)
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

    fun read(root:Path, entry:InstallerBundles.Entry, decoder:BlockDecoder): List<SkinPack.Part> =
        convert(root, entry, decoder, artworkOnly = false)

    /** Explicit artwork projection. Only PNGs and the generated pose metadata leave
     * this reader. Never pass the source bundle, script bodies or shaders to Unity. */
    fun artwork(root: Path, entry: InstallerBundles.Entry): List<SkinPack.Part> =
        AndroidBlockTextures().use { convert(root, entry, it, artworkOnly = true) }

    private fun convert(root:Path, entry:InstallerBundles.Entry, decoder:BlockDecoder, artworkOnly:Boolean): List<SkinPack.Part> {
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
                if (artworkOnly) require(base.table.engine == mod.table.engine && base.cabName == mod.cabName) {
                    "原始资源和替换资源不属于同一场景"
                }
                val android=mod.table.platform==13 && !artworkOnly
                val androidTextures=if(android) required("Android 整包回退完整性无法核对") {
                    androidTextureOnlyChanges(base,mod)
                } else emptySet()
                val coverage=if(android)AndroidTextureCoverage(androidTextures) else null
                val changed=mod.table.objects.filter { o ->
                    o.classId==TEXTURE && o.size<=12*1024*1024 &&
                    base.objects[o.pathId]?.classId==TEXTURE && (!android || o.pathId in androidTextures)
                }.mapNotNull { o ->
                    val name=mod.name(o)
                    if (!ModPortraitImage.validName.matches(name)) return@mapNotNull null
                    val stock=base.objects.getValue(o.pathId)
                    if (base.name(stock)!=name || (!android && mod.bytes(o).contentEquals(base.bytes(stock)))) null else name to o
                }
                val redirected=runCatching{redirect(base,mod)}.getOrNull()
                // Animation-only edits can keep the prefab, portraits and atlas names.
                // Require the very same single appearance binding in both containers.
                val unchangedOwner = if (artworkOnly && changed.isEmpty() && redirected == null) {
                    val before = base.bindings()
                    before.values.singleOrNull()?.takeIf { before == mod.bindings() }?.id
                } else null
                val id=(changed.map{it.first.substringBefore('_')} + listOfNotNull(redirected?.id, unchangedOwner))
                    .distinct().singleOrNull() ?: return emptyList()
                if (!unit.matches(id) || changed.map { it.first }.distinct().size!=changed.size ||
                    redirected==null && unchangedOwner == null && changed.none { it.first=="${id}_normal" || it.first=="${id}_gacksung" }) return emptyList()
                // Whole Android appearances are qualified by ModStore before
                // entering this fallback. Here only a desktop prefab redirect
                // is subject to the no-new-particle check, not ordinary images
                // or standalone companion field adapters.
                if(!artworkOnly && redirected!=null && mod.table.platform in setOf(5,19) &&
                    redirected.originalRoot!=redirected.replacementRoot && redirected.frames.isNotEmpty()) {
                    required("替换战斗外观的粒子层级无法完整核对") {
                        requireNoLostParticleRoutes(base.particleRoutes(redirected.originalRoot),
                            mod.particleRoutes(redirected.replacementRoot))
                    }
                }
                if(!artworkOnly && !android)required("原 Mod 的文本和骨骼动画数据无法完整核对") {
                    requireRetainedDesktopTextAssets(base,mod)
                }
                var bytes=0L
                fun save(kind:Kind,key:String,png:ByteArray):SkinPack.Part {
                    bytes+=png.size
                    require(bytes<=128L*1024*1024)
                    val tmp=Files.createTempFile(root,"skin-", ".png")
                    Files.write(tmp,png)
                    return SkinPack.Part(kind,key,tmp).also(output::add)
                }
                for((name,o) in changed) {
                    required("立绘 $name 无法完整解码") {
                        if(android)mod.requireAndroidPortraitPixelsOnly(base,o,name)
                        val img=mod.pixels(o,decoder)
                        val part=save(Kind.PORTRAIT,name,ModPortraitImage.png(img.data,0,img.w,img.h))
                        coverage?.recordWholePortrait(o.pathId,part,img.w,img.h)
                    }
                }
                // Only successful full-image writes above can discharge this
                // ledger. A Frame.region.page is merely its crop's source ID.
                coverage?.requireComplete()
                val styling=JSONObject()
                val tracks=JSONArray()
                val originalPoses=hashSetOf<Long>()
                val frames=required("战斗动作映射无法完整解析") {
                    collect(base,mod,id,redirected,tracks,originalPoses)
                }
                val exactAxes=if(redirected!=null)redirected.axes else
                    runCatching { sharedAxes(base,mod,id,originalPoses) }.getOrNull()
                val axes=exactAxes ?: if(redirected==null)Axes() else null
                var addedCanvasBytes=0L
                for((page,group) in frames.entries.groupBy { it.value.region.page }) {
                    val objectInfo=mod.objects[page] ?: throw Incomplete("战斗纹理 $page 缺失")
                    val texture=required("战斗纹理 $page 无法完整解码") { mod.pixels(objectInfo,decoder) }
                    for ((key,frame) in group) {
                        val target=frame.sprite
                        val original=frame.old
                        if (target.atlas == 0L && (target.left < 0 || target.bottom < 0 ||
                                target.left + target.w > texture.w || target.bottom + target.h > texture.h))
                            throw Incomplete("战斗帧 $key 的裁切范围超出纹理")
                        val pixels=required("战斗帧 $key 无法完整裁切或还原遮罩") {
                            texture.crop(target,frame.region).also { if(frame.region.tight) mod.clipMesh(target,it) }
                        }
                        val zoom=max(target.w.toDouble()/original.w,target.h.toDouble()/original.h)*original.ppu/target.ppu
                        val offCanvas=listOf(original.x,original.y,target.x,target.y).any { !PortableFrameCanvas.closeToCanvas(it) }
                        val placement=axes?.placement(target.w,target.h,target.ppu,target.x,target.y)
                        // Unproven axes cannot use the old relative-offset fallback for
                        // cropped sprites whose actual anchor is out of that wire range.
                        val needsCanvas=offCanvas || exactAxes?.requiresCanvas(target.w,target.h,target.ppu,target.x,target.y)==true
                        val shape=if(needsCanvas)
                            exactAxes?.canvas(target.w,target.h,target.ppu,target.x,target.y) else null
                        if(needsCanvas && shape==null)
                            throw Incomplete("战斗帧 $key 的画布锚点无法按已核对的模型变换完整还原")
                        if(shape!=null) {
                            addedCanvasBytes+=shape.addedBytes
                            if(addedCanvasBytes>32L*1024*1024)
                                throw Incomplete("战斗动作扩展画布超过无损转换预算")
                        }
                        styling.put(key,JSONObject().put("scale",zoom).put("offset_x",(original.x-target.x)*original.w)
                            .put("offset_y",(original.y-target.y)*original.h).put("placement",shape?.placement()?:placement)
                            .apply { if(shape?.rebased==true)put(PortableFrameCanvas.MARKER,true) })
                        val canvas=shape?.pixels(pixels)?:pixels
                        save(Kind.FRAME,"$id/$key.png",ModPortraitImage.png(canvas,0,shape?.w?:target.w,shape?.h?:target.h))
                    }
                }
                if(output.isEmpty())return emptyList()
                val style=Files.createTempFile(root,"style-", ".json")
                requireCompleteFrames(frames.keys,styling,tracks)
                ModStore.writeJson(style,JSONObject().put("frame",styling).put("portableVisuals",true)
                    .apply {
                        if(tracks.length()>0)put("motionTracks",tracks)
                        if (frames.isNotEmpty()) {
                            val colors = particleColors(base,mod,id)
                            if (colors.length() > 0) put("portableParticleColors",colors)
                        }
                        if(redirected!=null && redirected.unmatched.isNotEmpty())
                            put("unmatchedActions",JSONArray(redirected.unmatched.sorted()))
                    })
                output+=SkinPack.Part(Kind.STYLE,"$id/style.json",style)
            }
        }
        return output
    }

    private fun collect(base:Source,mod:Source,id:String,route:Redirect?,tracks:JSONArray,originalPoses:MutableSet<Long>):Map<String,Frame> {
        val redirected = route?.frames.orEmpty()
        val spans=mutableMapOf<Long,MutableList<SpriteMotion.Span>>()
        route?.spans?.groupByTo(spans) { it.source }
        var spanCount=route?.spans?.size ?: 0
        val mapped=linkedMapOf<Long,MutableSet<Long>>()
        for((key,value) in redirected)mapped[key]=value.toMutableSet()
        // Some appearances use standalone sprites; an atlas label cannot prove
        // ownership. Trace the actual prefab -> Animator -> controller -> clips.
        val owned=if(redirected.isNotEmpty())emptySet() else runCatching {
            val bindings=base.bindings().values.filter{it.id==id}.distinct()
            require(bindings.size<=16)
            bindings.flatMap { base.links(base.controller(it),"m_AnimationClips") }.toSet()
        }.getOrDefault(emptySet())
        val clips=base.table.objects.filter {
            it.classId==CLIP && (owned.isEmpty() || it.pathId in owned)
        }
        if(redirected.isEmpty() && clips.size>1024)throw Incomplete("战斗动画数量超出完整转换上限")
        val animationNames=if(redirected.isNotEmpty())emptyMap() else clips.associate { it.pathId to base.name(it) }
        val scenes=if(owned.isEmpty() || mod.table.platform==13 || !SkinTimeline.hasVariants(animationNames.values))
            emptyList() else SkinTimeline.scenes(base,mod,owned)
        val aliases=SkinTimeline.redirects(scenes,animationNames)
        val retimed=(aliases.keys+aliases.values).mapTo(hashSetOf()) { animationNames.getValue(it) }
        if(redirected.isEmpty()) for (old in clips) {
            val replacementId=aliases[old.pathId] ?: old.pathId
            val updated=mod.objects[replacementId] ?: continue
            if (updated.classId!=CLIP || animationNames[replacementId]!=mod.name(updated)) continue
            val before=runCatching { base.references(old) }.getOrNull() ?: continue
            val after=runCatching { mod.references(updated) }.getOrNull() ?: continue
            if(before==after && replacementId==old.pathId)continue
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
            if(before.size!=1 || after.size!=1)
                throw Incomplete("战斗动画 ${base.name(old)} 的多精灵时序无法完整映射")
            before.zip(after).forEach { (a,b) ->
                if(a!=b && base.objects[a]?.classId==SPRITE && mod.objects[b]?.classId==SPRITE)
                    mapped.getOrPut(a){linkedSetOf()}.add(b)
            }
        }
        val projected=if(aliases.isEmpty())emptyList() else {
            val owner=base.bindings().values.distinct().single { it.id==id }
            val renderer=base.boundRenderer(owner.root,mapped.keys)
            val path=base.rendererPath(renderer) ?: throw Incomplete("时间轴无法确定角色主体")
            require(mod.rendererPath(mod.boundRenderer(owner.root,emptySet(),renderer))==path)
            val cache=mutableMapOf<Long,SkinTimeline.Curve?>()
            val valid=scenes.filter { (before,_) -> before.parts.any { it.clip in aliases } }
            require(valid.distinctBy { it.first.name }.size==valid.size)
            valid.flatMap { (_,scene) ->
                SkinTimeline.project(scene) { ref ->
                    if(ref !in cache) {
                        require(cache.size<512)
                        cache[ref]=mod.bodyCurve(ref,path)
                    }
                    cache[ref]
                }
            }.also { require(it.size<=4096) }
        }
        val atlases=mutableMapOf<Long,Map<List<Long>,Region>>()
        val byPose=linkedMapOf<String,MutableList<Frame>>()
        if(mapped.size>768)throw Incomplete("战斗帧数量超出完整转换上限")
        fun frame(old:Sprite,newId:Long):Frame {
            val replacement=required("替换战斗精灵 $newId 缺失或无法解析") { mod.sprite(newId) }
            val region=if (replacement.atlas==0L) {
                if(mod.objects[replacement.texture]?.classId!=TEXTURE)
                    throw Incomplete("替换战斗纹理 $newId 缺失")
                // A loose texture can be a sprite sheet.
                require(replacement.left >= 0 && replacement.bottom >= 0)
                Region(replacement.texture,replacement.left,replacement.bottom,replacement.w,replacement.h,0,0,0,false)
            } else {
                val page=atlases.getOrPut(replacement.atlas) {
                    required("替换战斗图集 ${replacement.atlas} 无法完整解析") { mod.regions(replacement.atlas) }
                }
                page[replacement.key] ?: throw Incomplete("替换战斗图集缺少精灵 $newId 的矩形")
            }
            return Frame(old,replacement,region)
        }
        for ((oldId,choices) in mapped) {
            val old=required("原始战斗精灵 $oldId 缺失或无法解析") { base.sprite(oldId) }
            if(!frameName.matches(old.name))throw Incomplete("原始战斗精灵 $oldId 的名称无法安全映射")
            if(old.atlas!=0L) {
                val stockAtlas=base.objects[old.atlas] ?: throw Incomplete("原始战斗图集 ${old.atlas} 缺失")
                // A typed Animator route proves ownership even when it uses a
                // shared atlas; the atlas-name prefix is only a fallback for
                // older bundles without an appearance binding.
                if(stockAtlas.classId!=ATLAS || (redirected.isEmpty() && owned.isEmpty() &&
                        !base.name(stockAtlas).startsWith("${id}_")))
                    throw Incomplete("战斗精灵 $oldId 的图集归属不明确")
            } else if((redirected.isEmpty() && owned.isEmpty()) || base.objects[old.texture]?.classId!=TEXTURE)
                throw Incomplete("战斗精灵 $oldId 的纹理归属不明确")
            for(newId in choices) {
                originalPoses+=old.ref
                byPose.getOrPut(old.name){mutableListOf()}.add(frame(old,newId))
            }
        }
        // The renderer exposes a name, not a Unity path id. The same name can
        // belong to independent sprites on different forms of one character.
        val result=linkedMapOf<String,Frame>()
        val timed=mutableMapOf<Long,String>()
        for ((pose,frames) in byPose) {
            val alternatives=frames.groupBy { it.sprite.ref }
            val needsClock=projected.isNotEmpty() && frames.any { frame ->
                spans[frame.old.ref].orEmpty().any { it.clip in retimed }
            }
            if(alternatives.size==1 && !needsClock) {
                result[pose]=frames.first()
                continue
            }
            for((target,variants) in alternatives) {
                val uses=variants.flatMap { spans[it.old.ref].orEmpty() }.filter { it.target==target }.distinct()
                if(uses.isEmpty())throw Incomplete("战斗帧 $pose 的多形态缺少唯一时间轴绑定")
                val key=if(projected.isNotEmpty() && target in timed)timed.getValue(target) else {
                    require(result.size<768)
                    val next="motion_"+result.size
                    require(next !in byPose)
                    result[next]=variants.first()
                    timed[target]=next
                    next
                }
                for(use in uses)tracks.put(JSONArray().put(pose).put(use.clip)
                    .put(use.from.toDouble()).put(use.until.toDouble()).put(key))
            }
        }
        if(projected.isNotEmpty()) {
            // Distinct author clips sometimes borrow an entire action from
            // another controller. Keep only its sprite data, on the proven
            // body renderer with explicit placement, never the controller.
            val reference=result.values.first().old
            for(rule in projected) {
                val key=timed.getOrPut(rule.sprite) {
                    require(result.size<640)
                    val next="motion_"+result.size
                    require(next !in byPose && next !in result)
                    result[next]=frame(reference,rule.sprite)
                    next
                }
                tracks.put(JSONArray().put(SkinTimeline.BODY).put(rule.timeline)
                    .put(rule.from.toDouble()).put(rule.until.toDouble()).put(key))
            }
        }
        return result
    }

    private fun Source.bodyCurve(id:Long,path:Int):SkinTimeline.Curve? {
        val clip=objects.getValue(id)
        val refs=references(clip)
        if(refs.isEmpty())return null
        val keys=tracks(clip,refs)[path]?:return null
        var lo=0f
        var hi=0f
        val raw=bytes(clip)
        val data=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        fields(clip,raw) { name,range ->
            if(name=="m_StartTime")lo=data.getFloat(range.first)
            if(name=="m_StopTime")hi=data.getFloat(range.first)
        }
        require(hi>lo && hi-lo<=3600)
        return SkinTimeline.Curve((hi-lo).toDouble(),keys)
    }
}
