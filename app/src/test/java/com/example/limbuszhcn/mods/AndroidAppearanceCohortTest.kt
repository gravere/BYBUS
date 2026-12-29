package com.example.limbuszhcn.mods

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.MessageDigest
import java.util.zip.ZipFile
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Optional original ZIP fixtures. Never modify the supplied cache or trust a
 * rollback directory as evidence of the current installed game version. */
class AndroidAppearanceCohortTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun combinedNativePackagesServeEveryAuthoredEntryAcrossSelectionChanges() {
        val stock = System.getenv("BYBUS_ANDROID_STOCK")?.let(Path::of)
        val archives = System.getenv("BYBUS_ANDROID_REPLACE_PACKS")?.split(File.pathSeparatorChar)
            ?.filter { it.isNotBlank() }?.map(Path::of).orEmpty()
        assumeTrue(stock != null && archives.isNotEmpty())
        val source = requireNotNull(stock).toRealPath()
        require(archives.size in 2..32)
        val work = tmp.newFolder().toPath()
        val files = work.resolve("files")
        val cache = files.resolve("UnityCache/Shared")
        val store = ModStore(work.resolve("mods"))
        val inventory by lazy {
            Files.walk(source, 3).use { stream ->
                stream.filter { it.fileName.toString() == "__data" && Files.isRegularFile(it, NOFOLLOW_LINKS) }
                    .iterator().asSequence().toList()
            }
        }
        fun copy(file: Path): Path {
            require(file.startsWith(source) && file.toRealPath() == file && Files.isRegularFile(file, NOFOLLOW_LINKS))
            val dest = cache.resolve(source.relativize(file))
            Files.createDirectories(dest.parent)
            if (!Files.exists(dest)) Files.copy(file, dest)
            return dest
        }
        val authored = linkedMapOf<Path, String>()
        for (archive in archives) {
            val before = authored.size
            ZipFile(archive.toFile()).use { zip ->
                for (entry in zip.entries().asSequence()) {
                    if (!entry.name.endsWith("/__data") || "/patched/" !in entry.name) continue
                    val key = entry.name.substringAfter("/patched/")
                    require(Regex("[a-f0-9]{32}/[a-f0-9]{32}/__data").matches(key))
                    require(entry.size in 1..256L*1024*1024)
                    val original = source.resolve(key)
                    val local = copy(original)
                    val next = Files.createTempFile(work, "authored-", ".bundle")
                    Files.newOutputStream(next).use { dst -> zip.getInputStream(entry).use { it.copyTo(dst) } }
                    require(authored.put(local, ModStore.digest(next)) == null)
                    val proof = AndroidAppearance.inspect(original, next, key.substringBefore('/'))
                    proof.rebuilt?.let { rebuild ->
                        AndroidRebuiltScene.verify(original, next, rebuild, inventory).forEach { copy(it.path) }
                    }
                    if (proof.dependencies.isNotEmpty()) {
                        AndroidRetainedVisualGraph.installedDependencies(original, proof.dependencies, inventory, proof.shaders)
                            .forEach { copy(it.path) }
                    }
                }
            }
            assertTrue(authored.size > before)
            val result = Files.newInputStream(archive).use { store.importLibrary(it, archive.fileName.toString()) }
            assertTrue(result.skipped.isEmpty())
            result.items.forEach { store.select(it.item.id, true) }
        }

        ModActivation(store, false).prepare(mapOf("cache" to files), "fixture")
        val on = ModLiveGeneration(store.root).refresh()
        assertTrue(on.accepted)
        val runtime = requireNotNull(on.runtime)
        assertEquals(authored.size, runtime.appearanceCount)
        val off = ModLiveGeneration.Selection("off", null, true)
        val routes = ModReadRoutes(off, false)
        for ((path, expected) in authored) {
            val input = path.toString().replace('\\','/')
            val baseline = ModStore.digest(source.resolve(cache.relativize(path)))
            assertNull(routes.appearance(input))
            routes.publish(on)
            val mapped = requireNotNull(routes.appearance(input))
            assertEquals(expected, ModStore.digest(Path.of(mapped)))
            assertEquals(mapped, routes.cached(input))
            assertEquals(mapped, routes.bundle(path.toUri().toASCIIString()))
            Files.newInputStream(Path.of(mapped)).use { stream ->
                routes.publish(off)
                assertNull(routes.cached(input))
                assertNull(routes.bundle(path.toUri().toASCIIString()))
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(16384)
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
                assertEquals(expected, digest.digest().joinToString("") { "%02x".format(it) })
            }
            routes.publish(on)
            assertEquals(mapped, routes.appearance(input))
            assertNull(routes.appearance(input.replace("/Shared/", "/Shared/../Shared/")))
            assertEquals(baseline, ModStore.digest(path))
            routes.publish(off)
        }
        assertEquals(authored.size, runtime.requestedAppearanceCount)
    }
}
