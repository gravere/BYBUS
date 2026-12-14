package com.example.limbuszhcn.automation

import android.graphics.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One drawing node per non-interactive strip. The full portrait editor retains its individual controls. */
@Composable internal fun CompactRoster(ids:List<Int>,modifier:Modifier) {
    val context=LocalContext.current.applicationContext
    val inventory=LocalTeamPortraits.current
    val art=remember(ids) { ids.map { mutableStateOf(TeamArtwork.thumbnail(it)) } }
    val needsLoad=remember(art){art.any { it.value==null }}
    if(needsLoad)LaunchedEffect(art) {
        ids.forEachIndexed { i,id ->
            if(art[i].value==null) launch {
                art[i].value=TeamArtwork.thumbnail(id) ?: withContext(Dispatchers.IO){TeamArtwork.loadThumbnail(context,id)}
            }
        }
    }
    val description=remember(ids,inventory) {
        ids.joinToString("，") { id ->
            val info=inventory.training[id]
            when {
                inventory.owned?.contains(id)==false -> "人格 $id 未拥有"
                info!=null -> "人格 $id 同步 ${info.stage} 等级 ${info.level}"
                else -> "人格 $id"
            }
        }
    }
    val tile=C.AccentSoft.toArgb()
    val mark=C.Accent.toArgb()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width=((maxWidth-6.dp*5)/6).coerceIn(42.dp,88.dp)
        val total=width*ids.size + 6.dp*(ids.size-1)
        val scroll=if(total>maxWidth) Modifier.horizontalScroll(rememberScrollState()) else Modifier
        Spacer(scroll.width(total).height(width*1.12f).semantics { contentDescription=description }.drawWithCache {
            val w=width.toPx()
            val h=size.height
            val gap=6.dp.toPx()
            val pad=minOf(gap,w*.09f)
            val bounds=RectF(0f,0f,w,h)
            val radius=14.dp.toPx()
            val clip=Path().apply { addRoundRect(bounds,radius,radius,Path.Direction.CW) }
            val photo=Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            val grey=Paint(photo).apply {
                colorFilter=ColorMatrixColorFilter(ColorMatrix().apply{setSaturation(0f)})
                alpha=115
            }
            val fill=Paint(Paint.ANTI_ALIAS_FLAG)
            val shade=Paint().apply {
                shader=LinearGradient(0f,0f,0f,h,intArrayOf(0xb5241d10.toInt(),0,0,0xdd151b17.toInt()),
                    floatArrayOf(0f,.34f,.54f,1f),Shader.TileMode.CLAMP)
            }
            val label=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface=Typeface.DEFAULT_BOLD
                textSize=minOf((if(width<70.dp)10.sp else 12.sp).toPx(),w*.216f)
                setShadowLayer(2f,0f,1f,Color.BLACK)
            }
            val levels=ids.map { id -> inventory.training[id]?.let { it.stage to "LV. ${it.level}" } }
            val unavailable=ids.map { inventory.owned?.contains(it)==false }
            val dest=RectF()
            onDrawBehind {
                val canvas=drawContext.canvas.nativeCanvas
                ids.forEachIndexed { i,_ ->
                    val left=i*(w+gap)
                    if(canvas.quickReject(left,0f,left+w,h,Canvas.EdgeType.AA))return@forEachIndexed
                    val saved=canvas.save()
                    canvas.translate(left,0f)
                    canvas.clipPath(clip)
                    val missing=unavailable[i]
                    val image=art[i].value
                    if(image==null || missing) {
                        fill.color=tile
                        canvas.drawRect(bounds,fill)
                    }
                    if(image!=null) {
                        val scale=maxOf(w/image.width,h/image.height)
                        val x=(w-image.width*scale)/2
                        dest.set(x,0f,w-x,image.height*scale)
                        canvas.drawBitmap(image,null,dest,if(missing)grey else photo)
                    } else {
                        fill.color=mark
                        canvas.drawCircle(w*.5f,h*.4f,w*.105f,fill)
                        canvas.drawRoundRect(w*.3f,h*.53f,w*.7f,h*.68f,pad,pad,fill)
                    }
                    if(missing || levels[i]!=null)canvas.drawRect(bounds,shade)
                    if(missing) {
                        label.color=Color.WHITE
                        label.textAlign=Paint.Align.CENTER
                        canvas.drawText("未拥有",w/2,h-pad,label)
                    } else levels[i]?.let { (stage,level) ->
                        label.color=0xffffde84.toInt()
                        label.textAlign=Paint.Align.LEFT
                        canvas.drawText(stage,pad,pad-label.ascent(),label)
                        label.color=0xffffe8b2.toInt()
                        label.textAlign=Paint.Align.RIGHT
                        canvas.drawText(level,w-pad,h-pad,label)
                    }
                    canvas.restoreToCount(saved)
                }
            }
        })
    }
}
