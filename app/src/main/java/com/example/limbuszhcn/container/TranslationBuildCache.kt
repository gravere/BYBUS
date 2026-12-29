package com.example.limbuszhcn.container

import com.example.limbuszhcn.gamefs.GameStorage
import com.example.limbuszhcn.update.toLowerHex
import com.example.limbuszhcn.update.sha256
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.AtomicMoveNotSupportedException
import java.security.MessageDigest
import java.util.Properties

/** Cache of expensive JSON pairing, bound to content and a separately verified active index. */
internal class TranslationBuildCache(private val receipt: Path) {
    data class Input(val translation: Path, val originalPath: String)

    fun fingerprint(identity: String, inputs: List<Input>, storage: GameStorage,
                    fileDigest: (Path) -> String = { it.sha256() },
                    readOriginal: (String, Int) -> ByteArray? = storage::readAtMost,
                    sourceHash: ((String,Int)->String?)? = null,
                    progress: (Int, Int) -> Unit = { _, _ -> }): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun field(value: String) { digest.update(value.toByteArray(Charsets.UTF_8)); digest.update(0) }
        // Bump when JSON pairing/text policy changes, independently of the native file format.
        field(TRANSLATION_COMPILER_REVISION); field(identity)
        val translationHashes = mutableMapOf<Path, String>()
        fun originalHash(input:Input):String {
            if(sourceHash!=null)return sourceHash(input.originalPath,LiveTranslationStore.MAX_JSON_BYTES.toInt())?:"missing"
            val original = readOriginal(input.originalPath, LiveTranslationStore.MAX_JSON_BYTES.toInt())
            return if (original == null) "missing" else MessageDigest.getInstance("SHA-256").digest(original).toLowerHex()
        }
        // Only the private filesystem reader is safe for parallel use. Feed the
        // digest in the same order, and keep at most two original tables in flight.
        val sorted = inputs.sortedBy { it.originalPath }
        val worker = if (storage is ContainerWorkspaceStorage && sorted.size>=128 &&
            Runtime.getRuntime().availableProcessors()>=4) java.util.concurrent.Executors.newSingleThreadExecutor() else null
        try {
            var completed = 0
            progress(0, sorted.size)
            fun append(input:Input, hash:String) {
                field(input.originalPath)
                field(translationHashes.getOrPut(input.translation) { fileDigest(input.translation) })
                field(hash)
                if (++completed % 32 == 0 || completed == sorted.size) progress(completed, sorted.size)
            }
            if(worker==null) sorted.forEach { append(it,originalHash(it)) }
            else for (start in sorted.indices step 32) {
                val mid=minOf(start+16,sorted.size)
                val end=minOf(start+32,sorted.size)
                val pending=worker.submit<List<String>>{sorted.subList(mid,end).map(::originalHash)}
                for (i in start until mid)append(sorted[i],originalHash(sorted[i]))
                pending.get().forEachIndexed { i,hash->append(sorted[mid+i],hash) }
            }
        } finally {
            worker?.shutdownNow()
        }
        return digest.digest().toLowerHex()
    }

    fun matches(fingerprint: String, active: Properties?): Boolean {
        if (active == null) return false
        return runCatching {
            val saved = Properties().apply { Files.newInputStream(receipt).use(::load) }
            saved.getProperty("fingerprint") == fingerprint &&
                INDEX_KEYS.all { key -> active.getProperty(key) != null && saved.getProperty(key) == active.getProperty(key) }
        }.getOrDefault(false)
    }

    fun save(fingerprint: String, active: Properties) {
        Files.createDirectories(receipt.parent)
        val temp = receipt.resolveSibling(receipt.fileName.toString() + ".tmp")
        val values = Properties().apply {
            setProperty("fingerprint", fingerprint)
            INDEX_KEYS.forEach { key -> setProperty(key, requireNotNull(active.getProperty(key))) }
        }
        Files.newOutputStream(temp).use { values.store(it, "Verified translation build inputs") }
        try {
            Files.move(temp, receipt, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temp, receipt, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        private val INDEX_KEYS = listOf("schema", "version", "indexSha256", "inputSha256")
    }
}
