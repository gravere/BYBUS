package com.example.limbuszhcn.mods

import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.nio.file.Files

internal fun SpinePose.draw(canvas:android.graphics.Canvas,paint:Paint) {
    for(cmd in draws)canvas.drawVertices(android.graphics.Canvas.VertexMode.TRIANGLES,
        cmd.xy.size,cmd.xy,0,cmd.uv,0,null,0,cmd.triangles,0,cmd.triangles.size,paint)
}

@Composable internal fun SkinPreview(store:ModStore,p:ModStore.Package,item:ModStore.Asset,modifier:Modifier,
                                     fallback:@Composable ()->Unit) {
    val loaded by produceState<Pair<SpinePose,Paint>?>(null,p.id,item.file) {
        value=withContext(Dispatchers.IO){
            runCatching {
                fun asset(ext:String)=store.assetPath(p,p.assets.single { it.kind==ModStore.Kind.SPINE &&
                    it.target==item.target.substringBeforeLast('.')+"."+ext })
                val pose=SpinePose(ModStore.readObject(asset("json")),String(Files.readAllBytes(asset("atlas")),Charsets.UTF_8))
                val bitmap=BitmapFactory.decodeFile(asset("png").toString())?:return@runCatching null
                val shader=BitmapShader(bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)
                pose to Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader=shader }
            }.getOrNull()
        }
    }
    val (pose,paint)=loaded?:return fallback()
    var now by remember(pose){mutableFloatStateOf(0f)}
    LaunchedEffect(pose) {
        val start=android.os.SystemClock.elapsedRealtime()
        while(isActive){ delay(50);now=(android.os.SystemClock.elapsedRealtime()-start)/1000f }
    }
    val box=remember(pose) {
        val rect=android.graphics.RectF(Float.MAX_VALUE,Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE)
        repeat(12){i->
            pose.seek(i*pose.duration/12)
            for(cmd in pose.draws)for(at in cmd.xy.indices step 2)rect.union(cmd.xy[at],cmd.xy[at+1])
        }
        rect
    }
    Canvas(modifier) {
        pose.seek(now)
        val scale=.94f*minOf(size.width/box.width().coerceAtLeast(1f),size.height/box.height().coerceAtLeast(1f))
        val c=drawContext.canvas.nativeCanvas
        val saved=c.save()
        try {
            c.translate(size.width/2,size.height/2)
            c.scale(scale,scale);c.translate(-box.centerX(),-box.centerY())
            pose.draw(c,paint)
        } finally { c.restoreToCount(saved) }
    }
}
