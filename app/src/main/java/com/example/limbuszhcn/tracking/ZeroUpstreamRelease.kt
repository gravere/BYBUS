package com.example.limbuszhcn.tracking

import com.example.limbuszhcn.selfupdate.UpdateHttpException
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Read the upstream publication itself, without a shared REST quota or a scheduled mirror. */
internal object ZeroUpstreamRelease {
    data class Page(val url: String, val text: String)

    fun fetch(read: (String) -> Page = ::read): String {
        val page = read("${ZeroGitHub.RELEASES}/latest")
        val tag = page.url.removePrefix("${ZeroGitHub.RELEASES}/tag/")
        require(tag.matches(Regex("[0-9]{1,18}")) && tag.toLong() > 0)
        val dates = Regex("<relative-time\\b[^>]*\\bdatetime=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
            .findAll(page.text).map { it.groupValues[1] }.toList()
        require(dates.size == 1) { "无法确认零协发布时间" }
        val assets = read("${ZeroGitHub.RELEASES}/expanded_assets/$tag")
        val name = "LimbusLocalize_$tag.7z"
        val path = "/LocalizeLimbusCompany/LocalizeLimbusCompany/releases/download/$tag/$name"
        val row = Regex("<li\\b[^>]*>[\\s\\S]*?</li>", RegexOption.IGNORE_CASE).findAll(assets.text)
            .map { it.value }.single { it.contains("href=\"$path\"") }
        val digest = Regex("\\bvalue=\"(sha256:[a-fA-F0-9]{64})\"").findAll(row)
            .map { it.groupValues[1] }.toList().single()
        return JSONObject().apply {
            put("tag_name", tag); put("published_at", dates.single())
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
