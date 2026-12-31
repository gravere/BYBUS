package com.example.limbuszhcn.update

import org.json.JSONObject
import java.net.URL

/** A catalog is only a locator. GameApkSet must verify every original APK before import. */
internal data class GamePart(val split: String, val address: String, val bytes: Long, val sha256: String,
    val delta: SplitDelta? = null, val baseFile: java.nio.file.Path? = null) {
    val reusedBytes: Long get() = if (baseFile == null) 0L else requireNotNull(delta).saved
    override fun toString() = "GamePart($split, $bytes)"
}

internal object SplitGameSource {
    const val ASSET = "updates/game-mirrors.json"
    const val CATALOG = "https://raw.githubusercontent.com/gravere/BYBUS/main/app/src/main/assets/$ASSET"
    const val CDN = "https://cdn.jsdelivr.net/gh/gravere/BYBUS@main/app/src/main/assets/$ASSET"
    const val LIMIT = 32 * 1024
    private const val DIR = "/20754/apk/"
    private const val PACKAGE = PlayListing.PACKAGE
    private val required = listOf("base", "UnityDataAssetPack", "config.arm64_v8a")
    private val digest = Regex("[a-f0-9]{64}")
    private val version = Regex("[0-9]{1,6}(?:\\.[0-9]{1,6}){1,3}")
    private val node = Regex("d[0-9]{0,2}\\.qoo-apk\\.com")
    private val apkName = Regex(
        Regex.escape(DIR + PACKAGE) + "-[1-9][0-9]{0,9}-(?:(?:UnityDataAssetPack|config\\.arm64_v8a)-)?[1-9][0-9]{0,9}-[0-9]{10}\\.apk"
    )

    fun allowed(url: URL): Boolean = url.protocol == "https" && url.userInfo == null &&
        url.port in setOf(-1, 443) && url.query == null && url.ref == null &&
        node.matches(url.host) && apkName.matches(url.path)

    /** Older clients only read the top-level QooApp record. A second complete
     * set can be refreshed independently and cannot supply a missing sibling. */
    fun catalogs(json:String):List<GameOffer> {
        if(json.length>LIMIT)return emptyList()
        val root=runCatching{JSONObject(json)}.getOrNull()?:return emptyList()
        return listOfNotNull(
            runCatching{parse(json)}.getOrNull()?.takeIf { it.mirror==GameMirror.QooApp },
            root.optJSONObject("androidPot")?.let { row->runCatching{parse(row.toString())}.getOrNull() }
                ?.takeIf { it.mirror==GameMirror.AndroidPot }
        )
    }

    fun parse(json: String): GameOffer {
        require(json.length <= LIMIT)
        val root = JSONObject(json)
        require(root.get("schema").toString() == "1" && root.getString("package") == PACKAGE)
        val code = root.get("versionCode").toString().toLong()
        val name = root.getString("versionName")
        require(code in 1..Int.MAX_VALUE.toLong() && version.matches(name))
        val entries = root.getJSONArray("parts")
        require(entries.length() == required.size)
        val parts = List(entries.length()) { index ->
            val item = entries.getJSONObject(index)
            val size = item.get("size").toString().toLong()
            val delta = item.optJSONObject("reuse")?.let {
                runCatching { SplitDelta.parse(it, code, size) }.getOrNull()
            }
            GamePart(item.getString("split"), item.getString("url"), size, item.getString("sha256"), delta)
        }
        val mirror=GameMirror.valueOf(root.optString("mirror",GameMirror.QooApp.name))
        val offer = GameOffer(code, name, parts.sumOf { it.bytes }, true, mirror,
            parts = parts.sortedBy { required.indexOf(it.split) })
        validate(offer)
        return offer
    }

    fun validate(offer: GameOffer) {
        require(offer.arm64 && offer.code in 1..Int.MAX_VALUE.toLong() && version.matches(offer.name))
        var archiveFolder:String?=null
        require(offer.parts.map { it.split } == required)
        for (part in offer.parts) {
            val url = URL(part.address)
            val split = if (part.split == "base") "" else part.split + "-"
            require(part.bytes in 1..GamePackageFiles.MAX_BYTES && digest.matches(part.sha256))
            when(offer.mirror) {
                GameMirror.QooApp -> require(allowed(url) && url.path.startsWith("$DIR$PACKAGE-${offer.code}-$split${part.bytes}-"))
                GameMirror.AndroidPot -> {
                    val root="https://dl.androidpot.net/apk/$PACKAGE/${offer.code}/"
                    val folder=part.address.removePrefix(root).substringBefore('/')
                    require(Regex("[a-f0-9]{8}").matches(folder) && (archiveFolder==null||archiveFolder==folder))
                    archiveFolder=folder
                    val suffix=if(part.split=="base")"" else "-${part.split}"
                    require(part.address=="$root$folder/files/$PACKAGE-${offer.code}$suffix.apk")
                }
            }
        }
        require(offer.size == offer.parts.sumOf { it.bytes } && offer.size in 1..GamePackageFiles.MAX_BYTES)
    }

    // Never build a set from separate catalog revisions, even when the advertised version is the same.
    fun best(current: Long, catalogs: List<String>, reachable: (GamePart) -> Boolean): GameChannelCheck {
        val offer = catalogs.mapNotNull { runCatching { parse(it) }.getOrNull() }
            .distinct().sortedByDescending { it.code }
            .firstOrNull { item -> item.parts.all { runCatching { reachable(it) }.getOrDefault(false) } }
            ?: error("暂无完整的原版分包")
        return GameChannelCheck(offer, offer.takeIf { it.code >= current })
    }
}
