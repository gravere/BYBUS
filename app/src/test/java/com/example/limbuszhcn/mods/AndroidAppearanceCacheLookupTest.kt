package com.example.limbuszhcn.mods

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.zip.ZipFile

class AndroidAppearanceCacheLookupTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Fixture(val archive: File, val work: Path, val store: ModStore, val item: ModStore.Package) {
        val visual = item.assets.single { it.kind == ModStore.Kind.APPEARANCE }
        private val targetPath = AndroidAppearance.parse(visual.target).let { (_, cache, version) -> "$cache/$version/__data" }
        val correct = work.resolve("external/files/UnityCache/Shared")
        val otherFiles = work.resolve("internal/files/UnityCache/Shared")
        val legacyCache = work.resolve("internal/cache/UnityCache/Shared")
        val roots = linkedMapOf("internal-files" to otherFiles, "internal-cache" to legacyCache,
            "external-files" to correct, "overlap" to correct.parent.parent)

        fun original(root: Path): Path = root.resolve(targetPath).also { dest ->
            Files.createDirectories(dest.parent)
            ZipFile(archive).use { zip ->
                val entry = zip.entries().asSequence().single { it.name.endsWith("/original/$targetPath") }
                zip.getInputStream(entry).use { Files.copy(it, dest) }
            }
        }
        fun unrelatedBundle(root: Path): Path = root.resolve(targetPath).also { dest ->
            Files.createDirectories(dest.parent)
            Files.write(dest, UnityArchive.write(UnityArchive.Bundle(6, "5.x.x", "2022.3.21f1", listOf(
                UnityArchive.Entry("unrelated", 0, byteArrayOf(14, 20, 33))
            ))))
        }
        fun malformed(root: Path): Path = root.resolve(targetPath).also { dest ->
            Files.createDirectories(dest.parent)
            Files.write(dest, byteArrayOf(0, 1))
        }
    }

    private fun fixture(): Fixture {
        val source = System.getenv("BYBUS_ANDROID_APPEARANCE")?.let(::File)
        assumeTrue("Provide the real approved Android appearance archive", source?.isFile == true)
        val archive = requireNotNull(source)
        val work = tmp.newFolder().toPath()
        val store = ModStore(work.resolve("mods"))
        val item = archive.inputStream().use { store.import(it, archive.name).item }
        return Fixture(archive, work, store, item)
    }

    private fun Fixture.assertBlockedWithoutPublishing() {
        val failure = assertThrows(ModActivation.Blocked::class.java) {
            ModActivation(store).prepareCandidate(item, roots, "511")
        }
        assertEquals(ModActivation.Category.UNVERIFIED_TARGET, failure.category)
        assertEquals(setOf(item.id), failure.unavailable)
        assertFalse(Files.exists(store.root.resolve("active.json")))
    }

    @Test fun exactEligibleStockBeatsWrongContentAndAnExactCopyInAnUnusedContext() = fixture().run {
        val real = original(correct)
        val legacy = original(legacyCache)
        val wrong = unrelatedBundle(otherFiles)
        val before = listOf(real, legacy, wrong).associateWith { ModStore.digest(it) }
        val activation = ModActivation(store)
        val prepared = activation.prepareCandidate(item, roots, "511")
        assertFalse(Files.exists(store.root.resolve("active.json")))
        val directory = store.root.resolve("generations").resolve(requireNotNull(prepared.generation))
        val row = ModStore.readObject(directory.resolve("generation.json"))
            .getJSONArray("resources").getJSONObject(0)
        assertEquals(real, Paths.get(row.getString("source")))
        assertEquals(visual.sha256, ModStore.digest(directory.resolve(row.getString("file"))))
        store.select(item.id, true)
        assertEquals(prepared.generation, activation.prepare(roots, "511").generation)
        val runtime = requireNotNull(ModRuntime.open(store.root))
        fun path(file: Path) = file.toString().replace('\\', '/')
        assertNotNull(runtime.appearanceRead(path(real)))
        assertEquals(runtime.appearanceRead(path(real)), runtime.appearanceRead(real.toUri().toASCIIString()))
        assertNull(runtime.appearanceRead("file://untrusted"+path(real)))
        assertNull(runtime.appearanceRead(path(legacy)))
        assertNull(runtime.appearanceRead(path(wrong)))
        assertEquals(before, before.keys.associateWith { ModStore.digest(it) })
    }

    @Test fun packWithoutRollbackUsesOnlyOneRealInstalledAndroidReference()=fixture().run {
        val stock=original(correct)
        val before=ModStore.digest(stock)
        val (_,group,version)=AndroidAppearance.parse(visual.target)
        val bytes=store.assetPath(item,visual)
        val fresh=ModStore(work.resolve("clean"))
        fun bare()=Files.newInputStream(bytes).use{fresh.importForGame(it,"__data",{roots.values}).items.single()}
        original(otherFiles)
        assertThrows(IllegalArgumentException::class.java){bare()}
        // The same source can be registered through more than one root,
        // but a distinct physical reference is not selected by precedence.
        val installed=Files.newInputStream(bytes).use{fresh.importForGame(it,"__data",{listOf(correct)}).items.single()}
        val replacement=installed.item.assets.single()
        assertEquals(visual.target,replacement.target)
        assertEquals(visual.sha256,replacement.sha256)
        assertFalse(installed.item.enabled)
        val single=work.resolve("install.zip")
        java.util.zip.ZipOutputStream(Files.newOutputStream(single)).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry("patched/$group/$version/__data"))
            Files.copy(bytes,z)
            z.closeEntry()
        }
        val again=Files.newInputStream(single).use{fresh.importForGame(it,"install.zip",{listOf(correct)}).items.single()}
        assertTrue(again.duplicate)
        assertEquals(installed.item.id,again.item.id)
        assertNull(ModRuntime.open(fresh.root))
        assertEquals(before,ModStore.digest(stock))
    }

    @Test fun aRenamedVersionStillRequiresTheExactGroupAndLogicalFile()=fixture().run {
        val initial=original(correct)
        val replacement=initial.parent.parent.resolve("b".repeat(32)).resolve("__data")
        Files.createDirectories(replacement.parent)
        Files.move(initial,replacement)
        store.select(item.id,true)
        val ctl=ModActivation(store,false)
        assertTrue(ctl.prepareForLaunch(roots,"514"))
        val runtime=requireNotNull(ModRuntime.open(store.root))
        assertNull(runtime.appearanceRead(initial.toString().replace('\\','/')))
        assertEquals(visual.sha256,ModStore.digest(Path.of(requireNotNull(
            runtime.appearanceRead(replacement.toString().replace('\\','/'))))))
        Files.write(replacement,byteArrayOf(7))
        assertFalse(ctl.prepareForLaunch(roots,"514"))
        assertNull(ModRuntime.open(store.root))
    }

    @Test fun malformedDuplicateCannotMaskQualifiedStock() = fixture().run {
        val real = original(correct)
        val bad = malformed(otherFiles)
        assertNotNull(ModActivation(store).prepareCandidate(item, roots, "511").generation)
        assertEquals(2L, Files.size(bad))
        assertTrue(Files.isRegularFile(real))
        assertFalse(Files.exists(store.root.resolve("active.json")))
    }

    @Test fun twoDistinctQualifiedPathsStayAmbiguous() = fixture().run {
        original(correct)
        original(otherFiles)
        assertBlockedWithoutPublishing()
    }

    @Test fun matchingNameAndBytesInUnsupportedPathDoNotBind() = fixture().run {
        original(legacyCache)
        assertBlockedWithoutPublishing()
    }

    @Test fun multipleLookalikesWithoutCorrectBytesRemainBlocked() = fixture().run {
        unrelatedBundle(correct)
        malformed(otherFiles)
        assertBlockedWithoutPublishing()
    }
}
