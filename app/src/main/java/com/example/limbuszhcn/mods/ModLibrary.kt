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
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.rememberTextMeasurer
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collect
import androidx.compose.ui.semantics.stateDescription
import com.example.limbuszhcn.ui.theme.CraftEase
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
    val density=LocalDensity.current
    val measure=rememberTextMeasurer()
    val label=MaterialTheme.typography.labelLarge.copy(fontWeight=FontWeight.SemiBold)
    val number=MaterialTheme.typography.labelLarge
    // Keep a whole label in every slot. A CJK glyph's advance can be slightly
    // wider than its rounded intrinsic width on fractional-density screens.
    val widths=remember(counts,measure,label,number,density){
        ModCategory.entries.associateWith { c->
            val title=measure.measure(c.caption,label,softWrap=false).size.width+2
            val count=measure.measure(counts.getValue(c).toString(),number,softWrap=false).size.width+2
            title to count
        }
    }
    val required=widths.values.maxOf{(title,count)->title+count}+with(density){30.dp.roundToPx()}
    val scroll=rememberScrollState()
    val scope=rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical=6.dp).guideTarget("Mod 分类")) {
        val capacity=constraints.maxWidth.coerceAtLeast(1)
        val size=ModCategory.entries.size
        val more=if(capacity<size*required)with(density){48.dp.roundToPx()}else 0
        val slots=((capacity-more)/required.coerceAtLeast(1)).coerceIn(1,size)
        val step=((capacity-more)/slots).coerceAtLeast(1)
        val last=(size-slots)*step
        fun snapped()=(scroll.value.toFloat()/step).roundToInt().coerceIn(0,size-slots)*step
        LaunchedEffect(active,step,slots) {
            withFrameNanos{}
            val first=snapped()/step
            val index=active.ordinal
            val start=when {
                index<first->index
                index>=first+slots->index-slots+1
                else->first
            }
            if(start*step!=scroll.value)scroll.animateScrollTo(start*step,tween(165,easing=CraftEase))
        }
        LaunchedEffect(scroll,step,slots) {
            snapshotFlow {scroll.isScrollInProgress}.collect {moving->
                if(!moving && scroll.maxValue!=Int.MAX_VALUE && snapped()!=scroll.value)
                    scroll.animateScrollTo(snapped().coerceAtMost(scroll.maxValue),tween(143,easing=CraftEase))
            }
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Row(Modifier.width(with(density){(step*slots).toDp()}).ownStripStroke().horizontalScroll(scroll)) {
                ModCategory.entries.forEach { c->
                    val selected=c==active
                    val bg by animateColorAsState(if(selected)c.ink else C.Panel,label="分类色")
                    val fg=if(selected)Color.White else C.Ink
                    Surface(selected,onClick={onSelect(c)},modifier=Modifier.width(with(density){step.toDp()})
                        .padding(horizontal=3.dp).testTag("category-${c.name}"),shape=RoundedCornerShape(14.dp),color=bg,
                        border=if(selected)null else BorderStroke(1.dp,C.Line.copy(alpha=.50f))){
                        val (titleWidth,countWidth)=widths.getValue(c)
                        val countColor=if(selected)c.light else C.Muted
                        val value=counts.getValue(c).toString()
                        val frame=Modifier.heightIn(min=48.dp).padding(horizontal=6.dp)
                        if(step<required) {
                            Column(frame,horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                                Text(c.caption,color=fg,style=label)
                                Text(value,color=countColor,style=number)
                            }
                        } else Row(frame,verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(6.dp,Alignment.CenterHorizontally)) {
                            Text(c.caption,Modifier.widthIn(min=with(density){titleWidth.toDp()}),color=fg,style=label,softWrap=false)
                            Text(value,Modifier.widthIn(min=with(density){countWidth.toDp()}),color=countColor,style=number,softWrap=false)
                        }
                    }
                }
            }
            if(more>0){
                val end by remember(scroll,last){derivedStateOf{scroll.value>=last}}
                IconButton({scope.launch {
                    scroll.animateScrollTo(if(end)0 else minOf(last,snapped()+step*slots),tween(223,easing=CraftEase))
                }},Modifier.weight(1f).height(48.dp).semantics{contentDescription=if(end)"返回前面分类" else "更多模组分类"}){
                    LauncherGlyph(Glyph.Chevron,C.Accent,Modifier.size(19.dp).graphicsLayer{rotationZ=if(end)180f else 0f})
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

/** Up to six preview types. The last one used to disappear off the right
 * edge of the preview; all groups now have a full button in one or two rows. */
@Composable internal fun SampleTypes(counts:Map<Kind,Int>,active:Kind,onSelect:(Kind)->Unit) {
    if(counts.isEmpty())return
    val styles=MaterialTheme.typography
    val density=LocalDensity.current
    val measurer=rememberTextMeasurer()
    val labels=remember(counts){counts.keys.associateWith { if(it==Kind.SPINE)"待机动画" else it.label }}
    val itemWidth=remember(labels,counts,styles.labelMedium,density,measurer) {
        labels.maxOf{(kind,label)->
            measurer.measure(label+" "+counts.getValue(kind),styles.labelMedium,softWrap=false).size.width
        }+with(density){18.dp.roundToPx()}
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap=with(density){6.dp.roundToPx()}
        val widthWithGap=constraints.maxWidth+gap
        val columns=if(labels.size<=3 || (itemWidth+gap)*labels.size<=widthWithGap)
            labels.size else (labels.size+1)/2
        val stack=(itemWidth+gap)*columns>widthWithGap
        Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
            labels.keys.chunked(columns).forEach { row->
                // Subtract one gap and the two 6 dp insets of this button.
                val inner=widthWithGap/row.size-3*gap
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    row.forEach { kind->
                        val selected=active==kind
                        val label=labels.getValue(kind)
                        val count=counts.getValue(kind)
                        val caption=remember(label,count,stack,inner,measurer,styles.labelMedium) {
                            // Keep both two-character words together for Chinese type
                            // labels such as “待机动画” at large accessibility sizes.
                            val pair=stack && label.length==4 &&
                                measurer.measure(label,styles.labelMedium,softWrap=false).size.width+1>inner
                            buildAnnotatedString {
                                append(label)
                                append(if(stack)"\n" else " ")
                                append(count.toString())
                                if(pair)addStyle(ParagraphStyle(),0,2)
                            }
                        }
                        Surface(selected,onClick={onSelect(kind)},
                            modifier=Modifier.weight(1f).heightIn(min=48.dp).fillMaxHeight().testTag("sample-${kind.name}"),
                            shape=RoundedCornerShape(13.dp),
                            border=if(selected)null else BorderStroke(1.dp,C.Line),
                            color=if(selected)C.AccentSoft else C.Panel,
                            contentColor=if(selected)C.OnAccentSoft else C.Ink) {
                            Box(Modifier.padding(6.dp),contentAlignment=Alignment.Center) {
                                Text(caption,Modifier.fillMaxWidth(),style=styles.labelMedium,textAlign=TextAlign.Center)
                            }
                        }
                    }
                }
            }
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
    val counts=remember(groups){groups.mapValues{it.value.size}}
    SampleTypes(counts,type){room.stop();type=it}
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
            Text(item.target.substringAfterLast('/'),textAlign=TextAlign.Center,style=MaterialTheme.typography.titleSmall)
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
@Composable private fun ModCardSwitch(item:ModStore.Package,enabled:Boolean,onChange:(Boolean)->Unit,modifier:Modifier=Modifier) {
    val on=item.enabled
    val ink=if(on)C.Accent else C.Muted
    val track=if(on)ink else C.AccentSoft
    val thumb=if(on)C.Panel else ink
    Canvas(modifier.size(52.dp,48.dp).semantics { contentDescription=item.name }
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

private fun packageSize(size:Long):String=when {
    size>=1L.shl(30)->String.format(java.util.Locale.ROOT,"%.1f GB",size/1073741824.0)
    size>=1L.shl(20)->String.format(java.util.Locale.ROOT,"%.1f MB",size/1048576.0)
    else->"${maxOf(1L,(size+1023)/1024)} KB"
}

@Composable private fun Perforation() {
    val ink=C.Line
    Spacer(Modifier.fillMaxWidth().height(1.dp).drawWithCache {
        val cut=PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),4.dp.toPx()))
        onDrawBehind {drawLine(ink,Offset.Zero,Offset(size.width,0f),1.dp.toPx(),pathEffect=cut)}
    })
}

private val substitutionSigns=listOf("→","⇒","->","⟶")
private val trailingIdentifier=Regex("""[(（]\d+[)）]\s*$""")

/** Keep the subject intact when possible. If its numeric ID does not fit,
 * move the ID next to the arrow. On large type either side can occupy more
 * lines without changing the manifest or adding characters to accessible text. */
@Composable internal fun ModCardTitle(title:String,modifier:Modifier=Modifier) {
    val style=MaterialTheme.typography.titleMedium.copy(fontSize=17.sp,lineHeight=24.sp,
        fontWeight=FontWeight.SemiBold,lineBreak=LineBreak.Heading,hyphens=Hyphens.None)
    val arrow=remember(title){title.indexOfAny(substitutionSigns)}
    if(arrow<=0 || arrow>=title.lastIndex) {
        Text(title,modifier,color=C.Ink,style=style)
        return
    }
    val measure=rememberTextMeasurer()
    val accent=C.Accent
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val available=constraints.maxWidth
        val name=remember(title,measure,style,available,accent) {
            fun fits(text:String)=measure.measure(text,style,softWrap=false).size.width<=available
            val subject=title.substring(0,arrow)
            val cut=when {
                fits(title)->null
                fits(subject)->arrow
                else->trailingIdentifier.find(subject)?.range?.first?.takeIf {
                    it>0 && fits(subject.substring(0,it))
                } ?: arrow
            }
            buildAnnotatedString {
                append(title)
                addStyle(SpanStyle(color=accent),arrow,length)
                if(cut!=null) {
                    val line=ParagraphStyle(lineBreak=LineBreak.Heading)
                    addStyle(line,0,cut)
                    addStyle(line,cut,length)
                }
            }
        }
        Text(name,modifier,color=C.Ink,style=style)
    }
}

/** Give the title the full typesetting width. The cover, switch and actions
 * never participate in its measurement. Preserve the exact text for TalkBack. */
@Composable internal fun ModCard(p:ModStore.Package,index:Int,lastIndex:Int,busy:Boolean,expanded:Boolean,
    category:ModCategory,store:ModStore,room:ListeningRoom,onExpand:()->Unit,onShare:(Boolean)->Unit,
    onFontRoles:(Int)->Unit,onSwitch:(Boolean)->Unit,onMove:(Int)->Unit,onExport:()->Unit,onRemove:()->Unit,
    overlaps:Int=0,sameName:Boolean=false,first:Boolean=false) {
    val group=if(category!=ModCategory.All)category else ModCategory.entries.drop(1).firstOrNull{it.includes(p)}?:ModCategory.All
    val plugin=Kind.PLUGIN in p.kinds
    val libraryOnly=plugin && p.kinds.size==1
    val cover=p.cover
    val stroke=when { overlaps>0->C.Error; p.enabled->C.Accent; else->C.Line.copy(alpha=.58f) }
    val badge=remember(p.id){ ModCategory.entries.drop(1).filter{it.includes(p)}.joinToString(" · "){it.caption} }
    val weight=remember(p.id){packageSize(p.assets.sumOf{it.bytes})}
    val status=when{
        libraryOnly->"桌面插件 · 仅收藏"
        plugin->"含桌面插件 · 无法完整启用"
        p.missingRanges>0->"缺少 ${p.missingRanges} 张动作图，请重新导入原包"
        p.font!=null->when(p.fontRoles){
            GameFonts.BOTH->"标题和正文"
            GameFonts.TITLE->"仅标题"
            GameFonts.BODY->"仅正文"
            else->"尚未使用"
        }
        p.enabled->"已选用"
        else->"未选用"
    }
    val showColor=if(plugin || p.missingRanges>0)C.Error else if(p.enabled)C.Accent else C.Muted
    Surface(shape=RoundedCornerShape(20.dp),color=C.Panel,border=BorderStroke(1.dp,stroke),
        modifier=Modifier.fillMaxWidth().testTag("mod-card-${p.id}")) {
        Column(Modifier.padding(horizontal=15.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Row(Modifier.weight(1f).rowPress(onClick=onExpand),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(11.dp)){
                    val tile=Modifier.size(49.dp).clip(RoundedCornerShape(14.dp)).background(group.ink)
                    if(cover!=null)Artwork(store,p,cover,tile) else CategoryArt(group,tile.padding(5.dp))
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                        Text(badge.ifBlank{p.format},style=MaterialTheme.typography.labelLarge,
                            color=if(group==ModCategory.All)C.Muted else if(C.Panel.luminance()>.5f)group.ink else group.light)
                        Text("${p.assets.size} 项资源 · $weight",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                    }
                }
                ModCardSwitch(p,!busy && (!plugin || p.enabled),onSwitch,
                    if(first)Modifier.guideTarget("选用模组") else Modifier)
            }
            ModCardTitle(p.name,Modifier.fillMaxWidth().testTag("mod-name-${p.id}").rowPress(onClick=onExpand))
            if(overlaps>0) Text("有 $overlaps 处资源与其他已选模组重叠",
                color=C.Error,style=MaterialTheme.typography.bodyMedium)
            Perforation()
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        if(p.enabled && !plugin)Box(Modifier.size(7.dp).background(C.Accent,RoundedCornerShape(4.dp)))
                        Text(status,style=MaterialTheme.typography.labelLarge,color=showColor)
                    }
                    val source=if(sameName)"${p.format} · ${p.id.take(8)}" else p.format
                    if(source.isNotBlank())Text(source,color=C.Muted,style=MaterialTheme.typography.bodyMedium)
                }
                val tilt by animateFloatAsState(if(expanded)-90f else 90f,tween(174,easing=CraftEase),label="模组详情")
                Surface(onClick=onExpand,shape=RoundedCornerShape(15.dp),color=C.AccentSoft,contentColor=C.OnAccentSoft,
                    modifier=Modifier.heightIn(min=48.dp).semantics{stateDescription=if(expanded)"已展开" else "已收起"}
                        .then(if(first)Modifier.guideTarget("模组管理")else Modifier)){
                    Row(Modifier.padding(horizontal=12.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        Text(if(expanded)"收起" else "管理",style=MaterialTheme.typography.labelLarge)
                        LauncherGlyph(Glyph.Chevron,C.OnAccentSoft,Modifier.size(16.dp).graphicsLayer{rotationZ=tilt})
                    }
                }
            }
            if(expanded) {
                val reveal=remember(p.id){Animatable(0f)}
                LaunchedEffect(reveal){reveal.animateTo(1f,tween(178,easing=CraftEase))}
                Column(Modifier.fillMaxWidth().graphicsLayer{alpha=reveal.value;translationY=(1-reveal.value)*6.dp.toPx()},
                    verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    if(!plugin)p.portraitHint?.let{Text(it,style=MaterialTheme.typography.bodyMedium,color=C.Muted)}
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
                        p.assets.take(6).forEach { Text(it.target,style=MaterialTheme.typography.bodyMedium,color=C.Muted) }
                    }
                    HorizontalDivider(color=C.Line)
                    ModManagement(p.font==null,index,lastIndex,busy,onMove,onExport){room.stop();onRemove()}
                }
            }
        }
    }
}

