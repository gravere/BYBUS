package com.example.limbuszhcn.tracking

import com.example.limbuszhcn.selfupdate.UpdateHttpException
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.CancellationException

/**
 * Prefer the upstream's small JSON response. An exhausted REST quota belongs
 * only to that endpoint. The official release page remains independently usable.
 */
internal class ZeroReleaseLookup(
    private val retryFile: Path,
    private val clock: () -> Long = System::currentTimeMillis,
    private val api: () -> String = { fetchProjectJson(ZeroGitHub.API) },
    private val page: () -> String = { ZeroUpstreamRelease.fetch() }
) {
    private var apiRetryAt: Long? = null

    fun latest(): String {
        val now = clock()
        val retry = apiRetryAt ?: runCatching {
            require(Files.size(retryFile) in 1..32)
            String(Files.readAllBytes(retryFile), Charsets.US_ASCII).toLong()
        }.getOrDefault(0L).also { apiRetryAt = it }
        var retryRest=false
        if (retry <= now || retry - now > 86_401_000L) {
            try {
                return validated(api(), now)
            } catch (e: Exception) {
                checkActive(e)
                retryRest=temporary(e)
                if (e is ProjectFetchException && e.issue == ProjectIssue.RateLimited) {
                    val until = e.retryAtMillis?.takeIf { it in (now + 1)..(now + 86_401_000L) }
                        ?: (now + 60_000L)
                    apiRetryAt = until
                    runCatching { writeProjectCache(retryFile, until.toString()) }
                }
            }
        }
        return try {
            validated(page(), clock())
        } catch (e: Exception) {
            checkActive(e)
            // Only transient failures on both transports get one extra request. Keep the
            // same in-flight launch deadline, never retry quota/invalid data or cancellation.
            if(retryRest && temporary(e) && clock()-now in 0L..9_000L) {
                try {
                    Thread.sleep(350)
                    checkActive(e)
                    return validated(api(),clock())
                }catch(last:Exception) {
                    checkActive(last)
                    if(last is ProjectFetchException && last.issue==ProjectIssue.RateLimited){
                        val until=last.retryAtMillis?.takeIf{it in (clock()+1)..(clock()+86_401_000L)}?:(clock()+60_000L)
                        apiRetryAt=until
                        runCatching { writeProjectCache(retryFile,until.toString()) }
                    }
                    if(last is IOException || last is UpdateHttpException)throw last
                    throw ProjectFetchException(ProjectIssue.InvalidData)
                }
            }
            when (e) {
                is IOException, is UpdateHttpException -> throw e
                else -> throw ProjectFetchException(ProjectIssue.InvalidData)
            }
        }
    }

    private fun temporary(error:Exception):Boolean=when(error) {
        is ProjectFetchException -> error.issue==ProjectIssue.Network
        is UpdateHttpException -> error.retryAfterMillis==0L && (error.status==408 || error.status in 500..599)
        is javax.net.ssl.SSLException -> false
        is java.net.SocketTimeoutException -> true
        is java.io.InterruptedIOException -> false
        else -> error is IOException
    }

    private fun checkActive(error: Exception) {
        if (error is CancellationException) throw error
        if (Thread.currentThread().isInterrupted || error is InterruptedException)
            throw CancellationException("汉化检查已取消")
    }

    private fun validated(response: String, now: Long): String {
        val snapshot = GitHubSnapshotCodec.parseResponse(response, now)
        val assets = JSONObject(response).getJSONArray("assets")
        val name = "LimbusLocalize_${snapshot.tag}.7z"
        val file = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
            .single { it.optString("name") == name }
        require(file.getString("browser_download_url") == "${ZeroGitHub.RELEASES}/download/${snapshot.tag}/$name")
        require(file.getString("digest").matches(Regex("sha256:[a-fA-F0-9]{64}")))
        if (file.has("size")) require(file.getLong("size") in 1..1024L * 1024 * 1024)
        if (file.has("state")) require(file.getString("state") == "uploaded")
        return response
    }
}

/** Use the release header only. Commits and release notes have independent timestamps. */
internal object ZeroUpstreamRelease {
    data class Page(val url: String, val text: String)

