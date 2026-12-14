package com.example.limbuszhcn.mods

import java.nio.file.Files
import java.nio.file.Path
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VoiceBankLaunchPinTest {
    @get:org.junit.Rule val files = org.junit.rules.TemporaryFolder()
    private val metadata = "Voice_Default_Test.bank"
    private val samples = "Voice_Default_Test.assets.bank"

    private fun stock(root: Path, name: String): Path =
        root.resolve(name).also { Files.write(it,byteArrayOf(10,20,30)) }

    private fun generation(stockFiles: List<Path>, revision: Byte, unrelated: Boolean = false): ModRuntime {
        val root=files.newFolder().toPath()
        val resources=JSONArray()
        stockFiles.forEachIndexed { i,source ->
            val target=root.resolve("bank-$i")
            Files.write(target,byteArrayOf(revision,i.toByte()))
            resources.put(JSONObject().put("kind","bank").put("suffix","/Assets/${source.fileName}")
                .put("source",source.toString()).put("sourceSize",Files.size(source))
                .put("sourceModified",Files.getLastModifiedTime(source).toMillis())
                .put("sourceHash",ModStore.digest(source))
                .put("file",target.fileName.toString()).put("sha256",ModStore.digest(target)))
        }
        val texts=JSONArray()
        if(unrelated) {
            val file=root.resolve("text-0")
            Files.write(file,byteArrayOf(1))
            texts.put(JSONObject().put("target","jp/sample.json").put("file",file.fileName.toString())
                .put("sha256",ModStore.digest(file)))
        }
        ModStore.writeJson(root.resolve("generation.json"),JSONObject().put("schema",1)
            .put("resources",resources).put("texts",texts))
        return ModRuntime.openGeneration(root)
    }

    @Test fun stockLaunchDoesNotApplyEitherHalfAfterEnabling() {
        val root=files.newFolder().toPath()
        val voices=generation(listOf(stock(root,metadata),stock(root,samples)),1)
        val pin=VoiceBankLaunchPin(null)
        assertFalse(pin.needsRestart(null))
        assertTrue(pin.needsRestart(voices))
        assertNull(pin.read("/game/Assets/$metadata"))
        assertNull(pin.read("/game/Assets/$samples"))
    }

    @Test fun metadataAndSamplesStayOnSameLaunchGenerationWhenChangingOrDisabling() {
        val root=files.newFolder().toPath()
        val stock=listOf(stock(root,metadata),stock(root,samples))
        val launch=VoiceBankLaunchPin(generation(stock,1))
        assertFalse(launch.needsRestart(generation(stock,1,unrelated=true)))
        assertEquals(1,Files.readAllBytes(Path.of(requireNotNull(launch.read("/game/Assets/$metadata"))))[0].toInt())
        val changed=generation(stock,2)
        assertTrue(launch.needsRestart(changed))
        assertEquals(1,Files.readAllBytes(Path.of(requireNotNull(launch.read("/game/Assets/$samples"))))[0].toInt())
        assertTrue(launch.needsRestart(null))
        assertNotNull(launch.read("/game/Assets/$metadata"))
        assertNull(launch.read("/game/Assets/../Assets/$metadata"))
        val restarted=VoiceBankLaunchPin(changed)
        assertFalse(restarted.needsRestart(changed))
        assertEquals(2,Files.readAllBytes(Path.of(requireNotNull(restarted.read("/game/Assets/$samples"))))[0].toInt())
    }
}
