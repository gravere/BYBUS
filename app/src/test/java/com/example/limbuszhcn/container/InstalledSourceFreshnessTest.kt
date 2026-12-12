package com.example.limbuszhcn.container

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 验证系统安装源与 VirtualApp APK 来源的新鲜度判断。
 */
class InstalledSourceFreshnessTest {
    @Test fun sameBaseCannotMaskAnotherOwnerStaleVersionOrMissingSplit() {
        val game = LocalContainerRuntime.GAME_PACKAGE
        val source = GameRegistration(game, game, 509, "/data/app/example/base.apk",
            listOf("UnityDataAssetPack.apk", "config.arm64_v8a.apk"))
        fun mismatch(other: GameRegistration) = source.difference(game, other)
        org.junit.Assert.assertNull(mismatch(source.copy(splits = source.splits.reversed())))
        org.junit.Assert.assertEquals("owner", mismatch(source.copy(owner = "other")))
        org.junit.Assert.assertEquals("owner", mismatch(source.copy(appOwner = "other")))
        org.junit.Assert.assertEquals("version", mismatch(source.copy(version = 506)))
        org.junit.Assert.assertEquals("missing_base", mismatch(source.copy(base = null)))
        org.junit.Assert.assertEquals("base", mismatch(source.copy(base = "/private/base.apk")))
        org.junit.Assert.assertEquals("splits", mismatch(source.copy(splits = source.splits.take(1))))
        org.junit.Assert.assertEquals("splits", mismatch(source.copy(splits = source.splits + source.splits[0])))
    }

    /**
     * 相同的 Google Play base APK 路径不应触发重新同步。
     */
    @Test
    fun `matching source path stays fresh`() {
        val source = "/data/app/example/base.apk"

        assertFalse(installedSourceNeedsResync(source, source))
    }

    /**
     * VirtualApp 仍引用私有 base-1 APK 时必须触发重新同步。
     */
    @Test
    fun `private virtual copy requires resync`() {
        assertTrue(
            installedSourceNeedsResync(
                "/data/app/example/base.apk",
                "/data/user/0/com.example.limbuszhcn/virtual/data/app/com.ProjectMoon.LimbusCompany/base-1.apk"
            )
        )
    }

    /**
     * 缺少任一来源信息时不应因诊断失败而循环同步大型 APK。
     */
    @Test
    fun `missing source cannot prove mismatch`() {
        assertFalse(installedSourceNeedsResync(null, "/data/user/0/example/base-1.apk"))
        assertFalse(installedSourceNeedsResync("/data/app/example/base.apk", null))
    }
}
