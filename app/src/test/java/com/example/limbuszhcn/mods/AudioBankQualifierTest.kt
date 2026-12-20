package com.example.limbuszhcn.mods

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AudioBankQualifierTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun ints(vararg values: Int) = ByteBuffer.allocate(4 * values.size)
        .order(ByteOrder.LITTLE_ENDIAN).apply { values.forEach { putInt(it) } }.array()
    private fun mark(s: String) = s.toByteArray(Charsets.US_ASCII)
    private fun chunk(kind: String, body: ByteArray) =
        mark(kind) + ints(body.size) + body + ByteArray(body.size and 1)
    private fun riff(kind: String, vararg chunks: ByteArray): ByteArray {
        val content = ByteArrayOutputStream().apply { write(mark(kind)); chunks.forEach { write(it) } }.toByteArray()
        return mark("RIFF") + ints(content.size) + content
    }
    private fun fsb(codec: Int = 15, value: Byte = 20): ByteArray =
        mark("FSB5") + ints(1, 1, 8, 0, 1, codec) + ByteArray(32 + 8) + byteArrayOf(value)
    private fun bank(vararg sounds: ByteArray) = riff("FEV ", chunk("FMT ", ints(142, 140)),
        chunk("LIST", mark("PROJ")), *sounds.map { chunk("SND ", ByteArray(8) + it) }.toTypedArray())
    private fun save(data: ByteArray) = Files.write(temporary.newFile().toPath(), data)
    private fun state(data: ByteArray) = AudioBankQualifier.inspect(save(data)).status

    @Test fun onlyRepairsStaleSizeOfAnOtherwiseCompleteTrailingSampleChunk() {
        val stream = mark("FSB5") + ints(1, 1, 8, 0, 2, 15) + ByteArray(32 + 8 + 2)
        val block = chunk("SND ", ByteArray(12) + stream)
        val header = arrayOf(chunk("FMT ", ints(142, 140)), chunk("LIST", mark("PROJ")))
        val good = riff("FEV ", *header, block)
        ints(999999).copyInto(block, 4)
        val staged = save(riff("FEV ", *header, block))
        assertEquals(AudioBankQualifier.Status.INVALID_CONTAINER, AudioBankQualifier.inspect(staged).status)
        AudioBankQualifier.normalizeStagedBank(staged)
        org.junit.Assert.assertArrayEquals(good, Files.readAllBytes(staged))
        assertEquals(AudioBankQualifier.Container.FEV_SAMPLES, AudioBankQualifier.inspect(staged).profile?.container)
        val clipped = riff("FEV ", *header, block.dropLast(2).toByteArray())
        val invalid = save(clipped)
        AudioBankQualifier.normalizeStagedBank(invalid)
        org.junit.Assert.assertArrayEquals(clipped, Files.readAllBytes(invalid))
    }

    @Test fun distinguishesMetadataAndSampleBanksFromRenamedWave() {
        assertEquals(AudioBankQualifier.Status.NOT_FMOD, state(riff("WAVE", chunk("data", byteArrayOf(1)))))
        assertEquals(AudioBankQualifier.Container.FEV_METADATA, AudioBankQualifier.inspect(save(bank())).profile?.container)
        assertEquals(AudioBankQualifier.Container.FEV_SAMPLES, AudioBankQualifier.inspect(save(bank(fsb()))).profile?.container)
        assertEquals(AudioBankQualifier.Container.FSB5, AudioBankQualifier.inspect(save(fsb())).profile?.container)
    }

    @Test fun rejectsOuterChunkAndFsbExtentErrors() {
        val outer = bank(fsb()).copyOf().apply { ints(12).copyInto(this, 4) }
        val badChunk = bank(fsb()).copyOf().apply { ints(-1).copyInto(this, 44) }
        val badData = fsb().copyOf().apply { ints(Int.MAX_VALUE).copyInto(this, 20) }
        assertEquals(AudioBankQualifier.Status.INVALID_CONTAINER, state(outer))
        assertEquals(AudioBankQualifier.Status.INVALID_CONTAINER, state(badChunk))
        assertEquals(AudioBankQualifier.Status.INVALID_CONTAINER, state(bank(badData)))
    }

    @Test fun doesNotSearchForFsbHeaderInsideUnknownPayload() {
        val unknown = riff("FEV ", chunk("FMT ", ints(142, 140)), chunk("LIST", mark("PROJ")),
            chunk("SND ", ByteArray(32) + fsb()))
        assertEquals(AudioBankQualifier.Status.UNVERIFIED_LAYOUT, state(unknown))
    }

    @Test fun recognizesObservedSplitBankPaddingButNotNonzeroPreambles() {
        val first = chunk("SND ", ByteArray(10) + fsb(16))
        val second = chunk("SND ", ByteArray(24) + fsb(15))
        val prefix = arrayOf(chunk("FMT ", ints(142, 140)), chunk("LIST", mark("PROJ")))
        val split = riff("FEV ", *prefix, first, second)
        assertEquals(listOf(16L, 15L), AudioBankQualifier.inspect(save(split)).profile?.streams?.map { it.codec })
        val nonzero = chunk("SND ", ByteArray(10) { 1 } + fsb())
        assertEquals(AudioBankQualifier.Status.UNVERIFIED_LAYOUT, state(riff("FEV ", *prefix, nonzero)))
    }

    @Test fun provesEveryObservedZeroAlignmentAndAnExactFsbEnd() {
        val prefix = arrayOf(chunk("FMT ", ints(142, 140)), chunk("LIST", mark("PROJ")))
        for (gap in 0..30 step 2) {
            val framed = riff("FEV ", *prefix, chunk("SND ", ByteArray(gap) + fsb(16)))
            assertEquals("even zero padding $gap", AudioBankQualifier.Status.STRUCTURAL_MATCH_ONLY, state(framed))
        }
        val malformed = listOf(
            ByteArray(29) + fsb(16),
            ByteArray(32) + fsb(16),
            ByteArray(30).also { it[3] = 1 } + fsb(16),
            ByteArray(2) + mark("FSB5") + ByteArray(24) + fsb(16)
        )
        for (body in malformed) {
            assertEquals(AudioBankQualifier.Status.UNVERIFIED_LAYOUT, state(riff("FEV ", *prefix, chunk("SND ", body))))
        }
        val leftover = riff("FEV ", *prefix, chunk("SND ", ByteArray(30) + fsb(16) + byteArrayOf(0)))
        assertEquals(AudioBankQualifier.Status.INVALID_CONTAINER, state(leftover))
        assertEquals(AudioBankQualifier.Status.INVALID_CONTAINER, state(fsb(16) + byteArrayOf(0, 0)))
    }

    @Test fun lastSndLengthRepairRequiresTheSameZeroAlignmentAndExactIndependentEnd() {
        val prefix = arrayOf(chunk("FMT ", ints(142, 140)), chunk("LIST", mark("PROJ")))
        val completeFsb = mark("FSB5") + ints(1, 1, 8, 0, 2, 16) + ByteArray(32 + 8 + 2)
        val goodChunk = chunk("SND ", ByteArray(30) + completeFsb)
        val valid = riff("FEV ", *prefix, goodChunk)
        fun stale(body: ByteArray): ByteArray {
            val framed = chunk("SND ", body)
            ints(9999).copyInto(framed, 4)
            return riff("FEV ", *prefix, framed)
        }
        val path = save(stale(ByteArray(30) + completeFsb))
        AudioBankQualifier.normalizeStagedBank(path)
        org.junit.Assert.assertArrayEquals(valid, Files.readAllBytes(path))
        for (bad in listOf(
            ByteArray(31) + completeFsb,
            ByteArray(32) + completeFsb,
            ByteArray(30).also { it[6] = 1 } + completeFsb,
            ByteArray(30) + completeFsb + byteArrayOf(4, 5)
        )) {
            val raw = stale(bad)
            val staged = save(raw)
            AudioBankQualifier.normalizeStagedBank(staged)
            org.junit.Assert.assertArrayEquals(raw, Files.readAllBytes(staged))
        }
    }

    @Test fun anExtraDiagnosableStreamCannotReplaceSingleStreamStock() {
        val prefix = arrayOf(chunk("FMT ", ints(142, 140)), chunk("LIST", mark("PROJ")))
        val block = chunk("SND ", ByteArray(30) + fsb(16))
        val stock = save(riff("FEV ", *prefix, block))
        val multiple = save(riff("FEV ", *prefix, block, block))
        assertEquals(2, AudioBankQualifier.inspect(multiple).profile?.streams?.size)
        assertEquals(AudioBankQualifier.Status.STOCK_MISMATCH, AudioBankQualifier.qualify(stock, multiple))
    }

    @Test fun meaningfulChangeAndCodecMismatchAreNotReportedAsRuntimePass() {
        val stock = save(bank(fsb()))
        assertEquals(AudioBankQualifier.Status.UNCHANGED, AudioBankQualifier.qualify(stock, save(bank(fsb()))))
        assertEquals(AudioBankQualifier.Status.STOCK_MISMATCH, AudioBankQualifier.qualify(stock, save(bank(fsb(16)))))
        assertEquals(AudioBankQualifier.Status.STOCK_MISMATCH, AudioBankQualifier.qualify(stock, save(bank())))
        assertEquals(AudioBankQualifier.Status.STRUCTURAL_MATCH_ONLY, AudioBankQualifier.qualify(stock, save(bank(fsb(value = 42)))))
    }
}
