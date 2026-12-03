package com.example.limbuszhcn

/** Only local version labels and a timestamp enter the exported filename. */
internal object DiagnosticArchiveName {
    private val legacy=Regex("limbus-diagnostics-[0-9-]+\\.zip")
    private val current=Regex("BYBUS-[A-Za-z0-9._-]{1,80}_游戏-(?:[A-Za-z0-9._-]{1,80}|未导入|未知)_[0-9]{8}-[0-9]{6}\\.zip")
    fun accepts(name:String)=name.length<=200&&(legacy.matches(name)||current.matches(name))
    fun create(app:String,build:Int,game:String?,gameBuild:Long?,stamp:String):String {
        fun clean(value:String)=value.trim().removePrefix("v").replace(Regex("[^A-Za-z0-9._-]"),"-").take(48)
        val appLabel=clean(app).ifBlank{"unknown"}+"-b$build"
        val gameLabel=if(gameBuild==null)"未导入" else game?.let(::clean)?.takeIf{it.isNotBlank()}
            ?.let{"$it-b$gameBuild"}?:"b$gameBuild"
        return "BYBUS-${appLabel}_游戏-${gameLabel}_$stamp.zip".also {require(accepts(it))}
    }
}
