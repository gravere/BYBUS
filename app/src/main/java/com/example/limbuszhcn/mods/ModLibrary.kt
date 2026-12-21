package com.example.limbuszhcn.mods

import com.example.limbuszhcn.ui.theme.rowPress
import android.graphics.BitmapFactory
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.*
import com.example.limbuszhcn.mods.ModStore.Kind
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class ModCategory(val caption:String,val ink:Color,val light:Color,vararg val types:Kind) {
    All("全部",Color(0xff22483f),Color(0xffc3efdc)),
    Art("立绘",Color(0xff3a4a86),Color(0xffc8d7ff),Kind.PORTRAIT,Kind.OBJECT),
    Battle("战斗",Color(0xff793d35),Color(0xffffcead),Kind.FRAME,Kind.SPINE,Kind.FX,Kind.APPEARANCE),
    Texts("文本",Color(0xff665027),Color(0xffffe3a4),Kind.TEXT,Kind.LOCALE,Kind.SHARED),
    Fonts("字体",Color(0xff543c62),Color(0xfff4d9fc),Kind.FONT),
    Audio("声音",Color(0xff5b407f),Color(0xffe3cbff),Kind.VOICE,Kind.BANK,Kind.WAVE),
    Assets("资源包",Color(0xff21576b),Color(0xffbfe8ed),Kind.BUNDLE),
    Plugin("插件",Color(0xff495664),Color(0xffdbe1ee),Kind.PLUGIN);
    fun includes(p:ModStore.Package)=this==All||types.any { it in p.kinds }
}

