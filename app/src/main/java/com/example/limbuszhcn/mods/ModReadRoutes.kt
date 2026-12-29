package com.example.limbuszhcn.mods

import java.util.concurrent.ConcurrentHashMap

/**
 * A read takes one immutable generation, not a mutable path. Publishing a new
 * generation never changes a stream already handed to Unity or FMOD. The host
 * prunes old generations only after the guest exits.
 */
internal class ModReadRoutes(first: ModLiveGeneration.Selection, private val qa: Boolean) {
    internal class Route(val state:ModLiveGeneration.Selection, qa:Boolean) {
        val runtime=state.runtime
        val scenes=SceneBundleLaunchPin(runtime)
        val battle=BattleBundleLaunchPin(runtime,qa)
        val voice=VoiceBankLaunchPin(runtime)
        private val banks=ConcurrentHashMap.newKeySet<String>()
        private val bundles=ConcurrentHashMap.newKeySet<String>()
        fun noteBank(file:String?)=file?.also { banks.add(it) }
        fun noteBundle(file:String?)=file?.also { bundles.add(it) }
        val voiceReads get()=banks.size
        val bundleReads get()=bundles.size
        val appearanceReads get()=runtime?.requestedAppearanceCount?:0
    }

    @Volatile var active = Route(first,qa)
        private set

    // Only an outstanding *pair* can outlive the active selection. Do not let
    // a single bank request hold a whole Mod library or its texture cache.
    private data class Half(val sample:Boolean, val pair:VoiceFilePair?)
    private val halves=object:LinkedHashMap<String,Half>(32,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Half>?)=size>128
    }

    @Synchronized fun publish(state:ModLiveGeneration.Selection):Route {
        if(active.state===state)return active
        if(!state.accepted)halves.clear()
        return Route(state,qa).also { active=it }
    }

    fun voice(path:String):String? {
        if(path.length>4096||!path.endsWith(".bank")||path.contains("..")||'\\' in path)return null
        val sample=path.endsWith(".assets.bank")
        val family=path.removeSuffix(if(sample)".assets.bank" else ".bank")
        val route:Route
        val owner:VoiceFilePair?
        val fresh:VoiceFilePair?
        synchronized(this) {
            route=active
            fresh=route.runtime?.voicePair(family)
            val pending=halves.remove(family)
            // A repeated request for the same half is a new load. A counterpart
            // completes the previous pair even if several selections intervened.
            if(pending!=null && pending.sample!=sample) {
                owner=pending.pair
            } else {
                owner=fresh
                halves[family]=Half(sample,owner)
            }
        }
        // A stand-alone Android sample patch has no replacement metadata. Its
        // compiler has already checked the supplied audio against the original.
        if(owner==null && fresh==null)return route.noteBank(route.voice.read(path))
        val file=owner?.resolve(sample)
        return if(fresh===owner)route.noteBank(file) else file
    }

    fun bundle(path:String):String? {
        val route=active
        return route.noteBundle(route.scenes.managedRead(path,route.runtime))
    }

    fun appearance(path:String):String? {
        val route=active
        return route.noteBundle(route.runtime?.appearanceRead(path))
    }

    fun cached(path:String):String? {
        val route=active
        if(route.runtime?.hasAppearanceAt(path)==true)return route.noteBundle(route.runtime.appearanceRead(path))
        return route.noteBundle(route.scenes.read(path,route.runtime){route.battle.cacheRead(path,route.runtime)})
    }
}

/** Only retain two verified descriptors, never the rest of a previous generation. */
internal class VoiceFilePair(
    val suffix:String,
    private val info:BoundVoiceFile,
    private val samples:BoundVoiceFile
) {
    @Volatile private var rejected=false
    fun resolve(sample:Boolean):String? {
        if(rejected)return null
        val meta=info.read()
        val pcm=samples.read()
        if(meta==null || pcm==null) { rejected=true;return null }
        return if(sample)pcm else meta
    }
}

internal class BoundVoiceFile(directory:java.nio.file.Path, row:org.json.JSONObject) {
    private val path=java.nio.file.Paths.get(row.getString("source"))
    private val file=directory.resolve(row.getString("file"))
    private val size=row.getLong("sourceSize")
    private val stamp=row.getLong("sourceModified")
    private val hash=row.getString("sourceHash")
    private val verified by lazy { ModStore.digest(path)==hash }
    fun read():String? = runCatching {
        if(!java.nio.file.Files.isRegularFile(path,java.nio.file.LinkOption.NOFOLLOW_LINKS) ||
            !java.nio.file.Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS) ||
            java.nio.file.Files.size(path)!=size ||
            java.nio.file.Files.getLastModifiedTime(path,java.nio.file.LinkOption.NOFOLLOW_LINKS).toMillis()!=stamp ||
            !verified)null else file.toString()
    }.getOrNull()
}

internal fun voicePairs(directory:java.nio.file.Path,resources:List<org.json.JSONObject>):List<VoiceFilePair> {
    val banks=resources.filter{it.optString("kind")=="bank"}.groupBy{it.getString("suffix")}
    return banks.mapNotNull { (suffix,rows) ->
        if(!suffix.endsWith(".bank") || suffix.endsWith(".assets.bank"))return@mapNotNull null
        val key=suffix.removeSuffix(".bank")
        val meta=rows.singleOrNull()?:return@mapNotNull null
        val samples=banks[key+".assets.bank"]?.singleOrNull()?:return@mapNotNull null
        VoiceFilePair(key,BoundVoiceFile(directory,meta),BoundVoiceFile(directory,samples))
    }
}
