package com.example.limbuszhcn.selfupdate

import org.json.JSONObject

internal data class AppVersionNotes(val versionCode: Long, val versionName: String, val notes: String)

internal object AppUpdateHistory {
    const val URL = "https://raw.githubusercontent.com/gravere/BYBUS/main/docs/update-history.json"
    const val MAX_BYTES = 512 * 1024

    fun parse(text: String): List<AppVersionNotes> {
        require(text.toByteArray().size <= MAX_BYTES)
        val root = JSONObject(text)
        require(root.getInt("schema") == 1)
        val versions = root.getJSONArray("versions")
        require(versions.length() <= 1000)
        val result = (0 until versions.length()).map { i ->
            val entry = versions.getJSONObject(i)
            val code = entry.getLong("versionCode")
            val name = entry.getString("versionName")
            val notes = entry.getString("notes")
            require(code > 0 && name.matches(Regex("v[0-9]+(?:\\.[0-9]+){1,2}")) && notes.length in 1..3000)
            AppVersionNotes(code, name, notes)
        }
        require(result.map { it.versionCode }.distinct().size == result.size)
        return result.sortedByDescending { it.versionCode }
    }

    fun between(history: List<AppVersionNotes>, installed: Long, latest: AppRelease): List<AppVersionNotes> {
        val current = AppVersionNotes(latest.versionCode, latest.versionName, latest.notes)
        return (listOf(current) + history).distinctBy { it.versionCode }
            .filter { it.versionCode <= latest.versionCode && (it.versionCode > installed || it.versionCode == installed && installed == latest.versionCode) }
            .sortedByDescending { it.versionCode }
    }
}