@Composable internal fun ModCategories(packages:List<ModStore.Package>,active:ModCategory,onSelect:(ModCategory)->Unit) {
    val counts=remember(packages){ModCategory.entries.associateWith { group-> packages.count(group::includes) }}
    LazyRow(Modifier.fillMaxWidth(),contentPadding=PaddingValues(top=12.dp,bottom=4.dp),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
        items(ModCategory.entries,key={it.name}) { c->
            val selected=c==active
            val bg by animateColorAsState(if(selected)c.ink else C.Panel,label="分类色")
            val fg=if(selected)Color.White else C.Ink
            Surface(selected,onClick={onSelect(c)},shape=RoundedCornerShape(14.dp),color=bg,
                border=if(selected)null else BorderStroke(1.dp,C.Line.copy(alpha=.50f))){
                Row(Modifier.heightIn(min=44.dp).padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                    Text(c.caption,color=fg,fontWeight=FontWeight.SemiBold)
                    Text(counts.getValue(c).toString(),color=if(selected)c.light else C.Muted,style=MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/** One finite entrance per category change. Nothing keeps invalidating a scrolled or idle library. */
@Composable private fun CategoryArt(c:ModCategory,modifier:Modifier,amount:State<Float>?=null) {
    Canvas(modifier) {
        val t=amount?.value ?: 1f
        val unit=size.minDimension/100f
        val light=c.light
        translate((size.width-size.minDimension)/2f,(size.height-size.minDimension)/2f) {
            scale(unit,unit,Offset.Zero) {
                fun tile(x:Float,y:Float,w:Float,h:Float,a:Float)=drawRoundRect(light.copy(alpha=a),Offset(x,y),Size(w,h),CornerRadius(5f))
                when(c) {
                    ModCategory.All->repeat(4){i->
                        val x=if(i%2==0)17f else 54f;val y=if(i<2)17f else 54f
                        rotate((1-t)*90,Offset(x+14,y+14)){tile(x,y,29f,29f,.44f+.17f*i)}
                    }
                    ModCategory.Art->{
                        drawCircle(light,10f,Offset(66f,46f-16*t))
                        drawPath(Path().apply{moveTo(10f,79f);lineTo(49f,58f-24*t);lineTo(91f,79f);close()},light.copy(alpha=.54f))
                        drawPath(Path().apply{moveTo(31f,79f);lineTo(68f,62f-12*t);lineTo(93f,79f);close()},light)
                    }
                    ModCategory.Battle->rotate(-19f*(1-t),Offset(50f,50f)){
                        repeat(3){i->val off=i*19f;drawLine(light.copy(alpha=1f-.19f*i),Offset(16+off,80f-7*i),Offset(47+off,80f-7*i-(65-9*i)*t),8f,StrokeCap.Round)}
                    }
                    ModCategory.Texts->repeat(4){i->tile(16f,18f+19*i,(if(i==3)39f else 67f)*(.1f+.9f*((t*2-i*.27f).coerceIn(0f,1f))),8f,.95f-i*.12f)}
                    ModCategory.Fonts->{
                        val h=20f+56f*t
                        tile(16f,16f,68f,9f,1f)
                        tile(44f,18f,12f,h,.96f)
                        tile(28f,13f+h,44f,8f,.85f)
                        tile(16f,20f,6f,15f,.8f)
                        tile(78f,20f,6f,15f,.8f)
                    }
                    ModCategory.Audio->repeat(7){i->
                        val h=12f+listOf(7,29,55,32,45,16,4)[i]*t
                        tile(11f+i*12f,50f-h/2,7f,h,.93f)
                    }
                    ModCategory.Assets->repeat(3){i->val y=42f+(i-1)*18*t
                        drawPath(Path().apply{moveTo(10f,y);lineTo(50f,y-16);lineTo(90f,y);lineTo(50f,y+16);close()},light.copy(alpha=.4f+.23f*i))}
                    ModCategory.Plugin->rotate(90f*t,Offset(50f,50f)){
                        drawCircle(light,23f,Offset(50f,50f),style=Stroke(9f))
                        repeat(6){i->rotate(i*60f,Offset(50f,50f)){tile(45f,12f,10f,17f,.95f)}}
                    }
                }
            }
        }
    }
}
@Composable internal fun ModLibraryHeader(c:ModCategory,progress:State<Float>,count:Int,enabled:Int,busy:Boolean,onDisableAll:()->Unit) {
    val color by animateColorAsState(c.ink,label="资源主题")
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(21.dp))
        .background(Brush.linearGradient(listOf(color,lerp(color,c.light,.16f))))) {
        Canvas(Modifier.matchParentSize()) {
            repeat(6) { i->
                drawCircle(c.light.copy(alpha=.11f),(64+i*15).dp.toPx(),Offset(size.width-52.dp.toPx(),size.height*.15f),style=Stroke(1.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth().padding(start=17.dp,end=20.dp,top=10.dp,bottom=10.dp),verticalAlignment=Alignment.CenterVertically) {
            CategoryArt(c,Modifier.size(68.dp),progress)
            Column(Modifier.weight(1f).padding(horizontal=12.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Text(if(c==ModCategory.All)"我的模组" else c.caption,style=MaterialTheme.typography.titleLarge,color=Color.White,fontWeight=FontWeight.Bold)
                Text("共 $count 个   /   全库选用 $enabled 个",color=c.light,style=MaterialTheme.typography.bodyMedium)
            }
            if(enabled>0)TextButton(onDisableAll,enabled=!busy){Text("全部停用",color=Color.White)}
        }
    }
}

internal fun releaseModThumbnails() = modThumbnails.evictAll()

private val modThumbnails = object : android.util.LruCache<String, ImageBitmap>(4 * 1024 * 1024) {
    override fun sizeOf(key:String,value:ImageBitmap) = value.asAndroidBitmap().allocationByteCount
}

@Composable private fun Artwork(store:ModStore,p:ModStore.Package,a:ModStore.Asset,modifier:Modifier,fit:Boolean=false,placement:SkinPlacement?=null) {
    val cached=remember(a.sha256,fit){if(fit)null else modThumbnails.get(a.sha256)}
    val img=if(cached!=null)cached else key(a.sha256,fit) {
        produceState<ImageBitmap?>(null){
            value=withContext(Dispatchers.IO) {
                runCatching {
                    val file=store.assetPath(p,a).toString()
                    val o=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                    BitmapFactory.decodeFile(file,o)
                    while(maxOf(o.outWidth,o.outHeight)/o.inSampleSize.coerceAtLeast(1)>(if(fit)1200 else 224))
                        o.inSampleSize=o.inSampleSize.coerceAtLeast(1)*2
                    o.inJustDecodeBounds=false
                    BitmapFactory.decodeFile(file,o)?.also { it.prepareToDraw() }?.asImageBitmap()?.also {
                        if(!fit)modThumbnails.put(a.sha256,it)
                    }
                }.getOrNull()
            }
        }.value
    }
    Box(modifier,contentAlignment=Alignment.Center) {
        img?.let {
            val box=Modifier.fillMaxSize()
            val image=if(placement!=null && (placement.width<0 || placement.height<0))box.graphicsLayer {
                scaleX=if(placement.width<0)-1f else 1f
                scaleY=if(placement.height<0)-1f else 1f
            } else box
            Image(it,a.target,image,contentScale=if(fit)ContentScale.Fit else ContentScale.Crop)
        }
    }
}

@Composable private fun Samples(store:ModStore,p:ModStore.Package,room:ListeningRoom,category:ModCategory) {
    val groups=remember(p.id){p.assets.filter {
        it.kind in setOf(Kind.PORTRAIT,Kind.FRAME,Kind.VOICE,Kind.WAVE) ||
            (it.kind==Kind.SPINE||it.kind==Kind.FX)&&it.target.endsWith(".png",true)
    }.groupBy { it.kind }}
    if(groups.isEmpty())return
    var type by remember(p.id,category){mutableStateOf(groups.keys.firstOrNull { it in category.types }?:groups.keys.first())}
    var idx by remember(p.id,type){mutableIntStateOf(0)}
    val items=groups.getValue(type)
    val item=items[idx]
    LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
        items(groups.keys.toList()){g->
            FilterChip(selected=g==type,onClick={room.stop();type=g},label={Text(when(g){Kind.SPINE->"待机动画";else->g.label}+" "+groups.getValue(g).size)})
        }
    }
    if(type !in setOf(Kind.VOICE,Kind.WAVE)) {
        // Load once per unit, outside the changing pose key. Never show an
        // unmirrored first frame and then flip it when the metadata arrives.
        val placements=if(type==Kind.FRAME && Kind.STYLE in p.kinds) {
            val unit=item.target.substringBefore('/')
            key(p.id,unit) {
                produceState<Map<String,SkinPlacement>?>(null) {
                    value=withContext(Dispatchers.IO) {
                        runCatching { SkinPlacement.preview(store,p,unit) }.getOrDefault(emptyMap())
                    }
                }.value
            }
        } else emptyMap()
        key(item.file) {
            val panel=Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(Color(0xff1d2b33),Color(0xff3d4e50))))
            if(type==Kind.SPINE)SkinPreview(store,p,item,panel){Artwork(store,p,item,panel,true)}
            else if(placements==null)Box(panel)
            else Artwork(store,p,item,panel,true,placements[item.target])
        }
    }
    val scope=rememberCoroutineScope()
    val path=store.packages.resolve(p.id).resolve(item.file)
    Row(verticalAlignment=Alignment.CenterVertically) {
        IconButton({room.stop();idx=(idx+items.size-1)%items.size}){ LauncherGlyph(Glyph.Chevron,C.Ink,Modifier.size(19.dp).graphicsLayer{rotationZ=180f},"上一项") }
        Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
            Text(item.target.substringAfterLast('/'),maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleSmall)
            Text("${idx+1} / ${items.size}",style=MaterialTheme.typography.labelMedium,color=C.Muted)
        }
        if(type==Kind.VOICE||type==Kind.WAVE)IconButton(onClick={
            scope.launch {
                val checked=withContext(Dispatchers.IO){runCatching {store.assetPath(p,item)}.getOrNull()}
                if(checked!=null&&item==items[idx])room.play(checked)
            }
        }){ LauncherGlyph(if(room.playing==path)Glyph.Stop else Glyph.Play,C.Accent,Modifier.size(20.dp),"试听语音") }
        IconButton({room.stop();idx=(idx+1)%items.size}){ LauncherGlyph(Glyph.Chevron,C.Ink,Modifier.size(19.dp),"下一项") }
    }
}

// Compact list switches only reflect committed state. Keep the entire 48 dp touch
// target and switch semantics without a drag/animation state machine per cell.
@Composable private fun ModCardSwitch(item:ModStore.Package,enabled:Boolean,onChange:(Boolean)->Unit) {
    val on=item.enabled
    val ink=if(on)C.Accent else C.Muted
    val track=if(on)ink else C.AccentSoft
    val thumb=if(on)C.Panel else ink
    Canvas(Modifier.size(52.dp,48.dp).semantics { contentDescription=item.name }
        .toggleable(value=on,enabled=enabled,role=Role.Switch,onValueChange=onChange)) {
        val h=32.dp.toPx()
        val top=Offset(0f,(size.height-h)/2)
        val radius=CornerRadius(h/2)
        val fade=if(enabled)1f else .42f
        drawRoundRect(track,top,Size(size.width,h),radius,alpha=fade)
        if(!on)drawRoundRect(ink,top,Size(size.width,h),radius,alpha=fade,style=Stroke(1.5.dp.toPx()))
        drawCircle(thumb,(if(on)12 else 8).dp.toPx(),Offset(if(on)size.width-h/2 else h/2,center.y),alpha=fade)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun ModCard(p:ModStore.Package,index:Int,lastIndex:Int,busy:Boolean,expanded:Boolean,
    category:ModCategory,store:ModStore,room:ListeningRoom,onExpand:()->Unit,onShare:(Boolean)->Unit,
    onFontRoles:(Int)->Unit,onSwitch:(Boolean)->Unit,onMove:(Int)->Unit,onExport:()->Unit,onRemove:()->Unit) {
    val group=if(category!=ModCategory.All)category else ModCategory.entries.drop(1).firstOrNull{it.includes(p)}?:ModCategory.All
    val plugin=Kind.PLUGIN in p.kinds
    val libraryOnly=plugin && p.kinds.size==1
    val cover=p.cover
    val stroke=if(p.enabled)C.Accent else C.Line.copy(alpha=.46f)
    Surface(shape=RoundedCornerShape(20.dp),color=C.Panel,border=BorderStroke(1.dp,stroke)) {
        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().rowPress(onClick=onExpand),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                val tile=Modifier.size(56.dp).clip(RoundedCornerShape(15.dp)).background(group.ink)
                if(cover!=null)Artwork(store,p,cover,tile)
                else CategoryArt(group,tile.padding(5.dp))
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(p.name,style=MaterialTheme.typography.titleMedium,maxLines=if(expanded)6 else 2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.SemiBold)
                    Text(when {
                        p.font!=null -> p.format+"  ·  "+when(p.fontRoles) {
                            GameFonts.BOTH -> "标题和正文"
                            GameFonts.TITLE -> "仅标题"
                            GameFonts.BODY -> "仅正文"
                            else -> "尚未使用"
                        }
                        libraryOnly -> "桌面插件 · 仅收藏"
                        plugin -> "含桌面插件 · 无法完整启用"
                        p.missingRanges>0 -> "缺少 ${p.missingRanges} 张动作图 · 请重导原包"
                        else -> "${p.format}  ·  ${p.assets.size} 项资源"
                    },style=MaterialTheme.typography.bodyMedium,color=C.Muted,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                ModCardSwitch(p,!busy && (!plugin || p.enabled),onSwitch)
            }
            Row(Modifier.fillMaxWidth().rowPress(onClick=onExpand),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                if(p.enabled && !plugin)LauncherGlyph(Glyph.Check,C.Accent,Modifier.size(17.dp),"已选用")
                Text(ModCategory.entries.drop(1).filter{it.includes(p)}.joinToString("  ·  "){it.caption},
                    Modifier.weight(1f),color=if(p.enabled)C.Accent else C.Muted,style=MaterialTheme.typography.labelLarge)
                Box(Modifier.heightIn(min=48.dp).widthIn(min=58.dp).clip(RoundedCornerShape(16.dp))
                    .padding(horizontal=8.dp),contentAlignment=Alignment.Center) {
                    Text(if(expanded)"收起" else "查看与管理",style=MaterialTheme.typography.labelLarge,color=C.Accent)
                }
            }
            if(!plugin && (expanded || p.enabled)) p.portraitHint?.let { hint ->
                Text(hint, style=MaterialTheme.typography.bodyMedium, color=C.Muted)
            }
            if(expanded) {
                Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider(color=C.Line)
                    if(p.font!=null) FontSample(p,store,busy,onFontRoles)
                    else {
                        Samples(store,p,room,group)
                        Text(p.summary,style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                    }
                    if(Kind.SHARED in p.kinds)Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("允许覆盖其他人格共用词条",Modifier.weight(1f))
                        Switch(checked=p.shared,onCheckedChange=onShare,enabled=!busy)
                    }
                    if(p.kinds.any {it in SkinPack.kinds}) {
                        Text("按原版动作和事件名匹配。待机动画需要对应的战斗帧。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                    } else if(p.font==null) {
                        p.assets.take(6).forEach { Text(it.target,style=MaterialTheme.typography.bodyMedium,color=C.Muted,maxLines=2,overflow=TextOverflow.Ellipsis) }
                    }
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        if(p.font==null) OutlinedButton({onMove(-1)},enabled=!busy&&index>0){Text("上移")}
                        if(p.font==null) OutlinedButton({onMove(1)},enabled=!busy&&index<lastIndex){Text("下移")}
                        TextButton(onExport,enabled=!busy){Text("导出")}
                        TextButton({room.stop();onRemove()},enabled=!busy,colors=ButtonDefaults.textButtonColors(contentColor=C.Error)){Text("删除")}
                    }
                }
            }
        }
    }
}
