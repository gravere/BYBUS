package com.example.limbuszhcn.automation

import java.util.Base64
import java.util.zip.GZIPInputStream

/** Frozen compression-only dictionary for BYBUS4 / BYBUS-E2 / BYBUS-P2.
 * Shares BYBUS3's frozen binary vocabulary; it does not supply omitted fields or defaults.
 * Source-only snapshots: CruisePlanSettings, MirrorGuide Rabbit/Thrill at 0/70/160,
 * CruiseThemeExport, SmartPolicy/rules, pack events and the bundled AALC 1.6.2 schema.
 * Includes JVM JSONObject order and Android insertion order. No user profile is training data.
 * The gzip below only stores these immutable dictionary bytes compactly in the APK.
 * Wire Adler32: 0d62e8f9; expanded length: 18640. Never regenerate for the same prefix.
 */
internal object CruiseShareDictionaryV4 {
    private const val PACKED =
        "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" +
        "0/8BaykP0NBIAAA="
    val bytes: ByteArray = GZIPInputStream(Base64.getDecoder().decode(PACKED).inputStream()).use {
        it.readBytes()
    }.also { check(it.size == 18640) }
}
