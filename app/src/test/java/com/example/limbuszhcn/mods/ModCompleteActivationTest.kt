package com.example.limbuszhcn.mods

import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModCompleteActivationTest {
    @get:Rule val temporary = TemporaryFolder()
    private val plugin = "BepInEx/plugins/DesktopOnly.dll" to "MZ-test".toByteArray()
    private val vanilla = """{"dataList":[{"id":1,"content":"vanilla"}]}"""

    private fun store() = ModStore(temporary.newFolder().toPath())
    private fun text(value: String) = """{"dataList":[{"id":1,"content":"$value"}]}""".toByteArray()
    private fun zip(vararg files: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().apply {
        ZipOutputStream(this).use { archive ->
            for ((name, data) in files) {
                archive.putNextEntry(ZipEntry(name))
                archive.write(data)
                archive.closeEntry()
            }
        }
    }.toByteArray()

    private fun direct(store: ModStore, name: String, vararg extras: Pair<String, ByteArray>) =
        store.import(zip("Localize/jp/JP_UI.json" to text(name), *extras).inputStream(), "$name.zip").item

    private fun dependsOn(store: ModStore, name: String, dependency: ModStore.Package) =
        store.import(zip(
            "bybus-mod.json" to """{"schema":1,"name":"$name","dependencies":["${dependency.id}"],"assets":[{"kind":"TEXT","target":"jp/JP_UI.json","file":"text.json"}]}""".toByteArray(),
            "text.json" to text(name),
        ).inputStream(), "$name.zip").item

    @Test fun mixedCodeAndResourcesCannotPartiallyReplaceTheWorkingGeneration() {
        val store = store()
        val activation = ModActivation(store)
        val valid = direct(store, "working")
        store.changeSelection({ store.select(valid.id, true) }) { activation.prepare(emptyMap(), "511") }
        val active = store.root.resolve("active.json")
        val previous = Files.readAllBytes(active)

        val mixed = direct(store, "mixed", plugin)
        assertEquals(setOf(ModStore.Kind.TEXT, ModStore.Kind.PLUGIN), mixed.kinds)
        val preview = assertThrows(ModActivation.Blocked::class.java) {
            activation.prepareCandidate(mixed, emptyMap(), "511")
        }
        assertEquals(ModActivation.Category.UNSUPPORTED_RUNTIME, preview.category)
        assertEquals(setOf(mixed.id), preview.unavailable)
        assertTrue(preview.message.orEmpty().contains("DesktopOnly.dll"))
        assertArrayEquals(previous, Files.readAllBytes(active))

        val switch = assertThrows(ModActivation.Blocked::class.java) {
            store.changeSelection({ store.select(mixed.id, true) }) { activation.prepare(emptyMap(), "511") }
        }
        assertEquals(ModActivation.Category.UNSUPPORTED_RUNTIME, switch.category)
        assertFalse(store.list().single { it.id == mixed.id }.enabled)
        assertArrayEquals(previous, Files.readAllBytes(active))
        assertTrue(ModRuntime.open(store.root)!!.translate("Localize/jp/JP_UI.json", vanilla)!!.contains("working"))
    }

    @Test fun pureCodeCanBeStoredButNeverActivated() {
        val store = store()
        val item = store.import(zip(plugin).inputStream(), "code-only.zip").item
        val activation = ModActivation(store)
        val denied = assertThrows(ModActivation.Blocked::class.java) {
            activation.prepareCandidate(item, emptyMap(), "511")
        }
        assertEquals(ModActivation.Category.UNSUPPORTED_RUNTIME, denied.category)
        assertEquals(setOf(item.id), denied.unavailable)
        assertTrue(denied.message.orEmpty().contains("code-only"))
        assertTrue(denied.message.orEmpty().contains("DesktopOnly.dll"))
        assertFalse(Files.exists(store.root.resolve("active.json")))

        // Simulate persisted selection from an earlier version, not a UI action.
        store.select(item.id, true)
        assertFalse(activation.prepareForLaunch(emptyMap(), "511"))
        assertTrue(activation.launchSkipped())
        assertNull(ModRuntime.open(store.root))
        assertTrue(store.list().single().enabled)
    }

    @Test fun candidateChecksTransitiveCodeDependencyRatherThanOfferingAnImpossibleEnable() {
        val store = store()
        val activation = ModActivation(store)
        val pluginPack = store.import(zip(plugin).inputStream(), "code-base.zip").item
        val wrapper = dependsOn(store, "bridge", pluginPack)
        val dependent = dependsOn(store, "skin-needs-bridge", wrapper)
        store.select(wrapper.id, true)

        val denied = assertThrows(ModActivation.Blocked::class.java) {
            activation.prepareCandidate(dependent, emptyMap(), "511")
        }
        assertEquals(ModActivation.Category.UNSUPPORTED_RUNTIME, denied.category)
        assertEquals(setOf(dependent.id), denied.unavailable)
        assertTrue(denied.message.orEmpty().contains("skin-needs-bridge"))
        assertTrue(denied.message.orEmpty().contains("code-base"))
        assertTrue(denied.message.orEmpty().contains("DesktopOnly.dll"))
        assertFalse(Files.exists(store.root.resolve("active.json")))
    }

    @Test fun coldLaunchOmitsTheWholeLegacyMixedPackageAndItsDependentOnly() {
        val store = store()
        val activation = ModActivation(store)
        val valid = direct(store, "valid")
        val mixed = direct(store, "mixed", plugin)
        val downstream = dependsOn(store, "downstream", mixed)
        listOf(valid, mixed, downstream).forEach { store.select(it.id, true) }

        assertTrue(activation.prepareForLaunch(emptyMap(), "511"))
        assertEquals(2, activation.launchOmitted())
        assertFalse(activation.launchSkipped())
        assertTrue(store.list().all { it.enabled })
        val resolved = ModRuntime.open(store.root)!!.translate("Localize/jp/JP_UI.json", vanilla)!!
        assertTrue(resolved.contains("valid"))
        assertFalse(resolved.contains("mixed"))
        assertFalse(resolved.contains("downstream"))
    }
}
