package com.example.limbuszhcn.mods

import android.os.ParcelFileDescriptor
import androidx.annotation.Keep
import java.nio.file.Path

@Keep
internal object AndroidRar5Decoder {
    private val codecAvailable by lazy {
        try {
            System.loadLibrary("bybus_rar5")
            true
        } catch (_: LinkageError) {
            false
        }
    }

    fun unpack(source: Path, root: Path): List<String> {
        // The source is a completed copy under ModStore's private import transaction.
        // Keep one open descriptor from header validation through native decompression.
        val descriptor = ParcelFileDescriptor.open(source.toFile(), ParcelFileDescriptor.MODE_READ_ONLY)
        return ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
            val index = Rar5Index.scan(input.channel, Rar5Index.Limits(
                ModStore.MAX_PACKAGE, ModStore.MAX_FILE, ModStore.MAX_PACKAGE, ModStore.MAX_ENTRIES
            ))
            require(codecAvailable) { "此 BYBUS 构建未包含 RAR5 解码模块" }
            Rar5Staging(index, root).use { staging ->
                val result = rar5NativeCall { nativeDecodeRar5(descriptor.fd, staging) }
                require(result == 0) { "RAR5 原始成员或数据校验失败" }
                staging.verifiedFiles()
            }
        }
    }

    private external fun nativeDecodeRar5(fd: Int, staging: Rar5Staging): Int
}

/** A missing/stale JNI method is an import error, not a crash in the Mod picker. */
internal fun <T> rar5NativeCall(decode: () -> T): T = try {
    decode()
} catch (e: LinkageError) {
    throw IllegalArgumentException("RAR5 解码模块与当前 BYBUS 构建不匹配", e)
}