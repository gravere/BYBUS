package com.example.limbuszhcn.mods

import org.junit.Assert.assertEquals
import org.junit.Test

class ModVoiceQaReceiptTest {
    @Test fun doesNotAcceptAResultFromAPreviousActivationOfTheSameFixture() {
        val receipt = ModVoiceQaReceipt()
        val first = "${"a".repeat(64)}:5"
        val second = "${"a".repeat(64)}:7"
        receipt.record("$first|armed", first)
        assertEquals("armed", receipt.statusFor(first))
        receipt.record("$first|committed", second)
        assertEquals("", receipt.statusFor(second))
        receipt.record("$second|armed", second)
        receipt.record("$second|bus-group", second)
        assertEquals("bus-group", receipt.statusFor(second))
    }

    @Test fun reportsOnlyFixedStagesNotPathsOrArbitraryText() {
        val receipt = ModVoiceQaReceipt()
        val token = "off:2"
        receipt.record("$token|unselected", token)
        receipt.record("$token|armed|/private/test.wav", token)
        receipt.record("$token|${"x".repeat(141)}", token)
        receipt.record("armed", token)
        assertEquals("unselected", receipt.statusFor(token))
    }
}
