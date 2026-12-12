package com.example.limbuszhcn.container

import com.lody.virtual.helper.compat.LimbusStoragePaths
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LimbusStoragePathsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun missingFilesChildRecoversOnlyInsideTheExistingGameMapping() {
        val visible = "/data/user/0/${LimbusStoragePaths.GAME}/"
        val root = temp.newFolder("guest", LimbusStoragePaths.GAME)
        val original = File(visible, "files")
        val child = File(root, "files")
        assertEquals(child, LimbusStoragePaths.internalFilesFallback(original, visible, root.path))
        val resource = File(child, "old").apply { writeText("existing") }
        assertEquals(child, LimbusStoragePaths.internalFilesFallback(null, visible, root.path))
        assertEquals("existing", resource.readText())
        val other = temp.newFolder("other")
        for (invalid in listOf(visible, null, "", "/data/data/${LimbusStoragePaths.GAME}", other.path,
            File(other, LimbusStoragePaths.GAME).path, LimbusStoragePaths.GAME)) {
            assertEquals(original, LimbusStoragePaths.internalFilesFallback(original, visible, invalid))
        }
        assertTrue(other.listFiles()!!.isEmpty())
    }

    @Test fun javaContextReusesExistingMappedResourcesWhenVisibleDirectoryIsUnreadable() {
        val visible = File(temp.root, "unreadable")
        val mapped = temp.newFolder("mapped")
        val asset = File(mapped, "bundle").apply { writeText("existing resource") }
        val result = LimbusStoragePaths.javaContextDirectory(false, visible, mapped)
        assertEquals(mapped, result)
        assertEquals("existing resource", File(result, "bundle").readText())
        assertFalse(visible.exists())
        assertTrue(asset.isFile)
    }

    @Test fun wrappedContextHonorsProcessFallbackAndKeepsWorkingAliasOtherwise() {
        val visible = temp.newFolder("visible")
        val mapped = temp.newFolder("mapped")
        assertEquals(mapped, LimbusStoragePaths.javaContextDirectory(true, visible, mapped))
        assertEquals(visible, LimbusStoragePaths.javaContextDirectory(false, visible, mapped))
    }

    @Test fun javaIoMappingIsLimitedToTheExactVirtualGamePackage() {
        assertTrue(LimbusStoragePaths.isGamePath("/data/user/0/com.ProjectMoon.LimbusCompany"))
        assertTrue(LimbusStoragePaths.isGamePath("/storage/emulated/0/Android/data/com.ProjectMoon.LimbusCompany/files/a"))
        for(path in listOf("/data/user/0/com.ProjectMoon.LimbusCompany.fake/files","/data/user/0/io.github.gravere.bybus/files",
            "/data/user/0/com.google.android.gms","/storage/emulated/0/Download/a"))
            assertFalse(LimbusStoragePaths.isGamePath(path))
    }
    @Test fun secondaryAndroidUserKeepsTheSameGuestDirectoryAsTheCoverageReader() {
        for (hostUser in listOf(0, 10, 11, 999)) {
            val storage = File("/data/user/$hostUser/io.github.gravere.bybus/virtual/storage/emulated/0")
            val mappings = linkedMapOf<String, String>()
            LimbusStoragePaths.redirectPackageDirectories("com.ProjectMoon.LimbusCompany", storage) { source, target ->
                assertNull(mappings.put(source, target))
            }
            assertEquals(3, mappings.size)
            for (area in listOf("data", "obb", "media")) {
                val relative = "Android/$area/com.ProjectMoon.LimbusCompany"
                assertEquals(File(storage, relative).absolutePath,
                    mappings["/storage/emulated/0/$relative/"])
            }
            // Only app-specific aliases: no access to another user's storage root.
            assertFalse(mappings.containsKey("/storage/emulated/0/"))
            assertFalse(mappings.keys.any { "/Android/data/io.github.gravere.bybus" in it })
        }
    }

    @Test fun unrelatedGuestDoesNotAcquireGameStorageAliases() {
        LimbusStoragePaths.redirectPackageDirectories("com.google.android.gms", File("/virtual/storage")) { _, _ ->
            fail("Unrelated guest was redirected")
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun arbitraryStorageAreasAreRejected() {
        LimbusStoragePaths.visiblePackageDirectory("../..")
    }
}
