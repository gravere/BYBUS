package com.example.limbuszhcn.update

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Path
import java.util.concurrent.CancellationException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32
import java.util.zip.Inflater

/** The listing and XAPK manifest are hints only. Every downloaded APK is verified by GameApkSet. */
internal enum class GameMirror { AndroidPot, QooApp }

internal data class GameOffer(
    val code: Long, val name: String, val size: Long, val arm64: Boolean,
    val mirror: GameMirror = GameMirror.AndroidPot,
    val parts: List<GamePart> = emptyList()
) {
    val downloadBytes: Long get() = size - parts.sumOf { it.reusedBytes }
    val incremental: Boolean get() = downloadBytes < size
}
internal data class GameChannelCheck(
    val latest: GameOffer, val compatible: GameOffer?, val unavailable: List<GameMirror> = emptyList(),
    val offers: List<GameOffer> = listOfNotNull(latest, compatible).distinct(),
    val published: GameRelease? = null,
    val archive: IndependentArchive? = null
) {
    val behindPublication get() = published?.newerThan(latest.name)==true
    // Do not accept a stale selection after the source, mode or installed game changes.
    fun updateFor(current: Long, selected: GameOffer?): GameOffer? =
        (selected ?: compatible)?.takeIf { it in offers && it.arm64 && it.code > current && published?.newerThan(it.name)!=true }

    /** Only the selected independent snapshot can be a base. A mismatch leaves the full offer intact. */
    fun withLocalCopies(current: Long, paths: List<Path>): GameChannelCheck {
        if (paths.isEmpty() || behindPublication) return this
        val variants = offers.flatMap { item ->
            if (item.code <= current || item.parts.none { it.delta?.from == current }) listOf(item)
            else {
                val local = item.copy(parts = item.parts.map { part ->
                    val map = part.delta?.takeIf { it.from == current }
                    val path = map?.let { paths.firstOrNull(it::matches) }
                    if (path == null) part else part.copy(baseFile = path)
                })
                if (local.incremental) listOf(local, item) else listOf(item)
            }
        }
        val ranked=variants.distinct().sortedWith(compareByDescending<GameOffer>{it.code}.thenBy{it.downloadBytes})
        return copy(latest = ranked.first(), compatible = ranked.firstOrNull { it.arm64 && it.code >= current },
            offers = ranked)
    }
}

internal class GameSourcesUnavailable(message:String,val archive:IndependentArchive?):IllegalStateException(message)

internal object IndependentChannel {
    const val NAME = "QooApp · AndroidPot"
    private const val PACKAGE = PlayListing.PACKAGE
    private const val POT_PAGE = "https://androidpot.net/apps/$PACKAGE"
    private val potLink = Regex("""(?:^|["'])(?:https://androidpot\.net)?/apps/""" +
        Regex.escape(PACKAGE) + """/download/([1-9][0-9]{0,9})/?["']""")
    private const val TAIL = 131072
    private const val MAX_MANIFEST = 65536
    private val rangeFormat = Regex("""bytes (\d+)-(\d+)/(\d+)""")

    private val manifests=setOf(SplitGameSource.CATALOG,SplitGameSource.CDN)
    fun allowed(url: URL): Boolean = url.toExternalForm() in manifests ||
        SplitGameSource.allowed(url) || url.protocol == "https" && url.port in setOf(-1,443) &&
        url.userInfo == null && url.ref == null && url.host.lowercase() in setOf(
            "androidpot.net", "dl.androidpot.net"
        )

