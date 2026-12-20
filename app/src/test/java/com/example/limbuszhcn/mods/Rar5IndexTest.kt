package com.example.limbuszhcn.mods

import java.io.ByteArrayOutputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.CRC32
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Rar5IndexTest {
    @get:Rule val temporary = TemporaryFolder()
    private val magic = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1a, 7, 1, 0)
    private val limits = Rar5Index.Limits(4096L, 128L, 256L, 64)

    @Test fun storedUtf8MemberIsStagedByteForByteAfterIndexValidation() {
        val data = byteArrayOf(1, 0, 2, -1)
        val index = scan(archive(member("包/原文.txt", data), member("包", directory = true)))
        val raw = temporary.newFolder().toPath()
        assertEquals(4L, index.expandedBytes)
        Rar5Staging(index, raw).use { stage ->
            stage.beginMember("包/原文.txt".toByteArray(), 4L, false)
            stage.writeMember(data, data.size)
            stage.endMember()
            stage.beginMember("包/".toByteArray(), 0L, true)
            stage.endMember()
            assertEquals(listOf("包/原文.txt"), stage.verifiedFiles())
        }
        assertArrayEquals(data, Files.readAllBytes(raw.resolve("包/原文.txt")))
    }

    @Test fun emptyFilesAreNotReportedAsDirectories() {
        val index = scan(archive(member("bundle/__info", byteArrayOf())))
        val raw = temporary.newFolder().toPath()
        Rar5Staging(index, raw).use {
            it.beginMember("bundle/__info".toByteArray(), 0L, false)
            it.endMember()
            assertEquals(listOf("bundle/__info"), it.verifiedFiles())
        }
        assertEquals(0L, Files.size(raw.resolve("bundle/__info")))
    }

    @Test fun archiveNameCannotEscapeOrAliasThePrivateStage() {
        for (name in listOf("../body", "/body", "dir//body", "dir/./body", "x/../y", "C:/body",
            "C:\\body", "a\\body", "a/CON.txt", "a/x.", "a/x ", "a/\u0000body", "a/\u202ebody",
            "a/" + "中".repeat(86), "a/\uFFFEbody")) {
            reject(archive(member(name)))
        }
        reject(archive(member("x", rawName = byteArrayOf(0xc3.toByte(), 0x28))))
    }

    @Test fun conflictingDirectoriesFilesAndUnicodeAliasesAreNeverStaged() {
        for ((a, b) in listOf("x" to "x", "x" to "X", "D/x" to "d/y", "a" to "a/b",
            "a/b" to "a", "e\u0301/x" to "\u00e9/x")) {
            reject(archive(member(a), member(b)))
        }
    }

    @Test fun deniesVolumeSolidAndEncryptionMetadataBeforeNativeDecode() {
        reject(magic + block(vint(1) + vint(0) + vint(1)) + member("a") + eof())
        reject(magic + block(vint(1) + vint(0) + vint(4)) + member("a") + eof())
        reject(magic + block(vint(4) + vint(0)) + member("a") + eof())
        reject(archive(member("a", flagsExtra = 8)))
        reject(archive(member("a", flagsExtra = 16)))
        reject(archive(member("a", compression = 64)))
        reject(archive(member("a", extras = extra(1))))
    }

    @Test fun unsupportedFilesystemAndServiceRecordsCannotBeForwarded() {
        reject(archive(member("body", extras = extra(5))))
        reject(archive(member("body", extras = extra(6))))
        reject(archive(member("body", extras = extra(7))))
        reject(archive(member("body", extras = extra(31))))
        reject(archive(member("body", attributes = 0x400)))
        reject(archive(member("body", attributes = 0xa1ff, os = 1)))
        reject(archive(member("body"), service("ACL", byteArrayOf(0))))
        reject(archive(member("body"), service("STM", byteArrayOf(0))))
    }

    @Test fun storedQuickOpenMetadataDoesNotEnterTheApprovedMemberList() {
        val result = scan(archive(member("body"), service("QO", byteArrayOf(0, 1))))
        assertEquals(listOf("body"), result.members.map { it.name })
        reject(archive(member("body"), service("QO", byteArrayOf(0, 1)), member("late")))
        reject(archive(member("body"), service("QO", byteArrayOf(0, 1)), service("QO", byteArrayOf(0))))
    }

    @Test fun checkedInputRecordDictionaryAndExpandedBudgetsAreIndependent() {
        reject(archive(member("large", ByteArray(129))))
        val smallerAggregate = limits.copy(expandedBytes = 15)
        reject(archive(member("x", ByteArray(8)), member("y", ByteArray(8))), smallerAggregate)
        reject(archive(member("x"), member("y")), limits.copy(records = 3))
        reject(archive(member("x")), limits.copy(inputBytes = 8))
        reject(archive(member("x", compression = 10L shl 10)))
        reject(archive(member("x", compression = 1L)))
        reject(archive(member("x", declaredSize = 9)))
    }

    @Test fun missingHeaderCrcEndAndTrailingBytesFailClosed() {
        val bytes = archive(member("a"))
        reject(bytes.copyOf().also { it[8] = (it[8].toInt() xor 1).toByte() })
        reject(bytes.copyOf(bytes.size - 1))
        reject(bytes + byteArrayOf(0))
        reject(archive(member("a", includeCrc = false)))
    }

    @Test fun outputMustMatchIndexExactlyAndNeverOverwriteAFile() {
        val body = byteArrayOf(1, 2)
        val index = scan(archive(member("body", body)))
        val raw1 = temporary.newFolder().toPath()
        Rar5Staging(index, raw1).use { stage ->
            assertThrows(IllegalArgumentException::class.java) { stage.beginMember("other".toByteArray(), 2L, false) }
            assertFalse(Files.exists(raw1.resolve("other")))
            assertThrows(IllegalArgumentException::class.java) { stage.verifiedFiles() }
            stage.beginMember("body".toByteArray(), 2L, false)
            assertThrows(IllegalArgumentException::class.java) { stage.writeMember(byteArrayOf(1, 2, 3), 3) }
            stage.writeMember(byteArrayOf(1, 3), 2)
            assertThrows(IllegalArgumentException::class.java) { stage.endMember() }
            assertThrows(IllegalArgumentException::class.java) { stage.verifiedFiles() }
        }
        val raw2 = temporary.newFolder().toPath()
        Files.write(raw2.resolve("body"), body)
        Rar5Staging(index, raw2).use { stage ->
            assertThrows(java.nio.file.FileAlreadyExistsException::class.java) {
                stage.beginMember("body".toByteArray(), 2L, false)
            }
        }
        assertArrayEquals(body, Files.readAllBytes(raw2.resolve("body")))
    }

    @Test fun ordinaryImporterKeepsOriginalSelectionAfterRarPayloadFailure() {
        val memberPath = "Localize/jp/JP_guard.json"
        val payload = """{"dataList":[{"id":"a","content":"RAR fixture"}]}""".toByteArray()
        val input = archive(member(memberPath, payload))
        val storeRoot = temporary.newFolder().toPath()
        var truncateBackend = false
        var backendCalls = 0
        // Host test seam only. The Android opener uses the same scan and stage
        // but gets its bytes from the native read-only decoder.
        val store = ModStore(storeRoot) { source, raw ->
            backendCalls++
            assertArrayEquals(input, Files.readAllBytes(source))
            val index = FileChannel.open(source).use { Rar5Index.scan(it, limits) }
            Rar5Staging(index, raw).use { stage ->
                stage.beginMember(memberPath.toByteArray(), payload.size.toLong(), false)
                stage.writeMember(payload, if (truncateBackend) payload.size - 1 else payload.size)
                stage.endMember()
                stage.verifiedFiles()
            }
        }
        val imported = store.import(input.inputStream(), "original.rar").item
        assertEquals(ModStore.Kind.TEXT, imported.assets.single().kind)
        assertArrayEquals(payload, Files.readAllBytes(store.assetPath(imported, imported.assets.single())))
        store.select(imported.id, true)
        val before = store.list().map { it.id to it.enabled }

        truncateBackend = true
        assertThrows(IllegalArgumentException::class.java) { store.import(input.inputStream(), "original.rar") }
        assertEquals(2, backendCalls)
        assertEquals(before, store.list().map { it.id to it.enabled })
        assertFalse(Files.list(storeRoot).use { paths -> paths.anyMatch { it.fileName.toString().startsWith("import-") } })
    }

    @Test fun staleNativeLinkageBecomesOrdinaryImportFailureWithoutSwallowingOtherErrors() {
        val library = UnsatisfiedLinkError("test-only missing native symbol")
        val callbacks = NoSuchMethodError("test-only missing JNI callback")
        for (cause in listOf(library, callbacks)) {
            val error = assertThrows(IllegalArgumentException::class.java) { rar5NativeCall { throw cause } }
            assertEquals(cause, error.cause)
        }
        val unrelated = AssertionError("an unrelated fatal or programming error is not a linkage problem")
        assertEquals(unrelated, assertThrows(AssertionError::class.java) { rar5NativeCall { throw unrelated } })
        assertEquals(3, rar5NativeCall { 3 })
    }

    @Test fun locallyOwnedRetailRar5MatchesKnownOriginalMemberCounts() {
        val userSource = System.getenv("BYBUS_OWNED_RAR5_FIXTURE")
        assumeTrue("the user's licensed original is not checked into tests", !userSource.isNullOrBlank())
        val path = Path.of(checkNotNull(userSource))
        val policy = Rar5Index.Limits(1024L * 1024 * 1024, 256L * 1024 * 1024, 1024L * 1024 * 1024, 10_000)
        val result = FileChannel.open(path).use { Rar5Index.scan(it, policy) }
        assertEquals(8, result.members.count { it.directory })
        assertEquals(8, result.members.count { !it.directory })
        assertEquals(257_269_328L, result.expandedBytes)
        assertEquals(232_605_209L, result.members.maxOf { it.size })
    }

    private fun scan(bytes: ByteArray, policy: Rar5Index.Limits = limits): Rar5Index.Index {
        val path = temporary.newFile().toPath()
        Files.write(path, bytes)
        return FileChannel.open(path).use { Rar5Index.scan(it, policy) }
    }

    private fun reject(bytes: ByteArray, policy: Rar5Index.Limits = limits) {
        assertThrows(IllegalArgumentException::class.java) { scan(bytes, policy) }
    }

    private fun archive(vararg entries: ByteArray) =
        magic + block(vint(1) + vint(0) + vint(0)) + entries.fold(byteArrayOf()) { a, b -> a + b } + eof()

    private fun eof() = block(vint(5) + vint(0) + vint(0))

    private fun extra(type: Long) = vint(1) + vint(type)

    private fun service(name: String, data: ByteArray): ByteArray {
        val rawName = name.toByteArray()
        return block(vint(3) + vint(6) + vint(data.size.toLong()) + vint(0) +
            vint(data.size.toLong()) + vint(0) + vint(0) + vint(0) + vint(rawName.size.toLong()) + rawName) + data
    }

    private fun member(
        name: String, data: ByteArray = byteArrayOf(1),
        directory: Boolean = false, rawName: ByteArray = name.toByteArray(),
        attributes: Long = if (directory) 0x10 else 0x20, os: Long = 0, compression: Long = 0,
        extras: ByteArray = byteArrayOf(), flagsExtra: Long = 0, declaredSize: Long = data.size.toLong(),
        includeCrc: Boolean = !directory,
    ): ByteArray {
        val payload = if (directory) byteArrayOf() else data
        val flags = 2L or flagsExtra or (if (extras.isEmpty()) 0L else 1L)
        val fileFlags = (if (directory) 1 else 0) + (if (includeCrc) 4 else 0)
        return block(vint(2) + vint(flags) + (if (extras.isEmpty()) byteArrayOf() else vint(extras.size.toLong())) +
            vint(payload.size.toLong()) + vint(fileFlags.toLong()) + vint(if (directory) 0 else declaredSize) +
            vint(attributes) + (if (includeCrc) u32(crc(payload)) else byteArrayOf()) +
            vint(compression) + vint(os) + vint(rawName.size.toLong()) + rawName + extras) + payload
    }

    private fun block(body: ByteArray): ByteArray {
        val encoded = vint(body.size.toLong()) + body
        return u32(crc(encoded)) + encoded
    }

    private fun crc(bytes: ByteArray) = CRC32().apply { update(bytes) }.value
    private fun u32(value: Long) = ByteArray(4) { (value ushr (it * 8)).toByte() }
    private fun vint(initial: Long): ByteArray {
        var value = initial
        val out = ByteArrayOutputStream()
        do {
            val low = value.toInt() and 127
            value = value ushr 7
            out.write(low or if (value == 0L) 0 else 128)
        } while (value != 0L)
        return out.toByteArray()
    }
}
