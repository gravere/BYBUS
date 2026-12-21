package com.example.limbuszhcn.mods

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AudioModImportTest {
    @get:Rule val tmp = TemporaryFolder()

    private val pcm = PcmWaveHeader.encode(48_000, 2, 8) + ByteArray(8) { it.toByte() }
    private val input = byteArrayOf(5, 9, 3)
    private fun zip(vararg files: Pair<String, ByteArray>) = ByteArrayOutputStream().apply {
        ZipOutputStream(this).use { z -> files.forEach { (name, bytes) ->
            z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry()
        } }
    }.toByteArray()

    @Test fun normalizesBoundAudioAndStoresEventWithoutActivation() {
        val store = ModStore(tmp.newFolder().toPath())
        val source = zip("wrapper/Sound/Music/Title.MP3" to input, "Sound/voice/line.OGG" to input)
        val item = store.import(ByteArrayInputStream(source), "audio.zip") { from, to ->
            assertArrayEquals(input, Files.readAllBytes(from)); Files.write(to, pcm)
        }
        assertEquals(2, item.convertedAudio)
        assertEquals(setOf("Music/Title", "voice/line"), item.item.assets.map { it.target }.toSet())
        item.item.assets.forEach { assertArrayEquals(pcm, Files.readAllBytes(store.assetPath(item.item,it))) }
        assertFalse(store.list().single().enabled)
        val blocked = assertThrows(ModActivation.Blocked::class.java) {
            ModActivation(store).prepareCandidate(item.item, emptyMap(),"506")
        }
        assertEquals(ModActivation.Category.UNSUPPORTED_RUNTIME,blocked.category)
    }

    @Test fun namedSkinVoicesResolveOnTheActualVoiceBusAndConflictWithExplicitDuplicates() {
        val store=ModStore(tmp.newFolder().toPath())
        val manifest="""{"schema_version":2,"target":{"kind":"personality","personality_id":10115},"voice":{"dir":"voice"}}"""
        val skin=zip("pack.json" to """{"schema_version":2,"skins":["id"]}""".toByteArray(),
            "skins/id/manifest.json" to manifest.toByteArray(),
            "skins/id/voice/smalltalk_10115_2.wav" to pcm,
            "skins/id/voice/battle_s1_10115_1_1-01.wav" to pcm)
        store.select(store.import(skin.inputStream(),"skin.zip").item.id,true)
        val activation=ModActivation(store)
        activation.prepare(emptyMap(),"509")
        val runtime=ModRuntime.open(store.root)!!.skins
        assertEquals(setOf("Voice/smalltalk_10115_2","Voice/battle_s1_10115_1_1-01"),
            runtime.request("skin-voices","0")!!.split('|').toSet())
        assertNull(runtime.request("skin-voice","Voice/Default/smalltalk_10115_2"))
        assertArrayEquals(pcm,java.io.File(runtime.request("skin-voice","Voice/smalltalk_10115_2")!!).readBytes())
        val other=zip("Sound/Voice/Smalltalk_10115_2.wav" to pcm)
        store.select(store.import(other.inputStream(),"other.zip").item.id,true)
        assertEquals(1,activation.conflicts().size)
        val result=activation.prepare(emptyMap(),"509")
        assertEquals(1,result.conflicts.size)
        val active=ModRuntime.open(store.root)!!.skins.request("skin-voices","0")!!.split('|')
        assertEquals(1,active.count { it.equals("Voice/smalltalk_10115_2",ignoreCase=true) })
    }

    @Test fun independentEffectsUseFullEventName() {
        val store=ModStore(tmp.newFolder().toPath())
        val second=pcm.clone().also { it[it.lastIndex]=0 }
        val archive=zip("Sound/Voice/Default/line.wav" to pcm,
            "Sound/UI/line.wav" to second)
        val p=store.import(archive.inputStream(),"collection.zip").item
        store.select(p.id,true)
        val result=ModActivation(store).prepare(emptyMap(),"509")
        assertEquals(2,result.files)
        val runtime=ModRuntime.open(store.root)!!.skins
        val names=runtime.request("skin-voices","0")!!.split('|')
        assertEquals(setOf("UI/line","Voice/Default/line"),names.toSet())
        assertNull(runtime.request("skin-voice","line"))
        assertArrayEquals(second,java.io.File(runtime.request("skin-voice","UI/line")!!).readBytes())
        assertArrayEquals(pcm,java.io.File(runtime.request("skin-voice","Voice/Default/line")!!).readBytes())
        assertNull(runtime.request("skin-voice","../example.dll"))
        assertFalse(AudioModImport.playable("UI/line|Voice/Default/line"))
        assertFalse(AudioModImport.playable("Music/Main"))
    }

    @Test fun manifestAndExportKeepExactTargetAndDoNotReencodePcm() {
        val store = ModStore(tmp.newFolder().toPath())
        val manifest = """{"schema":1,"name":"Package","assets":[{"kind":"WAVE","target":"test/line","file":"audio.m4a"}]}"""
        val item = store.import(ByteArrayInputStream(zip("bybus-mod.json" to manifest.toByteArray(), "audio.m4a" to input)), "mod.zip") {
            _, to -> Files.write(to, pcm)
        }
        val exported = ByteArrayOutputStream()
        store.export(item.item.id, exported)
        val copy = store.import(ByteArrayInputStream(exported.toByteArray()), "export.zip") { _,_ ->
            fail("compatible PCM must not be re-encoded")
        }
        assertEquals("test/line", copy.item.assets.single().target)
        assertTrue(copy.duplicate)
        assertEquals(0, copy.convertedAudio)
    }

    @Test fun conversionFailureRollsBackWholePackage() {
        val store = ModStore(tmp.newFolder().toPath())
        val source = zip("Sound/a.flac" to input, "Sound/b.aac" to input)
        var calls = 0
        assertThrows(IllegalArgumentException::class.java) {
            store.import(ByteArrayInputStream(source), "audio.zip") { _, to ->
                Files.write(to, if (++calls == 1) pcm else input)
            }
        }
        assertEquals(2,calls)
        assertTrue(store.list().isEmpty())
        assertFalse(Files.list(store.root).use { rows -> rows.anyMatch { it.fileName.toString().startsWith("import-") } })
    }

    @Test fun explicitVoiceDirectoryAcceptsScopedGameEventsOnly() {
        val input=zip("mod/voice/battle_s2_10115_1_1-02.wav" to pcm, "mod/Voice/lobby_10115_1.wav" to pcm)
        val item=ModStore(tmp.newFolder().toPath()).import(ByteArrayInputStream(input),"voice.zip").item
        assertEquals(setOf("Voice/battle_s2_10115_1_1-02","Voice/lobby_10115_1"),item.assets.map{it.target}.toSet())
        for(bad in listOf("voice/lobby.wav","Voice/Default/battle_dead_10115_1.wav","song/formation_10115_1.wav",
            "voice/battle_break_00000_1.wav","Voice/Unknown_10115_1.wav"))assertNull(AudioModImport.eventTarget(bad))
    }

    @Test fun neverGuessesAnEventForStandaloneMusic() {
        val store = ModStore(tmp.newFolder().toPath())
        assertThrows(IllegalArgumentException::class.java) {
            store.import(ByteArrayInputStream(input), "title.opus") { _,_ -> fail("unbound audio") }
        }
        assertTrue(store.list().isEmpty())
    }
}
