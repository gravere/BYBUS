package com.example.limbuszhcn.automation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import com.example.limbuszhcn.*
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** On-demand public artwork only. No credentials, polling, or copies of community application code. */
internal object TeamArtwork {
    private val memory = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    // Compact portraits have a separate budget so a scrolling roster cannot evict the gallery.
    private val thumbnails = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key:String,value:Bitmap)=value.allocationByteCount
    }
    // Drop the cache references only. Composables may still own a displayed bitmap.
    fun releaseMemory() { memory.evictAll(); thumbnails.evictAll() }
    fun thumbnail(id:Int):Bitmap? = thumbnails.get("identity-$id")
    fun loadThumbnail(context:Context,id:Int,localOnly:Boolean=false):Bitmap? {
        if(id !in 10101..11299)return null
        return identity(context,id,thumbnail=true,localOnly=localOnly)
    }
    // E.G.O and identity numbers are separate namespaces. The small supplied tiles are
    // offline resources, decoded only for visible slots and charged to the same 8 MiB LRU.
    fun cachedEgo(id:Int):Bitmap?=thumbnails.get("ego-$id")
    fun loadEgo(context:Context,id:Int):Bitmap? {
        if(id !in 20101..21299 || id%100==0)return null
        val key="ego-$id"
        val bundled=synchronized(keyLocks[(key.hashCode() and Int.MAX_VALUE)%keyLocks.size]) {
            cachedEgo(id)?.let{return it}
            val path="automation/ego/$id.webp"
            try {
                val bounds=BitmapFactory.Options().also{it.inJustDecodeBounds=true}
                context.assets.open(path).use { BitmapFactory.decodeStream(it,null,bounds) }
                val sample=BitmapFactory.Options().apply {
                    inSampleSize=1
                    while(maxOf(bounds.outWidth,bounds.outHeight)/inSampleSize>256)inSampleSize*=2
                }
                context.assets.open(path).use { BitmapFactory.decodeStream(it,null,sample) }
                    ?.also { it.prepareToDraw();thumbnails.put(key,it) }
            } catch(_:java.io.IOException) { null }
        }
        return bundled?:loadAsset(context,key,"https://bybus.org/thumbs/ego/$id.webp",thumbnail=true)
    }
    private val permits = java.util.concurrent.Semaphore(3)
    private val diskLock=Any()
    private val failed=java.util.concurrent.ConcurrentHashMap<String,Long>()
    private val keyLocks=Array(32){Any()}
    fun cached(id:Int):Bitmap?=memory.get("identity-$id")
    fun cachedTheme(image:String):Bitmap?=memory.get("theme-$image")
    internal fun giftKey(id:Int,image:String)="gift-$id-${image.hashCode().toUInt().toString(16)}"
    fun cachedGift(id:Int,image:String):Bitmap?=memory.get(giftKey(id,image))
    fun loadGift(context:Context,id:Int,image:String):Bitmap? {
        if(id<=0||image.length !in 1..180||image.any{it=='/'||it=='\\'||it.code<32})return null
        val name=java.net.URLEncoder.encode(image,"UTF-8").replace("+","%20")
        return loadAsset(context,giftKey(id,image),"https://limbus-assets.eldritchtools.com/assets/gifts/$name.webp")
    }
    fun loadTheme(context:Context,image:String):Bitmap? {
        if(!image.matches(Regex("[A-Za-z0-9_-]{1,100}")))return null
        return loadAsset(context,"theme-$image","https://limbus-assets.eldritchtools.com/assets/theme_packs/$image.webp")
    }
    fun url(id: Int): String {
        require(id in 10101..11299)
        val kind = if (id % 100 == 1) "normal" else "gacksung"
        return "https://limbus-assets.eldritchtools.com/assets/identities/${id}_$kind.webp"
    }
    fun previewSize(physicalHeight:Int):Int =
        ((physicalHeight.coerceIn(160,640)+63)/64*64).coerceAtMost(640)
    private fun detailKey(id:String,pixels:Int)=if(pixels>0)"$id@$pixels" else id
    fun detail(context:Context,id:Int,pixels:Int,localOnly:Boolean=false):Bitmap? =
        if(id in 10101..11299)identity(context,id,false,localOnly,previewSize(pixels)) else null
    fun cachedDetail(id:Int,pixels:Int):Bitmap? = memory.get(detailKey("identity-$id",pixels))
        ?:memory.get(detailKey("normal-$id",pixels))
    fun load(context:Context,id:Int):Bitmap? = if(id in 10101..11299)identity(context,id,false,false) else null
    // A new identity may be in the game before the alternate portrait is published.
    // Never store a normal illustration under the awakened cache key.
    private fun identity(context:Context,id:Int,thumbnail:Boolean,localOnly:Boolean,pixels:Int=0):Bitmap? {
        val primary=url(id)
        return loadAsset(context,"identity-$id",primary,thumbnail,localOnly,pixels)
            ?: if(id%100==1)null else loadAsset(context,"normal-$id",primary.replace("_gacksung.","_normal."),thumbnail,localOnly,pixels)
    }
    private fun loadAsset(context: Context, id: String, address:String, thumbnail:Boolean=false, localOnly:Boolean=false,pixels:Int=0): Bitmap? = synchronized(keyLocks[(id.hashCode() and Int.MAX_VALUE)%keyLocks.size]) {
        val cache = if(thumbnail) thumbnails else memory
        val cacheId=detailKey(id,pixels)
        cache.get(cacheId)?.let { return@synchronized it }
        if(System.currentTimeMillis()-(failed[id]?:0L)<60_000)return@synchronized null
        permits.acquire()
        try {
        val directory = File(context.cacheDir, "cruise-art").apply { mkdirs() }
        val file = File(directory, "$id.webp")
        runCatching {
            if (!file.isFile) {
                if(localOnly) return@synchronized null
                val connection = URL(address).openConnection() as HttpURLConnection
                try {
                    connection.connectTimeout = 7000; connection.readTimeout = 7000
                    connection.instanceFollowRedirects = false
                    connection.setRequestProperty("User-Agent","BYBUS/1.2 (Android)")
                    connection.setRequestProperty("Accept","image/webp,image/*")
                    require(connection.responseCode == 200)
                    val data = connection.inputStream.use { input ->
                        val out = java.io.ByteArrayOutputStream(); val block = ByteArray(8192)
                        while (true) { val n = input.read(block); if (n < 0) break
                            require(out.size() + n <= 2 * 1024 * 1024); out.write(block, 0, n) }
                        out.toByteArray()
                    }
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
                    require(bounds.outWidth in 1..8192 && bounds.outHeight in 1..8192)
                    synchronized(diskLock) { directory.listFiles()?.sortedBy { it.lastModified() }?.let { files ->
                        var total = files.sumOf { it.length() }
                        files.forEach { old -> if (total + data.size > 24 * 1024 * 1024) {
                            val size = old.length(); if (old.delete()) total -= size
                        } }
                    }
                    val temp=File(directory,"$id.pending")
                    temp.writeBytes(data)
                    java.nio.file.Files.move(temp.toPath(),file.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING,java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                    }
                } finally { connection.disconnect() }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            require(bounds.outWidth in 1..8192 && bounds.outHeight in 1..8192)
            if(pixels>0 && android.os.Build.VERSION.SDK_INT>=28) {
                val scale=maxOf(pixels.toFloat()/bounds.outHeight,1.12f*pixels/bounds.outWidth)
                    .coerceAtMost(minOf(1f,1536f/maxOf(bounds.outWidth,bounds.outHeight)))
                val w=kotlin.math.ceil(bounds.outWidth*scale).toInt().coerceAtLeast(1)
                val h=kotlin.math.ceil(bounds.outHeight*scale).toInt().coerceAtLeast(1)
                val decoded=runCatching {
                    android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(file)) { image,_,_->
                        image.setTargetSize(w,h)
                        // Only the visible part of a wide portrait is retained.
                        val width=minOf(w,kotlin.math.ceil(h*1.12f).toInt())
                        val left=(w-width)/2
                        image.setCrop(android.graphics.Rect(left,0,left+width,h))
                    }
                }.getOrNull()
                if(decoded!=null) {
                    decoded.prepareToDraw()
                    cache.put(cacheId,decoded)
                    return@synchronized decoded
                }
            }
            val sample = BitmapFactory.Options().apply {
                inSampleSize = 1
                val limit=if(pixels>0)minOf(1536,pixels*3) else if(thumbnail)224 else if(id.startsWith("identity-")||id.startsWith("normal-"))384 else 640
                while (bounds.outWidth / inSampleSize > limit || bounds.outHeight / inSampleSize > limit) inSampleSize *= 2
            }
            BitmapFactory.decodeFile(file.path, sample)?.also { it.prepareToDraw(); cache.put(cacheId,it) }
                ?: run { file.delete(); null }
        }.onFailure{failed[id]=System.currentTimeMillis()}.getOrNull()
        }finally{permits.release()}
    }
}

