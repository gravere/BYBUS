package com.example.limbuszhcn.mods

import java.nio.file.Files
import java.nio.file.Path
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BattleBundleLaunchPinTest {
    @get:org.junit.Rule val files = org.junit.rules.TemporaryFolder()

    private fun cache(root:Path,name:String):Path =
        root.resolve("files/UnityCache/Shared/$name/version/__data").also {
            Files.createDirectories(it.parent)
            Files.write(it,byteArrayOf(10,20,30))
        }
    private fun generation(root:Path,rows:List<Pair<Path,Boolean>>):ModRuntime {
        val resources=JSONArray()
        rows.forEachIndexed { i,(source,whole) ->
            val target=root.resolve("resource-$i")
            Files.write(target,byteArrayOf(40,50,60))
            resources.put(JSONObject().put("kind","bundle").put("preparedWholeQa",whole)
                .put("source",source.toString()).put("sourceSize",Files.size(source))
                .put("sourceModified",Files.getLastModifiedTime(source).toMillis())
                .put("sourceHash",ModStore.digest(source))
                .put("file",target.fileName.toString()).put("sha256",ModStore.digest(target)))
        }
        ModStore.writeJson(root.resolve("generation.json"),JSONObject().put("schema",1)
            .put("resources",resources).put("texts",JSONArray()))
        return ModRuntime.openGeneration(root)
    }

    private fun gamePath(path:Path) = path.toString().replace('\\','/')

    @Test fun startingStockNeverAppliesNewWholePackageUnderLoadedScene() {
        val original=cache(files.newFolder().toPath(),"battle")
        val prepared=generation(files.newFolder().toPath(),listOf(original to true))
        val pin=BattleBundleLaunchPin(null,true)
        assertTrue(pin.needsRestart(prepared))
        assertNull(pin.cacheRead(gamePath(original),prepared))
        assertFalse(pin.needsRestart(null))
    }

    @Test fun startingWithWholePackagePinsExactPathButRegularPatchesFollowSelection() {
        val root=files.newFolder().toPath()
        val battle=cache(root,"battle")
        val portrait=cache(root,"portrait")
        val unbound=cache(files.newFolder().toPath(),"battle")
        val startup=generation(files.newFolder().toPath(),listOf(battle to true))
        val swapped=generation(files.newFolder().toPath(),listOf(portrait to false,battle to true))
        val portraitOnly=generation(files.newFolder().toPath(),listOf(portrait to false))
        val pin=BattleBundleLaunchPin(startup,true)
        val applied=pin.cacheRead(gamePath(battle),startup)
        assertNotNull(applied)
        assertFalse(pin.needsRestart(swapped))
        assertEquals(applied,pin.cacheRead(gamePath(battle),swapped))
        assertNotNull(pin.cacheRead(gamePath(portrait),swapped))
        assertTrue(pin.needsRestart(portraitOnly))
        assertEquals(applied,pin.cacheRead(gamePath(battle),portraitOnly))
        assertNotNull(pin.cacheRead(gamePath(portrait),portraitOnly))
        assertNull(pin.cacheRead(gamePath(unbound),swapped))
        assertNull(BattleBundleLaunchPin(startup,false).cacheRead(gamePath(battle),startup))
    }
}
