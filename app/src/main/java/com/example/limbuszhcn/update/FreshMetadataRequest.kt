package com.example.limbuszhcn.update

import java.net.URI
import java.util.concurrent.atomic.AtomicLong

/** Mutable metadata redirects can be cached despite Cache-Control: no-cache. */
internal object FreshMetadataRequest {
    private val sequence = AtomicLong(System.currentTimeMillis())

    fun address(url: String): String {
        val uri = URI(url)
        require(uri.scheme == "https" && uri.rawQuery == null && uri.rawUserInfo == null && uri.rawFragment == null)
        return "$url?bybus_refresh=${sequence.incrementAndGet()}"
    }

    // Only our single numeric freshness marker may be removed during allow-list checks.
    fun original(url: String): String {
        val query = URI(url).rawQuery ?: return url
        require(query.matches(Regex("bybus_refresh=[0-9]{1,20}")))
        return url.substringBefore('?')
    }
}
