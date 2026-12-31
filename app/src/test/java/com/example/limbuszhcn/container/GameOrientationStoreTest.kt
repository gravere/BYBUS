package com.example.limbuszhcn.container

import com.lody.virtual.helper.compat.LimbusGameOrientation
import android.os.IBinder
import java.lang.reflect.Proxy
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GameOrientationStoreTest {
    @Test fun temporaryPortraitDoesNotBecomeTheLandscapeReturnDirection() {
        for(value in listOf(-1,1,7,9,12,14))assertEquals(6,LimbusGameOrientation.fullscreen(value))
        for(value in listOf(0,6,8,11))assertEquals(value,LimbusGameOrientation.fullscreen(value))
    }
    @get:Rule val temporary = TemporaryFolder()

    @Test fun selectionSurvivesANewProcessAndCanReturnToGameDefault() {
        val files = temporary.root.toPath()
        assertEquals(GameScreenOrientation.Game, GameOrientationStore(files).read())
        for (choice in GameScreenOrientation.entries) {
            GameOrientationStore(files).write(choice)
            assertEquals(choice, GameOrientationStore(files).read())
        }
        GameOrientationStore(files).write(GameScreenOrientation.Game)
        assertEquals(GameScreenOrientation.Game, GameOrientationStore(files).read())
    }

    @Test fun unknownOrCorruptPreferencePreservesGameBehavior() {
        val files = temporary.root.toPath()
        for (value in listOf("", "portrait", "8", "unknown", "x".repeat(100))) {
            Files.write(files.resolve("game-orientation"), value.toByteArray())
            assertEquals(GameScreenOrientation.Game, GameOrientationStore(files).read())
        }
    }

    @Test fun gameSurfaceAcceptsOnlyLandscapeChoices() {
        val game = "com.ProjectMoon.LimbusCompany"
        for (surface in listOf("com.ProjectMoon.LimbusCompany.LimbusCompanyActivity",
            "com.unity3d.player.UnityPlayerActivity")) {
            for (orientation in listOf(0, 6, 8)) assertEquals(orientation,
                LimbusGameOrientation.select(game, surface, 11, orientation))
            for (orientation in listOf(-1, 1, 2, 10, 999)) assertEquals(11,
                LimbusGameOrientation.select(game, surface, 11, orientation))
        }
    }

    @Test fun hostLoginAndBillingKeepTheirOrientation() {
        for (packageName in listOf("io.github.gravere.bybus", "com.google.android.gms", "com.android.vending", "other")) {
            assertEquals(1, LimbusGameOrientation.select(packageName, "com.unity3d.player.UnityPlayerActivity", 1, 8))
        }
        for (activity in listOf("com.google.firebase.auth.internal.GenericIdpActivity", "androidx.credentials.playservices.HiddenActivity", "")) {
            assertEquals(1, LimbusGameOrientation.select("com.ProjectMoon.LimbusCompany", activity, 1, 8))
        }
        assertEquals(-1, LimbusGameOrientation.select(null, null, -1, 8))
    }

    @Test fun laterUnityRequestsCannotReplaceTheSelectedDirection() {
        val gameToken = token()
        for (choice in listOf(0, 6, 8)) {
            LimbusGameOrientation.remember(gameToken, "com.ProjectMoon.LimbusCompany",
                "com.ProjectMoon.LimbusCompany.LimbusCompanyActivity", choice)
            for (laterRequest in listOf(8, 0, -1, 11, 6, 8)) {
                val args = arrayOf<Any>(gameToken, laterRequest)
                LimbusGameOrientation.rewriteRequest("setRequestedOrientation", args)
                assertSame(gameToken, args[0])
                assertEquals(choice, args[1])
            }
        }
        LimbusGameOrientation.forget(gameToken)
    }

    @Test fun anotherActivityInTheSameProcessKeepsItsOwnRequest() {
        val gameToken = token()
        LimbusGameOrientation.remember(gameToken, "com.ProjectMoon.LimbusCompany",
            "com.unity3d.player.UnityPlayerActivity", 8)
        for ((pkg, activity) in listOf(
            "com.ProjectMoon.LimbusCompany" to "com.google.firebase.auth.internal.GenericIdpActivity",
            "com.ProjectMoon.LimbusCompany" to "androidx.credentials.playservices.HiddenActivity",
            "com.google.android.gms" to "com.unity3d.player.UnityPlayerActivity",
            "io.github.gravere.bybus" to "com.example.limbuszhcn.MainActivity"
        )) {
            val childToken = token()
            LimbusGameOrientation.remember(childToken, pkg, activity, 8)
            val args = arrayOf<Any>(childToken, 1)
            LimbusGameOrientation.rewriteRequest("setRequestedOrientation", args)
            assertEquals(1, args[1])
        }
        LimbusGameOrientation.forget(gameToken)
    }

    @Test fun defaultAndInvalidChoicesRemoveEarlierOverrides() {
        val gameToken = token()
        for (choice in listOf(-1, 1, 999)) {
            LimbusGameOrientation.remember(gameToken, "com.ProjectMoon.LimbusCompany",
                "com.unity3d.player.UnityPlayerActivity", 8)
            LimbusGameOrientation.remember(gameToken, "com.ProjectMoon.LimbusCompany",
                "com.unity3d.player.UnityPlayerActivity", choice)
            val args = arrayOf<Any>(gameToken, 11)
            LimbusGameOrientation.rewriteRequest("setRequestedOrientation", args)
            assertEquals(11, args[1])
        }
    }

    @Test fun finishedSurfaceDoesNotAffectLaterActivities() {
        val gameToken = token()
        LimbusGameOrientation.remember(gameToken, "com.ProjectMoon.LimbusCompany",
            "com.unity3d.player.UnityPlayerActivity", 8)
        LimbusGameOrientation.forget(gameToken)
        val args = arrayOf<Any>(gameToken, 0)
        LimbusGameOrientation.rewriteRequest("setRequestedOrientation", args)
        assertEquals(0, args[1])
    }

    @Test fun otherMethodsAndUnknownSignaturesAreUntouched() {
        val gameToken = token()
        LimbusGameOrientation.remember(gameToken, "com.ProjectMoon.LimbusCompany",
            "com.unity3d.player.UnityPlayerActivity", 8)
        for ((name, args) in listOf(
            "finishActivity" to arrayOf<Any?>(gameToken, 0),
            "getRequestedOrientation" to arrayOf<Any?>(gameToken),
            "setRequestedOrientation" to arrayOf<Any?>(gameToken, 0, 1),
            "setRequestedOrientation" to arrayOf<Any?>(gameToken, "0"),
            "setRequestedOrientation" to arrayOf<Any?>(null, 0)
        )) {
            val before = args.copyOf()
            LimbusGameOrientation.rewriteRequest(name, args)
            assertArrayEquals(before, args)
        }
        LimbusGameOrientation.rewriteRequest("setRequestedOrientation", null)
        LimbusGameOrientation.forget(gameToken)
    }

    private fun token(): IBinder = Proxy.newProxyInstance(IBinder::class.java.classLoader,
        arrayOf(IBinder::class.java)) { instance, method, args ->
        when (method.name) {
            "hashCode" -> System.identityHashCode(instance)
            "equals" -> instance === args?.get(0)
            "toString" -> "orientation-test-token"
            else -> null
        }
    } as IBinder
}
