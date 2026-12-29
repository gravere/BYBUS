package com.example.limbuszhcn.container

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 验证 VirtualApp 后台游戏任务的识别规则。
 */
class VirtualGameTaskTest {

    /**
     * 目标 MIME type 和 ShadowActivity 同时命中时应识别为游戏任务。
     */
    @Test
    fun `matches limbus shadow task`() {
        assertTrue(
            isVirtualGameTask(
                packageName = "com.ProjectMoon.LimbusCompany",
                baseIntentType = "com.ProjectMoon.LimbusCompany/com.ProjectMoon.LimbusCompany.LimbusCompanyActivity",
                baseActivityClassName = "com.lody.virtual.client.stub.ShadowActivity\$P0",
                topActivityClassName = "com.lody.virtual.client.stub.ShadowActivity\$P0"
            )
        )
    }

    /**
     * 同宿主的汉化器主页不应被当作游戏任务。
     */
    @Test
    fun `rejects host launcher task`() {
        assertFalse(
            isVirtualGameTask(
                packageName = "com.ProjectMoon.LimbusCompany",
                baseIntentType = null,
                baseActivityClassName = "com.example.limbuszhcn.MainActivity",
                topActivityClassName = "com.example.limbuszhcn.MainActivity"
            )
        )
    }

    /**
     * 其他虚拟包的 ShadowActivity 任务不应被误恢复。
     */
    @Test
    fun `rejects another virtual package`() {
        assertFalse(
            isVirtualGameTask(
                packageName = "com.ProjectMoon.LimbusCompany",
                baseIntentType = "com.google.android.gms/.SomeActivity",
                baseActivityClassName = "com.lody.virtual.client.stub.ShadowActivity\$P0",
                topActivityClassName = "com.lody.virtual.client.stub.ShadowActivity\$P0"
            )
        )
    }

    @Test fun ticketHandOffRecognizesOnlyTheGameRootInItsOwnDialogSlot() {
        val game="com.ProjectMoon.LimbusCompany"
        val stub="com.lody.virtual.client.stub.ShadowDialogActivity\$P"
        val type="$game/$game.LimbusCompanyActivity"
        assertTrue(isVirtualGameTask(game,type,stub+"1",null))
        assertTrue(isVirtualGameTask(game,"$game/com.unity3d.player.UnityPlayerActivity",stub+"99",null))
        assertFalse(isVirtualGameTask(game,type,null,stub+"1"))
        assertFalse(isVirtualGameTask(game,type,stub+"100",null))
        assertFalse(isVirtualGameTask(game,type,stub+"01",null))
        assertFalse(isVirtualGameTask(game,"$game/$game.LoginActivity",stub+"1",null))
        assertFalse(isVirtualGameTask(game,"com.google.android.gms/.LoginActivity",stub+"1",null))
        assertFalse(isVirtualGameTask(game,"$game/.BillingActivity",stub+"1",null))
        assertFalse(isVirtualGameTask(game,null,stub+"1",null))
    }
}
