package com.example.limbuszhcn.mods

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class ModConversionCompletenessTest {
    @get:Rule val tmp=TemporaryFolder()

    @Test fun completeFrameLedgerAndTracksStayUnchanged() {
        val spec=JSONObject().put("idle",JSONObject()).put("skill1",JSONObject())
        val tracks=JSONArray().put(JSONArray(listOf("idle","motion",0.0,1.0,"skill1")))
        val before=tracks.toString()
        PortableSkin.requireCompleteFrames(setOf("idle","skill1"),spec,tracks)
        assertEquals(before,tracks.toString())
    }

    @Test fun missingRequiredFrameRejectsEvenWhenPortraitOrOtherFrameSucceeded() {
        val spec=JSONObject().put("idle",JSONObject())
        assertThrows(PortableSkin.Incomplete::class.java) {
            PortableSkin.requireCompleteFrames(setOf("idle","skill1"),spec,JSONArray())
        }
    }

    @Test fun orphanTimelineReferenceRejectsInsteadOfFilteringTheRow() {
        val tracks=JSONArray().put(JSONArray(listOf("idle","motion",0.0,1.0,"missing")))
        assertThrows(PortableSkin.Incomplete::class.java) {
            PortableSkin.requireCompleteFrames(setOf("idle"),JSONObject().put("idle",JSONObject()),tracks)
        }
        assertEquals(1,tracks.length())
    }

    @Test fun extraConvertedFramesAreNotAcceptedAsACompleteLedger() {
        assertThrows(PortableSkin.Incomplete::class.java) {
            PortableSkin.requireCompleteFrames(setOf("idle"),JSONObject().put("idle",JSONObject()).put("extra",JSONObject()),JSONArray())
        }
    }

    @Test fun changedParticleScalarIsCoveredWithoutChangingInputs() {
        val old=ByteArray(16)
        val next=old.copyOf().apply { this[5]=3; this[9]=1 }
        val before=next.copyOf()
        PortableSkin.requireCoveredChanges(old,next,listOf(4..7,8..11),"particle")
        assertArrayEquals(before,next)
        assertArrayEquals(ByteArray(16),old)
    }

    @Test fun changedParticleModeCannotHideInsideItsCoveredScalar() {
        val old=ByteArray(16)
        val next=old.copyOf().apply { this[4]=3; this[0]=1 }
        assertThrows(PortableSkin.Incomplete::class.java) {
            PortableSkin.requireCoveredChanges(old,next,listOf(4..7),"particle")
        }
    }

    @Test fun emptyPatchCannotConsumeAChangedCompanion() {
        assertThrows(PortableSkin.Incomplete::class.java) {
            PortableSkin.requireCoveredChanges(byteArrayOf(0),byteArrayOf(1),emptyList(),"particle")
        }
    }

    @Test fun companionLengthAndFieldBoundaryMismatchRejects() {
        for(spans in listOf(listOf(-1..0),listOf(0..9),listOf(1..0)))
            assertThrows(PortableSkin.Incomplete::class.java) {
                PortableSkin.requireCoveredChanges(ByteArray(4),ByteArray(4),spans,"particle")
            }
        assertThrows(PortableSkin.Incomplete::class.java) {
            PortableSkin.requireCoveredChanges(ByteArray(4),ByteArray(5),listOf(0..3),"particle")
        }
    }

    @Test fun communityLanguageWithUnknownDllDoesNotSilentlyImportOnlyText() {
        val store=ModStore(tmp.newFolder().toPath().resolve("mods"))
        val prior=store.import(zip("Localize/jp/JP_UI.json" to table()).inputStream(),"existing.zip").item
        store.select(prior.id,true)
        val archive=zip("Lang/sample/MainUIText.json" to table(),"Lang/sample/BattleHint.json" to table(),
            "Lang/sample/installer.dll" to "MZ-not-declared-host-only".toByteArray())
        val error=assertThrows(IllegalArgumentException::class.java) { store.import(archive.inputStream(),"mixed.zip") }
        assertTrue(error.message.orEmpty().contains("运行库或代码插件"))
        assertEquals(listOf(prior.id),store.list().map { it.id })
        assertTrue(store.list().single().enabled)
    }

    @Test fun realMobileGraphCannotFallBackToCroppingEvenWithAnAvailableDecoder() {
        val pack=System.getenv("BYBUS_MOBILE_PACK")?.let(::File)
        Assume.assumeTrue("Real optional community fixture",pack?.isFile==true)
        val root=tmp.newFolder().toPath()
        val paths=unpack(requireNotNull(pack),root)
        val pair=InstallerBundles.find(paths).single()
        val before=ModStore.digest(root.resolve(pair.path))
        var calls=0
        val error=assertThrows(PortableSkin.Incomplete::class.java) {
            PortableSkin.read(root,pair){_,w,h,_->calls++;ByteArray(w*h*4)}
        }
        assertTrue(error.message.orEmpty().contains("不能降级"))
        assertEquals(0,calls)
        assertEquals(before,ModStore.digest(root.resolve(pair.path)))
        // A late decoder failure on valid pixel-only input is covered in
        // AndroidPortableProjectionLedgerTest; this fixture is a whole graph.
    }

    private fun table()="""{"dataList":[{"id":"mainui","content":"replacement"}]}""".toByteArray()
    private fun zip(vararg entries:Pair<String,ByteArray>):ByteArray {
        val out=ByteArrayOutputStream()
        ZipOutputStream(out).use { z->entries.forEach { (name,bytes)->z.putNextEntry(ZipEntry(name));z.write(bytes);z.closeEntry() } }
        return out.toByteArray()
    }
    private fun unpack(pack:File,root:Path):List<String> = ZipFile(pack).use { zip ->
        zip.entries().asSequence().filterNot { it.isDirectory }.map { entry ->
            val path=ModStore.safePath(entry.name)
            val dest=root.resolve(path).normalize()
            require(dest.startsWith(root))
            Files.createDirectories(dest.parent)
            zip.getInputStream(entry).use { src -> Files.newOutputStream(dest).use { src.copyTo(it) } }
            path
        }.toList()
    }
}
