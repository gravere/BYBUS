package com.example.limbuszhcn.mods

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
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
    fun compile(dir:Path,rows:JSONArray) {
        val byId=(0 until rows.length()).map(rows::getJSONObject).filter {
            it.getString("kind") in setOf("FRAME","SPINE","STYLE")
        }.groupBy { it.getString("target").substringBefore('/') }
        var prepared=0
        for(items in byId.values) {
            if(prepared>=8)break
            val paths=items.associateBy { it.getString("kind")+"/"+it.getString("target").substringAfter('/') }
            val style=paths["STYLE/style.json"]?:continue
            fun file(row:JSONObject)=dir.resolve(row.getString("file"))
            val frames=paths.keys.filter { it.startsWith("FRAME/") }.map { it.removePrefix("FRAME/") }
            val stems=paths.keys.filter { it.startsWith("SPINE/")&&it.endsWith(".json") }.map { it.substringAfter('/').removeSuffix(".json") }
            val (name,idle)=target(stems,ModStore.readObject(file(style)).optJSONObject("spine"),frames)?:continue
            val frame=paths.getValue("FRAME/$idle")
            val image=paths["SPINE/$name.png"]?:continue
            val data=paths["SPINE/$name.json"]?:continue
            val atlas=paths["SPINE/$name.atlas"]?:continue
            val output=dir.resolve("idle-$prepared.png")
            try {
                val size=SkinPixels.size(file(frame),false)
                val pose=SpinePose(ModStore.readObject(file(data)),String(Files.readAllBytes(file(atlas)),Charsets.UTF_8))
                val cycle=(pose.duration*1000).roundToInt()
                require(cycle in 200..60000)
                draw(file(image),pose,size,output)
                val hash=ModStore.digest(output)
                frame.put("sheet",output.fileName.toString()).put("cycle",cycle).put("sheetSha",hash)
                prepared++
            } catch (_:Exception) {
                // A non-renderable clip must not take the ordinary frame out of service.
                Files.deleteIfExists(output)
            }
        }
        if(prepared>0)android.util.Log.i("BybusMods","idle-sheets=$prepared")
    }
    fun verify(dir:Path,row:JSONObject) {
        val name=row.getString("sheet")
        require(row.getString("kind")=="FRAME" && name.matches(Regex("idle-[0-7]\\.png")) &&
            row.getString("target").substringAfter('/') in setOf("idle.png","Default.png") &&
            row.getInt("cycle") in 200..60000)
        val file=dir.resolve(name)
        require(Files.isRegularFile(file,NOFOLLOW_LINKS)&&ModStore.digest(file)==row.getString("sheetSha"))
        val (w,h)=SkinPixels.size(file,false)
        require(w%SIDE==0&&h%SIDE==0&&maxOf(w,h)<=SIDE*LIMIT)
    }
    private fun draw(texture:Path,pose:SpinePose,size:Pair<Int,Int>,output:Path) {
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
        val ratio=minOf((w-4)/area.width(),(h-4)/area.height())
        val source=requireNotNull(BitmapFactory.decodeFile(texture.toString()))
        try {
            val sheet=Bitmap.createBitmap(w*SIDE,h*SIDE,Bitmap.Config.ARGB_8888)
            try {
                val canvas=Canvas(sheet)
                val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    shader=BitmapShader(source,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)
                }
                val samples=IntArray(w*h)
                var initial=0
                var moved=false
                repeat(COUNT) { i->
                    pose.seek(i*pose.duration/COUNT)
                    val x=i%SIDE*w
                    val y=i/SIDE*h
                    val saved=canvas.save()
                    canvas.clipRect(x,y,x+w,y+h)
                    canvas.translate(x+w*.5f,y+h*.5f)
                    canvas.scale(ratio,ratio)
                    canvas.translate(-area.centerX(),-area.centerY())
                    pose.draw(canvas,paint)
                    canvas.restoreToCount(saved)
                    sheet.getPixels(samples,0,w,x,y,w,h)
                    require(samples.any { (it ushr 24)>24 })
                    if(i==0)initial=samples.contentHashCode() else if(samples.contentHashCode()!=initial)moved=true
                }
                require(moved)
                Files.newOutputStream(output).buffered().use { require(sheet.compress(Bitmap.CompressFormat.PNG,100,it)) }
            } finally { sheet.recycle() }
        } finally {source.recycle()}
    }
}
