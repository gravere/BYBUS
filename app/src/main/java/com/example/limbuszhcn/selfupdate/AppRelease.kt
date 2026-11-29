package com.example.limbuszhcn.selfupdate

import org.json.JSONObject
import java.net.URI

internal object AppReleases {
    const val REPOSITORY = "gravere/BYBUS"
    const val REPOSITORY_ID = "1415176635"
    const val PAGE = "https://github.com/$REPOSITORY/releases/latest"
    private const val API_PATH = "/repositories/$REPOSITORY_ID/releases"
    const val API = "https://api.github.com$API_PATH"
    const val PACKAGE = "io.github.gravere.bybus"
    const val APK = "BYBUS-Android.apk"
    const val MANIFEST = "bybus-app-update.json"
    const val NOTICE = "$PAGE/download/$MANIFEST"
    const val MAX_APK_BYTES = 256L * 1024 * 1024
    const val DELTA_FORMAT = "bybus-copy-v1"
    const val FIRST_DELTA_BUILD = 48L
    const val MAX_DELTAS = 3
    const val REUSE_FORMAT = "bybus-range-v1"
    const val MAX_REUSE_ENTRIES = 32
    const val MIN_REUSE_BYTES = 64L * 1024

    /** Redirects are restricted to HTTPS GitHub release storage, without credentials. */
    fun allowed(url: String): Boolean = runCatching {
        val uri = URI(url)
        if (uri.scheme != "https" || uri.rawUserInfo != null || uri.port !in listOf(-1, 443) || uri.fragment != null) return false
        when (uri.host) {
            "raw.githubusercontent.com" -> com.example.limbuszhcn.update.FreshMetadataRequest.original(url) == AppUpdateHistory.URL
            "api.github.com" -> uri.path == "$API_PATH/latest" ||
                uri.path.matches(Regex("$API_PATH/assets/[1-9][0-9]*"))
            "github.com" -> com.example.limbuszhcn.update.FreshMetadataRequest.original(url) == NOTICE ||
                (uri.rawQuery == null && uri.path.matches(Regex("/$REPOSITORY/releases/download/v[0-9]+(?:\\.[0-9]+){1,2}-build\\.[1-9][0-9]*/(?:${Regex.escape(MANIFEST)}|${Regex.escape(APK)}|BYBUS-update-[1-9][0-9]*-to-[1-9][0-9]*\\.delta)")))
            "release-assets.githubusercontent.com", "objects.githubusercontent.com", "github-releases.githubusercontent.com" -> true
            else -> false
        }
    }.getOrDefault(false)
}

internal data class ReleaseAsset(val id: Long, val name: String, val size: Long, private val publicUrl: String? = null) {
    val url get() = publicUrl ?: "${AppReleases.API}/assets/$id"
}

internal data class AppDelta(val fromVersionCode: Long, val fromSize: Long, val fromSha256: String,
    val sha256: String, val asset: ReleaseAsset)

internal data class ApkReuseEntry(val name: String, val offset: Long, val length: Long, val sha256: String)

