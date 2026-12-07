package com.example.limbuszhcn

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lody.virtual.helper.compat.LimbusStoragePaths
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GameStorageAliasDeviceTest {
    @Test fun unreadableAliasStillOpensExistingAndroidResource() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = Files.createTempDirectory(context.cacheDir.toPath(), "game-storage-alias-").toFile()
        val visible = File(root, "inaccessible-files")
        val mapped = File(root, "mapped-files").apply { check(mkdir()) }
        val bundle = File(mapped, "fixture.bundle")
        try {
            val expected = byteArrayOf(36, 1, 29, 7)
            bundle.writeBytes(expected)
            assertFalse(visible.isDirectory)
            val selected = LimbusStoragePaths.javaContextDirectory(false, visible, mapped)
            assertEquals(mapped, selected)
            assertArrayEquals(expected, File(selected, bundle.name).readBytes())
            assertFalse(visible.exists())
        } finally {
            bundle.delete()
            mapped.delete()
            root.delete()
        }
    }
}
