package com.example.limbuszhcn.mods

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import org.json.JSONArray
import org.json.JSONObject
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlin.math.roundToInt

/** Render a local idle loop once during activation. Gameplay, timing and the stock
 * skeleton remain owned by the game. Only an exact, unambiguous idle sprite can use it. */
internal object SkinIdle {
    private const val SIDE=4
    private const val COUNT=SIDE*SIDE
    private const val LIMIT=320

    fun target(stems:List<String>,declared:JSONObject?,frames:List<String>):Pair<String,String>? {
        val selected=if(declared!=null && declared.length()>0)
            stems.filter { declared.optString(it)=="sd" }.singleOrNull()
        else stems.singleOrNull()?.takeIf { it.endsWith("_idle") }
        val frame=frames.singleOrNull { it=="idle.png" || it=="Default.png" }
        return if(selected==null || frame==null)null else selected to frame
    }
    data class Layer(val frame:String, val skin:String?=null, val bodyPage:String?=null)
    private val bodyFrame=Regex("idle_f1_l[1-9]_b[.]png")
    private val accessory=Regex("idle_f1_l[1-9]_p[2-9][.]png")

    // Do not guess at alternate forms or consume an illustration skeleton.
    fun layers(name:String, declared:String?, frames:List<String>, style:JSONObject, doc:JSONObject):List<Layer> {
        if(declared!=null && declared!="sd")return emptyList()
        val skins=doc.optJSONArray("skins")
        if("idle.png" in frames && "idle_b.png" in frames && "Default.png" !in frames && skins!=null) {
            val ids=(0 until skins.length()).mapNotNull { i ->
                val row=skins.optJSONObject(i)?:return@mapNotNull null
                if((row.optJSONObject("attachments")?.length()?:0)>0)row.optString("name") else null
            }
            if(ids.sorted()==listOf("1","2"))return listOf(Layer("idle.png","1"),Layer("idle_b.png","2"))
        }
        if(declared==null && !name.endsWith("_idle"))return emptyList()
        val simple=frames.filter { it=="idle.png" || it=="Default.png" }
        if(simple.isNotEmpty())return target(listOf(name),declared?.let { JSONObject().put(name,it) },frames)
            ?.let { listOf(Layer(it.second)) }.orEmpty()
        // A separate accessory layer stays on its own sprite. Only animate the declared body.
        val body=frames.singleOrNull(bodyFrame::matches)?:return emptyList()
        if(declared!="sd" || frames.none(accessory::matches) ||
            style.optJSONObject("frame")?.has(body.removeSuffix(".png"))!=true)return emptyList()
        return listOf(Layer(body,bodyPage="$name.png"))
    }
    // Spine skin numbers are local to the atlas. They do not specify which of
    // idle and idle_b they replace. Reorder only for two distinct, reciprocal
    // matches against the visible artwork (transparent padding excluded).
    internal fun reversedForms(a:Float,b:Float,first:Float,second:Float):Boolean {
        fun close(x:Float,y:Float)=x.isFinite()&&y.isFinite()&&x>0 && y>0 && x/y in .88f..1.14f
        return close(a,second)&&close(b,first)&&!close(a,first)&&!close(b,second)
    }
    private fun pairForms(layers:List<Layer>,paths:Map<String,JSONObject>,doc:JSONObject,layout:String):List<Layer> {
        if(layers.size!=2 || layers.any { it.skin==null })return layers
        fun ink(frame:String):Float {
            val row=paths.getValue("FRAME/$frame")
            val box=row.getJSONArray("ink")
            return ((box.getDouble(2)-box.getDouble(0))*row.getInt("sourceW") /
                ((box.getDouble(3)-box.getDouble(1))*row.getInt("sourceH"))).toFloat()
        }
        fun region(layer:Layer):Float {
            val uv=SpinePose(doc,layout,layer.skin,null).draws.single().uv
            var x0=Float.POSITIVE_INFINITY;var x1=Float.NEGATIVE_INFINITY
            var y0=x0;var y1=x1
            for(i in uv.indices step 2) {
                x0=minOf(x0,uv[i]);x1=maxOf(x1,uv[i])
                y0=minOf(y0,uv[i+1]);y1=maxOf(y1,uv[i+1])
            }
            return (x1-x0)/(y1-y0)
        }
        val (a,b)=layers
        val reversed=try { reversedForms(ink(a.frame),ink(b.frame),region(a),region(b)) }
            catch(_:Exception){false}
        return if(reversed)listOf(a.copy(skin=b.skin),b.copy(skin=a.skin)) else layers
    }
    fun compile(dir:Path,rows:JSONArray) {
        val byId=(0 until rows.length()).map(rows::getJSONObject).filter {
            it.getString("kind") in setOf("FRAME","SPINE","STYLE")
        }.groupBy { it.getString("target").substringBefore('/') }
        var prepared=0
        for(items in byId.values) {
            val paths=items.associateBy { it.getString("kind")+"/"+it.getString("target").substringAfter('/') }
            val style=paths["STYLE/style.json"]?:continue
            fun file(row:JSONObject)=dir.resolve(row.getString("file"))
            val frames=paths.keys.filter { it.startsWith("FRAME/") }.map { it.removePrefix("FRAME/") }
            val stems=paths.keys.filter { it.startsWith("SPINE/")&&it.endsWith(".json") }.map { it.substringAfter('/').removeSuffix(".json") }
            val spec=ModStore.readObject(file(style))
            val frameSpec=spec.optJSONObject("frame")
            val exact=spec.optBoolean("portableVisuals") && frameSpec?.keys()?.asSequence()?.any {
                frameSpec.optJSONObject(it)?.optBoolean(PortableFrameCanvas.MARKER)==true
            }==true
            if(prepared>=8 && !exact)continue
            val declared=spec.optJSONObject("spine")?.takeIf { it.length()>0 }
            val name=if(declared==null)stems.singleOrNull() else stems.singleOrNull { declared.optString(it)=="sd" }
            if(name==null)continue
            val data=paths["SPINE/$name.json"]?:continue
            val atlas=paths["SPINE/$name.atlas"]?:continue
            val doc=ModStore.readObject(file(data))
            val targets=layers(name,declared?.optString(name),frames,spec,doc)
            val unsupported=targets.firstOrNull { layer ->
                exact && frameSpec?.optJSONObject(layer.frame.removeSuffix(".png"))
                    ?.optBoolean(PortableFrameCanvas.MARKER)==true
            }
            if(unsupported!=null)
                throw PortableSkin.Incomplete("待机动作 "+unsupported.frame+" 同时使用了扩展画布和骨骼动画，当前不能完整合成")
            if(targets.isEmpty() || prepared+targets.size>8)continue
            val layout=String(Files.readAllBytes(file(atlas)),Charsets.UTF_8)
            for(layer in pairForms(targets,paths,doc,layout)) {
                val frame=paths.getValue("FRAME/"+layer.frame)
                val output=dir.resolve("idle-$prepared.png")
                try {
                    val size=SkinPixels.size(file(frame),false)
                    val pose=SpinePose(doc,layout,layer.skin,layer.bodyPage)
                    val cycle=(pose.duration*1000).roundToInt()
                    require(cycle in 200..60000)
                    SpineTextures(pose) { page ->
                        file(paths.getValue("SPINE/"+page.ifEmpty { "$name.png" }))
                    }.use { draw(it,pose,size,frame.optJSONArray("ink"),output) }
                    val hash=ModStore.digest(output)
                    frame.put("sheet",output.fileName.toString()).put("cycle",cycle).put("sheetSha",hash)
                    prepared++
                } catch (_:Exception) {
                    // Fall back to the original frame if this clip cannot be rendered.
                    Files.deleteIfExists(output)
                }
            }
        }
        if(prepared>0)android.util.Log.i("BybusMods","idle-sheets=$prepared")
    }
    fun verify(dir:Path,row:JSONObject) {
        val name=row.getString("sheet")
        require(row.getString("kind")=="FRAME" && name.matches(Regex("idle-[0-7]\\.png")) &&
            row.getString("target").substringAfter('/').let { it in setOf("idle.png","Default.png","idle_b.png") || bodyFrame.matches(it) } &&
            row.getInt("cycle") in 200..60000)
        val file=dir.resolve(name)
        require(Files.isRegularFile(file,NOFOLLOW_LINKS)&&ModStore.digest(file)==row.getString("sheetSha"))
        val (w,h)=SkinPixels.size(file,false)
        require(w%SIDE==0&&h%SIDE==0&&maxOf(w,h)<=SIDE*LIMIT)
    }
    private fun draw(textures:SpineTextures,pose:SpinePose,size:Pair<Int,Int>,ink:JSONArray?,output:Path) {
        val scale=LIMIT.toFloat()/maxOf(size.first,size.second)
        val w=(size.first*scale).roundToInt()
        val h=(size.second*scale).roundToInt()
        require(w>=32&&h>=32)
        val area=RectF(Float.MAX_VALUE,Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE)
        repeat(COUNT) { i->
            pose.seek(i*pose.duration/COUNT)
            for(cmd in pose.draws)for(j in cmd.xy.indices step 2)area.union(cmd.xy[j],cmd.xy[j+1])
        }
        require(area.width().isFinite()&&area.height().isFinite()&&area.width()>1&&area.height()>1)
        // The SD sprite and its animated variant share a pivot. Preserve the
        // reference's padding and foot line instead of filling a second canvas.
        val target=if(ink!=null) RectF(ink.getDouble(0).toFloat()*w,ink.getDouble(1).toFloat()*h,
            ink.getDouble(2).toFloat()*w,ink.getDouble(3).toFloat()*h) else RectF(2f,2f,w-2f,h-2f)
        require(target.width()>0 && target.height()>0)
        val ratio=minOf(target.width()/area.width(),target.height()/area.height())
        val sheet=Bitmap.createBitmap(w*SIDE,h*SIDE,Bitmap.Config.ARGB_8888)
        try {
            val canvas=Canvas(sheet)
            val samples=IntArray(w*h)
            var initial=0
            var moved=false
            repeat(COUNT) { i->
                pose.seek(i*pose.duration/COUNT)
                val x=i%SIDE*w
                val y=i/SIDE*h
                val saved=canvas.save()
                canvas.clipRect(x,y,x+w,y+h)
                canvas.translate(x+target.centerX(),y+target.bottom)
                canvas.scale(ratio,ratio)
                canvas.translate(-area.centerX(),-area.bottom)
                textures.draw(pose,canvas)
                canvas.restoreToCount(saved)
                sheet.getPixels(samples,0,w,x,y,w,h)
                require(samples.any { (it ushr 24)>24 })
                if(i==0)initial=samples.contentHashCode() else if(samples.contentHashCode()!=initial)moved=true
            }
            require(moved)
            Files.newOutputStream(output).buffered().use { require(sheet.compress(Bitmap.CompressFormat.PNG,100,it)) }
        } finally { sheet.recycle() }
    }
}
