package com.example.limbuszhcn.update

import com.example.limbuszhcn.selfupdate.AppReleases
import com.example.limbuszhcn.selfupdate.AppUpdateHistory
import org.junit.Assert.*
import org.junit.Test

class FreshMetadataRequestTest {
    @Test fun refreshUsesUniqueRequestsWithinOneClockTickAndKeepsOnlyKnownEndpoints() {
        val first = FreshMetadataRequest.address(AppReleases.NOTICE)
        val second = FreshMetadataRequest.address(AppReleases.NOTICE)
        assertNotEquals(first, second)
        assertEquals(AppReleases.NOTICE, FreshMetadataRequest.original(first))
        assertTrue(AppReleases.allowed(first))
        assertTrue(AppReleases.allowed(FreshMetadataRequest.address(AppUpdateHistory.URL)))
        assertFalse(AppReleases.allowed(first + "&redirect=https://example.com"))
        assertFalse(AppReleases.allowed(first.replace("gravere/BYBUS", "other/repository")))
        assertFalse(AppReleases.allowed(FreshMetadataRequest.address("https://github.com/gravere/BYBUS/releases/download/v1.0.135-build.191/BYBUS-Android.apk")))
    }
}
