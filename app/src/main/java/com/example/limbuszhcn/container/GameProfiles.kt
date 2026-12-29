package com.example.limbuszhcn.container

import android.content.Context
import com.example.limbuszhcn.automation.CruiseSettings
import com.example.limbuszhcn.storage.AtomicFiles
import com.lody.virtual.os.VEnvironment
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.util.Properties
import java.util.UUID

internal enum class LoginChannel(val title:String) { Original("原有登录"), Google("Google"), Apple("Apple"), Guest("游客") }
internal data class GameProfile(val id:String,val name:String,val channel:LoginChannel)
internal data class GameProfiles(val active:String,val all:List<GameProfile>)
internal data class ProfileAction(val expected:String,val target:String?,val name:String="",val channel:LoginChannel=LoginChannel.Original,
    val remove:GameProfile?=null)

/** Only opaque game-owned directories change places. No token is decoded, serialized or
 * passed to BYBUS sharing, diagnostics or the desktop game. Always under OperationLock. */
internal class GameProfilesStore(private val root:Path, private val live:Map<String,Path>,
    private val preferences:(String,String,Boolean)->Unit={_,_,_->}) {
    private val index=root.resolve("profiles.properties")
    private val journal=root.resolve("moving.properties")
    private fun valid(id:String)=id=="original" || runCatching {UUID.fromString(id).toString()==id}.getOrDefault(false)
    private fun catalog():Properties=if(Files.notExists(index,NOFOLLOW_LINKS)) Properties().apply {
        setProperty("active","original")
        setProperty("name.original","当前账号")
        setProperty("channel.original",LoginChannel.Original.name)
    } else AtomicFiles.readProperties(index)
    fun list():GameProfiles {
        val p=catalog()
        val rows=p.stringPropertyNames().filter {it.startsWith("name.")}.sorted().map {
            val id=it.removePrefix("name.")
            require(valid(id))
            GameProfile(id,p.getProperty(it),LoginChannel.valueOf(p.getProperty("channel.$id")))
        }
        return GameProfiles(p.getProperty("active"),rows).also { data-> require(rows.any {it.id==data.active}) }
    }
    private fun entries(group:String,dir:Path):List<String> {
        if(Files.notExists(dir,NOFOLLOW_LINKS))return emptyList()
        require(Files.isDirectory(dir,NOFOLLOW_LINKS))
        val allowed=when(group) {
            "teams"->setOf("profiles.json","presets.json","unused-defaults.json")
            "runtime"->setOf("inventory.json","formations.json","snapshot.json","cruise.json","task-history.json",
                "formation-names.json","input.json","input-result.json","observation-catalog.json","routes.json")
            else->setOf("shared_prefs","databases","no_backup","app_webview","app_flutter")
        }
        val paths=allowed.filter{ Files.exists(dir.resolve(it),NOFOLLOW_LINKS) }.toMutableList()
        if(group!="teams" && group!="runtime")for(parent in listOf("files","cache")) {
            val base=dir.resolve(parent)
            if(Files.notExists(base,NOFOLLOW_LINKS))continue
            require(Files.isDirectory(base,NOFOLLOW_LINKS))
            Files.newDirectoryStream(base).use { items->items.forEach { file->
                val name=file.fileName.toString()
                if(name !in setOf("Assets","UnityCache","il2cpp","il2cpp_data","AssetBundles","Unity"))
                    paths.add("$parent/$name")
            }}
        }
        return paths
    }
    private fun vault(id:String,group:String)=root.resolve(id).resolve(group)
    private fun transfer(source:Path,target:Path,group:String) {
        for(name in entries(group,source)) {
            val from=source.resolve(name)
            val to=target.resolve(name)
            require(!Files.isSymbolicLink(from) && Files.notExists(to,NOFOLLOW_LINKS)){"档案文件发生冲突，未覆盖现有数据"}
            Files.createDirectories(to.parent)
            require(!Files.isSymbolicLink(to.parent) && to.parent.toRealPath().startsWith(target.toRealPath()))
            Files.move(from,to,ATOMIC_MOVE)
        }
    }
    fun switching()=Files.exists(journal,NOFOLLOW_LINKS)
    // The catalog commit is the point of no return. If storage is interrupted after
    // that commit, the tombstone cannot be selected as a login or reused as a slot.
    private fun purge(props:Properties) {
        val id=props.getProperty("removed") ?: return
        require(valid(id) && id!=props.getProperty("active") && !props.containsKey("name.$id"))
        AtomicFiles.deleteOwnedTree(root,root.resolve(id))
        props.remove("removed")
        AtomicFiles.properties(index,props)
    }
    fun recover() {
        if(!switching()) {
            if(Files.exists(index,NOFOLLOW_LINKS))purge(catalog())
            return
        }
        val tx=AtomicFiles.readProperties(journal)
        val from=tx.getProperty("from");val to=tx.getProperty("to")
        val catalog=catalog()
        check(valid(from) && valid(to) && from!=to && catalog.containsKey("name.$from") && catalog.containsKey("name.$to"))
        if(catalog.getProperty("active")==to){Files.delete(journal);return}
        check(catalog.getProperty("active")==from)
        if(tx.getProperty("phase")=="store") {
            preferences(from,to,false)
            live.forEach{(key,dir)->transfer(dir,vault(from,key),key)}
            tx.setProperty("phase","load")
            AtomicFiles.properties(journal,tx)
        }
        check(tx.getProperty("phase")=="load")
        live.forEach{(key,dir)->transfer(vault(to,key),dir,key)}
        preferences(from,to,true)
        catalog.setProperty("active",to)
        AtomicFiles.properties(index,catalog)
        Files.delete(journal)
    }
    fun change(action:ProfileAction):GameProfiles {
        recover()
        val data=list()
        require(data.active==action.expected){"当前账号已变化，请重新选择"}
        val props=catalog()
        action.remove?.let { row ->
            require(row.id==action.target && row.id!=data.active && data.all.contains(row) && action.name.isEmpty()) {
                "只能删除已切出的账号，请重新选择"
            }
            require(valid(row.id) && !Files.isSymbolicLink(root) && !Files.isSymbolicLink(root.resolve(row.id)))
            props.remove("name.${row.id}")
            props.remove("channel.${row.id}")
            props.setProperty("removed",row.id)
            AtomicFiles.properties(index,props)
            purge(props)
            return list()
        }
        val target=action.target?:UUID.randomUUID().toString()
        val name=action.name.trim()
        if(action.target==null || name.isNotEmpty()) {
            require(name.length in 1..24 && name.none {it.isISOControl()}){"请填写 1–24 个字的本机名称"}
            require(data.all.none {it.id!=target && it.name.equals(name,true)}){"已有同名档案"}
            require(if(action.target==null) data.all.size<30 else target==data.active){"无法修改其他档案"}
            props.setProperty("name.$target",name)
            props.setProperty("channel.$target",action.channel.name)
            AtomicFiles.properties(index,props)
        }
        if(target==data.active)return list()
        require(valid(target)&&props.containsKey("name.$target"))
        // Reject invalid local paths before moving the first directory.
        live.forEach { (group,dir)->
            for(parent in listOf(dir,vault(target,group))) {
                for(name in entries(group,parent))
                    require(!Files.isSymbolicLink(parent.resolve(name))){"发现无效档案路径，未切换账号"}
            }
        }
        require(live.isNotEmpty() && live.keys.all {entries(it,vault(data.active,it)).isEmpty()}){"当前档案仍有待恢复文件"}
        AtomicFiles.properties(journal,Properties().apply {
            setProperty("from",data.active);setProperty("to",target);setProperty("phase","store")
        })
        recover()
        return list()
    }

    companion object {
        private fun root(context:Context)=context.noBackupFilesDir.toPath().resolve("game-profiles")
        fun snapshot(context:Context)=GameProfilesStore(root(context),emptyMap()).list()
        fun needsRecovery(context:Context)=Files.exists(root(context).resolve("moving.properties"),NOFOLLOW_LINKS)
        fun open(context:Context):GameProfilesStore {
            val game=LocalContainerRuntime.GAME_PACKAGE
            val folders=mapOf("internal" to VEnvironment.getDataUserPackageDirectory(0,game).toPath(),
                "device" to VEnvironment.getDeDataUserPackageDirectory(0,game).toPath(),
                "external" to VEnvironment.getExternalStorageAppDataDir(0,game).toPath(),
                "teams" to context.filesDir.toPath().resolve("automation"),
                "runtime" to context.filesDir.toPath().resolve("automation-runtime"))
            val prefs=CruiseSettings(context).preferences
            return GameProfilesStore(root(context),folders){from,to,load->
                val keys=listOf("selected_profile","battle_policy","next_plan","selected_preset","selected_preset_context",
                    com.example.limbuszhcn.automation.CruiseShelf.PREF)
                if(!load) {
                    val old=Properties()
                    for(key in keys)prefs.getString(key,null)?.let{old.setProperty(key,it)}
                    AtomicFiles.properties(root(context).resolve(from).resolve("draft.properties"),old)
                } else {
                    val path=root(context).resolve(to).resolve("draft.properties")
                    val next=if(Files.exists(path))AtomicFiles.readProperties(path) else Properties()
                    val editor=prefs.edit().remove("formations_synced_at").remove("formations_sync_schema")
                    keys.forEach {editor.putString(it,next.getProperty(it))}
                    check(editor.commit()){"任务设置恢复未完成，请重试"}
                }
            }
        }
    }
}
