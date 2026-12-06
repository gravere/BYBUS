package com.example.limbuszhcn.container

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ContainerLocalizeEvidenceTest {
    @get:Rule val temp=TemporaryFolder()

    @Test fun distinguishesArchiveOnlyAndPendingFromExtracted() {
        val root=temp.newFolder("localize")
        root.resolve("localize_jp.zip").writeBytes(byteArrayOf(1,2,3))
        root.resolve("en").mkdir()
        root.resolve("Temp/LocalizeTemp_kr/LocalizeTemp_kr").apply{mkdirs();resolve("non-public-entry.json").writeText("not logged")}
        val summary=containerLocalizeEvidence(root)
        assertTrue(summary.contains("jp.zipBytes=3 jp.dirEntries=-1"))
        assertTrue(summary.contains("en.zipBytes=-1 en.dirEntries=0"))
        assertTrue(summary.contains("kr.zipBytes=-1 kr.dirEntries=-1 kr.pendingEntries=1"))
        assertFalse(summary.contains(root.absolutePath))
        assertFalse(summary.contains("non-public-entry"))
    }

    @Test fun missingRootIsNotReportedAsEmptyExtractedLanguage() {
        val summary=containerLocalizeEvidence(temp.root.resolve("absent"))
        assertTrue(summary.contains("rootExists=false"))
        assertTrue(summary.contains("remoteListBytes=-1"))
        assertTrue(summary.contains("jp.dirEntries=-1"))
    }
}
