package com.example.limbuszhcn

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DesktopIconsTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun emulatorOnly() { check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish")) }

    @Test fun everyPresetKeepsOneLauncherAndLeavesMainActivityUsable() {
        emulatorOnly()
        val icons = DesktopIcons(context)
        val before = icons.selected()
        try {
            for (style in DesktopIconStyle.entries) {
                icons.select(style)
                assertEquals(style, icons.selected())
                val launch = requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
                assertEquals(style.component(context), launch.component)
                assertEquals(ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR,
                    context.packageManager.resolveActivity(launch, 0)?.activityInfo?.screenOrientation)
                assertNotEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    context.packageManager.getComponentEnabledSetting(ComponentName(context, MainActivity::class.java)))
                val entries = context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName), 0)
                assertEquals(1, entries.size)
                assertNotNull(context.packageManager.resolveActivity(Intent(context, MainActivity::class.java)
                    .setAction(MANAGE_BYBUS_ACTION), 0))
            }
            DesktopIconReceiver().onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
            assertEquals(DesktopIconStyle.entries.last(), icons.selected())
        } finally { icons.select(before) }
    }

    @Test fun packageUpgradeRecoveryRestoresAnAccidentallyMissingEntry() {
        emulatorOnly()
        val icons = DesktopIcons(context)
        val before = icons.selected()
        try {
            DesktopIconStyle.entries.forEach { context.packageManager.setComponentEnabledSetting(it.component(context),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP) }
            DesktopIconReceiver().onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
            assertNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
        } finally { icons.select(before) }
    }

    @Test fun personalImageIsBoundedAndKeepsTransparency() {
        emulatorOnly()
        val source = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888)
        source.setPixel(150, 100, Color.RED)
        val file = File(context.cacheDir, "desktop-icon-test.png")
        file.outputStream().use { source.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val result = DesktopIcons(context).importImage(Uri.fromFile(file))
        assertEquals(384, result.width)
        assertEquals(384, result.height)
        assertEquals(0, Color.alpha(result.getPixel(0, 0)))
        file.writeText("not an image")
        assertThrows(IllegalArgumentException::class.java) { DesktopIcons(context).importImage(Uri.fromFile(file)) }
        assertNotNull(DesktopIcons(context).readCustom())
    }

    @Test fun shortcutHasDistinctIdentityAndPreservesSessionRouting() {
        emulatorOnly()
        val icons = DesktopIcons(context)
        val entry = icons.shortcut(Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888), icons.selected())
        assertEquals(icons.customName(), entry.longLabel.toString())
        assertEquals(icons.selected().component(context), entry.activity)
        val intent = requireNotNull(entry.intent)
        assertEquals(CUSTOM_DESKTOP_ACTION, intent.action)
        assertTrue(shouldResumeLauncherEntry(intent.action, false, false, false))
        assertNotNull(context.packageManager.resolveActivity(intent, 0))
    }

    @Test fun desktopNamePersistsWithoutBeingBoundToTheSelectedPicture() {
        emulatorOnly()
        val icons = DesktopIcons(context)
        val before = icons.customName()
        val image = icons.images.current()?.id
        try {
            icons.renameCustom("  我的巴士  ")
            assertEquals("我的巴士", DesktopIcons(context).customName())
            assertEquals("我的巴士", icons.shortcut(null, icons.selected()).shortLabel.toString())
            assertEquals(image, icons.images.current()?.id)
            icons.renameCustom("BYBUS")
            assertEquals("BYBUS", icons.shortcut(null, icons.selected()).longLabel.toString())
            assertThrows(IllegalArgumentException::class.java) { icons.renameCustom(" ") }
            assertThrows(IllegalArgumentException::class.java) { icons.renameCustom("a\nb") }
            assertThrows(IllegalArgumentException::class.java) { icons.renameCustom("a".repeat(25)) }
            assertEquals("BYBUS", icons.customName())
        } finally { icons.renameCustom(before) }
    }

    @Test fun historySelectionRemovalAndRestartKeepImagesIndependent() {
        emulatorOnly()
        val dir = File(context.cacheDir, "desktop-history-test").apply { deleteRecursively(); mkdirs() }
        fun png(color: Int) = java.io.ByteArrayOutputStream().also { output ->
            Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
                .compress(Bitmap.CompressFormat.PNG, 100, output)
        }.toByteArray()
        val red = png(Color.RED); val blue = png(Color.BLUE)
        try {
            val store = DesktopImageStore(dir)
            val a = store.import(red)
            val b = store.import(blue)
            assertEquals(a.id, store.import(red).id)
            assertEquals(2, store.history().size)
            val restarted = DesktopImageStore(dir)
            assertEquals(a.id, restarted.current()?.id)
            restarted.select(b.id)
            assertEquals(b.id, DesktopImageStore(dir).current()?.id)
            restarted.clear()
            assertNull(restarted.current())
            assertEquals(2, restarted.history().size)
            restarted.select(a.id)
            restarted.delete(b.id)
            assertEquals(a.id, restarted.current()?.id)
            restarted.delete(a.id)
            assertNull(DesktopImageStore(dir).current())
            assertTrue(DesktopImageStore(dir).history().isEmpty())
            assertFalse(a.file.exists()); assertFalse(b.file.exists())
            assertThrows(IllegalArgumentException::class.java) { restarted.select(b.id) }
            assertThrows(IllegalArgumentException::class.java) { restarted.delete("../custom") }
        } finally { dir.deleteRecursively() }
    }

    @Test fun legacyImageIsMigratedOnceAndDeletionDoesNotResurrectIt() {
        emulatorOnly()
        val dir = File(context.cacheDir, "desktop-legacy-test").apply { deleteRecursively(); mkdirs() }
        try {
            File(dir, "custom.png").outputStream().use { output ->
                Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, output)
            }
            File(dir, "custom.png").copyTo(File(dir, "pinned.png"))
            val store = DesktopImageStore(dir)
            val item = requireNotNull(store.current())
            assertEquals(1, store.history().size)
            store.delete(item.id)
            assertFalse(File(dir, "custom.png").exists())
            assertFalse(File(dir, "pinned.png").exists())
            assertTrue(DesktopImageStore(dir).history().isEmpty())
        } finally { dir.deleteRecursively() }
    }
}
