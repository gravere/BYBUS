package com.example.limbuszhcn.container

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NativeLibraryDeploymentTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun apk(vararg entries: Pair<String, ByteArray>): Path = temporary.newFile().toPath().also { path ->
        ZipOutputStream(Files.newOutputStream(path)).use { zip -> entries.forEach { (name, bytes) ->
            zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
        } }
    }

    @Test fun translatedHostRepairsMismatchedGmsCoreLibrariesWithoutReinstallingAccountData() {
        val root = temporary.newFolder().toPath()
        val target = root.resolve("lib")
        val account = Files.write(root.resolve("account"), byteArrayOf(6))
        val abiOrder = listOf("x86_64", "arm64-v8a")
        val archive = apk("lib/x86_64/libcronet.so" to byteArrayOf(1, 2),
            "lib/arm64-v8a/libcronet.so" to byteArrayOf(3, 4))
        val files = listOf(archive)
        NativeLibraryDeployment(target, abiOrder).install(files)
        val deployed = target.resolve("libcronet.so")
        assertArrayEquals(byteArrayOf(1, 2), Files.readAllBytes(deployed))
        val engine = NativeLibraryDeployment(target, runtimeLibraryAbis(abiOrder))
        assertFalse(engine.isComplete(files))
        assertEquals(1, engine.install(files))
        assertTrue(engine.isComplete(files))
        assertArrayEquals(byteArrayOf(3, 4), Files.readAllBytes(deployed))
        assertArrayEquals(byteArrayOf(6), Files.readAllBytes(account))
        assertEquals(listOf("arm64-v8a"), runtimeLibraryAbis(listOf("arm64-v8a")))
        assertTrue(runtimeLibraryAbis(listOf("x86_64")).isEmpty())
        val unsupported = apk("lib/x86_64/libcronet.so" to byteArrayOf(7, 9))
        assertThrows(IllegalArgumentException::class.java) { engine.install(listOf(unsupported)) }
        assertArrayEquals(byteArrayOf(3, 4), Files.readAllBytes(deployed))
    }

    @Test fun sameApkRepairsMissingTruncatedAndSameSizeCorruptLibraries() {
        val root = temporary.newFolder().toPath(); val target = root.resolve("lib")
        val archive = apk("lib/arm64-v8a/libgoogle.so" to byteArrayOf(1,2,3))
        val deployment = NativeLibraryDeployment(target, listOf("arm64-v8a"))
        assertFalse(deployment.isComplete(listOf(archive))); deployment.install(listOf(archive))
        assertTrue(deployment.isComplete(listOf(archive)))
        for (bytes in listOf(byteArrayOf(1), byteArrayOf(4,5,6))) {
            Files.write(target.resolve("libgoogle.so"), bytes)
            assertFalse(deployment.isComplete(listOf(archive)))
            deployment.install(listOf(archive))
            assertArrayEquals(byteArrayOf(1,2,3), Files.readAllBytes(target.resolve("libgoogle.so")))
        }
        Files.delete(target.resolve("libgoogle.so")); assertFalse(deployment.isComplete(listOf(archive)))
        deployment.install(listOf(archive)); assertTrue(deployment.isComplete(listOf(archive)))
    }

    @Test fun coldLaunchRepairsAReplacedOrMissingLibraryWithoutReimportingTheGame() {
        val root = temporary.newFolder().toPath()
        val target = root.resolve("lib")
        val archive = apk("lib/arm64-v8a/libil2cpp.so" to byteArrayOf(1, 2, 3))
        val deployment = NativeLibraryDeployment(target, listOf("arm64-v8a"), "libil2cpp.so")
        deployment.install(listOf(archive))
        val library = target.resolve("libil2cpp.so")
        val data = Files.write(root.resolve("player-data"), byteArrayOf(7))
        val originalTime = Files.getLastModifiedTime(library)
        deployment.ensureForLaunch(listOf(archive))
        assertEquals(originalTime, Files.getLastModifiedTime(library))

        // Keep both size and mtime, as can happen when files are restored from a backup.
        val wrong = Files.write(root.resolve("wrong.so"), byteArrayOf(4, 5, 6))
        Files.setLastModifiedTime(wrong, originalTime)
        Files.move(wrong, library, REPLACE_EXISTING)
        deployment.ensureForLaunch(listOf(archive))
        assertArrayEquals(byteArrayOf(1, 2, 3), Files.readAllBytes(library))

        Files.delete(library)
        deployment.ensureForLaunch(listOf(archive))
        assertArrayEquals(byteArrayOf(1, 2, 3), Files.readAllBytes(library))
        assertArrayEquals(byteArrayOf(7), Files.readAllBytes(data))
    }

    @Test fun coldLaunchUsesTheLibrariesInTheCurrentSplitEvenIfItsPathDoesNotChange() {
        val target = temporary.newFolder().toPath().resolve("lib")
        val base = apk("assets/game.dat" to byteArrayOf(0))
        val split = apk("lib/arm64-v8a/libil2cpp.so" to byteArrayOf(1, 2, 3))
        val paths = listOf(base, split)
        val deployment = NativeLibraryDeployment(target, listOf("arm64-v8a"), "libil2cpp.so")
        deployment.install(paths)
        deployment.ensureForLaunch(paths)
        Files.copy(apk("lib/arm64-v8a/libil2cpp.so" to byteArrayOf(4, 5, 6)), split, REPLACE_EXISTING)
        deployment.ensureForLaunch(paths)
        assertArrayEquals(byteArrayOf(4, 5, 6), Files.readAllBytes(target.resolve("libil2cpp.so")))
    }

    @Test fun interruptedDirectorySwapRestoresPreviousWithoutTouchingAccountData() {
        val root = temporary.newFolder().toPath(); val target = root.resolve("lib")
        val archive = apk("lib/arm64-v8a/libgoogle.so" to byteArrayOf(7))
        val deployment = NativeLibraryDeployment(target, listOf("arm64-v8a"))
        val account = root.resolve("accounts.db").also { Files.write(it, byteArrayOf(9)) }
        deployment.install(listOf(archive))
        Files.move(target, root.resolve(".lib.previous"))
        val abandoned = Files.createDirectories(root.resolve(".lib.staging-00000000-0000-0000-0000-000000000001"))
        Files.write(abandoned.resolve("partial"), byteArrayOf(3))
        // VEnvironment can recreate an empty target before the completeness check.
        Files.createDirectories(target)
        assertFalse(deployment.isComplete(listOf(archive)))
        deployment.install(listOf(archive))
        assertTrue(deployment.isComplete(listOf(archive))); assertFalse(Files.exists(abandoned))
        assertArrayEquals(byteArrayOf(9), Files.readAllBytes(account))
    }

    @Test fun rejectsUnsupportedAbiDuplicateLibrariesAndMissingGameCoreBeforeReplacingAnything() {
        val root = temporary.newFolder().toPath(); val target = root.resolve("lib")
        val valid = apk("lib/arm64-v8a/libil2cpp.so" to byteArrayOf(1))
        val deployment = NativeLibraryDeployment(target, listOf("arm64-v8a"), "libil2cpp.so")
        deployment.install(listOf(valid))
        val unsupported = apk("lib/x86/libil2cpp.so" to byteArrayOf(2))
        val missing = apk("lib/arm64-v8a/libother.so" to byteArrayOf(2))
        for (set in listOf(listOf(unsupported), listOf(missing), listOf(valid,valid))) {
            assertThrows(IllegalArgumentException::class.java) { deployment.install(set) }
            assertTrue(deployment.isComplete(listOf(valid)))
        }
    }
}
