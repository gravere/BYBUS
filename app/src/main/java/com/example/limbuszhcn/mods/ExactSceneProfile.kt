package com.example.limbuszhcn.mods

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/** Bound routes only: naming a cache hash or supplying a loose payload cannot
 * select one of these conversions. A matching author original owns each route. */
internal enum class ExactSceneProfile(
    val archiveId:String,val archiveLabel:String,val format:String,val cache:String,
    val androidKey:String,val suffix:String,val stockSha:String,val outputSha:String
) {
    HIRO(HiroExactScene.OUTER,"希罗作者原始 RAR",HiroExactScene.FORMAT,HiroExactScene.CACHE,HiroExactScene.ANDROID_KEY,HiroExactScene.SUFFIX,HiroExactScene.BASE,HiroExactScene.OUTPUT),
    LEI_HENG(LeiHengExactScene.OUTER,"环鸿作者原始 7z",LeiHengExactScene.FORMAT,LeiHengExactScene.CACHE,LeiHengExactScene.ANDROID_KEY,LeiHengExactScene.SUFFIX,LeiHengExactScene.BASE,LeiHengExactScene.OUTPUT);

    fun sharedRoot(source:Path)=when(this) {
        HIRO -> HiroExactScene.sharedRoot(source)
        LEI_HENG -> LeiHengExactScene.sharedRoot(source)
    }
    fun owns(owner:ModStore.Package,asset:ModStore.Asset)=when(this) {
        HIRO -> HiroExactScene.matches(owner,asset)
        LEI_HENG -> LeiHengExactScene.matches(owner,asset) || LeiHengLowHeapTransport.matches(owner,asset)
    }
    private fun reserves(asset:ModStore.Asset)=when(this){
        HIRO -> HiroExactScene.reserved(asset)
        LEI_HENG -> LeiHengExactScene.reserved(asset)
    }
    fun adapt(version:String,stock:Path,author:Path,out:Path)=when(this) {
        HIRO -> HiroExactScene.adapt(version,stock,author,out)
        LEI_HENG -> LeiHengExactScene.adapt(version,stock,author,out)
    }
    data class Origin(val archiveId:String,val format:String,val androidKey:String,val retainsAuthorOriginal:Boolean=false)
    private fun original()=Origin(archiveId,format,androidKey)
    // A ZIP/7z recompression can change every outer byte. Canonicalize only a
    // single pair of verified resources. The archive name is never evidence.
    internal fun pairedPayload(raw: Path, files: List<String>, entry: InstallerBundles.Entry): Boolean {
        val (version, author, rollback) = when (this) {
            HIRO -> Triple(HiroExactScene.PC_KEY, HiroExactScene.AUTHOR, HiroExactScene.OLD_PC)
            LEI_HENG -> Triple(LeiHengExactScene.PC_KEY, LeiHengExactScene.AUTHOR, LeiHengExactScene.ROLLBACK)
        }
        val install = "Assets/Installation/$cache/$version/__data"
        val original = "Assets/Uninstallation/$cache/$version/__data"
        if (entry.target != version || !entry.path.endsWith(install)) return false
        val prefix = entry.path.removeSuffix(install)
        if (prefix.isNotEmpty() && !prefix.endsWith('/')) return false
        if (entry.reference != prefix + original) return false
        val allowed = setOf(install, original, install.dropLast(4) + "info", original.dropLast(4) + "info",
            "Installer.bat", "Uninstaller.bat", "READ ME.txt", "安装教程.txt")
        if (files.any { !it.startsWith(prefix) || it.removePrefix(prefix) !in allowed }) return false
        fun matches(path: String, sha: String): Boolean {
            val file = raw.resolve(path)
            return path in files && Files.isRegularFile(file, NOFOLLOW_LINKS) && ModStore.digest(file) == sha
        }
        return matches(entry.path, author) && matches(prefix + original, rollback)
    }

    companion object {
        // An app update may carry the exact same cache. These builds still
        // require the unique Android root, cache version, original bytes,
        // author bytes, object graph and the complete read-back digest.
        fun supportsBuild(version:String)=version=="511" || version=="514"

        fun candidate(source:Path,raw:Path,entries:List<String>,layout:List<InstallerBundles.Entry>):Origin? = when {
            LeiHengLowHeapTransport.candidate(source,raw,entries,layout) ->
                Origin(LeiHengLowHeapTransport.ZIP_SHA,LeiHengLowHeapTransport.FORMAT,LEI_HENG.androidKey,true)
            HiroExactScene.candidate(source,raw,entries,layout) -> HIRO.original()
            LeiHengExactScene.candidate(source,raw,entries,layout) -> LEI_HENG.original()
            else -> layout.singleOrNull()?.let { pair ->
                ExactSceneProfile.entries.singleOrNull { it.pairedPayload(raw, entries, pair) }?.original()
            }
        }
        fun reserved(asset:ModStore.Asset):ExactSceneProfile? {
            if(asset.kind!=ModStore.Kind.BUNDLE)return null
            val version=UnityBundleTarget.normalize(asset.target)?.substringAfterLast('/')?:asset.target
            val canonical=if(asset.target==version)asset else asset.copy(target=version)
            return entries.singleOrNull{it.reserves(canonical)}
        }
        fun forOutput(digest:String)=entries.singleOrNull{it.outputSha==digest}
        fun identified(packageId:String,format:String)=
            if(LeiHengLowHeapTransport.ownsIdentity(packageId,format)) LEI_HENG
            else entries.singleOrNull{it.archiveId==packageId && it.format==format}
        fun exportNotice(owner:ModStore.Package):String? =
            if(LeiHengLowHeapTransport.ownsIdentity(owner.id,owner.format))
                "请保留已核对的低内存派生 ZIP，其中原样保留作者 7z。不会创建无法恢复的转换后 ZIP。"
            else identified(owner.id,owner.format)?.let {
                "请保留${it.archiveLabel}或含完整替换和回滚文件的原始压缩包。转换后的 BYBUS ZIP 不能还原整包，不会创建导出文件。"
            }
    }
}
