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
    private val permits = java.util.concurrent.Semaphore(3)
    private val diskLock=Any()
    private val failed=java.util.concurrent.ConcurrentHashMap<String,Long>()
    private val keyLocks=Array(32){Any()}
    fun cached(id:Int):Bitmap?=memory.get("identity-$id")
    fun cachedTheme(image:String):Bitmap?=memory.get("theme-$image")
    private fun giftKey(id:Int,image:String)="gift-$id-${image.hashCode().toUInt().toString(16)}"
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
    fun load(context:Context,id:Int):Bitmap? = if(id in 10101..11299)identity(context,id,false,false) else null
    // A new identity may be in the game before the alternate portrait is published.
    // Never store a normal illustration under the awakened cache key.
    private fun identity(context:Context,id:Int,thumbnail:Boolean,localOnly:Boolean):Bitmap? {
        val primary=url(id)
        return loadAsset(context,"identity-$id",primary,thumbnail,localOnly)
            ?: if(id%100==1)null else loadAsset(context,"normal-$id",primary.replace("_gacksung.","_normal."),thumbnail,localOnly)
    }
    private fun loadAsset(context: Context, id: String, address:String, thumbnail:Boolean=false, localOnly:Boolean=false): Bitmap? = synchronized(keyLocks[(id.hashCode() and Int.MAX_VALUE)%keyLocks.size]) {
        val cache = if(thumbnail) thumbnails else memory
        cache.get(id)?.let { return@synchronized it }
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
            val sample = BitmapFactory.Options().apply {
                inSampleSize = 1
                val limit=if(thumbnail)224 else if(id.startsWith("identity-")||id.startsWith("normal-"))384 else 640
                while (bounds.outWidth / inSampleSize > limit || bounds.outHeight / inSampleSize > limit) inSampleSize *= 2
            }
            BitmapFactory.decodeFile(file.path, sample)?.also { it.prepareToDraw(); cache.put(id,it) }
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

@Composable internal fun TeamPortrait(id: Int, modifier: Modifier = Modifier) {
    key(id) {
    val context = LocalContext.current.applicationContext
    val bitmap by produceState<Bitmap?>(TeamArtwork.cached(id), id) {
        if(value==null)value = withContext(Dispatchers.IO) { TeamArtwork.load(context, id) }
    }
    Box(modifier.clip(RoundedCornerShape(14.dp)).background(C.AccentSoft), contentAlignment = Alignment.Center) {
        val index=LocalTeamPortraits.current
        val unavailable=index.owned?.contains(id)==false
        if (bitmap != null) Image(bitmap!!.asImageBitmap(), "人格 $id", Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
            colorFilter=if(unavailable)androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix().apply{setToSaturation(0f)})else null,
            alpha=if(unavailable).45f else 1f)
        else Text(id.toString(),color=C.Accent,style=MaterialTheme.typography.labelSmall,maxLines=1)
        index.training[id]?.let { training ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val compact=maxWidth<70.dp
                val size=if(compact)10.sp else 12.sp
                Text(training.stage,Modifier.align(Alignment.TopStart)
                    .background(Brush.verticalGradient(listOf(Color(0xCC241D10),Color.Transparent)))
                    .padding(horizontal=6.dp,vertical=4.dp),color=Color(0xFFFFDE84),
                    fontSize=size,fontWeight=FontWeight.Bold,maxLines=1)
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(30.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent,Color(0xDD151B17)))))
                Text("LV. ${training.level}",Modifier.align(Alignment.BottomEnd).padding(horizontal=6.dp,vertical=5.dp),
                    color=Color(0xFFFFE8B2),fontSize=size,fontWeight=FontWeight.Bold,maxLines=1)
            }
        }
        if(unavailable)Text("未拥有",Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(C.Ink.copy(alpha=.8f)).padding(vertical=3.dp),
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

@Composable internal fun CruisePersonalityPoints(identity:Int) {
    val inventory=LocalCruiseInventory.current
    val p=CruiseStarlight.points(inventory,identity)
    val text=when {
        CruiseInventory.owned(inventory,identity)==false->"未拥有"
        p==null->"贡献待同步"
        else->"开局星芒 +${p.optInt("starlight")}"
    }
    Text(text,Modifier.fillMaxWidth().padding(vertical=4.dp),style=MaterialTheme.typography.labelSmall,
        color=C.Muted,textAlign=androidx.compose.ui.text.style.TextAlign.Center,maxLines=2)
}
