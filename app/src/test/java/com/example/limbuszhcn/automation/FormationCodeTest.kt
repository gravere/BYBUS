package com.example.limbuszhcn.automation

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.GZIPOutputStream

class FormationCodeTest {
    @Test fun externalCodeKeepsTwelveSlotsAndNeverInventsOwnership() {
        // Public R894/LimbusTeamCodes README fixture; not a recommended or tested farming team.
        val result=FormationCode.read("H4sIAAAAAAAACnMMdEx3BAInR2cQ5ejq6AmmqSLsaGsLANDKykhgAAAA")
        assertTrue(result is FormationRead.Known)
        val formation=(result as FormationRead.Known).formation
        assertEquals(12,formation.members.size)
        assertEquals((1..12).toList(),formation.members.map {it.sinner})
        assertTrue(formation.members.all {it.egos.size==5})
    }
    @Test fun futureCorruptAndOversizedEncodingsNeverBecomeValidFormations() {
        assertTrue(FormationCode.read("future-code") is FormationRead.Unrecognized)
        val output=ByteArrayOutputStream()
        GZIPOutputStream(output).use {it.write(ByteArray(100_000){'A'.code.toByte()})}
        assertTrue(FormationCode.read(Base64.getEncoder().encodeToString(output.toByteArray())) is FormationRead.Unrecognized)
        assertTrue(FormationCode.read("A".repeat(8193)) is FormationRead.Unrecognized)
    }
}
