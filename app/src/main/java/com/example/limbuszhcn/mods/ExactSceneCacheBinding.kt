package com.example.limbuszhcn.mods

import org.json.JSONObject
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

/** A qualified source is one real, registered Android Shared cache file. The
 * presence and ownership of the target in every other registered Shared root
 * is rechecked, not inferred from a prior activation's one successful digest. */
internal object ExactSceneCacheBinding {
    const val VERSION=1
    const val FIELD="exactSceneSource"
    private const val MAX_ROOTS=32

    private fun looksLikeShared(root:Path)=root.isAbsolute && root.normalize()==root &&
        root.fileName?.toString()=="Shared" && root.parent?.fileName?.toString()=="UnityCache" &&
        root.parent?.parent?.fileName?.toString() in setOf("files","cache")

    // A missing path in a registered empty cache is normal. An IO error, link,
    // or unexpected file type is not evidence that there is no other owner.
    private fun read(path:Path):BasicFileAttributes? =
        try { Files.readAttributes(path,BasicFileAttributes::class.java,NOFOLLOW_LINKS) }
        catch (_:NoSuchFileException) { null }

    private fun rootedSource(profile:ExactSceneProfile,root:Path):Path? {
        if(!looksLikeShared(root))return null
        val bucket=root.resolve(profile.cache)
        val version=bucket.resolve(profile.androidKey)
        val data=version.resolve("__data")
        for(dir in listOf(root,bucket,version)) {
            val info=read(dir) ?: return null
            require(info.isDirectory && !info.isSymbolicLink) { "游戏缓存目录的归属无法核对" }
        }
        val info=read(data) ?: return null
        require(info.isRegularFile && !info.isSymbolicLink && root.toRealPath()==root &&
            data.toRealPath()==data) { "游戏缓存文件的归属无法核对" }
        return data
    }

    fun unique(profile:ExactSceneProfile,registered:List<Path>):Path {
        require(registered.size<=MAX_ROOTS) { "游戏缓存来源过多，无法确认唯一原版" }
        val possible=registered.distinct().mapNotNull { rootedSource(profile,it) }
        require(possible.size==1) {
            if(possible.isEmpty()) "已登记的安卓缓存没有可核对的原版资源"
            else "在多个安卓缓存中找到同编号资源，未替换"
        }
        // The registered /cache roots participate in ambiguity checks only.
        // Seeing a file there does not qualify a previously unsupported route.
        return possible.single().also { source ->
            require(profile.sharedRoot(source) in registered) { "原版资源不在已核对的 files/UnityCache/Shared 缓存中" }
        }
    }

    // Previously persisted exact outputs lack this policy field. They must
    // never fall through to the ordinary suffix-only compatibility path.
    fun requiresCanonical(row:JSONObject)=
        row.has(FIELD) || ExactSceneProfile.forOutput(row.optString("sha256"))!=null

    fun describes(row:JSONObject,profile:ExactSceneProfile,path:Path):Boolean =
        row.optString(FIELD)==profile.name && row.optString("kind")=="bundle" &&
            row.optString("sha256")==profile.outputSha && row.optString("sourceHash")==profile.stockSha &&
            row.optString("suffix")==profile.suffix && row.optBoolean("sceneRestart") &&
            !row.optBoolean("preparedWholeQa") && !row.has("appearanceUnit") &&
            row.optString("source")==path.toString()

    /** No implicit guest-to-host mapping. If Unity gives an unproven string,
     * the caller uses stock. This does not alter JNI, CRC/offset or raw access. */
    fun forManagedRead(row:JSONObject,registered:List<Path>,request:String):Path? = runCatching {
        val profile=ExactSceneProfile.forOutput(row.optString("sha256")) ?: return null
        // Cheap reject before filesystem reads. Require the actual spelling
        // used for the known canonical file, not merely an equivalent suffix.
        if(row.optString("source").replace('\\','/')!=request)return null
        val source=unique(profile,registered)
        source.takeIf { describes(row,profile,it) }
    }.getOrNull()
}