    fun fetch(read: (String) -> Page = ::read): String {
        val page = read("${ZeroGitHub.RELEASES}/latest")
        val tag = page.url.removePrefix("${ZeroGitHub.RELEASES}/tag/")
        require(tag.matches(Regex("[0-9]{1,18}")) && tag.toLong() > 0)
        val times = Regex("""<relative-time\b[^>]*\bdatetime=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val header = Regex("""\breleased\s+this\s*$""", RegexOption.IGNORE_CASE)
        val candidates = times.findAll(page.text).mapNotNull { match ->
            val value = match.groupValues[1]
            val instant = runCatching { Instant.parse(value) }.getOrNull() ?: return@mapNotNull null
            val before = page.text.substring(maxOf(0, match.range.first - 128), match.range.first)
            instant to header.containsMatchIn(before)
        }.toList()
        val published = (candidates.filter { it.second }.ifEmpty { candidates }).singleOrNull()?.first
            ?: throw IllegalArgumentException("无法确认零协发布时间")
        val assetUrl = "${ZeroGitHub.RELEASES}/expanded_assets/$tag"
        val assets = read(assetUrl)
        require(assets.url == assetUrl)
        val name = "LimbusLocalize_$tag.7z"
        val path = "/LocalizeLimbusCompany/LocalizeLimbusCompany/releases/download/$tag/$name"
        val row = Regex("<li\\b[^>]*>[\\s\\S]*?</li>", RegexOption.IGNORE_CASE).findAll(assets.text)
            .map { it.value }.single { it.contains("href=\"$path\"") }
        val digest = Regex("\\bvalue=\"(sha256:[a-fA-F0-9]{64})\"").findAll(row)
            .map { it.groupValues[1] }.toList().single()
        return JSONObject().apply {
            put("tag_name", tag); put("published_at", published.toString())
            put("html_url", "${ZeroGitHub.RELEASES}/tag/$tag")
            put("draft", false); put("prerelease", false)
            put("assets", JSONArray().put(JSONObject().apply {
                put("name", name); put("browser_download_url", "https://github.com$path"); put("digest", digest)
            }))
        }.toString()
    }

    private fun read(address: String): Page {
        var url = com.example.limbuszhcn.update.FreshMetadataRequest.address(address)
        val deadline = System.nanoTime() + 20_000_000_000L
        repeat(4) {
            val original = com.example.limbuszhcn.update.FreshMetadataRequest.original(url)
            require(original.matches(Regex(Regex.escape(ZeroGitHub.RELEASES) + "/(?:latest|tag/[0-9]{1,18}|expanded_assets/[0-9]{1,18})")))
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false; connection.useCaches = false
                connection.connectTimeout = 5_000; connection.readTimeout = 7_000
                connection.setRequestProperty("Cache-Control", "no-cache")
                connection.setRequestProperty("User-Agent", "BYBUS-PublicUpdates/2")
                connection.setRequestProperty("Accept", "text/html")
                val status = connection.responseCode
                if (status in listOf(301, 302, 303, 307, 308)) {
                    url = URL(URL(url), connection.getHeaderField("Location") ?: throw IOException("发布地址失效")).toString()
                    return@repeat
                }
                if (status != 200) throw UpdateHttpException.fromResponse(status,
                    connection.getHeaderField("X-RateLimit-Remaining"), connection.getHeaderField("X-RateLimit-Reset"),
                    connection.getHeaderField("Retry-After"), connection.getHeaderField("Date"), "", System.currentTimeMillis())
                require(connection.contentLengthLong <= 1024 * 1024)
                val bytes = java.io.ByteArrayOutputStream()
                connection.inputStream.use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        if (Thread.currentThread().isInterrupted || System.nanoTime() > deadline) throw IOException("GitHub 查询超时")
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(bytes.size() + count <= 1024 * 1024)
                        bytes.write(buffer, 0, count)
                    }
                }
                return Page(original, bytes.toString("UTF-8"))
            } finally { connection.disconnect() }
        }
        throw IOException("发布地址跳转过多")
    }
}
