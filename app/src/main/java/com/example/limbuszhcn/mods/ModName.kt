package com.example.limbuszhcn.mods

/** The manifest name, the export suggestion and the resource identity are distinct.
 * Do not truncate a title to make it fit a row, a UTF-16 boundary or a filename. */
internal object ModName {
    private const val MAX_POINTS=512
    private const val EXT=".bybus-mod.zip"

    fun checked(s:String):String {
        require(s.isNotBlank() && s.none {it.isISOControl()}){"模组名称不能为空或包含控制字符"}
        require(s.codePointCount(0,s.length)<=MAX_POINTS){"模组名称超过 512 个字符，请缩短清单中的名称"}
        return s
    }
    fun withNote(title:String,note:String):String {
        val full=title+note
        return if(full.codePointCount(0,full.length)<=MAX_POINTS)full else title
    }

    // Called only after the content ID matched and only for the old skin importer.
    fun restoresLegacyCut(stored:String,incoming:String):Boolean {
        if(stored.length!=120 || incoming.length<=120)return false
        if(incoming.startsWith(stored))return true
        return incoming[119].isHighSurrogate() && incoming[120].isLowSurrogate() &&
            stored.last() in listOf('?','\uFFFD') && incoming.startsWith(stored.dropLast(1))
    }

    fun exportFile(title:String,id:String):String {
        val base=title.map { if(it in "\\/:*?\"<>|" || it.isISOControl())'_' else it }
            .joinToString("").trim(' ','.').ifBlank{"BYBUS-Mod"}
        if((base+EXT).toByteArray(Charsets.UTF_8).size<=240)return base+EXT
        val end="-"+id.take(8)+EXT
        val remaining=240-end.length
        var used=0
        var stop=0
        while(stop<base.length){
            val cp=base.codePointAt(stop)
            val bytes=when{cp<128->1;cp<2048->2;cp<65536->3;else->4}
            if(used+bytes>remaining)break
            stop+=Character.charCount(cp)
            used+=bytes
        }
        return base.substring(0,stop)+end
    }
}
