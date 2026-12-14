package com.example.limbuszhcn.mods

import java.nio.file.Files
import java.nio.file.Path
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test

class VoiceSampleQaProfileTest {
    @Test fun exactPrivateSampleUsesLiveGenerationWithoutGameBundleEdits() {
        val archive = System.getenv("BYBUS_QA_VOICE_ARCHIVE")
        assumeNotNull(archive)
        val store = ModStore(Files.createTempDirectory("bybus-voice-qa"))
        val item = Files.newInputStream(Path.of(archive!!)).use { store.import(it, "voice-qa.zip").item }
        assertFalse(item.enabled)
        store.select(item.id,true)
        val activation=ModActivation(store)
        if (!LocalModQaFlags.voice) {
            assertThrows(ModActivation.Blocked::class.java) { activation.prepare(emptyMap(),"506") }
            return
        }
        assertThrows(ModActivation.Blocked::class.java) { activation.prepare(emptyMap(),"507") }
        assertNull(ModRuntime.open(store.root))
        val guest=ModLiveGeneration(store.root)
        assertNull(guest.refresh().runtime)
        activation.prepare(emptyMap(),"506")
        val prepared=guest.refresh().runtime!!
        val replacement=Path.of(requireNotNull(prepared.voiceSampleQa()))
        assertEquals(VoiceSampleQaProfile.SHA,ModStore.digest(replacement))
        assertTrue(prepared.voiceBankIdentity.isEmpty())
        store.select(item.id,false)
        activation.prepare(emptyMap(),"506")
        assertNull(guest.refresh().runtime)
        assertTrue(Files.exists(replacement))
    }
}
