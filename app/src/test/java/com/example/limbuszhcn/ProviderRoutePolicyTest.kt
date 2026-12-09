package com.example.limbuszhcn

import com.lody.virtual.helper.compat.ProviderRoutePolicy
import org.junit.Assert.*
import org.junit.Test

class ProviderRoutePolicyTest {
    @Test fun callersAreScopedWithoutBrandOrSdkRules() {
        listOf("com.ProjectMoon.LimbusCompany", "com.google.android.gms", "com.android.vending").forEach {
            assertTrue(ProviderRoutePolicy.supportedCaller(it))
        }
        listOf(null, "io.github.gravere.bybus", "com.google.android.gms.other", "other.guest").forEach {
            assertFalse(ProviderRoutePolicy.supportedCaller(it))
        }
    }
    @Test fun gameDerivedContextUsesVerifiedOwnershipInsteadOfAttributionAlias() {
        val game = "com.ProjectMoon.LimbusCompany"
        val host = "io.github.gravere.bybus"
        assertTrue(ProviderRoutePolicy.ownsGameDerivedContext(host, game, false))
        assertTrue(ProviderRoutePolicy.ownsGameDerivedContext(game, game, false))
        assertTrue(ProviderRoutePolicy.ownsGameDerivedContext(game, null, false))
        assertFalse(ProviderRoutePolicy.ownsGameDerivedContext(game, host, false))
        assertFalse(ProviderRoutePolicy.ownsGameDerivedContext(game, "other.guest", false))
        assertFalse(ProviderRoutePolicy.ownsGameDerivedContext(host, null, false))
        assertFalse(ProviderRoutePolicy.ownsGameDerivedContext(null, null, false))
        assertTrue(ProviderRoutePolicy.ownsGameDerivedContext(host, game, true))
        assertFalse(ProviderRoutePolicy.ownsGameDerivedContext(game, null, true))
        assertFalse(ProviderRoutePolicy.ownsGameDerivedContext(host, host, true))
        assertTrue(ProviderRoutePolicy.isExplicitGameContextRequest(game))
        listOf(host, "other.guest", null).forEach {
            assertFalse(ProviderRoutePolicy.isExplicitGameContextRequest(it))
        }
    }

    @Test fun physicalUserIsNotConfusedWithVirtualUser() {
        assertEquals("gms.settings", ProviderRoutePolicy.localAuthority("gms.settings", 10))
        assertEquals("gms.settings", ProviderRoutePolicy.localAuthority("10@gms.settings", 10))
        assertNull(ProviderRoutePolicy.localAuthority("0@gms.settings", 10))
        assertNull(ProviderRoutePolicy.localAuthority("10@gms.settings", 0))
    }
    @Test fun malformedAndDocumentAuthoritiesStayWithAndroid() {
        listOf(null, "", "@gms", "a@gms", "-1@gms", "99999999999@gms", "0@", "0@gms@extra",
            "content://gms", "gms/path", "gms;other", "gms other", "com.android.externalstorage.documents").forEach {
            assertNull(it, ProviderRoutePolicy.localAuthority(it, 0))
        }
    }
}