internal data class TeamRoster(val primary:List<FormationMember>,val reserves:List<FormationMember>) {
    val activeIds=primary.map{it.identity}
    val reserveIds=reserves.map{it.identity}
}

internal fun profileRoster(profile:AutomationProfile):TeamRoster {
    val empty=TeamRoster(emptyList(),emptyList())
    val (code,order)=runCatching{CruiseTeams.rosterPreview(profile)}.getOrNull()?:return empty
    val formation=(FormationCode.read(code) as? FormationRead.Known)?.formation?:return empty
    val equipped=formation.members.filter{it.identity>0}
    val primary=order?.mapNotNull{sinner->equipped.firstOrNull{it.sinner==sinner+1}}?:formation.deployment
    return TeamRoster(primary,equipped.filterNot{it in primary})
}

// Policy previews and battle execution still use the requested deployment only.
internal fun profileMembers(profile:AutomationProfile)=profileRoster(profile).primary

internal val LocalTeamPortraits=androidx.compose.runtime.compositionLocalOf{CruiseInventory.portraits(null)}
internal val LocalCruiseInventory=compositionLocalOf<org.json.JSONObject?>{null}

@Composable internal fun EgoPortrait(id:Int,name:String,modifier:Modifier=Modifier,available:Boolean=true) {
    val app=LocalContext.current.applicationContext
    key(id) {
        val art by produceState(TeamArtwork.cachedEgo(id),id) {
            if(id>0 && value==null)value=withContext(Dispatchers.IO){TeamArtwork.loadEgo(app,id)}
        }
        Box(modifier.background(C.AccentSoft,RoundedCornerShape(11.dp)).clip(RoundedCornerShape(11.dp)),
            contentAlignment=Alignment.Center) {
            val bitmap=art
            if(bitmap!=null)Image(bitmap.asImageBitmap(),name,Modifier.fillMaxSize(),
                contentScale=ContentScale.Crop,alpha=if(available)1f else .6f)
            else if(id>0)Text(name.take(1),style=MaterialTheme.typography.titleMedium,color=C.Accent)
            else CruiseGlyph(CruiseIcon.More,C.Muted,Modifier.size(18.dp))
        }
    }
}

