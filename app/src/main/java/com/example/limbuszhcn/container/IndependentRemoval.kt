package com.example.limbuszhcn.container

import com.example.limbuszhcn.storage.AtomicFiles
import com.lody.virtual.helper.compat.PrivateGameSource
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.UUID

/** Only unlink committed, host-owned APK generations. Never uninstall the virtual
 * package: its private user data and the shared asset tree must stay in place. */
internal class IndependentRemoval(private val workspace:Path) {
    private val index=workspace.resolve("container-state.properties")
    private val retired=workspace.resolve("remove-independent.properties")
    private val imports=workspace.resolve("imports")
    fun pending()=Files.exists(retired,NOFOLLOW_LINKS)
    fun remove(expected:Long) {
        require(!Files.exists(workspace.resolve("import-repair.properties"),NOFOLLOW_LINKS)){"游戏同步待恢复，请先完成同步"}
        val record=if(pending())retired else index
        require(Files.isRegularFile(record,NOFOLLOW_LINKS) && Files.isDirectory(imports,NOFOLLOW_LINKS))
        val props=AtomicFiles.readProperties(record)
        require(props.getProperty("source")==PrivateGameSource.SOURCE && props.getProperty("packageName")==PrivateGameSource.GAME &&
            props.getProperty("versionCode")?.toLongOrNull()==expected && expected>0){"独立版本已变化，请重新核对"}
        val selected=props.getProperty("generation")
        val folders=listOfNotNull(selected,props.getProperty("previousGeneration")).distinct().mapNotNull { id->
            require(UUID.fromString(id).toString()==id)
            val dir=imports.resolve(id)
            if(Files.notExists(dir,NOFOLLOW_LINKS))return@mapNotNull null
            val snapshot=dir.resolve("snapshot.properties")
            require(Files.isDirectory(dir,NOFOLLOW_LINKS) && Files.isRegularFile(snapshot,NOFOLLOW_LINKS))
            val data=AtomicFiles.readProperties(snapshot)
            require(data.getProperty("packageName")==PrivateGameSource.GAME && data.getProperty("generation")==id)
            if(data.getProperty("source")!=PrivateGameSource.SOURCE) {
                require(id!=selected)
                return@mapNotNull null
            }
            val parts=dir.resolve("splits")
            require(Files.isDirectory(parts,NOFOLLOW_LINKS))
            val count=data.getProperty("importedSplits").toInt()
            require(count in 1..32)
            val names=(0 until count).map {data.getProperty("entry.$it")}.toSet()
            require(names.size==count && names.all {it.endsWith(".apk") && parts.resolve(it).parent==parts})
            Files.newDirectoryStream(dir).use{items->require(items.all{it==snapshot || it==parts})}
            Files.newDirectoryStream(parts).use {items->require(items.all{it.fileName.toString() in names && Files.isRegularFile(it,NOFOLLOW_LINKS)})}
            dir
        }
        require(!pending() || !Files.exists(index,NOFOLLOW_LINKS))
        if(!pending())AtomicFiles.move(index,retired)
        folders.forEach {AtomicFiles.deleteOwnedTree(imports,it)}
        Files.deleteIfExists(retired)
    }
    fun resume() {
        if(pending())remove(AtomicFiles.readProperties(retired).getProperty("versionCode").toLong())
    }
}
