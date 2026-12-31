package com.example.limbuszhcn.update

import org.json.JSONArray
import org.json.JSONObject

/** Store listings can report newer versions. They never authorize downloads or imports. */
internal data class GameRelease(val name:String, val source:String) {
    fun newerThan(other:String?) = (GameVersion.compare(name,other) ?: 0)>0

    companion object {
        const val QOO = "https://apps.qoo-app.com/en/app/20754"
        const val TAP = "https://www.taptap.io/app/226927"
        private val appJson=Regex("""<script\b[^>]*\btype=["']application/ld\+json["'][^>]*>(.*?)</script\s*>""",
            setOf(RegexOption.IGNORE_CASE,RegexOption.DOT_MATCHES_ALL))
        private val tapJson=Regex("""<script\b[^>]*\bid=["']__NUXT_DATA__["'][^>]*>([^<]+)</script\s*>""",RegexOption.IGNORE_CASE)
        fun qooVersion(html:String):String {
            require(html.length<=PlayListing.MAX_BYTES)
            val app=appJson.findAll(html).take(24).mapNotNull { entry->
                runCatching{JSONObject(entry.groupValues[1])}.getOrNull()
            }.single { it.optString("@type")=="MobileApplication" && it.optString("url")==QOO &&
                it.optString("name")=="Limbus Company" && it.optString("operatingSystem").startsWith("Android") }
            return app.getString("softwareVersion").also { require(GameVersion.valid(it)) }
        }

        /** Follow the app's own Android release record. Ignore similar titles, ads and comments. */
        fun tapVersion(html:String):String {
            require(html.length<=PlayListing.MAX_BYTES)
            val json=JSONArray(requireNotNull(tapJson.find(html)).groupValues[1])
            require(json.length() in 1..50000)
            fun JSONObject.ref(key:String)=json.get(get(key) as Int)
            val app=(0 until json.length()).mapNotNull(json::optJSONObject).single {
                it.has("identifier") && it.has("download") && it.has("platform") &&
                    runCatching { it.ref("identifier")==PlayListing.PACKAGE && it.ref("platform")=="android" &&
                        it.ref("action")=="download" }.getOrDefault(false)
            }
            val record=app.ref("download") as JSONObject
            val apk=record.ref("apk") as JSONObject
            val code=(apk.ref("version_code") as Number).toLong()
            val name=apk.ref("version_name") as String
            val prefix="${PlayListing.PACKAGE}-$code"
            require(code in 1..Int.MAX_VALUE.toLong() && GameVersion.valid(name) && apk.ref("name")=="$prefix.apk")
            val splits=record.ref("splits") as JSONArray
            require(splits.length() in 2..GameApkSet.MAX_APKS)
            val names=(0 until splits.length()).map {
                json.getJSONObject(splits.getInt(it)).ref("name") as String
            }
            require("$prefix.config.arm64_v8a.apk" in names && "$prefix.UnityDataAssetPack.apk" in names)
            return name
        }

        // Google Play is authoritative. With Play unavailable use agreement between two stores,
        // so an unrelated recommendation or one bad third-party listing cannot block an update.
        fun resolve(play:String?,tap:String?,qoo:String?,archive:String?=null):GameRelease? {
            val match=listOf("TapTap" to tap,"QooApp" to qoo,"Uptodown" to archive)
                .filter { GameVersion.valid(it.second) }.groupBy { it.second!! }.entries
                .singleOrNull { it.value.size>=2 }
            val stores=match?.let { GameRelease(it.key,it.value.joinToString("、"){row->row.first}) }
            if(GameVersion.valid(play) && stores?.newerThan(play)!=true)return GameRelease(play!!,"Google Play")
            return stores
        }
    }
}
