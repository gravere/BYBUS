package com.example.limbuszhcn.container

import com.example.limbuszhcn.storage.AtomicFiles
import com.lody.virtual.helper.compat.PrivateGameSource
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties
import java.util.UUID

class ProfileIsolationTest {
    @get:Rule val temp=TemporaryFolder()
    private val root get()=temp.root.toPath()
    private fun write(file:Path,value:String) {
        Files.createDirectories(file.parent)
        Files.write(file,value.toByteArray(Charsets.UTF_8))
    }
    @Test fun removeOnlyConfirmedInactiveVaultAndKeepSharedResources() {
        val dir=root.resolve("vault")
        val live=root.resolve("live")
        val store=GameProfilesStore(dir,mapOf("internal" to live))
        val shared=live.resolve("files/Assets/data")
        val localFile=live.resolve("files/local")
        write(shared,"shared");write(localFile,"one")
        val first=store.list().all.single()
        val second=store.change(ProfileAction(first.id,null,"two",LoginChannel.Google)).active
        write(localFile,"two")
        val third=store.change(ProfileAction(second,null,"three",LoginChannel.Guest)).active
        write(localFile,"three")
        val active=store.list().all.single{it.id==third}
        val remove=ProfileAction(third,first.id,remove=first)
        for(invalid in listOf(remove.copy(expected=second),remove.copy(target=third,remove=active),
            remove.copy(remove=first.copy(name="stale")),remove.copy(target="../live"))) {
            assertThrows(IllegalArgumentException::class.java){store.change(invalid)}
        }
        val left=store.change(remove)
        assertEquals(setOf(second,third),left.all.map{it.id}.toSet())
        assertFalse(Files.exists(dir.resolve(first.id)))
        assertEquals("three",localFile.toFile().readText())
        assertThrows(IllegalArgumentException::class.java){store.change(remove)}
        store.change(ProfileAction(third,second))
        assertEquals("two",localFile.toFile().readText())
        assertEquals("shared",shared.toFile().readText())
        store.change(ProfileAction(second,third,remove=active))
        assertEquals(second,store.list().all.single().id)
    }

    @Test fun differentSignInSessionsShareOnlyTheResourceTree() {
        val live=root.resolve("guest")
        val teams=root.resolve("teams")
        val store=GameProfilesStore(root.resolve("vault"),mapOf("internal" to live,"teams" to teams))
        val local=listOf(live.resolve("shared_prefs/preferences.xml"),live.resolve("databases/settings.db"),
            live.resolve("files/user"),live.resolve("app_webview/cookies"),teams.resolve("profiles.json"))
        val assets=listOf(live.resolve("files/Assets/Resources_moved/sample"),live.resolve("cache/UnityCache/Shared/block"))
        local.forEach{write(it,"owner0")};assets.forEach{write(it,"content")}
        val google=store.change(ProfileAction("original",null,"one",LoginChannel.Google)).active
        for(f in local) { assertFalse(Files.exists(f));write(f,"owner1") }
        val apple=store.change(ProfileAction(google,null,"two",LoginChannel.Apple)).active
        for(f in local){assertFalse(Files.exists(f));write(f,"owner2")}
        val guest=store.change(ProfileAction(apple,null,"three",LoginChannel.Guest)).active
        for(f in local){assertFalse(Files.exists(f));write(f,"owner3")}
        var old=guest
        listOf(google to "owner1","original" to "owner0",apple to "owner2",guest to "owner3").forEach{(id,name)->
            store.change(ProfileAction(old,id));old=id
            local.forEach {assertEquals(name,it.toFile().readText())}
            assets.forEach {assertEquals("content",it.toFile().readText())}
        }
        assertThrows(IllegalArgumentException::class.java){store.change(ProfileAction("original",google))}
        assertThrows(IllegalArgumentException::class.java){store.change(ProfileAction(guest,null,"one",LoginChannel.Guest))}
    }

