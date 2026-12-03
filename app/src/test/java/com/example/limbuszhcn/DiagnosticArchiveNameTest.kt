package com.example.limbuszhcn

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class DiagnosticArchiveNameTest {
    @Test fun versionsSurviveExportRecreation() {
        val name=DiagnosticArchiveName.create("v1.1.0",250,"1.119.1",494,"20261202-180000")
        assertEquals("BYBUS-1.1.0-b250_游戏-1.119.1-b494_20261202-180000.zip",name)
        val directory=Files.createTempDirectory("diagnostic-name")
        val archive=directory.resolve(name);Files.write(archive,byteArrayOf(1))
        DiagnosticExportState(directory).begin(archive)
        assertEquals(archive,DiagnosticExportState(directory).read()!!.archive)
    }
    @Test fun legacyAndMissingVersionRemainSupported() {
        assertTrue(DiagnosticArchiveName.accepts("limbus-diagnostics-20261112-170000.zip"))
        assertTrue(DiagnosticArchiveName.create("v1.1.0",250,null,null,"20261202-180000").contains("游戏-未导入"))
        assertTrue(DiagnosticArchiveName.create("v1.1.0",250,null,494,"20261202-180000").contains("游戏-b494"))
        assertFalse(DiagnosticArchiveName.accepts("../limbus-diagnostics-20261112-170000.zip"))
        assertFalse(DiagnosticArchiveName.accepts("BYBUS-1.1_游戏-../../data_20261202-180000.zip"))
    }
}
