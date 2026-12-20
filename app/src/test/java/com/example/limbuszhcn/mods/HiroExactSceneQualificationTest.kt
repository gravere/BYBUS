package com.example.limbuszhcn.mods

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

class HiroExactSceneQualificationTest {
    @get:Rule val temporary = TemporaryFolder()
    private val tmp: Path get() = temporary.root.toPath().toAbsolutePath().normalize()
    private fun stock(root: Path): Path =
        root.resolve(HiroExactScene.CACHE).resolve(HiroExactScene.ANDROID_KEY).resolve("__data")

    @Test fun onlyTheVerifiedOriginalHasTheDedicatedFormat() {
        val a=ModStore.Asset(ModStore.Kind.BUNDLE,HiroExactScene.ANDROID_KEY,"files/0",HiroExactScene.AUTHOR,232605209)
        val original=ModStore.Package(HiroExactScene.OUTER,"shape",listOf(a),format=HiroExactScene.FORMAT)
        assertTrue(HiroExactScene.matches(original,a))
        assertFalse(HiroExactScene.matches(original.copy(id="0".repeat(64)),a))
        assertFalse(HiroExactScene.matches(original.copy(format="ZIP"),a))
        assertFalse(HiroExactScene.matches(original.copy(assets=listOf(a,a)),a))
        assertFalse(HiroExactScene.matches(original.copy(dependencies=listOf("0".repeat(64))),a))
        assertFalse(HiroExactScene.reserved(a.copy(sha256="0".repeat(64))))
        assertFalse(HiroExactScene.reserved(a.copy(target=HiroExactScene.PC_KEY)))
    }

    @Test fun onlyTheRegisteredAndroidCacheLayoutCanOwnTheTarget() {
        val shared=tmp.resolve("files/UnityCache/Shared")
        assertEquals(shared,HiroExactScene.sharedRoot(stock(shared)))
        assertNull(HiroExactScene.sharedRoot(stock(tmp.resolve("Assets"))))
        assertNull(HiroExactScene.sharedRoot(stock(tmp.resolve("assets/UnityCache/Shared"))))
        assertNull(HiroExactScene.sharedRoot(shared.resolve(HiroExactScene.CACHE).resolve(HiroExactScene.PC_KEY).resolve("__data")))
        assertNull(HiroExactScene.sharedRoot(tmp.relativize(stock(shared))))
    }

    @Test fun differentVersionWrongBaseOrAlreadyExistingOutputNeverReplacesAnything() {
        val b=stock(tmp.resolve("files/UnityCache/Shared"));Files.createDirectories(b.parent);Files.write(b,byteArrayOf(2))
        val m=tmp.resolve("fixture");Files.write(m,byteArrayOf(3))
        val dest=tmp.resolve("new-bundle")
        assertThrows(IllegalArgumentException::class.java){HiroExactScene.adapt("510",b,m,dest)}
        assertThrows(IllegalArgumentException::class.java){HiroExactScene.adapt("511",b,m,dest)}
        assertTrue(Files.notExists(dest)); assertArrayEquals(byteArrayOf(2),Files.readAllBytes(b))
        Files.write(dest,byteArrayOf(7))
        assertThrows(IllegalArgumentException::class.java){HiroExactScene.adapt("511",b,m,dest)}
        assertArrayEquals(byteArrayOf(7),Files.readAllBytes(dest))
    }

    @Test fun fullOwnedFixtureRebuildsPinnedAndroidSceneWithEveryMobileObjectRetained() {
        val incoming=System.getenv("BYBUS_HIRO_VISUAL_FIXTURE");val original=System.getenv("BYBUS_HIRO_B511_STOCK")
        assumeTrue("requires owner-supplied original author and Android b511 data",!incoming.isNullOrBlank()&&!original.isNullOrBlank())
        val author=Paths.get(requireNotNull(incoming));val mobile=Paths.get(requireNotNull(original))
        assertEquals(HiroExactScene.AUTHOR,ModStore.digest(author));assertEquals(HiroExactScene.BASE,ModStore.digest(mobile))
        val b=stock(tmp.resolve("files/UnityCache/Shared"));Files.createDirectories(b.parent);Files.copy(mobile,b)
        val result=tmp.resolve("scene.bundle");HiroExactScene.adapt("511",b,author,result)
        assertEquals(193005945L,Files.size(result))
        assertEquals("d8d38b39371a0857e387c50bf10e25afe95e1ac52e69a6d45883ca5df6a41696",ModStore.digest(result))
        assertEquals(HiroExactScene.BASE,ModStore.digest(b))
        RandomAccessFile(b.toFile(),"r").use { old -> RandomAccessFile(result.toFile(),"r").use { next ->
            val stock=UnityArchive.Source(old);val converted=UnityArchive.Source(next)
            assertEquals(13,converted.table.platform);assertEquals(2698,converted.objects.size)
            assertTrue(converted.objects.keys.containsAll(stock.objects.keys));assertEquals(stock.cabName,converted.cabName)
            assertArrayEquals(stock.table.externalTable(),converted.table.externalTable())
            assertEquals(stock.table.scriptReferences(),converted.table.scriptReferences())
            assertEquals(mapOf(28 to 39,213 to 39),converted.table.objects.filter{it.pathId !in stock.objects}.groupingBy{it.classId}.eachCount())
        }}
    }
}
