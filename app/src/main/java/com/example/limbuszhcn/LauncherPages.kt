package com.example.limbuszhcn

/** Page IDs are stable across locale changes and reduced feature builds. */
internal enum class LauncherPage(val id: String, val title: String, val label: String) {
    Home("home", "启动", "启动"),
    Cruise("cruise", "巡航", "巡航与领航"),
    Translation("translation", "汉化源", "汉化源"),
    Coverage("coverage", "覆盖", "汉化覆盖"),
    Ai("ai-translation", "AI 翻译", "AI 翻译"),
    Updates("updates", "更新", "游戏更新"),
    Mods("mods", "Mod", "Mod 与音乐"),
    Orientation("game-orientation", "画面", "游戏画面"),
    Migration("migration", "迁移", "数据迁移"),
    Google("google", "账号", "游戏账号"),
    Icon("desktop-icon", "图标", "桌面图标");

    companion object {
        fun available(cruise: Boolean, mods: Boolean) = entries.filter {
            when (it) {
                Home -> false
                Cruise -> cruise
                Mods -> mods
                else -> true
            }
        }
        fun restore(saved: String?, available: List<LauncherPage>): List<LauncherPage> {
            val catalog = available.associateBy { it.id }
            // The old two quick entries pointed at tabs of one workspace.
            // Keep the user's first position, even with only "helm" pinned.
            return listOf(Home) + (saved ?: Cruise.id).split(',').mapNotNull { id ->
                catalog[if(id=="helm")Cruise.id else id]
            }.distinct()
        }
        fun encode(pages: List<LauncherPage>) = pages.filterNot { it == Home }.distinct().joinToString(",") { it.id }
        fun afterEdit(old: List<LauncherPage>, current: LauncherPage, next: List<LauncherPage>) =
            next.firstOrNull { it !in old } ?: current.takeIf { it in next } ?: Home
    }
}
