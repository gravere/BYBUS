package com.example.limbuszhcn.mods

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class RedirectedPortableParticlesTest {
    @get:Rule val tmp=TemporaryFolder()

    @Test fun sameRelativeRoutesAndOrdinaryImagesRemainRepresentable() {
        val routes=listOf(listOf("effect","Slash"),listOf("effect","Slash"),listOf("idle","Smoke"))
        PortableSkin.requireNoLostParticleRoutes(routes,routes.reversed())
        PortableSkin.requireNoLostParticleRoutes(emptyList(),emptyList())
    }

    @Test fun equalLeafNamesUnderDifferentParentsDoNotCoverTheNewParticle() {
        val error=assertThrows(PortableSkin.Incomplete::class.java) {
            PortableSkin.requireNoLostParticleRoutes(listOf(listOf("idle","Slash")),
                listOf(listOf("skill2","Slash")))
        }
        assertTrue(error.message.orEmpty().contains("skill2/Slash"))
    }

    @Test fun separatelyAttachedParticlesOnOneObjectAreNotDeduplicated() {
        val path=listOf("effect","Pivot")
        assertThrows(PortableSkin.Incomplete::class.java) {
            PortableSkin.requireNoLostParticleRoutes(listOf(path),listOf(path,path))
        }
    }

    @Test fun realDesktopRedirectWithUnrepresentedNewParticlesCannotCommitEvenItsFrames() {
        val archive=fixture("BYBUS_CHOI_DESKTOP","68d0e7fa57febee1d353faba6358f4ad8bab8315125e5f99f643be0406a634b4")
        val root=tmp.newFolder().toPath().resolve("store")
        val store=ModStore(root)
        val prior=store.import(sentinel().inputStream(),"existing.zip").item
        store.select(prior.id,true)
        // This is a JVM-local scratch pointer with no game process or resource roots.
        ModActivation(store,false).prepare(emptyMap(),"511")
        val before=Files.readAllBytes(root.resolve("active.json"))
        val order=Files.readAllBytes(root.resolve("selection.json"))
        val failure=assertThrows(PortableSkin.Incomplete::class.java) {
            store.import(Files.newInputStream(archive),archive.fileName.toString())
        }
        assertTrue(failure.message,failure.message.orEmpty().contains("新增粒子节点"))
        assertEquals(listOf(prior.id),store.list().map{it.id})
        assertTrue(store.list().single().enabled)
        assertArrayEquals(order,Files.readAllBytes(root.resolve("selection.json")))
        assertArrayEquals(before,Files.readAllBytes(root.resolve("active.json")))
        assertEquals("68d0e7fa57febee1d353faba6358f4ad8bab8315125e5f99f643be0406a634b4",ModStore.digest(archive))
    }

    @Test fun sameAuthorsWholeQualifiedAndroidAppearanceNeverUsesFrameProjection() {
        val archive=fixture("BYBUS_CHOI_MOBILE","859578c0c0f019af209e4280a4b08e2b4e45ed6cc63db7a74cc97b432f5358f5")
        val scratch=tmp.newFolder().toPath()
        val store=ModStore(scratch.resolve("store"))
        val p=store.import(Files.newInputStream(archive),archive.fileName.toString()).item
        assertEquals(setOf(ModStore.Kind.APPEARANCE),p.kinds)
        assertFalse(p.enabled)
        val a=p.assets.single()
        val expected="f1fcb428613e1c545a5c993d646f6ba42ceca5663731d0806a79ce427693dd5b"
        assertEquals(expected,ModStore.digest(store.assetPath(p,a)))
        val (unit,cache,version)=AndroidAppearance.parse(a.target)
        assertEquals("10615",unit)
        val base=scratch.resolve("fixture/files/UnityCache/Shared")
        val original=base.resolve("$cache/$version/__data")
        Files.createDirectories(original.parent)
        ZipFile(archive.toFile()).use { zip ->
            val entry=zip.entries().asSequence().single { it.name.endsWith("/original/$cache/$version/__data") }
            zip.getInputStream(entry).use { Files.copy(it,original) }
        }
        val stock=ModStore.digest(original)
        val prep=ModActivation(store,false).prepareCandidate(p,mapOf("fixture" to base),"501")
        val generation=store.root.resolve("generations").resolve(requireNotNull(prep.generation))
        val resource=ModStore.readObject(generation.resolve("generation.json")).getJSONArray("resources").getJSONObject(0)
        assertEquals("10615",resource.getString("appearanceUnit"))
        assertTrue(resource.getBoolean("sceneRestart"))
        assertEquals(expected,ModStore.digest(generation.resolve(resource.getString("file"))))
        assertEquals(stock,ModStore.digest(original))
        assertFalse(Files.exists(store.root.resolve("active.json")))
    }

    @Test fun realDeclarativePortablePackStillPreparesItsPortraitFramesAudioAndStyle() {
        val archive=fixture("BYBUS_PORTABLE_UNCHANGED","5db40d995136c5cde2945f984c3d72d98b1377aa7a781497d54b19028447a184")
        val store=ModStore(tmp.newFolder().toPath().resolve("store"))
        val p=store.import(Files.newInputStream(archive),archive.fileName.toString()).item
        assertEquals(119,p.assets.size)
        assertEquals(39,p.assets.count{it.kind==ModStore.Kind.FRAME})
        assertEquals(60,p.assets.count{it.kind==ModStore.Kind.VOICE})
        assertEquals(4,p.assets.count{it.kind==ModStore.Kind.PORTRAIT})
        assertEquals(1,p.assets.count{it.kind==ModStore.Kind.STYLE})
        assertEquals(119,ModActivation(store,false).prepareCandidate(p,emptyMap(),"511").files)
        assertFalse(Files.exists(store.root.resolve("active.json")))
    }

    private fun fixture(variable:String,hash:String):Path {
        val file=System.getenv(variable)?.let(Path::of)
        assumeTrue("$variable is an optional read-only community fixture",file!=null && Files.isRegularFile(file))
        return requireNotNull(file).also { assertEquals("Exact community fixture: $variable",hash,ModStore.digest(it)) }
    }

    private fun sentinel():ByteArray {
        val output=ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("Localize/jp/JP_guard.json"))
            zip.write("""{"dataList":[{"id":"sentinel","content":"sentinel"}]}""".toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        return output.toByteArray()
    }
}
