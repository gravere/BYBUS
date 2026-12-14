package com.example.limbuszhcn.mods

/** Opt-in coverage only for the one audited community sample and game build. */
internal object VoiceSampleQaProfile {
    const val TARGET = "qa/voice/f880bb93-60d1-496d-903d-14a33df2f1f7"
    const val SHA = "2414e09db16ecb82de9c9cd34436d73087fd43d69df264be2665d04e45799343"
    const val SIZE = 189996L

    fun matches(asset: ModStore.Asset) =
        LocalModQaFlags.voice && asset.kind == ModStore.Kind.WAVE &&
            asset.target == TARGET && asset.sha256 == SHA && asset.bytes == SIZE
}