@Composable internal fun TeamPortrait(id:Int,modifier:Modifier=Modifier,trainingOverlay:Boolean=true,detail:Boolean=false) {
    key(id) {
    val context = LocalContext.current.applicationContext
    val live=LocalDeckFront.current
    var pixels by remember { mutableIntStateOf(0) }
    val bitmap by produceState<Bitmap?>(TeamArtwork.cached(id)?:TeamArtwork.thumbnail(id),id,live,trainingOverlay,pixels) {
        val full=pixels>0 && detail
        val cached=if(full)TeamArtwork.cachedDetail(id,pixels) else if(trainingOverlay)TeamArtwork.cached(id) else null
        if(cached!=null)value=cached
        else if((full || trainingOverlay || value==null)&&(!detail || pixels>0)) {
            val tile=withContext(Dispatchers.IO) {
                if(full)TeamArtwork.detail(context,id,pixels,localOnly=!live)
                else if(trainingOverlay && live)TeamArtwork.load(context,id)
                else TeamArtwork.loadThumbnail(context,id,localOnly=!live)
            }
            if(tile!=null)value=tile
        }
    }
    val measured=if(detail)modifier.onSizeChanged{pixels=TeamArtwork.previewSize(it.height)} else modifier
    Box(measured.clip(RoundedCornerShape(14.dp)).background(C.AccentSoft), contentAlignment = Alignment.Center) {
        val index=LocalTeamPortraits.current
        val unavailable=index.owned?.contains(id)==false
        if (bitmap != null) Image(bitmap!!.asImageBitmap(), "人格 $id", Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
            filterQuality=if(detail)FilterQuality.High else FilterQuality.Low,
            colorFilter=if(unavailable)androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix().apply{setToSaturation(0f)})else null,
            alpha=if(unavailable).45f else 1f)
        else Text(id.toString(),color=C.Accent,style=MaterialTheme.typography.labelSmall,maxLines=1)
        if(trainingOverlay)index.training[id]?.let { training ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val compact=maxWidth<70.dp
                val size=14.sp
                Text(training.stage,Modifier.align(Alignment.TopStart)
                    .background(Brush.verticalGradient(listOf(Color(0xCC241D10),Color.Transparent)))
                    .padding(horizontal=6.dp,vertical=4.dp),color=Color(0xFFFFDE84),
                    fontSize=size,fontWeight=FontWeight.Bold,maxLines=1)
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(30.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent,Color(0xDD151B17)))))
                Text(if(compact)training.level.toString() else "LV. ${training.level}",Modifier.align(Alignment.BottomEnd).padding(horizontal=6.dp,vertical=5.dp),
                    color=Color(0xFFFFE8B2),fontSize=size,fontWeight=FontWeight.Bold,maxLines=1)
            }
        }
        if(unavailable && trainingOverlay)Text("未拥有",Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(C.Ink.copy(alpha=.8f)).padding(vertical=3.dp),
            color=C.Panel,style=MaterialTheme.typography.labelSmall,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
    }
    }
}

