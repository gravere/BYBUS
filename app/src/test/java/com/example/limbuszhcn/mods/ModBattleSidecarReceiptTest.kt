package com.example.limbuszhcn.mods

import org.junit.Assert.assertEquals
import org.junit.Test

class ModBattleSidecarReceiptTest {
    @Test fun requiresExactRevisionAndDistinctNonzeroInstancesForCoexistence() {
        val reports = ModBattleSidecarReceipt()
        reports.record("r1|coexistence-and-canonical-keys|7|8", "r2")
        reports.record("r2|coexistence-and-canonical-keys|7|7", "r2")
        reports.record("r2|coexistence-and-canonical-keys|7|0", "r2")
        assertEquals("", reports.statusFor("r2"))
        reports.record("r2|coexistence-and-canonical-keys|7|-8", "r2")
        assertEquals("coexistence-and-canonical-keys 7 / -8", reports.statusFor("r2"))
        assertEquals("", reports.statusFor("r3"))
    }
}