@Composable private fun ModManagement(movable:Boolean,index:Int,lastIndex:Int,busy:Boolean,
                                      move:(Int)->Unit,export:()->Unit,remove:()->Unit) {
    val font=LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()){
        val split=movable && maxWidth<((50f+font*16)*4+24).dp
        @Composable fun RowScope.tool(label:String,icon:Glyph,allow:Boolean,rotation:Float=0f,destructive:Boolean=false,action:()->Unit) {
            val color=when { !allow||busy->C.Muted.copy(.55f);destructive->C.Error;else->C.Accent }
            Surface(onClick=action,enabled=allow && !busy,modifier=Modifier.weight(1f).heightIn(min=52.dp),
                shape=RoundedCornerShape(14.dp),color=color.copy(alpha=.075f)){
                Column(Modifier.padding(vertical=6.dp,horizontal=2.dp),horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.spacedBy(4.dp,Alignment.CenterVertically)){
                    LauncherGlyph(icon,color,Modifier.size(17.dp).graphicsLayer{rotationZ=rotation})
                    Text(label,style=MaterialTheme.typography.labelLarge,color=color)
                }
            }
        }
        val position:@Composable RowScope.()->Unit={
            tool("上移",Glyph.Chevron,index>0,-90f){move(-1)}
            tool("下移",Glyph.Chevron,index<lastIndex,90f){move(1)}
        }
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if(split)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),content=position)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                if(movable && !split)position()
                tool("导出",Glyph.Export,true,action=export)
                tool("删除",Glyph.Delete,true,destructive=true,action=remove)
            }
        }
    }
}
