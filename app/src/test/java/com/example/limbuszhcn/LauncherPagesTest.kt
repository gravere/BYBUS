package com.example.limbuszhcn

import org.junit.Assert.*
import org.junit.Test

class LauncherPagesTest {
    private val all = LauncherPage.available(true, true)
    private fun restored(raw: String?) = LauncherPage.restore(raw, all)

    @Test fun defaultAndExplicitlyEmptyAreDifferent() {
        assertEquals(listOf(LauncherPage.Home, LauncherPage.Cruise), restored(null))
        assertEquals(listOf(LauncherPage.Home), restored(""))
        assertEquals(10, all.size)
        assertEquals(all.size, all.map { it.id }.distinct().size)
    }

    @Test fun disabledFeaturesUnknownKeysAndDuplicateIdsNeverProducePages() {
        val limited = LauncherPage.available(false, false)
        assertEquals(listOf(LauncherPage.Home), LauncherPage.restore(null, limited))
        assertEquals(listOf(LauncherPage.Home, LauncherPage.Google),
            LauncherPage.restore("home,cruise,helm,mods,account,google,google", limited))
    }

    @Test fun legacyHelmIsMigratedInPlaceWithoutDuplicatePages() {
        assertEquals(listOf(LauncherPage.Home,LauncherPage.Cruise),restored("helm"))
        val pages=restored("mods,helm,updates,cruise,helm")
        assertEquals(listOf(LauncherPage.Home,LauncherPage.Mods,LauncherPage.Cruise,LauncherPage.Updates),pages)
        assertEquals("mods,cruise,updates",LauncherPage.encode(pages))
    }

    @Test fun oneHorizontalGestureChangesOnlyOnePager() {
        assertEquals(1,outwardPage(3,3,4,-96f,9f,64f))
        assertEquals(-1,outwardPage(0,0,4,96f,9f,64f))
        assertEquals(0,outwardPage(2,3,4,-200f,0f,64f))
        assertEquals(0,outwardPage(3,3,4,-12f,0f,64f))
        assertEquals(0,outwardPage(3,3,4,-72f,111f,64f))
        assertEquals(0,outwardPage(3,3,4,98f,0f,64f))
        assertEquals(0,outwardPage(0,0,1,-98f,0f,64f))
    }

    @Test fun everyChoiceSurvivesAnOrderedRoundTrip() {
        val pages = listOf(LauncherPage.Home) + all.reversed()
        assertEquals(pages, restored(LauncherPage.encode(pages)))
    }

    @Test fun editingKeepsDestinationByIdAndDismissalCannotChangeIt() {
        val current = restored("cruise,helm,mods")
        assertEquals(LauncherPage.Mods, LauncherPage.afterEdit(current, LauncherPage.Mods, restored("mods")))
        assertEquals(LauncherPage.Home, LauncherPage.afterEdit(current, LauncherPage.Mods, restored("cruise,helm")))
        assertEquals(LauncherPage.Google, LauncherPage.afterEdit(current, LauncherPage.Mods, restored("mods,google,coverage")))
    }
}
