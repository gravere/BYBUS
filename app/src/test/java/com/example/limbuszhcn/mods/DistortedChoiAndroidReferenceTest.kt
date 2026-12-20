package com.example.limbuszhcn.mods

import java.io.ByteArrayOutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Opt-in fixture; neither community archives nor game resources are shipped. */
class DistortedChoiAndroidReferenceTest {
    @get:Rule val temp=TemporaryFolder()
    private val h1="a5b62434547fce5c8aebac869eea693d"
    private val pcH2="21401ee4e146e20aea4cfc68627bee33"
    private val androidH2="31438c9f0fa62bc5dbff5d8ac2bacf18"
    private val pcArchive="68d0e7fa57febee1d353faba6358f4ad8bab8315125e5f99f643be0406a634b4"
    private val androidArchive="859578c0c0f019af209e4280a4b08e2b4e45ed6cc63db7a74cc97b432f5358f5"
    private val pcPayload="38425007aa303d37d10ec8a930892bb5c06e45ae4bbcd9dbfb1ad961ee37f211"
    private val androidPayload="f1fcb428613e1c545a5c993d646f6ba42ceca5663731d0806a79ce427693dd5b"
    private val androidOriginal="57b456a49f2d1172a15500afdec20f76b1355b4855bb1583c338751535ab9f83"

    private fun fixtures():List<Path> {
        val keys=listOf("BYBUS_CHOI_DESKTOP_ZIP","BYBUS_CHOI_ANDROID_ZIP","BYBUS_CHOI_B511_CACHE")
        val values=keys.map{System.getenv(it)?.takeIf(String::isNotBlank)}
        assumeTrue("真实 Choi 安卓包、桌面包及 b511 原资源未提供，未运行",values.any{it!=null})
        return keys.zip(values).map { (key,value) ->
            requireNotNull(value){"同时设置 $key；不能把缺失资源视为通过"}
            Paths.get(value).toAbsolutePath().normalize()
        }
    }
    private fun original(locale:String):ByteArray = ByteArrayOutputStream().apply {
        ZipOutputStream(this).use { zip ->
            zip.putNextEntry(ZipEntry("Localize/jp/JP_UI.json"))
            zip.write("""{"dataList":[{"id":"sentinel","content":"$locale"}]}""".toByteArray())
            zip.closeEntry()
        }
    }.toByteArray()

    /** Extract only the uniquely verified pair; never write installer scripts or run them. */
    private fun extractPair(zip:Path,h2:String,dir:Path):Pair<Path,Path> = ZipFile(zip.toFile()).use { z ->
        val byPath=z.entries().asSequence().filterNot(ZipEntry::isDirectory).toList()
            .associateBy { it.name.replace('\\','/').removePrefix("./") }
        val pair=InstallerBundles.find(byPath.keys.toList()).single()
        assertEquals(h2,pair.target)
        val ref=requireNotNull(pair.reference)
        fun save(name:String,to:Path) {
            val entry=byPath.getValue(name)
            require(entry.size in 1..(96L*1024*1024) && name.endsWith("/$h1/$h2/__data"))
            val total=z.getInputStream(entry).use { source ->
                Files.newOutputStream(to).use { output ->
                    val b=ByteArray(65536);var copied=0L
                    while(true) {
                        val n=source.read(b);if(n<0)break
                        copied+=n;require(copied<=entry.size)
                        output.write(b,0,n)
                    }
                    copied
                }
            }
            assertEquals(entry.size,total)
        }
        val stock=dir.resolve("reference.bundle")
        val patched=dir.resolve("changed.bundle")
        save(ref,stock);save(pair.path,patched)
        stock to patched
    }