@Composable internal fun TeamArtStrip(profile: AutomationProfile, modifier: Modifier = Modifier) {
    val members = remember(profile.id, profile.configuration) { profileMembers(profile) }
    if(members.isNotEmpty()) {
        TeamArtGallery(members.map{it.identity},modifier)
        return
    }
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
        .background(Brush.linearGradient(listOf(C.AccentSoft, C.Panel)))) {
            Row(Modifier.fillMaxWidth().heightIn(min=124.dp).padding(24.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                CruiseGlyph(if (profile.kind == AalcImportKind.ThemeWeights) CruiseIcon.Plans else CruiseIcon.Crew,
                    C.Accent, Modifier.size(48.dp))
                Column {
                    Text(profile.kind.title, style = MaterialTheme.typography.titleMedium)
                    Text(if (profile.kind == AalcImportKind.ThemeWeights) "主题与路线偏好" else "游戏内队伍 · ${profile.configuration.optInt("team_number")}",
                        style = MaterialTheme.typography.bodySmall, color = C.Muted)
                }
            }
    }
}

@Composable internal fun TeamArtGallery(identities:List<Int>,modifier:Modifier=Modifier) {
    if(identities.isEmpty())return
    BoxWithConstraints(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
        .background(Brush.linearGradient(listOf(C.AccentSoft,C.Panel))),contentAlignment=Alignment.Center) {
        if(identities.size==1) {
            // A bounded landscape card works for both phone widths and full-width tablet rows.
            Box(Modifier.padding(10.dp).widthIn(max=if(maxWidth>=480.dp)248.dp else 360.dp).fillMaxWidth().aspectRatio(2f)) {
                Column {TeamPortrait(identities.single(),Modifier.weight(1f).fillMaxWidth());CruisePersonalityPoints(identities.single())}
            }
        } else {
            val columns = minOf(identities.size, if(maxWidth>=480.dp)6 else if(identities.size>6)4 else 3)
            val tileWidth = ((maxWidth-20.dp-6.dp*(columns-1))/columns).coerceAtLeast(1.dp)
            val tileHeight = tileWidth.coerceAtMost(124.dp)
            Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                identities.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        row.forEach {id->Column(Modifier.weight(1f)) {TeamPortrait(id,Modifier.fillMaxWidth().height(tileHeight));CruisePersonalityPoints(id)}}
                        repeat(columns-row.size){Spacer(Modifier.weight(1f))}
                    }
                }
            }
        }
    }
}

@Composable internal fun CruisePersonalityPoints(identity:Int,portraitHasBadge:Boolean=true) {
    val inventory=LocalCruiseInventory.current
    val p=remember(inventory,identity){CruiseStarlight.points(inventory,identity)}
    val missing=remember(inventory,identity){CruiseInventory.owned(inventory,identity)==false}
    if(missing && portraitHasBadge)return
    val text=when {
        missing->"未拥有"
        p==null->"贡献待同步"
        else->"星芒 +${p.optInt("starlight")}"
    }
    Text(text,Modifier.fillMaxWidth(),style=MaterialTheme.typography.bodyMedium,
        color=C.Muted,textAlign=androidx.compose.ui.text.style.TextAlign.Center,maxLines=2)
}
