package com.example.limbuszhcn.mods

import com.example.limbuszhcn.storage.AtomicFiles
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.Properties
import java.util.UUID

/** One atomic, backwards-readable queue per game scene. An active player never writes the user's selection. */
internal class LobbyMusicStore(private val root: Path) {
    data class Track(val title:String,val file:Path)
    data class Library(val tracks:List<Track> = emptyList(),val selected:Track?=null,
                       val enabled:Boolean=false,val ordered:Boolean=false)
    private val current get() = root.resolve("song.properties")
    private fun read()=if(Files.isRegularFile(current,NOFOLLOW_LINKS)) AtomicFiles.readProperties(current) else Properties()
    private fun track(p:Properties,prefix:String):Track? {
        val name=p.getProperty(prefix+"file","")
        if(!fileName.matches(name))return null
        val file=root.resolve(name)
        if(!Files.isRegularFile(file,NOFOLLOW_LINKS)||!AudioModImport.isPcm16Wave(file))return null
        return Track(p.getProperty(prefix+"title","自定义音乐"),file)
    }
    private fun library(p:Properties):Library {
        val active=track(p,"")
        val count=p.getProperty("count")?.toIntOrNull()?.coerceIn(0,MAX)?:0
        val saved=(0 until count).mapNotNull { track(p,"$it.") }
        val tracks=(saved+listOfNotNull(active)).distinctBy { it.file }
        return Library(tracks,active?:tracks.firstOrNull(),active!=null && p.getProperty("enabled")=="true",p.getProperty("ordered")=="true")
    }
    fun list():Library=synchronized(lock){ library(read()) }
    fun load():Track?=synchronized(lock){runCatching { track(read(),"") }.getOrNull()}
    fun enabled()=activeFile()!=null
    fun activeFile():Path?=synchronized(lock) { runCatching {
        val p=read()
        if(p.getProperty("enabled")=="true")track(p,"")?.file else null
    }.getOrNull() }

    /** Only an exact live queue member is eligible. No path supplied by a caller is opened. */
    fun nextAfter(playing:String):Path?=synchronized(lock) { runCatching {
        val p=read()
        if(p.getProperty("enabled")!="true"||p.getProperty("ordered")!="true")return@runCatching null
        val queue=library(p)
        val at=queue.tracks.indexOfFirst { it.file.toString()==playing }
        if(!queue.enabled||at<0||queue.tracks.size<2)null else queue.tracks[(at+1)%queue.tracks.size].file
    }.getOrNull() }

    private fun save(q:Library,previous:Properties) {
        val chosen=q.selected
        if(chosen==null){require(q.tracks.isEmpty());Files.deleteIfExists(current);ExtensionRefresh.notify(root.parent);return}
        require(chosen in q.tracks && q.tracks.size<=MAX)
        val out=Properties()
        fun record(track:Track,prefix:String) {
            out.setProperty(prefix+"file",track.file.fileName.toString())
            out.setProperty(prefix+"title",track.title)
        }
        record(chosen,"")
        out.setProperty("enabled",q.enabled.toString())
        out.setProperty("ordered",q.ordered.toString())
        out.setProperty("count",q.tracks.size.toString())
        q.tracks.forEachIndexed { i,t->
            record(t,"$i.")
            val key="hash."+t.file.fileName
            previous.getProperty(key)?.let { out.setProperty(key,it) }
        }
        AtomicFiles.properties(current,out)
        ExtensionRefresh.notify(root.parent)
    }
    private fun change(t:Track,transform:(Library,Int)->Library):Boolean=synchronized(lock) {
        val props=read()
        val q=library(props)
        val at=q.tracks.indexOf(t)
        if(at<0)return@synchronized false
        val result=transform(q,at)
        if(q!=result)save(result,props)
        if(t !in result.tracks)runCatching { Files.deleteIfExists(t.file) }
        true
    }
    fun setEnabled(track:Track,enabled:Boolean):Boolean=synchronized(lock) {
        if(load()!=track)return@synchronized false
        change(track){q,_->q.copy(enabled=enabled)}
    }
    fun choose(t:Track)=change(t){q,_->q.copy(selected=t)}
    fun sequence(t:Track,ordered:Boolean)=change(t){q,_->q.copy(ordered=ordered)}
    fun move(t:Track,step:Int)=change(t){q,i->
        val next=q.tracks.toMutableList()
        next.removeAt(i);next.add((i+step).coerceIn(0,next.size),t)
        q.copy(tracks=next)
    }
    fun remove(t:Track)=change(t){q,i->
        val left=q.tracks-t
        q.copy(tracks=left,selected=if(t==q.selected)left.getOrNull(i)?:left.firstOrNull() else q.selected)
    }
    fun append(input:InputStream,title:String,convert:(Path,Path)->Unit):Track=put(input,title,false,convert)
    /** Legacy single-file action only replaces its selected item, never a newly appended list. */
    fun import(input:InputStream,title:String,convert:(Path,Path)->Unit):Track=put(input,title,true,convert)
    private fun put(input:InputStream,title:String,replace:Boolean,convert:(Path,Path)->Unit):Track=input.use { source->
        Files.createDirectories(root)
        val stage=Files.createTempDirectory(root,"import-")
        val out=root.resolve("song-${UUID.randomUUID()}.wav")
        var committed=false
        try {
            val src=stage.resolve("source")
            ModStore.copyBounded(source,src,ModStore.MAX_FILE)
            val wav=stage.resolve("prepared.wav")
            if(AudioModImport.isPcm16Wave(src)) Files.move(src,wav) else convert(src,wav)
            require(AudioModImport.isPcm16Wave(wav)&&Files.size(wav)<=ModStore.MAX_FILE){"转换后单首上限为 256 MiB"}
            val name=title.filterNot { it.isISOControl()||Character.getType(it)==Character.FORMAT.toInt() }
                .trim().take(100).ifBlank{"自定义音乐"}
            val hash=ModStore.digest(wav)
            synchronized(lock) {
                val props=read()
                val q=library(props)
                val old=q.selected.takeIf { replace }
                val left=q.tracks.filterNot { it==old }
                left.firstOrNull {
                    val key="hash."+it.file.fileName
                    val value=props.getProperty(key)?:ModStore.digest(it.file).also { v->props.setProperty(key,v) }
                    value==hash
                }?.let { return@synchronized it }
                require(left.size<MAX){"每个场景最多保留 $MAX 首"}
                val t=Track(name,out)
                AtomicFiles.move(wav,out)
                props.setProperty("hash."+out.fileName,hash)
                save(q.copy(tracks=left+t,selected=if(replace||q.selected==null)t else q.selected),props)
                committed=true
                old?.let { runCatching {Files.deleteIfExists(it.file)} }
                t
            }
        } finally {
            if(!committed) Files.deleteIfExists(out)
            AtomicFiles.deleteOwnedTree(root,stage)
        }
    }
    fun remove()=synchronized(lock) {
        val tracks=list().tracks
        Files.deleteIfExists(current)
        ExtensionRefresh.notify(root.parent)
        tracks.forEach {Files.deleteIfExists(it.file)}
    }
    private companion object {
        val lock=Any()
        const val MAX=32
        val fileName=Regex("song-[a-f0-9-]{36}\\.wav")
    }
}
