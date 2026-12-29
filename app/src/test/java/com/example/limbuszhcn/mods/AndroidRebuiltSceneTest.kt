package com.example.limbuszhcn.mods

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AndroidRebuiltSceneTest {
    @get:Rule val tmp=TemporaryFolder()

    @Test fun verifyBothInstalledScenesBeforeServingAnyBytes() {
        val pack=System.getenv("BYBUS_REBUILT_ANDROID")?.let(Path::of)
        val source=System.getenv("BYBUS_REBUILT_CACHE")?.let(Path::of)
        val refs=System.getenv("BYBUS_REBUILT_VFX")?.split(File.pathSeparator)?.map(Path::of)
        val donor=System.getenv("BYBUS_ANDROID_DONOR")?.let(Path::of)
        assumeTrue(pack!=null && source!=null && donor!=null && !refs.isNullOrEmpty())
        val root=tmp.newFolder().toPath()
        val files=root.resolve("files")
        val shared=files.resolve("UnityCache/Shared")
        val roots=mapOf("android" to files)
        val stock=requireNotNull(source)
        fun copy(path:Path):Path {
            require(path.startsWith(stock))
            val dest=shared.resolve(stock.relativize(path))
            Files.createDirectories(dest.parent)
            return Files.copy(path,dest)
        }
        val store=ModStore(root.resolve("mods"))
        val item=Files.newInputStream(requireNotNull(pack)).use { store.importLibrary(it,"scene.zip").items.single().item }
        val body=item.assets.single()
        assertEquals(ModStore.Kind.APPEARANCE,body.kind)
        assertEquals("45c81bde9560a32e9a07120a0a95449e5aa2f3d8d3d0d898306811195d033f7f",body.sha256)
        val (unit,group,key)=AndroidAppearance.parse(body.target)
        val base=copy(stock.resolve("$group/$key/__data"))
        val before=ModStore.digest(base)
        val loader=ModActivation(store,false)
        fun rejected() {
            val error=assertThrows(ModActivation.Blocked::class.java) { loader.prepareCandidate(item,roots,"514") }
            assertEquals(setOf(item.id),error.unavailable)
            assertNull(ModRuntime.open(store.root))
            assertFalse(store.list().single().enabled)
        }
        rejected()
        val origin=copy(requireNotNull(donor))
        rejected()
        val shaders=requireNotNull(refs).map{copy(it)}
        val duplicate=origin.parent.parent.resolve("c".repeat(32)).resolve("__data")
        Files.createDirectories(duplicate.parent)
        Files.copy(origin,duplicate)
        rejected()
        Files.delete(duplicate)
        assertEquals("10916",unit)
        store.select(item.id,true)
        assertTrue(loader.prepareForLaunch(roots,"514"))
        val guest=ModLiveGuest(store.root,1)
        assertEquals(0,guest.current!!.requestedAppearanceCount)
        val request=base.toString().replace('\\','/')
        val file=Path.of(requireNotNull(guest.resolveAppearance(request)))
        assertEquals(body.sha256,ModStore.digest(file))
        assertEquals(file.toString(),guest.resolveBundle(request))
        assertEquals(1,guest.current!!.requestedAppearanceCount)
        assertEquals(1,guest.current!!.appearanceCount)
        assertNull(guest.resolveAppearance(origin.toString().replace('\\','/')))
        assertNull(guest.resolveAppearance(request.replace("/files/","/cache/")))
        // Removing a bound source invalidates this process immediately.
        // A new boot can still prove the same bytes in another official CAB.
        Files.delete(shaders.first())
        assertNull(guest.resolveAppearance(request))
        assertEquals(0,guest.current!!.requestedAppearanceCount)
        assertTrue(loader.prepareForLaunch(roots,"514"))
        val restarted=ModLiveGuest(store.root,2)
        assertEquals(body.sha256,ModStore.digest(Path.of(requireNotNull(restarted.resolveAppearance(request)))))
        shaders.drop(1).forEach{Files.delete(it)}
        assertNull(restarted.resolveAppearance(request))
        assertFalse(loader.prepareForLaunch(roots,"514"))
        assertTrue(store.list().single().enabled)
        assertEquals(before,ModStore.digest(base))
        assertEquals(body.sha256,ModStore.digest(store.assetPath(item,body)))
    }
}
