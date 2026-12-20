package com.example.limbuszhcn.mods

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path

/** Ordinary resource migration in a private fixture. Both roots are registered
 * by the same test launcher throughout; only the genuine files are moved. */
class ExactSceneCanonicalMigrationTest {
    @get:Rule val temporary=TemporaryFolder()
    private fun p(s:String)=temporary.newFolder(s).toPath().toAbsolutePath().normalize()
    private fun input(key:String):Path {
        val v=System.getenv(key)
        assumeNotNull(v)
        return Path.of(requireNotNull(v))
    }
    private val profile=ExactSceneProfile.LEI_HENG
    private fun target(shared:Path)=shared.resolve(profile.cache).resolve(profile.androidKey).resolve("__data")
    private fun read(p:Path)=p.toString().replace('\\','/')

    @Test fun eachLaunchRechecksTheUniqueCanonicalOwnerDuringOrdinaryMigration() {
        val packageSource=input("BYBUS_LEIHENG_DERIVED_ZIP")
        val stock=input("BYBUS_LEIHENG_B511_STOCK")
        assertEquals(LeiHengLowHeapTransport.ZIP_SHA,ModStore.digest(packageSource))
        assertEquals(profile.stockSha,ModStore.digest(stock))
        val world=p("game-resources")
        val external=Files.createDirectories(world.resolve("external/files/UnityCache/Shared"))
        val internal=Files.createDirectories(world.resolve("internal/files/UnityCache/Shared"))
        val externalCache=Files.createDirectories(world.resolve("external/cache/UnityCache/Shared"))
        val internalCache=Files.createDirectories(world.resolve("internal/cache/UnityCache/Shared"))
        val roots=mapOf("external-files-unity-cache" to external,"internal-files-unity-cache" to internal,
            "external-unity-cache" to externalCache,"internal-unity-cache" to internalCache)
        val before=target(external)
        val after=target(internal)
        val cacheOnly=target(externalCache)
        Files.createDirectories(before.parent)
        Files.createDirectories(after.parent)
        Files.copy(stock,before)

        val store=ModStore(p("mod-library"))
        val scene=store.import(Files.newInputStream(packageSource),"环鸿低内存派生 ZIP.zip").item
        assertFalse(scene.enabled)
        val controller=ModActivation(store)
        store.select(scene.id,true)
        assertTrue(controller.prepareForLaunch(roots,"511"))
        val first=ModLivePointer.read(store.root).generation ?: error("first generation absent")
        val boot=ModLiveGuest(store.root,101)
        val derived=Path.of(requireNotNull(boot.resolveBundle(read(before))))
        assertEquals(profile.outputSha,ModStore.digest(derived))
        assertNull(boot.resolveBundle(read(after)))
        assertNull(boot.resolveAppearance(read(before)))

        // All registered Shared roots matter, even ones which cannot be used
        // as a replacement. A copy in /cache must not add or revive a route.
        Files.createDirectories(cacheOnly.parent)
        Files.copy(stock,cacheOnly)
        assertFalse(controller.prepareForLaunch(roots,"511"))
        assertNull(ModLiveGuest(store.root,111).resolveBundle(read(cacheOnly)))
        assertTrue(store.list().single().enabled)
        Files.move(cacheOnly,world.resolve("retired-registered-cache-copy"))
        assertTrue(controller.prepareForLaunch(roots,"511"))
        assertEquals(first,ModLivePointer.read(store.root).generation)

        // Standard copy-then-retire migration has both real caches temporarily
        // populated. Neither the old selected output nor its still-present base
        // may be used by the next launch. The selection itself stays intact.
        Files.copy(before,after)
        assertNull(boot.resolveBundle(read(before)))
        assertFalse(controller.prepareForLaunch(roots,"511"))
        assertTrue(controller.launchSkipped())
        assertNull(ModLivePointer.read(store.root).generation)
        assertNull(ModLiveGuest(store.root,102).resolveBundle(read(before)))
        assertNull(ModLiveGuest(store.root,103).resolveBundle(read(after)))
        assertTrue(store.list().single().enabled)

        // Complete the legitimate migration. A newly verified unique path can
        // now be prepared, but it must bind a different generation.
        Files.move(before,world.resolve("previous-verified-b511-copy"))
        assertEquals(profile.stockSha,ModStore.digest(after))
        assertTrue(controller.prepareForLaunch(roots,"511"))
        val second=ModLivePointer.read(store.root).generation ?: error("migration generation absent")
        assertNotEquals(first,second)
        val bootAfter=ModLiveGuest(store.root,104)
        assertNull(bootAfter.resolveBundle(read(before)))
        assertEquals(profile.outputSha,ModStore.digest(Path.of(requireNotNull(bootAfter.resolveBundle(read(after))))))
        assertNull(boot.resolveBundle(read(before))) // Pin cannot follow the file into another owner's path.
        assertTrue(store.list().single().enabled)

        // Ordinary cleanup of the migrated source leaves neither registered
        // directory with a proven file. The stock route stays available.
        Files.move(after,world.resolve("other-verified-b511-copy"))
        assertFalse(controller.prepareForLaunch(roots,"511"))
        assertTrue(controller.launchSkipped())
        assertNull(ModLiveGuest(store.root,105).resolveBundle(read(after)))
        assertTrue(store.list().single().enabled)
        assertEquals(profile.stockSha,ModStore.digest(stock))
        assertEquals(LeiHengLowHeapTransport.ZIP_SHA,ModStore.digest(packageSource))
    }

    @Test fun anActualPreviousGenerationWithoutCanonicalProofIsReadAsStock() {
        // An unchanged genuine generation created by the previous normal
        // importer, not synthetic runtime metadata or altered source files.
        val data=input("BYBUS_LEIHENG_LEGACY_GENERATION")
        val manifest=JSONObject(String(Files.readAllBytes(data.resolve("generation.json")), Charsets.UTF_8))
        assertFalse(manifest.has("exactSceneCompiler"))
        val row=manifest.getJSONArray("resources").getJSONObject(0)
        assertEquals(profile.outputSha,row.getString("sha256"))
        assertEquals(profile.stockSha,row.getString("sourceHash"))
        val source=java.nio.file.Paths.get(row.getString("source"))
        assertEquals(profile.stockSha,ModStore.digest(source))
        assertNull(ModRuntime.openGeneration(data).resolve(read(source),"bundle"))
    }
}
