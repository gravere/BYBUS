package com.example.limbuszhcn.mods

import com.example.limbuszhcn.BuildConfig

/** Single runtime gate shared by import, activation, JNI and its tests. */
internal object LocalModQaFlags {
    val voice: Boolean get() = BuildConfig.LOCAL_VOICE_SWAP_QA
    val battleSidecar: Boolean get() = BuildConfig.LOCAL_BATTLE_SIDECAR_QA
}