internal data class AppRelease(val tag: String, val versionName: String, val versionCode: Long,
    val minSdk: Int, val sha256: String, val apk: ReleaseAsset, val notes: String,
    val deltas: List<AppDelta> = emptyList(), val reuse: List<ApkReuseEntry> = emptyList()) {
    fun newerThan(installed: Long) = versionCode > installed

    companion object {
        /** The release's public manifest is sufficient; Android verifies APK identity and signing. */
        fun fromManifest(manifest: JSONObject): AppRelease {
            val code = noticeVersion(manifest)
            val version = manifest.getString("versionName")
            val tag = "$version-build.$code"
            val size = manifest.getLong("size")
            val url = "https://github.com/${AppReleases.REPOSITORY}/releases/download/$tag/${AppReleases.APK}"
            require(AppReleases.allowed(url))
            return AppRelease(tag, version, code, manifest.getInt("minSdk"),
                manifest.getString("sha256").lowercase(java.util.Locale.ROOT),
                ReleaseAsset(0, AppReleases.APK, size, url), manifest.optString("notes").take(3000),
                reuse = parseReuse(manifest, size))
        }

        fun asset(release: JSONObject, name: String): ReleaseAsset {
            val assets = release.getJSONArray("assets")
            require(assets.length() <= 30) { "发行文件数量异常" }
            val matches = (0 until assets.length()).map(assets::getJSONObject).filter { it.getString("name") == name }
            val raw = requireNotNull(matches.singleOrNull()) { "发行文件不完整，请稍后重试" }
            require(raw.getString("state") == "uploaded") { "发行文件尚未上传完成" }
            return ReleaseAsset(raw.getLong("id"), name, raw.getLong("size")).also {
                require(it.id > 0 && it.size > 0) { "发行文件信息异常" }
            }
        }

        fun parse(release: JSONObject, manifest: JSONObject): AppRelease {
            require(!release.getBoolean("draft") && !release.getBoolean("prerelease")) { "此发行版尚未正式发布" }
            val code = noticeVersion(manifest)
            val version = manifest.getString("versionName")
            val tag = release.getString("tag_name")
            require(code > 0 && version.matches(Regex("v[0-9]+(?:\\.[0-9]+){1,2}")) && tag == "$version-build.$code") {
                "更新版本信息不一致"
            }
            require(manifest.getString("apkName") == AppReleases.APK) { "更新安装包名称异常" }
            val apk = asset(release, AppReleases.APK)
            require(apk.size in 1..AppReleases.MAX_APK_BYTES && apk.size == manifest.getLong("size")) { "安装包大小不一致" }
            val sha = manifest.getString("sha256").lowercase(java.util.Locale.ROOT)
            require(sha.matches(Regex("[a-f0-9]{64}"))) { "缺少有效的安装包校验值" }
            val minSdk = manifest.getInt("minSdk")
            require(minSdk in 26..100) { "系统版本要求异常" }
            return AppRelease(tag, version, code, minSdk, sha, apk,
                manifest.optString("notes").take(3000), parseDeltas(release, manifest, code, apk.size),
                parseReuse(manifest, apk.size))
        }

        /** Public metadata can inform a notice; it never authorizes an APK installation. */
        fun noticeVersion(manifest: JSONObject): Long {
            require(manifest.getInt("schemaVersion") == 1 && manifest.getString("packageName") == AppReleases.PACKAGE) {
                "更新描述不属于 BYBUS"
            }
            val code = manifest.getLong("versionCode")
            require(code > 0 && manifest.getString("versionName").matches(Regex("v[0-9]+(?:\\.[0-9]+){1,2}"))) {
                "更新版本信息不一致"
            }
            require(manifest.getString("apkName") == AppReleases.APK &&
                manifest.getLong("size") in 1..AppReleases.MAX_APK_BYTES && manifest.getInt("minSdk") in 26..100 &&
                manifest.getString("sha256").matches(Regex("[a-fA-F0-9]{64}"))) { "更新描述不完整" }
            return code
        }

        private fun parseReuse(manifest: JSONObject, apkSize: Long): List<ApkReuseEntry> = try {
            val raw = manifest.optJSONObject("reuse")
            if (raw == null || raw.optString("format") != AppReleases.REUSE_FORMAT) emptyList()
            else {
                val list = raw.getJSONArray("entries")
                require(list.length() in 1..AppReleases.MAX_REUSE_ENTRIES)
                var end = 0L
                val names = HashSet<String>()
                (0 until list.length()).map { index ->
                    val item = list.getJSONObject(index)
                    val name = item.getString("name")
                    val offset = item.getLong("offset")
                    val length = item.getLong("length")
                    val sha = item.getString("sha256").lowercase(java.util.Locale.ROOT)
                    require(name.length in 1..512 && name.none { it < ' ' } && names.add(name))
                    require(offset >= end && offset <= apkSize && length >= AppReleases.MIN_REUSE_BYTES && length <= apkSize-offset)
                    require(sha.matches(Regex("[a-f0-9]{64}")))
                    end = offset + length
                    ApkReuseEntry(name, offset, length, sha)
                }
            }
        } catch (_: org.json.JSONException) { emptyList() }
          catch (_: IllegalArgumentException) { emptyList() }

        /** Optional or future patch metadata must never prevent a full APK update. */
        private fun parseDeltas(release: JSONObject, manifest: JSONObject, code: Long, apkSize: Long): List<AppDelta> {
            val list = manifest.optJSONArray("deltas") ?: return emptyList()
            if (list.length() > AppReleases.MAX_DELTAS) return emptyList()
            val parsed = (0 until list.length()).mapNotNull { index ->
                try {
                    val raw = list.getJSONObject(index)
                    if (raw.getString("format") != AppReleases.DELTA_FORMAT) return@mapNotNull null
                    val from = raw.getLong("fromVersionCode")
                    val fromSize = raw.getLong("fromSize")
                    require(from >= AppReleases.FIRST_DELTA_BUILD && from < code)
                    require(fromSize in 1..AppReleases.MAX_APK_BYTES)
                    val name = "BYBUS-update-$from-to-$code.delta"
                    require(raw.getString("name") == name)
                    val patch = asset(release, name)
                    require(patch.size == raw.getLong("size") && patch.size < apkSize * 4 / 5)
                    fun sha(key: String) = raw.getString(key).lowercase(java.util.Locale.ROOT).also {
                        require(it.matches(Regex("[a-f0-9]{64}")))
                    }
                    AppDelta(from, fromSize, sha("fromSha256"), sha("sha256"), patch)
                } catch (_: org.json.JSONException) { null }
                  catch (_: IllegalArgumentException) { null }
            }
            return if (parsed.map { it.fromVersionCode }.distinct().size == parsed.size) parsed else emptyList()
        }
    }
}
