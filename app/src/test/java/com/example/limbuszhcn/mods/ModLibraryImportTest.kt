package com.example.limbuszhcn.mods

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModLibraryImportTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for ((name, data) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    private fun text(value: String) = zip("Localize/jp/JP_UI.json" to """{"value":"$value"}""".toByteArray())

    @Test fun archivesAreIsolatedDeduplicatedAndDisabled() {
        val store = ModStore(tmp.newFolder().toPath())
        val source = zip("a/first.zip" to text("A"), "b/second.zip" to text("B"),
            "dup.zip" to text("A"), "notes.txt" to byteArrayOf(1))
        val batch = store.importLibrary(source.inputStream(), "all.zip")
        assertTrue(batch.skipped.isEmpty())
        assertEquals(3, batch.items.size)
        assertEquals(1, batch.items.count { it.duplicate })
        assertEquals(2, store.list().size)
        assertTrue(store.list().none { it.enabled })
        assertTrue(store.importLibrary(source.inputStream(), "all.zip").items.all { it.duplicate })
    }

    @Test fun badInnerArchiveIsReportedAndCannotWriteOutsideTheStore() {
        val store = ModStore(tmp.newFolder().toPath())
        val source = zip("skin.zip" to text("A"), "bad.zip" to zip("../bad" to byteArrayOf(1)))
        val batch = store.importLibrary(source.inputStream(), "all.zip")
        assertEquals(1, batch.items.size)
        assertTrue(batch.skipped.single().contains("bad.zip"))
        assertFalse(Files.exists(store.root.resolve("bad")))
        assertFalse(Files.list(store.root).use { entries -> entries.anyMatch { it.fileName.toString().startsWith("import-") } })
    }

    @Test fun noRecursiveOrOverlargeCollections() {
        val store = ModStore(tmp.newFolder().toPath())
        val large = zip(*(1..9).map { "$it.zip" to text("A") }.toTypedArray())
        val deep = zip("first.zip" to zip("second.zip" to text("A")))
        for (archive in listOf(large, deep)) {
            assertThrows(IllegalArgumentException::class.java) { store.importLibrary(archive.inputStream(), "all.zip") }
        }
        assertTrue(store.list().isEmpty())
    }

    @Test fun aCachePathWithoutBothAuthenticatedPayloadsCannotClaimAProfile() {
        val root = tmp.newFolder().toPath()
        val path = "${HiroExactScene.CACHE}/${HiroExactScene.PC_KEY}/__data"
        val files = listOf("Assets/Installation/$path", "Assets/Uninstallation/$path")
        for (name in files) {
            Files.createDirectories(root.resolve(name).parent)
            Files.write(root.resolve(name), byteArrayOf(0))
        }
        val pair = InstallerBundles.find(files).single()
        assertFalse(ExactSceneProfile.HIRO.pairedPayload(root,files,pair))
        assertFalse(ExactSceneProfile.HIRO.pairedPayload(root,files+"other.dll",pair))
        assertFalse(ExactSceneProfile.HIRO.pairedPayload(root,files.dropLast(1),pair))
    }

    @Test fun carraPortraitRequiresTheEntireInlineTextureAndNoExternalStream() {
        val data = ByteBuffer.allocate(16 + 88 + 4096 + 16).order(ByteOrder.LITTLE_ENDIAN)
        data.putInt(12).put("10101_normal".toByteArray())
        for (value in listOf(4,0,32,32,4096,0,4,1,0,0,1,2,1,1,0,0,0,0,0,1,0,4096)) data.putInt(value)
        val bytes = data.array()
        val (name,png) = requireNotNull(ModCompatibleCopy.portrait(bytes))
        assertEquals("10101_normal",name)
        assertEquals(0x89504e47.toInt(),ByteBuffer.wrap(png).getInt())
        assertNull(ModCompatibleCopy.portrait(bytes.copyOf(bytes.size-1)))
        bytes[bytes.lastIndex] = 1
        assertNull(ModCompatibleCopy.portrait(bytes))
        bytes[bytes.lastIndex] = 0
        data.putInt(16+8, Int.MAX_VALUE)
        assertNull(ModCompatibleCopy.portrait(bytes))
    }

    @Test fun vectorChannelsAreCountedBeforeTheSpriteSlot() {
        val b = ByteBuffer.allocate(104).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(2).putInt(17).putInt(1).putInt(0).putLong(0).putInt(4).putInt(0)
        b.putInt(65).putInt(0).putInt(0).putLong(0).putInt(212).put(23).put(1).putShort(0)
        b.putInt(9).putFloat(0f).putInt(1).putInt(3).putLong(0).putLong(0)
        b.putFloat(Float.POSITIVE_INFINITY).putInt(0).putShort(3).putShort(1)
        fun decode() = SpriteMotion.decode(b,0..59,60..103,listOf(42L),0f,1f)
        assertEquals(listOf(SpriteMotion.Key(0f,42L)),decode()[65])
        b.putInt(8,2)
        assertThrows(IllegalArgumentException::class.java) { decode() }
        b.putInt(8,88)
        assertThrows(IllegalArgumentException::class.java) { decode() }
    }

    @Test fun aScalarConstantAfterTheSpriteChannelDoesNotShiftTheKey() {
        val b=ByteBuffer.allocate(104).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(2).putInt(65).putInt(0).putInt(0).putLong(0).putInt(212).put(23).put(1).putShort(0)
        b.putInt(17).putInt(102).putInt(0).putLong(0).putInt(114).putInt(0)
        b.putInt(9).putFloat(0f).putInt(1).putInt(0).putLong(0).putLong(0)
        b.putFloat(Float.POSITIVE_INFINITY).putInt(0).putShort(1).putShort(0)
        fun decode()=SpriteMotion.decode(b,0..59,60..103,listOf(42L),0f,1f)
        assertEquals(listOf(SpriteMotion.Key(0f,42L)),decode()[65])
        b.put(57,1)
        assertThrows(IllegalArgumentException::class.java) { decode() }
        b.put(57,0)
        b.putInt(52,212)
        assertThrows(IllegalArgumentException::class.java) { decode() }
    }

    @Test fun redirectedClipsUseOnlyBoundBodyChannelsAndActualFrameTimes() {
        fun key(t:Float,s:Long)=SpriteMotion.Key(t,s)
        val old=mapOf(8 to listOf(key(0f,88)), 4 to listOf(key(0f,11),key(.5f,12),key(.75f,11)))
        val next=mapOf(7 to listOf(key(0f,0),key(.4f,99)), 9 to listOf(key(0f,11),key(.3f,22),key(.85f,23)))
        val spans=SpriteMotion.redirectedBody("Skill_2",old,next,4,9)
        assertEquals(listOf(11L,22L,22L,22L,23L),spans.map { it.target })
        assertEquals(listOf(0f,.3f,.5f,.75f,.85f),spans.map { it.from })
        assertEquals(listOf(11L,11L,12L,11L,11L),spans.map { it.source })
        assertTrue(SpriteMotion.redirectedBody("S2",old,next,null,9).isEmpty())
        assertTrue(SpriteMotion.redirectedBody("S2",old,next,4,3).isEmpty())
        assertTrue(SpriteMotion.pair("S2",old,old).isEmpty())
    }

    @Test fun bundleProjectionRejectsTwoImagesForTheSamePoseAndClipAtTheSameTime() {
        val style=org.json.JSONObject("""{"motion_0":{},"motion_1":{}}""")
        val tracks=org.json.JSONArray("""[["skill2_1","S2",0,1,"motion_0"],["skill2_1","S2",0,1,"motion_1"]]""")
        assertThrows(IllegalArgumentException::class.java) {
            PortableSkin.requireCompleteFrames(setOf("motion_0","motion_1"),style,tracks)
        }
    }

    @Test fun exactBoundariesAreAllowedButEvenShortMotionConflictsAreRejected() {
        val tracks=org.json.JSONArray()
        fun frame(clip:String,start:Double,end:Double,target:String) {
            tracks.put(org.json.JSONArray().put("idle").put(clip).put(start).put(end).put(target))
        }
        frame("Guard",0.0,0.5,"motion_1")
        frame("Guard",0.5,1.0,"motion_2")
        frame("Guard",0.45,0.5,"motion_1")
        frame("S2",0.0,1.0,"motion_3")
        SpriteMotion.verifyIntervals(tracks)
        val resolver=SpriteMotion.Resolver(org.json.JSONObject().put("motionTracks",tracks))
        assertEquals("motion_2",resolver.resolve("idle","Guard",0.5))
        assertEquals("motion_3",resolver.resolve("idle","S2",0.5))
        frame("Guard",0.49999,0.50001,"motion_1")
        assertThrows(IllegalArgumentException::class.java) { SpriteMotion.verifyIntervals(tracks) }
    }

    @Test fun streamingTextureIsNotReportedAsAnEmbeddedImage() {
        val b=ByteBuffer.allocate(196).order(ByteOrder.LITTLE_ENDIAN)
        val text="archive:/CAB-asset/CAB-asset.resS".toByteArray()
        b.putInt(4).putInt(331).putInt(4)
        b.position(96)
        b.putLong(3904).putInt(64).putInt(text.size).put(text)
        assertTrue(ModCompatibleCopy.externalImage(b.array()))
        b.putInt(92,64)
        assertFalse(ModCompatibleCopy.externalImage(b.array()))
        b.putInt(92,0)
        b.putInt(108,Int.MAX_VALUE)
        assertFalse(ModCompatibleCopy.externalImage(b.array()))
    }

    @Test fun missingActionIsNamedSeparatelyFromTheMappedOnes() {
        val p=tmp.newFile().toPath()
        ModStore.writeJson(p,org.json.JSONObject("""{"motionTracks":[["a","Guard"],["b","Guard"],["a","S3"]],
            "missingExternalActions":["Unit_S4","Unit_S4"]}"""))
        val result=ModStore.artworkSummary(listOf(p))
        assertTrue(result.contains("2 段动作"))
        assertTrue(result.contains("Unit_S4"))
    }
}
