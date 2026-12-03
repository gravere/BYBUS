package com.example.limbuszhcn.container

import com.lody.virtual.helper.compat.LimbusGameOrientation
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GameOrientationStoreTest {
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
        val unity = "com.unity3d.player.UnityPlayerActivity"
        for (orientation in listOf(0, 6, 8)) assertEquals(orientation,
            LimbusGameOrientation.select(game, unity, 11, orientation))
        for (orientation in listOf(-1, 1, 2, 10, 999)) assertEquals(11,
            LimbusGameOrientation.select(game, unity, 11, orientation))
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
}
