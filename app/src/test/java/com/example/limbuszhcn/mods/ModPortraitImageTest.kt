package com.example.limbuszhcn.mods

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.ByteBuffer
import java.util.zip.InflaterInputStream

class ModPortraitImageTest {
    @get:org.junit.Rule val files=org.junit.rules.TemporaryFolder()

    @Test fun rgbaRowsBecomeRightSideUpAndPreserveAlpha() {
        val data=byteArrayOf(20,30,40,50,60,70,80,90)
        val png=ByteBuffer.wrap(ModPortraitImage.png(data,0,1,2))
        png.position(33)
        val bytes=ByteArray(png.int)
        assertEquals(0x49444154,png.int)
        png.get(bytes)
        val rows=InflaterInputStream(bytes.inputStream()).use {it.readBytes()}
        assertArrayEquals(byteArrayOf(0,60,70,80,90,0,20,30,40,50),rows)
    }

    @Test fun genuinePortraitPackPreparesOnlyMatchingPortraitsForLiveReads() {
        val fixture=System.getenv("BYBUS_ANDROID_VISUAL_FIXTURES")
        org.junit.Assume.assumeNotNull(fixture)
        val dir=Paths.get(requireNotNull(fixture))
        val root=files.newFolder().toPath()
        val cache=root.resolve("files/UnityCache/Shared")
        val stock=cache.resolve("d20136a6c40864f1b4f722145ab5bb0c/6fcedd077873cdc4d02e2d004da38936/__data")
        Files.createDirectories(stock.parent)
        Files.copy(dir.resolve("p10807_assets_all_6fcedd077873cdc4d02e2d004da38936.bundle"),stock)
        val hash=ModStore.digest(stock)
        val store=ModStore(root.resolve("mods"))
        val mod=dir.resolve("Censored-Android-Portrait-QA.bybus-mod.zip")
        val pack=store.import(Files.newInputStream(mod),mod.fileName.toString()).item
        store.select(pack.id,true)
        ModActivation(store).prepare(mapOf("cache" to cache),"506")
        val runtime=requireNotNull(ModRuntime.open(store.root))
        assertTrue(runtime.hasPortraits)
        for((name,shape) in listOf("10807_normal_info" to (537 to 827),"10807_normal_profile" to (256 to 256))) {
            val (w,h)=shape
            val path=requireNotNull(runtime.portrait(name,w,h))
            val png=ByteBuffer.wrap(Files.readAllBytes(Paths.get(path)))
            assertEquals(0x89504e47.toInt(),png.int)
            png.position(16)
            assertEquals(w,png.int);assertEquals(h,png.int)
            val raw=Paths.get(requireNotNull(runtime.portrait(name,w,h,raw=true)))
            assertEquals(w*h*4L,Files.size(raw))
            assertNull(runtime.portrait(name,w+1,h))
        }
        assertNull(runtime.portrait("10808_normal_info",537,827))
        assertEquals(hash,ModStore.digest(stock))
        store.select(pack.id,false)
        ModActivation(store).prepare(emptyMap(),"506")
        assertNull(ModRuntime.open(store.root))
    }

    @Test fun genuineDetailCgStagesOnlyTheExactFullSizeTexture() {
        val fixtures=System.getenv("BYBUS_ANDROID_VISUAL_FIXTURES")
        org.junit.Assume.assumeNotNull(fixtures)
        val dir=Paths.get(requireNotNull(fixtures))
        val mod=dir.resolve("Catherine-Uptie-CG-QA.bybus-mod.zip")
        org.junit.Assume.assumeTrue(Files.isRegularFile(mod))
        val root=files.newFolder().toPath()
        val cache=root.resolve("files/UnityCache/Shared")
        val stock=cache.resolve("d20136a6c40864f1b4f722145ab5bb0c/6fcedd077873cdc4d02e2d004da38936/__data")
        Files.createDirectories(stock.parent)
        Files.copy(dir.resolve("p10807_assets_all_6fcedd077873cdc4d02e2d004da38936.bundle"),stock)
        val hash=ModStore.digest(stock)
        val store=ModStore(root.resolve("mods"))
        val pack=store.import(Files.newInputStream(mod),mod.fileName.toString()).item
        store.select(pack.id,true)
        ModActivation(store).prepare(mapOf("cache" to cache),"506")
        val runtime=requireNotNull(ModRuntime.open(store.root))
        assertEquals(1920L*1080*4,Files.size(Paths.get(requireNotNull(runtime.portrait("10807_gacksung",1920,1080,true)))))
        assertNull(runtime.portrait("10807_normal",1920,1080,true))
        assertNull(runtime.portrait("10807_gacksung",1080,1920,true))
        assertEquals(hash,ModStore.digest(stock))
    }
}
