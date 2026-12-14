package com.example.limbuszhcn.mods

import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ExtensionGateTest {
    @get:Rule val tmp=TemporaryFolder()

    @Test fun independentOptInsNeverDeleteSelections() {
        val files=tmp.newFolder().toPath()
        val pack=Files.createDirectories(files.resolve("mods/packages/imported"))
        val manifest=Files.write(pack.resolve("package.json"),"{}".toByteArray())
        val music=Files.createDirectories(files.resolve(GameMusicSlot.LOBBY.directory))
        val song=Files.write(music.resolve("song.properties"),"enabled=true".toByteArray())
        assertTrue(ModLaunchGate.hasPackages(files.resolve("mods")))
        assertTrue(ModLaunchGate.hasMusic(files,GameMusicSlot.LOBBY))
        assertFalse(ModLaunchGate.hasMusic(files,GameMusicSlot.TITLE))
        val mods=ExtensionGate.MODS
        val bgm=ExtensionGate.MUSIC
        assertFalse(mods.enabled(files)); assertFalse(bgm.enabled(files))
        bgm.set(files,true)
        assertFalse(mods.enabled(files)); assertTrue(bgm.enabled(files))
        mods.set(files,true); bgm.set(files,false)
        assertTrue(mods.enabled(files)); assertFalse(bgm.enabled(files))
        mods.set(files,false)
        assertTrue(Files.isRegularFile(manifest));assertTrue(Files.isRegularFile(song))
    }

    @Test fun emptyAndPreviouslyDisabledInstallDoesNotRequestAWatcher() {
        val files=tmp.newFolder().toPath()
        val root=files.resolve("mods")
        val fonts=files.resolve("fonts")
        assertFalse(ModLaunchGate.prepareRequired(root,fonts))
        assertFalse(Files.exists(root))
        Files.createDirectories(root.resolve("packages/staging"))
        Files.write(root.resolve("active.json"),"""{"schema":1,"enabled":false}""".toByteArray())
        assertFalse(ModLaunchGate.hasPackages(root))
        assertFalse(ModLaunchGate.prepareRequired(root,fonts))
        Files.createDirectories(fonts)
        Files.write(fonts.resolve("bybus-fonts.txt"),"old".toByteArray())
        assertTrue(ModLaunchGate.prepareRequired(root,fonts))
        GameFonts.clearOverride(fonts)
        assertFalse(ModLaunchGate.prepareRequired(root,fonts))
        Files.write(root.resolve("active.json"),"{".toByteArray())
        assertTrue(ModLaunchGate.prepareRequired(root,fonts))
    }
}
