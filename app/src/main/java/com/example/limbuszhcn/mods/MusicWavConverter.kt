package com.example.limbuszhcn.mods

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.os.SystemClock
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

// A transient failure while the system extractor starts can leave the reader
// unusable. Try a fresh reader with a bounded local descriptor once. This runs
// on the import worker, before selecting a codec or creating any output.
internal fun <T> openMusicSource(open: (retry: Boolean) -> T): T {
    return try {
        open(false)
    } catch (first: IOException) {
        if (first is InterruptedIOException || first is FileNotFoundException ||
            Thread.currentThread().isInterrupted) throw first
        Thread.sleep(120)
        open(true)
    }
}

/** Local decode to standard mono/stereo PCM16 WAV, not an FMOD bank or a game asset. */
internal object MusicWavConverter {
    const val MAX_SECONDS = 15 * 60
    private const val MAX_INPUT = ModStore.MAX_FILE
    private val inputMimes = setOf("audio/mpeg", "audio/mp4a-latm", "audio/flac",
        "audio/vorbis", "audio/opus", "audio/raw", "audio/aac-adts")
    data class Result(val rate: Int, val channels: Int, val frames: Long) {
        val durationSeconds get() = frames.toDouble() / rate
    }

    /** The importer owns both paths and removes its whole staging directory on failure. */
    fun convert(source: File, output: File): Result {
        require(source.isFile && source.length() in 1..MAX_INPUT) { "源音频必须小于或等于 256 MiB。" }
        val extractor = openMusicSource { retry ->
            val reader = MediaExtractor()
            try {
                if (retry) source.inputStream().use { reader.setDataSource(it.fd, 0, source.length()) }
                else reader.setDataSource(source.absolutePath)
                reader
            } catch (failure: Throwable) {
                reader.release()
                throw failure
            }
        }
        try {
            val tracks = (0 until extractor.trackCount).map { it to extractor.getTrackFormat(it) }
                .filter { (_, format) -> format.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            val (track, inputFormat) = tracks.firstOrNull() ?: error("找不到可转换的音轨。")
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
            require(mime in inputMimes) { "当前设备不支持这个音频编码。" }
            require(inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) in 1..2) { "仅支持单声道或立体声音乐。" }
            if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) require(
                inputFormat.getLong(MediaFormat.KEY_DURATION) <= MAX_SECONDS * 1_000_000L + 50_000
            ) { "音频不能超过 15 分钟。" }
            extractor.selectTrack(track)
            RandomAccessFile(output, "rw").use { out ->
                out.setLength(0)
                out.write(ByteArray(PcmWaveHeader.SIZE))
                val writer = PcmWriter(out)
                if (mime == "audio/raw") readRaw(extractor, inputFormat, writer)
                else decode(extractor, inputFormat, requireNotNull(mime), writer)
                return writer.finish()
            }
        } finally {
            extractor.release()
        }
    }

    private fun readRaw(extractor: MediaExtractor, format: MediaFormat, writer: PcmWriter) {
        val buffer = ByteBuffer.allocateDirect(256 * 1024)
        while (true) {
            checkRunning()
            val size = if (Build.VERSION.SDK_INT >= 28) extractor.sampleSize else null
            if (size != null && size < 0) break
            require(size == null || size <= buffer.capacity()) { "原始音频的数据块超出上限。" }
            buffer.clear()
            val count = extractor.readSampleData(buffer, 0)
            if (count < 0 && size == null) break
            check(count >= 0 && (size == null || count.toLong() == size)) { "音频数据不完整。" }
            buffer.position(0)
            buffer.limit(count)
            writer.append(buffer, format)
            extractor.advance()
        }
    }

    private fun decode(extractor: MediaExtractor, format: MediaFormat, mime: String, writer: PcmWriter) {
        val codec = MediaCodec.createDecoderByType(mime)
        try {
            format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            codec.configure(format, null, null, 0)
            codec.start()
            var inputDone = false
            var outputDone = false
            var lastProgress = SystemClock.elapsedRealtime()
            val info = MediaCodec.BufferInfo()
            while (!outputDone) {
                checkRunning()
                check(SystemClock.elapsedRealtime() - lastProgress < 12_000) { "音频解码没有响应。" }
                if (!inputDone) {
                    val index = codec.dequeueInputBuffer(10_000)
                    if (index >= 0) {
                        val buffer = requireNotNull(codec.getInputBuffer(index))
                        buffer.clear()
                        val given = if (Build.VERSION.SDK_INT >= 28) extractor.sampleSize else null
                        require(given == null || given <= buffer.capacity()) { "音频的数据块超出上限。" }
                        val count = extractor.readSampleData(buffer, 0)
                        if (count < 0) {
                            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            require(extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED == 0) { "不支持加密音频。" }
                            codec.queueInputBuffer(index, 0, count, extractor.sampleTime.coerceAtLeast(0), 0)
                            extractor.advance()
                        }
                    }
                }
                val index = codec.dequeueOutputBuffer(info, 10_000)
                if (index >= 0) {
                    try {
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            val buffer = requireNotNull(codec.getOutputBuffer(index))
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            writer.append(buffer, codec.getOutputFormat(index))
                            lastProgress = SystemClock.elapsedRealtime()
                        }
                        outputDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    } finally { codec.releaseOutputBuffer(index, false) }
                }
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
        }
    }

    private fun checkRunning() {
        if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException("已取消转换")
    }

    private class PcmWriter(private val out: RandomAccessFile) {
        private var rate = 0
        private var channels = 0
        private var bytes = 0L
        private val block = ByteArray(32768)

        fun append(buffer: ByteBuffer, format: MediaFormat) {
            if (!buffer.hasRemaining()) return
            val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val count = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING))
                format.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
            val width = when (encoding) {
                AudioFormat.ENCODING_PCM_8BIT -> 1
                AudioFormat.ENCODING_PCM_16BIT -> 2
                AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
                AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_32BIT -> 4
                else -> error("不支持此 PCM 位深。")
            }
            require(sampleRate in 8_000..96_000 && count in 1..2) { "仅支持 8–96 kHz 单声道或立体声。" }
            require(rate == 0 || (rate == sampleRate && channels == count)) { "音频中途改变了采样率或声道。" }
            rate = sampleRate
            channels = count
            require(buffer.remaining() % (width * channels) == 0) { "PCM 音频帧不完整。" }
            val resultBytes = buffer.remaining().toLong() / width * 2
            val nextBytes = MusicPcmBudget.append(bytes, resultBytes, rate, channels)
            buffer.order(ByteOrder.LITTLE_ENDIAN)
            while (buffer.hasRemaining()) {
                checkRunning()
                if (encoding == AudioFormat.ENCODING_PCM_16BIT) {
                    val n = minOf(block.size, buffer.remaining())
                    buffer.get(block, 0, n)
                    out.write(block, 0, n)
                } else {
                    var n = 0
                    while (buffer.hasRemaining() && n + 2 <= block.size) {
                        val value = when (encoding) {
                            AudioFormat.ENCODING_PCM_8BIT -> ((buffer.get().toInt() and 255) - 128) shl 8
                            AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                                buffer.get()
                                (buffer.get().toInt() and 255) or (buffer.get().toInt() shl 8)
                            }
                            AudioFormat.ENCODING_PCM_32BIT -> buffer.getInt() shr 16
                            else -> buffer.getFloat().let { if (it.isFinite()) (it.coerceIn(-1f, 1f) * 32768f).toInt().coerceIn(-32768, 32767) else 0 }
                        }
                        block[n++] = value.toByte()
                        block[n++] = (value shr 8).toByte()
                    }
                    out.write(block, 0, n)
                }
            }
            bytes = nextBytes
        }

        fun finish(): Result {
            require(bytes > 0) { "没有解码出音频内容。" }
            out.seek(0)
            out.write(PcmWaveHeader.encode(rate, channels, bytes))
            return Result(rate, channels, bytes / (channels * 2))
        }
    }
}

