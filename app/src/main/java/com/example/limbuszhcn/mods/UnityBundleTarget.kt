package com.example.limbuszhcn.mods

/** Preserve the cache owner when present. A filename never proves an owner. */
internal object UnityBundleTarget {
    private val hash=Regex("[0-9a-f]{32}",RegexOption.IGNORE_CASE)
    private val labelled=Regex("""[^/\\]+_([0-9a-f]{32})""",RegexOption.IGNORE_CASE)

    fun normalize(raw:String):String? {
        val stem=if(raw.substringAfterLast('.',"").lowercase() in setOf("bundle","unity3d"))
            raw.substringBeforeLast('.') else raw
        val parts=stem.split('/')
        return when {
            parts.size in 1..2 && parts.all(hash::matches) -> stem.lowercase()
            parts.size==1 -> labelled.matchEntire(stem)?.groupValues?.get(1)?.lowercase()
            else -> null
        }
    }

    fun cache(path:String):String? {
        val parent=path.substringBeforeLast('/',"")
        val version=parent.substringAfterLast('/')
        if(!hash.matches(version))return null
        val owner=parent.substringBeforeLast('/',"").substringAfterLast('/')
        return if(hash.matches(owner))"$owner/$version".lowercase() else version.lowercase()
    }
}