    private fun open(address: String, range: String? = null): HttpURLConnection {
        var url = URL(address)
        repeat(5) {
            require(allowed(url)) { "安装包下载地址不在允许的渠道内" }
            val connection = url.openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                val metadata = address in manifests
                val checking = metadata || address==POT_PAGE || range=="bytes=0-3" || range=="bytes=1-3" ||
                    range=="bytes=-$TAIL" || range=="bytes=0-${MAX_MANIFEST - 1}"
                connection.connectTimeout = if (checking) 3500 else 9000
                connection.readTimeout = if (checking) 4500 else 18000
                if(metadata || address==POT_PAGE) connection.setRequestProperty("Cache-Control","no-cache")
                connection.setRequestProperty("Accept-Encoding","identity")
                connection.setRequestProperty("User-Agent","Mozilla/5.0 BYBUS/1")
                if (range != null) {
                    connection.setRequestProperty("Range", range)
                    connection.setRequestProperty("Cache-Control", "no-transform")
                }
                if (connection.responseCode !in listOf(301,302,303,307,308)) return connection
                val target = URL(url, requireNotNull(connection.getHeaderField("Location")))
                if (metadata) error("更新清单地址发生变化")
                if (SplitGameSource.allowed(url)) require(SplitGameSource.allowed(target) && target.path == url.path)
                else if (url.host=="dl.androidpot.net" && url.path.endsWith(".apk"))
                    require(target.host==url.host && target.path==url.path && target.query==null)
                else require(target.host in setOf("androidpot.net", "dl.androidpot.net"))
                url = target
            } catch (e: Exception) {
                connection.disconnect()
                throw e
            }
            connection.disconnect()
        }
        error("更新源跳转次数过多")
    }

    private fun readLimited(input: java.io.InputStream, limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            require(n <= limit - output.size()) { "更新源返回的清单过大" }
            output.write(buffer,0,n)
        }
        return output.toByteArray()
    }

    // Read only the ZIP directory and its small manifest. Never download a 32-bit bundle to
    // discover its ABI, and never combine splits from two releases.
    @JvmOverloads
    fun parseTail(bytes: ByteArray, total: Long, prefix: ByteArray? = null): GameOffer {
        require(prefix == null || prefix.size in 30..TAIL && prefix.size <= total)
        require(bytes.size in 22..TAIL && total in bytes.size.toLong()..GamePackageFiles.MAX_BYTES)
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        fun u16(at:Int) = data.getShort(at).toInt() and 65535
        fun u32(at:Int) = data.getInt(at).toLong() and 0xffffffffL
        val end = (bytes.size - 22 downTo 0).first { data.getInt(it)==0x06054b50 && it+22+u16(it+20)==bytes.size }
        val count = u16(end+10)
        require(count in 1..128 && u16(end+8)==count && u32(end+4)==0L)
        val start = total - bytes.size
        val directory = u32(end+16) - start
        require(directory in 0L..end.toLong() && directory+u32(end+12)==end.toLong())
        var pos = directory.toInt()
        var metadata: JSONObject? = null
        val entries = mutableSetOf<String>()
        repeat(count) {
            require(pos + 46 <= end && data.getInt(pos)==0x02014b50)
            val n = u16(pos+28)
            require(n in 1..512 && pos + 46 + n <= end)
            val name = String(bytes,pos+46,n, Charsets.UTF_8)
            require(entries.add(name))
            if (name == "manifest.json") {
                val absolute = u32(pos + 42)
                val atFront = absolute < start
                val region = if (atFront) requireNotNull(prefix) else bytes
                val offset = if (atFront) absolute else absolute - start
                val limit = if (atFront) minOf(region.size.toLong(), start + directory) else directory
                require(offset in 0 until limit && u32(pos + 24) in 1..MAX_MANIFEST.toLong())
                // XAPK commonly stores the manifest uncompressed with bit 3 set. Its
                // local size fields are zero and ZipInputStream rejects that combination.
                // Use the central directory's sizes, then check the local name and CRC.
                val local = offset.toInt()
                val headerData = ByteBuffer.wrap(region).order(ByteOrder.LITTLE_ENDIAN)
                fun local16(delta: Int) = headerData.getShort(local + delta).toInt() and 0xffff
                require(local + 30 <= limit && headerData.getInt(local) == 0x04034b50)
                val method = u16(pos + 10)
                val flags = u16(pos + 8)
                require(flags and 1 == 0 && local16(6) == flags && local16(8) == method)
                val packed = u32(pos + 20)
                val length = u32(pos + 24).toInt()
                val body = local + 30 + n + local16(28)
                require(local16(26) == n && packed in 1..TAIL.toLong() && body + packed <= limit)
                require(String(region, local + 30, n, Charsets.UTF_8) == name)
                val plain = when (method) {
                    0 -> {
                        require(packed == length.toLong())
                        region.copyOfRange(body, body + length)
                    }
                    8 -> {
                        val inflater = Inflater(true)
                        try {
                            inflater.setInput(region, body, packed.toInt())
                            val output = ByteArray(length + 1)
                            val size = inflater.inflate(output)
                            require(size == length && inflater.finished() && inflater.remaining == 0)
                            output.copyOf(length)
                        } finally { inflater.end() }
                    }
                    else -> error("不支持的清单压缩格式")
                }
                require(CRC32().apply { update(plain) }.value == u32(pos + 16))
                metadata = JSONObject(String(plain, Charsets.UTF_8))
            }
            pos += 46 + n + u16(pos+30) + u16(pos+32)
        }
        require(pos == end)
        val header = requireNotNull(metadata)
        val version = header.getString("version_name")
        val code = header.getLong("version_code")
        require(header.getString("package_name")==PACKAGE && GameVersion.valid(version) && code in 1..Int.MAX_VALUE.toLong())
        val parts = header.getJSONArray("split_apks")
        require(parts.length() in 1..GameApkSet.MAX_APKS)
        val splits = HashSet<String>()
        val names = HashSet<String>()
        repeat(parts.length()) {
            val entry = parts.getJSONObject(it)
            val name = entry.getString("file")
            require(name.endsWith(".apk") && name in entries && names.add(name) && splits.add(entry.getString("id")))
        }
        require("base" in splits && entries.count { it.endsWith(".apk",true) }==names.size)
        return GameOffer(code, version, total, "UnityDataAssetPack" in splits && "config.arm64_v8a" in splits)
    }

    private fun potAddress(code: Long) = "$POT_PAGE/download/$code/file?arch=arm64"

    private fun downloadAddress(offer: GameOffer): String {
        require(offer.mirror == GameMirror.AndroidPot && offer.arm64)
        require(probe(offer.code) == offer) { "渠道分包已变化，请重新检查。" }
        return potAddress(offer.code)
    }

    private fun fetchPrefix(address: String, total: Long): ByteArray {
        val c = open(address, "bytes=0-${MAX_MANIFEST - 1}")
        try {
            require(c.responseCode == 206)
            require(c.getHeaderField("Content-Range") == "bytes 0-${MAX_MANIFEST - 1}/$total")
            return c.inputStream.use { readLimited(it, MAX_MANIFEST) }.also { require(it.size == MAX_MANIFEST) }
        } finally { c.disconnect() }
    }

    private fun probe(code: Long): GameOffer {
        val address = potAddress(code)
        val c = open(address, "bytes=-$TAIL")
        try {
            require(c.responseCode==206)
            val range = checkedRange(c.getHeaderField("Content-Range"))
            val total = range.last + 1L
            require(range.first==(total-TAIL).coerceAtLeast(0))
            val bytes = c.inputStream.use { readLimited(it, TAIL) }
            require(bytes.size.toLong()==total-range.first)
            // AndroidPot puts the manifest at the start of the archive. Only read
            // that extra range for a split listing, then validate it against the tail.
            val head = if (total > TAIL) fetchPrefix(address, total) else null
            return parseTail(bytes, total, head).also { require(it.code == code && it.arm64) }
        } finally { c.disconnect() }
    }

    fun checkedRange(header: String?): LongRange {
        val match = requireNotNull(rangeFormat.matchEntire(header.orEmpty()))
        val (first,last,total) = match.groupValues.drop(1).map(String::toLong)
        require(total in 1..GamePackageFiles.MAX_BYTES && first in 0 until total && last == total-1)
        return first..last
    }

    fun potCode(html: String): Long {
        require(html.length<=1024*1024)
        return requireNotNull(potLink.findAll(html).map { it.groupValues[1].toLong() }
            .filter { it<=Int.MAX_VALUE }.maxOrNull())
    }

    // An explicit update check requests the store's own freshness check.
    // Its public downloader coalesces lookups for six hours. Never forward a
    // redirect or accept an arbitrary download URL from the response.
    private const val POT_REFRESH = "https://androidpot.net/apk-downloader"
    private val freshPath = Regex("/apps/" + Regex.escape(PACKAGE) + "/download/([1-9][0-9]{0,9})/?")

    internal fun refreshedCode(location: String?): Long? {
        if (location.isNullOrBlank()) return null
        val url = runCatching { URL(URL(POT_REFRESH), location) }.getOrNull() ?: return null
        if (!allowed(url) || url.host != "androidpot.net" || url.query != null) return null
        return freshPath.matchEntire(url.path)?.groupValues?.get(1)?.toLong()
            ?.takeIf { it <= Int.MAX_VALUE }
    }

    private fun refreshPot(refresh:Boolean): Long? {
        val data = "q=$PACKAGE&bypass=1&website=".toByteArray(Charsets.UTF_8)
        val c = URL(POT_REFRESH).openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = false
            c.connectTimeout = 4000
            c.readTimeout = 6000
            c.useCaches = false
            c.requestMethod = "POST"
            c.doOutput = true
            c.setFixedLengthStreamingMode(data.size)
            c.setRequestProperty("User-Agent", "BYBUS/1.5")
            if(refresh)c.setRequestProperty("Cache-Control","no-cache")
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.outputStream.use { it.write(data) }
            return if (c.responseCode in listOf(302, 303)) refreshedCode(c.getHeaderField("Location")) else null
        } finally { c.disconnect() }
    }

    private fun listedCode():Long {
        val c=open(POT_PAGE)
        return try {
            check(c.responseCode==200)
            potCode(c.inputStream.use { readLimited(it,1024*1024).toString(Charsets.UTF_8) })
        } finally { c.disconnect() }
    }

    private fun catalogAt(address:String):String {
        val c=open(address)
        return try {
            check(c.responseCode==200)
            c.inputStream.use { readLimited(it,SplitGameSource.LIMIT).toString(Charsets.UTF_8) }
        } finally { c.disconnect() }
    }

    // Some networks ignore Range and start a full response. Inspect just the ZIP
    // magic there. Such a source can do a full verified transfer, never a delta.
    internal fun probePart(part:GamePart,status:Int,length:Long,range:String?,input:java.io.InputStream):GamePart {
        require(part.bytes>=4)
        when(status) {
            206 -> require(range=="bytes 0-3/${part.bytes}" && (length<0 || length==4L))
            200 -> require(length==part.bytes && range==null)
            else -> error("下载站未提供分包")
        }
        require(input.read()==80 && input.read()==75 && input.read()==3 && input.read()==4)
        if(status==206)require(input.read()==-1)
        return if(status==206)part else part.copy(delta=null,baseFile=null)
    }

    private fun readable(part:GamePart):GamePart {
        val c=open(part.address,"bytes=0-3")
        val checked=try {
            c.inputStream.use { probePart(part,c.responseCode,c.contentLengthLong,c.getHeaderField("Content-Range"),it) }
        } finally { c.disconnect() }
        if(checked.delta!=null || part.delta==null || Thread.currentThread().isInterrupted)return checked
        // A cache can serve a full 200 for a range starting at zero. Only a
        // distinct non-zero offset with an exact receipt can restore delta support.
        return runCatching {
            val next=open(part.address,"bytes=1-3")
            try {
                check(next.responseCode==206 && next.getHeaderField("Content-Range")=="bytes 1-3/${part.bytes}")
                check(next.inputStream.use {readLimited(it,3)}.contentEquals(byteArrayOf(75,3,4)))
                part
            } finally { next.disconnect() }
        }.getOrDefault(checked)
    }

    /** Each group shares a single deadline. A hung provider cannot hide a completed alternative. */
    private class Checks(val deadline:Long) : java.io.Closeable {
        private val tasks=java.util.concurrent.ConcurrentLinkedQueue<FutureTask<*>>()
        fun <T> start(block:()->T):FutureTask<T> {
            check(!Thread.currentThread().isInterrupted && System.nanoTime()<deadline)
            return FutureTask<T>{block()}.also {
                tasks.add(it)
                Thread(it,"BYBUS-game-catalog").apply { isDaemon=true }.start()
            }
        }
        fun <T> await(task:FutureTask<T>):T? = try {
            task.get((deadline-System.nanoTime()).coerceAtLeast(0L),TimeUnit.NANOSECONDS)
        } catch (e:InterruptedException) {
            Thread.currentThread().interrupt()
            throw CancellationException("检查已取消")
        } catch (_:java.util.concurrent.TimeoutException) { null }
          catch (_:java.util.concurrent.ExecutionException) { null }
        override fun close() { tasks.forEach { it.cancel(true) } }
    }

    private fun checkPot(current:Long,refresh:Boolean,deadline:Long):GameChannelCheck {
        val short=minOf(deadline,System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(6500))
        val codes=Checks(short).use { pool->
            val page=pool.start { listedCode() }
            val lookup=pool.start { refreshPot(refresh) }
            val listed=pool.await(page)
            val fresh=pool.await(lookup)
            listOfNotNull(listed,fresh).distinct().sortedDescending()
        }
        val item=codes.firstNotNullOfOrNull { code->
            if(Thread.currentThread().isInterrupted || System.nanoTime()>=deadline) null
            else runCatching { probe(code) }.getOrNull()
        } ?: error("暂无完整的 ARM64 安装包")
        return GameChannelCheck(item,item.takeIf { it.code>=current })
    }

    private fun checkSplits(current:Long,bundled:String?,deadline:Long):GameChannelCheck {
        val catalogs=Checks(minOf(deadline,System.nanoTime()+TimeUnit.SECONDS.toNanos(5))).use { pool->
            manifests.map { location-> pool.start { catalogAt(location) } }.mapNotNull { pool.await(it) }
        } + listOfNotNull(bundled)
        val entries=catalogs.distinct().flatMap(SplitGameSource::catalogs)
        val groups=entries.distinct().sortedByDescending { it.code }.groupBy { it.mirror }.values
        // Give each provider a separate attempt. A slow older mirror must not
        // consume the deadline of a set that has already passed all three probes.
        val limit=deadline-TimeUnit.MILLISECONDS.toNanos(250)
        val offers=Checks(limit).use { sources->
            groups.map { releases-> sources.start {
                releases.firstNotNullOfOrNull { item->
                    Checks(limit).use { pool->
                        val parts=item.parts.map { part->pool.start { readable(part) } }.mapNotNull { pool.await(it) }
                        if(parts.size==item.parts.size)item.copy(parts=parts) else null
                    }
                }
            } }.mapNotNull { sources.await(it) }
        }
        val offer=offers.firstOrNull() ?: error("暂无完整的原版分包")
        return GameChannelCheck(offer,offer.takeIf { it.code>=current },offers=offers)
    }

    private fun published(deadline:Long,archive:()->String?):GameRelease? {
        val play=runCatching { PlayListing.version(GameListingHttp.fetch(GameUpdateSource.GooglePlay)) }.getOrNull()
        if(play!=null)return GameRelease.resolve(play,null,null)
        return Checks(deadline).use { pool->
            val tap=pool.start { GameRelease.tapVersion(GameListingHttp.listing(GameRelease.TAP,"TapTap")) }
            val qoo=pool.start { GameRelease.qooVersion(GameListingHttp.listing(GameRelease.QOO,"QooApp")) }
            GameRelease.resolve(null,pool.await(tap),pool.await(qoo),archive())
        }
    }

    fun choose(current: Long, pot: GameChannelCheck?, qoo: GameChannelCheck?): GameChannelCheck {
        val offers = listOfNotNull(qoo, pot).flatMap { it.offers }.filter { it.arm64 }
            .distinct().sortedByDescending { it.code }
        val latest = offers.firstOrNull() ?: error("暂未找到可用的 ARM64 原版，请稍后重试或导入完整安装包。")
        val missing = GameMirror.entries.filter { mirror -> offers.none { it.mirror == mirror } }
        return GameChannelCheck(latest, latest.takeIf { it.code >= current }, missing, offers)
    }

    // A store signal is not a download offer. Only a probed full set can be downloaded.
    @JvmOverloads
    fun check(current:Long,refresh:Boolean=false,bundled:String?=null):GameChannelCheck {
        val deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(15)
        return Checks(deadline).use { pool->
            val pot=pool.start { checkPot(current,refresh,deadline) }
            val qoo=pool.start { checkSplits(current,bundled,deadline) }
            val page=pool.start {
                IndependentArchive.parse(GameListingHttp.listing(IndependentArchive.LISTING,"Uptodown"))
            }
            val release=pool.start { published(deadline) {pool.await(page)?.version} }
            val a=pool.await(pot)
            val b=pool.await(qoo)
            val live=pool.await(release)
            val manual=pool.await(page)
            if(a==null && b==null) {
                val hint=live?.let{"${it.source} 已列出 ${it.name}。"} ?: ""
                throw GameSourcesUnavailable(hint+"直连渠道暂无完整的 64 位包，可稍后重查或导入原包。",
                    manual?.takeIf { it.matches(null,live) })
            }
            choose(current,a,b).copy(published=live,archive=manual)
        }
    }

    private fun openRange(part: GamePart, range: LongRange): java.io.InputStream {
        val c = open(part.address, "bytes=${range.first}-${range.last}")
        try {
            val length = range.last - range.first + 1
            if(c.responseCode==200 || c.responseCode==408 || c.responseCode in 500..599)
                throw IOException("下载站暂时未返回分段数据")
            check(c.responseCode == 206 &&
                c.getHeaderField("Content-Range") == "bytes ${range.first}-${range.last}/${part.bytes}" &&
                (c.contentLengthLong < 0 || c.contentLengthLong == length)) { "下载站未返回指定区间" }
            return object : java.io.FilterInputStream(c.inputStream) {
                override fun close() { try { super.close() } finally { c.disconnect() } }
            }
        } catch (e: Exception) {
            c.disconnect()
            throw e
        }
    }

    fun downloadParts(offer: GameOffer, staging: Path, cancelled: () -> Boolean,
        progress: (Int, Int) -> Unit): List<Path> {
        SplitGameSource.validate(offer)
        requireSpace(staging, offer.size)
        val toDownload = offer.downloadBytes
        val total = ((toDownload + 1048575) / 1048576).toInt().coerceAtLeast(1)
        progress(0, total)
        var complete = 0L
        var reported = 0
        return offer.parts.mapIndexed { index, part ->
            val file = staging.resolve("part-$index.apk")
            fun moved(n: Long) {
                val done = ((complete + n) / 1048576).toInt()
                if (done != reported) { progress(done, total); reported = done }
            }
            if (part.baseFile == null) {
                transfer(file, part.bytes, part.sha256, cancelled, { part.address }, ::moved)
            } else {
                try {
                    requireNotNull(part.delta).assemble(part.baseFile, file, part.sha256, cancelled, ::moved) {
                        openRange(part, it)
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    throw IllegalStateException("增量更新未完成，原副本已保留。可重试或点「切换」选择完整下载。", e)
                }
            }
            complete += part.bytes - part.reusedBytes
            if (complete == toDownload) progress(total, total)
            file
        }
    }

    fun download(offer: GameOffer, file: Path, cancelled: () -> Boolean, progress: (Int,Int) -> Unit) {
        require(offer.arm64 && offer.mirror == GameMirror.AndroidPot && offer.parts.isEmpty())
        requireSpace(file.parent, offer.size)
        val total = ((offer.size + 1048575) / 1048576).toInt()
        progress(0, total)
        transfer(file, offer.size, null, cancelled, { downloadAddress(offer) }) {
            progress((it / 1048576).toInt(), total)
        }
        progress(total, total)
    }

    private fun requireSpace(directory: Path, size: Long) {
        require(size in 1..GamePackageFiles.MAX_BYTES)
        // Android's NIO provider may not implement Files.getFileStore.
        require(directory.toFile().usableSpace > size * 2 + 512L * 1024 * 1024) {
            "剩余空间不足以下载并校验游戏，请腾出空间后重试。"
        }
    }

    private fun transfer(file: Path, size: Long, expected: String?, cancelled: () -> Boolean,
        source: () -> String, onBytes: (Long) -> Unit) {
        val digest = expected?.let { java.security.MessageDigest.getInstance("SHA-256") }
        var written = 0L
        fun checkActive() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw CancellationException("下载已取消")
        }
        // Retry only a bounded number of times. Resume at the first missing byte of this
        // same version. The full APK signatures and version must still pass after assembly.
        for (attempt in 0..2) {
            checkActive()
            try {
                val address = source()
                checkActive()
                val c = open(address, if (written>0) "bytes=$written-" else null)
                try {
                    if (c.responseCode==200) { written=0L; digest?.reset() }
                    else if (c.responseCode==206) {
                        val range=checkedRange(c.getHeaderField("Content-Range"))
                        check(range.first==written && range.last+1==size)
                    } else throw IOException()
                    check(c.contentLengthLong<0 || c.contentLengthLong==size-written)
                    c.inputStream.use { input ->
                        file.toFile().outputStreamForUpdate(written).use { out ->
                            val buf=ByteArray(128*1024)
                            var reported=-1
                            while(true) {
                                checkActive()
                                val n=input.read(buf)
                                if(n<0)break
                                check(n <= size-written)
                                out.write(buf,0,n)
                                digest?.update(buf,0,n)
                                written+=n
                                val done=(written/1048576).toInt()
                                if (done!=reported) { onBytes(written); reported=done }
                            }
                        }
                    }
                    if(written!=size) throw IOException()
                    checkActive()
                    check(digest == null || digest.digest().toLowerHex() == expected)
                    return
                } finally { c.disconnect() }
            } catch (error: CancellationException) { throw error }
            catch (_: IOException) {
                if (attempt==2 || written==size) break
            } catch (_: Exception) { break }
        }
        error("下载未完成或源文件发生变化，请重新检查。原有游戏仍可用。")
    }

    private fun java.io.File.outputStreamForUpdate(offset:Long): java.io.FileOutputStream {
        check(offset==0L || length()==offset)
        return java.io.FileOutputStream(this, offset>0)
    }
}
