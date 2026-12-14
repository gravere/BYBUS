package com.example.limbuszhcn.mods

/** A rollback is a read-only reference. It must never become an installation candidate. */
internal object InstallerBundles {
    data class Entry(val path:String, val target:String, val reference:String?)
    private val layout=Regex(
        """(.*?/)?(Assets/Installation|Assets/Uninstallation|original|patched)/(?:([a-f0-9]{32})/)?([a-f0-9]{32})/__data""",
        RegexOption.IGNORE_CASE
    )
    private data class Row(val path:String,val root:String,val desktop:Boolean,val original:Boolean,
                           val cache:String,val version:String)

    fun find(entries:List<String>):List<Entry> {
        val rows=entries.mapNotNull { path->
            val match=layout.matchEntire(path)?:return@mapNotNull null
            val (root,folder,cache,version)=match.destructured
            val desktop=folder.contains('/')
            if(desktop && cache.isEmpty())return@mapNotNull null
            Row(path,root.lowercase(),desktop,folder.lowercase() in setOf("original","assets/uninstallation"),
                cache.lowercase(),version.lowercase())
        }
        require(rows.isNotEmpty()||entries.none { it.contains("Assets/Uninstallation/",true) }) {
            "安装包只有卸载数据，没有替换资源"
        }
        if(rows.isEmpty())return emptyList()
        val backups=rows.filter { it.original }.groupBy { Triple(it.root,it.desktop,it.version) }
        val installs=rows.filterNot { it.original }
        require(installs.isNotEmpty()) { "安装包只有原始备份，没有替换资源" }
        require(installs.distinctBy{it.version}.size==installs.size) { "安装包对同一缓存版本提供了多个替换资源" }
        return installs.sortedBy{it.path}.map { patch->
            val matches=backups[Triple(patch.root,patch.desktop,patch.version)].orEmpty().filter {
                patch.cache.isEmpty() || it.cache.isEmpty() || it.cache==patch.cache
            }
            require(matches.size<=1) { "同一替换资源对应多个原始备份，请分开导入" }
            Entry(patch.path,patch.version,matches.singleOrNull()?.path)
        }
    }
}
