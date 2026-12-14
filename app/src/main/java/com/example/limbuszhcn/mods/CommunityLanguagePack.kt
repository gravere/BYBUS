package com.example.limbuszhcn.mods

import java.nio.file.Files
import java.nio.file.Path

/** The PC custom-language layout is data-only: don't import native fonts, scripts or configs. */
internal object CommunityLanguagePack {
    private const val MAIN = "MainUIText.json"
    private const val TIPS = "BattleHint.json"
    private val table = Regex("[A-Za-z0-9_-]{1,140}[.]json")
    private val prefixedTable = Regex("(EN|JP|KR)_.*")
    private val tableFolders = setOf("StoryData", "PersonalityVoiceDlg", "RPGSystem", "BattleAnnouncerDlg", "BgmLyrics", "EGOVoiceDig")

    fun entries(raw: Path, names: List<String>): List<Pair<String, String>> {
        val groups = names.groupBy { it.substringBeforeLast('/', "") }
        val candidates = groups.filter { (parent, paths) ->
            val parts = parent.split('/')
            val langIndex = parts.indexOfLast { it.equals("Lang", ignoreCase = true) }
            val isLanguageRoot = if (langIndex != -1) langIndex == parts.lastIndex - 1
                else parts.none { it.equals("Localize", ignoreCase = true) }
            if (!isLanguageRoot) false else {
                val filenames = paths.map { it.substringAfterLast('/') }.toSet()
                MAIN in filenames && TIPS in filenames
            }
        }
        require(candidates.size <= 1) { "压缩包包含多个社区语言目录，请逐个导入" }
        val rootPath = candidates.keys.singleOrNull() ?: return emptyList()
        val prefix = if (rootPath.isEmpty()) "" else "$rootPath/"
        val result = names.asSequence().filter { it.startsWith(prefix) }.sorted().mapNotNull { path ->
            val relative = path.removePrefix(prefix)
            val parts = relative.split('/')
            val filename = parts.last()
            if (parts.size > 2 || (parts.size == 2 && parts.first() !in tableFolders)) return@mapNotNull null
            if (!table.matches(filename) || prefixedTable.matches(filename)) return@mapNotNull null
            val file = raw.resolve(ModStore.safePath(path))
            require(Files.size(file) <= 4 * 1024 * 1024) { "社区语言单个文本表超过大小上限" }
            val root = ModStore.readObject(file)
            val rows = root.optJSONArray("dataList") ?: return@mapNotNull null
            if (rows.length() == 0) return@mapNotNull null
            // The native file identity (table + id) remains authoritative. JP is the
            // existing neutral fallback; this doesn't switch the game's active locale.
            val subdirectory = if (parts.size == 2) parts.first() + "/" else ""
            path to ("jp/" + subdirectory + "JP_$filename")
        }.toList()
        val targets = result.map { it.second }.toSet()
        require("jp/JP_$MAIN" in targets && "jp/JP_$TIPS" in targets) { "社区语言主界面或加载提示表无有效数据" }
        return result
    }
}
