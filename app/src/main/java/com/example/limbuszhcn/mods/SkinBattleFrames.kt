package com.example.limbuszhcn.mods

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Prepare only battle sprites, never rewrite a user's source image. The game
 * reads the same immutable, bottom-up RGBA file for each occurrence of a pose. */
internal object SkinBattleFrames {
    const val VERSION = 10
    // Only planted, whole-body poses have a meaningful ground line. In particular,
    // never align a weapon layer, jumping attack or trail to its lowest ink pixel.
    fun grounded(name:String) = name in setOf("idle.png","Default.png","gud.png","miss.png",
        "dmg.png","Guard.png","Evade.png","Damaged.png")
    private const val EDGE = 512
    private const val PIXELS = 24 * 1024 * 1024
    private val cachedFile = Regex("[.]visual-[0-9]{1,5}(-loop)?[.]rgba")
    data class Box(val left:Float, val top:Float, val right:Float, val bottom:Float)
    data class Pixels(val w:Int, val h:Int, val data:ByteArray)

    // Return the actual ink in image coordinates, not the mostly empty PNG canvas.
    fun box(p:Pixels):Box? {
        var x0=p.w; var y0=p.h; var x1=0; var y1=0
        for (y in 0 until p.h) for (x in 0 until p.w) {
            if ((p.data[((p.h-1-y)*p.w+x)*4+3].toInt() and 255) < 24) continue
            x0=minOf(x0,x); x1=maxOf(x1,x+1)
            y0=minOf(y0,y); y1=maxOf(y1,y+1)
        }
        if (x1<=x0 || y1<=y0) return null
        return Box(x0.toFloat()/p.w,y0.toFloat()/p.h,x1.toFloat()/p.w,y1.toFloat()/p.h)
    }

    private fun decode(path:Path, limit:Int):Pixels {
        val (sw,sh)=SkinPixels.size(path,false)
        val scale=minOf(1.0,limit.toDouble()/maxOf(sw,sh))
        val w=(sw*scale).roundToInt().coerceAtLeast(1)
        val h=(sh*scale).roundToInt().coerceAtLeast(1)
        // Use the platform decoder on Android. The headless compiler also supports
        // preparing a generation without android.graphics.
        if (android.os.Build.VERSION.SDK_INT==0) {
            val src=SkinPixels.rgba(path,false)
            if (w==sw && h==sh) return Pixels(w,h,src)
            val out=ByteArray(w*h*4)
            for(y in 0 until h) for(x in 0 until w) {
                val from=(((2*y+1)*sh/(2*h))*sw+(2*x+1)*sw/(2*w))*4
                System.arraycopy(src,from,out,(y*w+x)*4,4)
            }
            return Pixels(w,h,out)
        }
        val options=BitmapFactory.Options().apply {
            inScaled=false
            inPreferredConfig=Bitmap.Config.ARGB_8888
            inSampleSize=Integer.highestOneBit(minOf(sw/w,sh/h).coerceAtLeast(1))
        }
        val bitmap=requireNotNull(BitmapFactory.decodeFile(path.toString(),options)) { "无法读取动作图片" }
        try {
            val image=Bitmap.createScaledBitmap(bitmap,w,h,true)
            try {
                val row=IntArray(w)
                val out=ByteArray(w*h*4)
                for(y in 0 until h) {
                    image.getPixels(row,0,w,0,h-1-y,w,1)
                    var at=y*w*4
                    for(c in row) {
                        out[at++]=(c ushr 16).toByte()
                        out[at++]=(c ushr 8).toByte()
                        out[at++]=c.toByte()
                        out[at++]=(c ushr 24).toByte()
                    }
                }
                return Pixels(w,h,out)
            } finally { if(image!==bitmap) image.recycle() }
        } finally { bitmap.recycle() }
    }

    // Some authors paint the same standing pose on a larger canvas for
    // anticipation. Match its alpha silhouette to this unit's own idle art.
    // Compare normalized ink, not canvas dimensions or raw filename alone.
    // Keep whole-body action gutters separate from explicitly grounded
    // poses. Only the live sprite can tell us if its pivot is at foot level.
    private val wholeAction=Regex("""(?:move|Move|skill[0-9]+_[0-9]+(?:[,~][0-9]+)*)[.]png""")
    private val opener=Regex("""skill[0-9]+_[01][.]png""")
    private fun silhouette(p:Pixels,r:Box):BooleanArray=BooleanArray(48*48) { i ->
        val x=((r.left+(i%48+.5f)*(r.right-r.left)/48)*p.w).toInt().coerceIn(0,p.w-1)
        val y=((r.top+(i/48+.5f)*(r.bottom-r.top)/48)*p.h).toInt().coerceIn(0,p.h-1)
        p.data[((p.h-1-y)*p.w+x)*4+3].toInt()<0
    }
    private fun sameStance(a:BooleanArray,b:BooleanArray):Boolean {
        var common=0
        var union=0
        for(i in a.indices) {
            if(a[i]||b[i])union++
            if(a[i]&&b[i])common++
        }
        return union in 128..2100 && common*10>=7*union
    }

