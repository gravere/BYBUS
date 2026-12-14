
package com.example.limbuszhcn.mods

import java.nio.file.Files
import java.nio.file.Path
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SceneBundleLaunchPinTest {
    @get:org.junit.Rule val tmp = org.junit.rules.TemporaryFolder()

    private fun source(name:String):Path = tmp.newFolder().toPath()
        .resolve("files/UnityCache/Shared/$name/ver/__data").also {
            Files.createDirectories(it.parent)
            Files.write(it, byteArrayOf(10,20,30))
        }

    private fun generation(vararg specs: Triple<Path,Boolean,Byte>): ModRuntime {
        val root = tmp.newFolder().toPath()
        val resources = JSONArray()
        specs.forEachIndexed { index, (source, scene, content) ->
            val file = Files.write(root.resolve("resource-$index"), byteArrayOf(content))
            val suffix = '/'+source.toString().replace('\\','/').substringAfter("/files/")
            resources.put(JSONObject().put("kind","bundle").put("sceneRestart",scene).put("suffix",suffix)
                .put("source",source.toString()).put("sourceSize",Files.size(source))
                .put("sourceModified",Files.getLastModifiedTime(source).toMillis())
                .put("sourceHash",ModStore.digest(source)).put("sha256",ModStore.digest(file))
                .put("file",file.fileName.toString()))
        }
        ModStore.writeJson(root.resolve("generation.json"),JSONObject().put("schema",1)
            .put("resources",resources).put("texts",JSONArray()))
        return ModRuntime.openGeneration(root)
    }
    private fun mapped(path:Path) = path.toString().replace('\\','/')

    @Test fun sceneEnabledAfterLaunchDoesNotPartiallyApply() {
        val target = source("detail")
        val scene = generation(Triple(target,true,2))
        val pin = SceneBundleLaunchPin(null)
        assertTrue(pin.needsRestart(scene))
        assertTrue(pin.protects(mapped(target),scene))
        assertNull(pin.read(mapped(target),scene) { fail("must not forward current scene"); "live" })
        assertFalse(pin.needsRestart(null))
    }

    @Test fun sceneDisabledAfterLaunchStaysPinnedButIndependentPortraitRemainsLive() {
        val target = source("detail")
        val other = source("other")
        val launch = generation(Triple(target,true,2))
        val same = generation(Triple(target,true,2),Triple(other,false,4))
        val changed = generation(Triple(target,false,3),Triple(other,false,4))
        val pin = SceneBundleLaunchPin(launch)
        assertFalse(pin.needsRestart(same))
        assertTrue(pin.needsRestart(changed))
        val active = launch.resolveCacheRead(mapped(target))
        assertNotNull(active)
        assertEquals(active,pin.read(mapped(target),changed) { "unexpected" })
        assertEquals(active,pin.read(mapped(target),null) { "unexpected" })
        assertEquals("independent",pin.read(mapped(other),changed) { "independent" })
        assertFalse(pin.protects(mapped(source("detail")),changed))
    }

    @Test fun replacingLaunchTextureWithSceneDoesNotFallThroughToMixedLiveGeneration() {
        val target = source("detail")
        val launch = generation(Triple(target,false,2))
        val scene = generation(Triple(target,true,3))
        val pin = SceneBundleLaunchPin(launch)
        val before = launch.resolveCacheRead(mapped(target))
        assertNotNull(before)
        assertEquals(before,pin.managedRead(mapped(target),scene))
        assertNull(SceneBundleLaunchPin(null).managedRead(mapped(target),scene))
        assertEquals(before,pin.read(mapped(target),scene) { "unexpected" })
        Files.write(target,byteArrayOf(9))
        assertNull(pin.read(mapped(target),scene) { "unexpected" })
    }
}