internal class MusicSizeLimit(message: String) : IllegalArgumentException(message)

/** Validate the next full decoded block before writing any of it. */
internal object MusicPcmBudget {
    fun append(written: Long, next: Long, rate: Int, channels: Int): Long {
        require(rate in 8_000..96_000 && channels in 1..2 && written >= 0 && next > 0)
        val frameBytes = channels * 2
        require(written % frameBytes == 0L && next % frameBytes == 0L)
        val durationBytes = rate.toLong() * frameBytes * MusicWavConverter.MAX_SECONDS
        if (written > durationBytes || next > durationBytes - written) {
            throw MusicSizeLimit("音频不能超过 15 分钟。")
        }
        val capacity = ModStore.MAX_FILE - PcmWaveHeader.SIZE
        if (written > capacity || next > capacity - written) {
            throw MusicSizeLimit("转码后的音频超过 256 MiB。请缩短音频或降低采样率。")
        }
        return written + next
    }
}

internal object PcmWaveHeader {
    const val SIZE = 44
    fun encode(rate: Int, channels: Int, bytes: Long): ByteArray {
        require(rate in 8_000..96_000 && channels in 1..2)
        val align = channels * 2
        require(bytes in 1..(0xffff_ffffL - 36) && bytes % align == 0L)
        val b = ByteBuffer.allocate(SIZE).order(ByteOrder.LITTLE_ENDIAN)
        fun tag(s: String) { b.put(s.toByteArray(Charsets.US_ASCII)) }
        tag("RIFF"); b.putInt((36L + bytes).toInt()); tag("WAVE")
        tag("fmt "); b.putInt(16); b.putShort(1); b.putShort(channels.toShort())
        b.putInt(rate); b.putInt(rate * align); b.putShort(align.toShort()); b.putShort(16)
        tag("data"); b.putInt(bytes.toInt())
        return b.array()
    }
}
