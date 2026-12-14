package com.example.limbuszhcn.mods

import java.nio.file.Files
import java.nio.file.Path
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BattleSidecarQaProfileTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun isolatedFixtureIsValidatedButNeverBecomesACacheReplacement() {
        val archive = System.getenv("BYBUS_QA_BATTLE_SIDECAR_ARCHIVE")
        assumeNotNull(archive)
        val store = ModStore(temp.newFolder().toPath())
        val item = Files.newInputStream(Path.of(archive!!)).use { store.import(it, "isolated-qa.zip").item }
        assertFalse(item.enabled)
        store.select(item.id, true)
        val activation = ModActivation(store)
        assertThrows(IllegalArgumentException::class.java) { activation.prepare(emptyMap(), "507") }
        if (!LocalModQaFlags.battleSidecar) {
            assertThrows(IllegalArgumentException::class.java) { activation.prepare(emptyMap(), "506") }
            assertNull(ModRuntime.open(store.root))
            return
        }
        val generation = ModLiveGeneration(store.root)
        assertNull(generation.refresh().runtime)
        activation.prepare(emptyMap(), "506")
        val verified = requireNotNull(generation.refresh().runtime)
        val path = Path.of(requireNotNull(verified.battleSidecarQa()))
        assertEquals(BattleSidecarQaProfile.SHA, ModStore.digest(path))
        assertEquals(BattleSidecarQaProfile.FILE, path.fileName.toString())
        assertTrue(verified.battleBundleIdentity.isEmpty())
        assertNull(verified.resolveCacheRead("/files/UnityCache/Shared/8a58254572d83d9e21a8458bba0b166f/49a5821b6328ef1b0057ef20ffee1d26/__data"))
        store.select(item.id, false)
        activation.prepare(emptyMap(), "506")
        assertNull(generation.refresh().runtime)
    }
}