    fun compile(dir:Path,rows:JSONArray) {
        val frames=(0 until rows.length()).map(rows::getJSONObject).filter { it.getString("kind")=="FRAME" }
        if (frames.isEmpty()) return
        val limit=minOf(EDGE,sqrt(PIXELS.toDouble()/frames.size).toInt())
        if (limit<128) return // Very large collections can still use the original on-demand path.
        val styles=(0 until rows.length()).map(rows::getJSONObject).filter{it.getString("kind")=="STYLE"}
            .associate { row -> row.getString("target").substringBefore('/') to ModStore.readObject(dir.resolve(row.getString("file"))) }
        val stances=mutableMapOf<String,BooleanArray>()
        fun idle(row:JSONObject)=row.getString("target").substringAfter('/') in setOf("idle.png","Default.png")
        for ((i,row) in frames.withIndex().sortedByDescending { idle(it.value) }) {
            val file=dir.resolve(row.getString("file"))
            val (sw,sh)=SkinPixels.size(file,false)
            row.put("sourceW",sw).put("sourceH",sh)
            val target=row.getString("target")
            val style=styles[target.substringBefore('/')]
            val frame=style?.optJSONObject("frame")?.optJSONObject(target.substringAfter('/').removeSuffix(".png"))
            if(style?.optBoolean("portableVisuals")==true && frame?.optBoolean(PortableFrameCanvas.MARKER)==true) {
                require(sw in 1..2048 && sh in 1..2048 && SkinPlacement.read(frame)!=null)
                continue // keep the exact crop grid; the bounded on-demand raw path decodes this PNG
            }
            val p=decode(file,limit)
            save(dir,row,"render",".visual-$i.rgba",p)
            val name=row.getString("target").substringAfter('/')
            val unit=target.substringBefore('/')
            val body=unit in stances && style?.optBoolean("portableVisuals")!=true
            val compare=body && opener.matches(name)
            val action=body && frame!=null && wholeAction.matches(name)
            if (grounded(name) || name.startsWith("idle") || compare || action) box(p)?.let {
                if(idle(row))stances[unit]=silhouette(p,it)
                if(compare && sameStance(stances.getValue(unit),silhouette(p,it))) {
                    row.put("standingOpener",true)
                } else if(action) {
                    row.put("actionGutter",true)
                }
                row.put("ink",JSONArray(listOf(it.left,it.top,it.right,it.bottom)))
            }
        }
    }

    fun compileLoops(dir:Path,rows:JSONArray) {
        for(i in 0 until rows.length()) {
            val row=rows.getJSONObject(i)
            if (row.has("sheet")) save(dir,row,"loopRender",".visual-$i-loop.rgba",
                decode(dir.resolve(row.getString("sheet")),1280))
        }
    }

    private fun save(dir:Path,row:JSONObject,key:String,name:String,p:Pixels) {
        val file=dir.resolve(name)
        Files.write(file,p.data)
        row.put(key,JSONObject().put("file",name).put("w",p.w).put("h",p.h).put("sha",ModStore.digest(file)))
    }

    fun verify(dir:Path,row:JSONObject) {
        for (key in listOf("render","loopRender")) {
            if (!row.has(key)) continue
            val data=row.getJSONObject(key)
            val file=data.getString("file")
            val w=data.getInt("w"); val h=data.getInt("h")
            val loop=key=="loopRender"
            val max=if(loop)1280 else EDGE
            require(row.getString("kind")=="FRAME" && cachedFile.matches(file) && file.endsWith("-loop.rgba")==loop)
            require(w in 1..max && h in 1..max && (!loop || row.has("sheet") && w%4==0 && h%4==0))
            val path=dir.resolve(file)
            require(Files.isRegularFile(path,NOFOLLOW_LINKS) && Files.size(path)==w*h*4L && ModStore.digest(path)==data.getString("sha"))
        }
    }
}