    @Test fun desktopCannotBecomeAnIncompleteSkinButExplicitAndroidPortKeepsItsWholeGraph() {
        val (desktop,android,stockRoot)=fixtures()
        assertEquals(pcArchive, ModStore.digest(desktop))
        assertEquals(androidArchive, ModStore.digest(android))
        val workingRoot=temp.newFolder().toPath()
        val (remoteOld,remotePatch)=extractPair(desktop,pcH2,Files.createDirectory(workingRoot.resolve("desktop")))
        val (mobileOld,mobilePatch)=extractPair(android,androidH2,Files.createDirectory(workingRoot.resolve("android")))
        val stockPath=stockRoot.resolve("$h1/$androidH2/__data")
        assertEquals(pcPayload,ModStore.digest(remotePatch))
        assertEquals(androidPayload,ModStore.digest(mobilePatch))
        assertEquals(androidOriginal, ModStore.digest(mobileOld))
        assertEquals(androidOriginal, ModStore.digest(stockPath))
        val deps=mapOf(
            "79572d2c1fca18aecb786805a01310fc/e75a8014c29b2b41ceb8aa5c6c90f954/__data" to
                "7f06696a7a76e6314cccf7c6f1aff19604759b2efb3e811d3302896c05b18acc",
            "a1d6854c8735f72d1361b49be9648465_monoscripts/f90a5a0384939c069456474a324e0bdf/__data" to
                "9ed720c68436beb2562d2cf08b14387d4916b15af3bca73e47ff572258816254",
            "bb7922b2da6f79f99800cab305f9a032/2882ec4abd5ce57bd64ce6278dbcff50/__data" to
                "6c1a2f716571d82ad2ce7c5e64d1504afa53cee9c012d6ebf0018910a6789a57",
            "vfx__unitybuiltinassets/4a70aa9f4ad5c16e9671b10a15969c6f/__data" to
                "f5a885bf841da958dac35819992d00637015d6ce9dcfd5db124836c0f6102c68",
        )
        // Pin the exact dependencies whose PPointers were independently resolved.
        // This check is evidence for b511, not a certification of later builds.
        deps.forEach { (path,sha) -> assertEquals(sha,ModStore.digest(stockRoot.resolve(path))) }
        RandomAccessFile(remoteOld.toFile(),"r").use { f ->
            assertEquals(19,UnityArchive.Source(f).table.platform)
        }
        RandomAccessFile(remotePatch.toFile(),"r").use { fa ->
            RandomAccessFile(mobilePatch.toFile(),"r").use { fb ->
                RandomAccessFile(stockPath.toFile(),"r").use { fo ->
                    val a=UnityArchive.Source(fa);val b=UnityArchive.Source(fb);val old=UnityArchive.Source(fo)
                    assertEquals(19,a.table.platform);assertEquals(13,b.table.platform)
                    assertEquals(7734,b.objects.size);assertEquals(a.objects.keys,b.objects.keys)
                    assertArrayEquals(a.table.externalTable(),b.table.externalTable())
                    assertArrayEquals(old.table.externalTable(),b.table.externalTable())
                    assertEquals(a.table.classes,b.table.classes)
                    assertEquals("10615",PortableSkin.redirectedUnit(old,b))
                    var graph=0;var shaders=0;var textures=0
                    for (x in a.table.objects.sortedBy { it.start }) {
                        val y=b.objects.getValue(x.pathId)
                        assertEquals(x.classId,y.classId)
                        if(x.classId==28){textures++;continue}
                        if(x.classId==48){shaders++;assertArrayEquals(old.bytes(old.objects.getValue(x.pathId)),b.bytes(y));continue}
                        assertArrayEquals("serialized graph object ${x.pathId}",a.bytes(x),b.bytes(y))
                        graph++
                    }
                    assertEquals(7603,graph);assertEquals(13,shaders);assertEquals(118,textures)
                    for (id in listOf(-2298998001548097368L,5579563070971060093L)) {
                        val node=b.objects.getValue(id)
                        assertEquals(1,node.classId)
                        val bytes=b.bytes(node)
                        val field=requireNotNull(b.table.trees[node.type]).fields(bytes,true).getValue("m_Name")
                        val reader=UnityArchive.Reader(bytes,true)
                        reader.skip(field.first)
                        val size=reader.count(512)
                        assertTrue(field.first+4+size<=field.last+1)
                        assertEquals("Fx_Hit_Spacial",reader.take(size).toString(Charsets.UTF_8))
                    }
                }
            }
        }

        val lib=ModStore(workingRoot.resolve("library"))
        val sentinel=lib.import(original("before").inputStream(),"existing.zip").item
        val activation=ModActivation(lib,false)
        lib.changeSelection({lib.select(sentinel.id,true)}){activation.prepare(emptyMap(),"511")}
        val active=lib.root.resolve("active.json")
        val previous=Files.readAllBytes(active)
        val blocked=assertThrows(PortableSkin.Incomplete::class.java) {
            Files.newInputStream(desktop).use { lib.import(it,"DistortedChoi-PC.zip") }
        }
        assertTrue(blocked.message.orEmpty().contains("Fx_Hit_Spacial"))
        assertTrue(blocked.message.orEmpty().contains("完整安卓版"))
        assertEquals(listOf(sentinel.id),lib.list().map{it.id})
        assertArrayEquals(previous,Files.readAllBytes(active))

        val cache=workingRoot.resolve("probe/files/UnityCache/Shared")
        val stock=cache.resolve("$h1/$androidH2/__data")
        Files.createDirectories(stock.parent);Files.copy(stockPath,stock)
        val imported=Files.newInputStream(android).use{lib.import(it,"DistortedChoi-Android.zip")}.item
        assertEquals(setOf(ModStore.Kind.APPEARANCE),imported.kinds)
        assertFalse(imported.enabled)
        assertEquals(androidPayload,ModStore.digest(lib.assetPath(imported,imported.assets.single())))
        val prepared=activation.prepareCandidate(imported,mapOf("actual-b511-reference" to cache),"511")
        val folder=lib.root.resolve("generations").resolve(requireNotNull(prepared.generation))
        val entries=ModStore.readObject(folder.resolve("generation.json")).getJSONArray("resources")
        assertEquals(1,entries.length())
        val resource=entries.getJSONObject(0)
        assertEquals("10615",resource.getString("appearanceUnit"))
        assertTrue(resource.getBoolean("sceneRestart"))
        val copy=folder.resolve(resource.getString("file"))
        assertEquals(59505900L,Files.size(copy))
        assertEquals(androidPayload,ModStore.digest(copy))
        assertArrayEquals(previous,Files.readAllBytes(active)) // preflight did not replace the running selection
        assertEquals(listOf(sentinel.id),lib.list().filter{it.enabled}.map{it.id})
        assertEquals(pcArchive,ModStore.digest(desktop))
        assertEquals(androidArchive,ModStore.digest(android))
        assertEquals(androidOriginal,ModStore.digest(stockPath))
    }
}
