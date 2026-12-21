package com.example.limbuszhcn.mods

import java.io.RandomAccessFile
import java.nio.file.Path
import java.util.Locale

/** Import-time format normalization. Event targets are authored, never inferred from audio metadata. */
internal object AudioModImport {
    private val extensions = setOf("wav", "mp3", "m4a", "aac", "flac", "ogg", "oga", "opus")

    fun isAudioFile(path: String): Boolean = path.substringAfterLast('.', "").lowercase(Locale.ROOT) in extensions

    private val namedVoice=Regex("(?:battle(?:_[a-z0-9]+)*|battleentry|choice|formation|gacksung|get|lobby|neglect|smalltalk)_1(?:0[1-9]|1[0-2])[0-9]{2}_[0-9]+(?:[_-][0-9]+)*",RegexOption.IGNORE_CASE)

    fun eventTarget(path: String): String? {
        if (!isAudioFile(path)) return null
        val pieces = path.split('/')
        val sound = pieces.indexOfFirst { it.equals("Sound", ignoreCase = true) }
        if (sound < 0) {
            // A standalone Voice folder has no pack manifest. Accept only
            // a scoped game event, never guess a target for unbound music.
            if(pieces.size<2 || !pieces[pieces.lastIndex-1].equals("Voice",true))return null
            val name=pieces.last().substringBeforeLast('.')
            if(!namedVoice.matches(name))return null
            return ("Voice/"+name).takeIf(::playable)
        }
        if (sound == pieces.lastIndex) return null
        return pieces.drop(sound + 1).joinToString("/").substringBeforeLast('.')
    }

    // These folders name one-off events. Music belongs to the title/lobby owner.
    private val eventPart = Regex("[a-zA-Z0-9_][a-zA-Z0-9_. ()-]{0,79}")
    /** A skin stores <identity>/<event stem>. The identity scopes ownership only.
     * FMOD's Voice/Default is a different group. Keep explicit Sound/ paths intact. */
    fun runtimeEvent(kind: ModStore.Kind, target: String): String? = when (kind) {
        ModStore.Kind.VOICE -> "Voice/" + target.substringAfter('/')
        ModStore.Kind.WAVE -> target
        else -> null
    }?.takeIf(::playable)

    fun playable(target: String): Boolean {
        val parts=target.split('/')
        return target.length<=120 && parts.size in 2..9 &&
            parts.first().lowercase(Locale.ROOT) in setOf("voice","se","sfx","ui","fx","sound","effect") &&
            parts.all { eventPart.matches(it) && it.last()!=' ' }
    }

    /** Preserve already compatible audio byte-for-byte; exported manifests use extensionless filenames. */
    fun isPcm16Wave(path: Path): Boolean = runCatching {
        RandomAccessFile(path.toFile(), "r").use { f ->
            val length = f.length()
            fun tag(): String = ByteArray(4).also(f::readFully).toString(Charsets.US_ASCII)
            fun size(): Long = Integer.reverseBytes(f.readInt()).toLong() and 0xffff_ffffL
            fun word(): Int = java.lang.Short.reverseBytes(f.readShort()).toInt() and 0xffff
            if (length < 44 || tag() != "RIFF" || size() + 8 != length || tag() != "WAVE") return@use false
            var align = 0
            var rate = 0L
            var hasData = false
            var chunks = 0
            while (f.filePointer < length) {
                if (length - f.filePointer < 8 || ++chunks > 256) return@use false
                val id = tag()
                val bytes = size()
                val next = f.filePointer + bytes + (bytes and 1L)
                if (next > length) return@use false
                when (id) {
                    "fmt " -> {
                        if (align != 0 || bytes < 16 || word() != 1) return@use false
                        val channels = word()
                        rate = size()
                        val byteRate = size()
                        align = word()
                        val bits = word()
                        if (channels !in 1..2 || rate !in 8_000L..96_000L || align != channels * 2 ||
                            bits != 16 || byteRate != rate * align) return@use false
                    }
                    "data" -> {
                        if (hasData || align == 0 || bytes == 0L || bytes % align != 0L ||
                            bytes / align > rate * MusicWavConverter.MAX_SECONDS) return@use false
                        hasData = true
                    }
                }
                f.seek(next)
            }
            hasData
        }
    }.getOrDefault(false)
}