    @Test fun resumePendingRemovalDoesNotTouchActiveOrRecreateAnOldSlot() {
        val dir=root.resolve("vault")
        val live=root.resolve("live")
        val store=GameProfilesStore(dir,mapOf("internal" to live))
        write(live.resolve("files/settings"),"first")
        val active=store.change(ProfileAction("original",null,"second",LoginChannel.Google)).active
        write(live.resolve("files/settings"),"second")
        val file=dir.resolve("profiles.properties")
        val committed=AtomicFiles.readProperties(file).apply {
            remove("name.original");remove("channel.original");setProperty("removed","original")
        }
        AtomicFiles.properties(file,committed)
        store.recover();store.recover()
        assertFalse(Files.exists(dir.resolve("original")))
        assertFalse(AtomicFiles.readProperties(file).containsKey("removed"))
        assertEquals(active,store.list().all.single().id)
        assertEquals("second",live.resolve("files/settings").toFile().readText())
    }

    @Test fun recoverAnInterruptedSwitchWithoutOverwritingTheOtherAccount() {
        val root=temp.newFolder().toPath()
        val dir=root.resolve("vault");val live=root.resolve("guest")
        val paths=mapOf("internal" to live)
        val file=live.resolve("files/test")
        write(file,"a")
        val store=GameProfilesStore(dir,paths){_,_,load->if(load)error("simulate interrupted switch")}
        assertThrows(IllegalStateException::class.java){store.change(ProfileAction("original",null,"b",LoginChannel.Guest))}
        val reopened=GameProfilesStore(dir,paths)
        assertTrue(reopened.switching())
        reopened.recover()
        assertFalse(Files.exists(file))
        write(file,"b")
        val b=reopened.list().active
        reopened.change(ProfileAction(b,"original"))
        assertEquals("a",file.toFile().readText())
        reopened.change(ProfileAction("original",b))
        assertEquals("b",file.toFile().readText())
    }
    private fun prepareCopy():Path {
        val id=UUID.randomUUID().toString()
        val dir=root.resolve("imports/$id")
        val props=Properties().apply {
            setProperty("generation",id);setProperty("packageName",PrivateGameSource.GAME)
            setProperty("source",PrivateGameSource.SOURCE);setProperty("versionCode","123")
            setProperty("importedSplits","2")
            listOf("base.apk","split_config.apk").forEachIndexed{i,n->
                setProperty("entry.$i",n);write(dir.resolve("splits/$n"),"apk")
            }
        }
        AtomicFiles.properties(dir.resolve("snapshot.properties"),props)
        AtomicFiles.properties(root.resolve("container-state.properties"),props)
        return dir
    }
    @Test fun removeOnlyPrivateApkGeneration() {
        val dir=prepareCopy()
        val assets=root.resolve("virtual-data/guest/files/Assets/pack")
        val login=root.resolve("virtual-data/guest/shared_prefs/user")
        write(assets,"pack");write(login,"account")
        val remove=IndependentRemoval(root)
        assertThrows(IllegalArgumentException::class.java){remove.remove(124)}
        assertTrue(Files.exists(dir))
        remove.remove(123)
        assertFalse(Files.exists(dir));assertFalse(Files.exists(root.resolve("container-state.properties")))
        assertEquals("pack",assets.toFile().readText());assertEquals("account",login.toFile().readText())
    }
    @Test fun refuseUnexpectedFilesAndRepairInProgress() {
        val dir=prepareCopy()
        val repair=root.resolve("import-repair.properties")
        write(repair,"marker")
        assertThrows(IllegalArgumentException::class.java){IndependentRemoval(root).remove(123)}
        Files.delete(repair)
        write(dir.resolve("splits/extra.txt"),"unmanaged")
        assertThrows(IllegalArgumentException::class.java){IndependentRemoval(root).remove(123)}
        assertTrue(Files.exists(root.resolve("container-state.properties")))
        assertTrue(Files.exists(dir.resolve("splits/extra.txt")))
    }
}
