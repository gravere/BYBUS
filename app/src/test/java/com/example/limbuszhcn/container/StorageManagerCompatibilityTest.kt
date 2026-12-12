package com.example.limbuszhcn.container

import com.lody.virtual.helper.compat.StorageManagerCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageManagerCompatibilityTest {
    private val framework = arrayOf(StackTraceElement("android.os.storage.StorageManager", "getVolumeList", "StorageManager.java", 1170))
    private fun route(sdk:Int=29,guest:String="com.ProjectMoon.LimbusCompany",target:String="host",user:Int=0,
        stack:Array<StackTraceElement> = framework) = StorageManagerCompat.isFrameworkStorageUidQuery(sdk,guest,target,"host",user,0,stack)

    @Test fun frameworkStorageKeepsRealOperationIdentityWithoutExposingOtherQueries() {
        for (sdk in 26..32) assertTrue(route(sdk))
        assertFalse(route(33));assertFalse(route(25))
        assertFalse(route(guest="other.guest"));assertFalse(route(target="other.package"))
        assertFalse(route(user=10));assertFalse(route(stack=emptyArray()))
        assertFalse(route(stack=arrayOf(StackTraceElement("game.StorageManager","getVolumeList","",0))))
        assertFalse(route(stack=arrayOf(StackTraceElement("android.os.storage.StorageManager","getStorageVolume","",0))))
    }
    @Test fun resolvedHostVolumeRequestsRequireTheRealPairAndACompleteFrameworkSignature() {
        val game = "com.ProjectMoon.LimbusCompany"
        val original = arrayOf<Any>(1010624, "host", 0x610)
        fun resolved(sdk: Int = 30, guest: String = game, args: Array<Any> = original) =
            StorageManagerCompat.isResolvedHostVolumeRequest(sdk, guest, "host", 1010624, args)
        for (sdk in 26..32) assertTrue(resolved(sdk))
        assertEquals(listOf(1010624, "host", 0x610), original.toList())
        assertFalse(resolved(25))
        assertFalse(resolved(33))
        assertFalse(resolved(guest = "other.app"))
        assertFalse(resolved(args = arrayOf(10624, "host", 0)))
        assertFalse(resolved(args = arrayOf(1010624, "other.app", 0)))
        assertFalse(resolved(args = arrayOf(1010624, "host")))
        assertFalse(resolved(args = arrayOf(1010624, "host", "0")))
        assertEquals("invalid", StorageManagerCompat.volumeOutcome(null))
        assertEquals("empty", StorageManagerCompat.volumeOutcome(emptyArray<Any>()))
        assertEquals("available", StorageManagerCompat.volumeOutcome(arrayOf("volume")))
    }

    @Test
    fun android12AndOlderVolumeListUsesHostUid() {
        assertEquals(
            10624,
            StorageManagerCompat.getVolumeListCallerIdentity(32, 10624, 0)
        )
    }

    @Test
    fun android13AndNewerVolumeListUsesHostUserId() {
        assertEquals(
            0,
            StorageManagerCompat.getVolumeListCallerIdentity(33, 10624, 0)
        )
        assertEquals(
            10,
            StorageManagerCompat.getVolumeListCallerIdentity(35, 1010624, 10)
        )
    }
}
