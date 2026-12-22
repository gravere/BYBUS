package com.example.limbuszhcn.mods

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AudioBankActivationLayoutTest {
    @get:Rule val temp=TemporaryFolder()
    private val target="Voice_Test.assets.bank"

    private fun ints(vararg ints:Int)=ByteBuffer.allocate(ints.size*4).order(ByteOrder.LITTLE_ENDIAN).apply {
        ints.forEach { putInt(it) }
    }.array()
    private fun mark(s:String)=s.toByteArray(Charsets.US_ASCII)
    private fun chunk(id:String,body:ByteArray)=mark(id)+ints(body.size)+body+ByteArray(body.size and 1)
    private fun bank(names:List<String>,codec:Int=16,prefix:Int=20,gap:Int=0,value:Byte=0):ByteArray {
        val stringTable=ByteArrayOutputStream()
        stringTable.write(ByteArray(gap))
        val offsets=names.map { name ->
            val position=names.size*4+stringTable.size()
            stringTable.write(mark(name));stringTable.write(0);position
        }.toIntArray()
        val table=ints(*offsets)+stringTable.toByteArray()
        val headerLength=names.size*8
        val stream=mark("FSB5")+ints(1,names.size,headerLength,table.size,16,codec)+
            ByteArray(32+headerLength)+table+ByteArray(16){value}
        val body=mark("FEV ")+chunk("FMT ",ints(142,140))+chunk("LIST",mark("PROJ"))+
            chunk("SND ",ByteArray(prefix)+stream)
        return mark("RIFF")+ints(body.size)+body
    }

    private fun packageBytes(vararg entries:Pair<String,ByteArray>)=ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { z ->
            for ((name,data) in entries) {
                z.putNextEntry(ZipEntry(name));z.write(data);z.closeEntry()
            }
        }
    }.toByteArray()
    private fun text(label:String)="""{"dataList":[{"id":"001","content":"$label"}]}"""
    private fun packageWithBank(store:ModStore,bank:ByteArray)=store.import(packageBytes(
        target to bank,"Localize/jp/JP_guard.json" to text("inside_pack").toByteArray()).inputStream(),"bank-plus-text.zip").item

    @Test fun equalOrderedNamesSurviveDifferentKnownPaddingAndChangedPayload() {
        val stock=Files.write(temp.newFile().toPath(),bank(listOf("one","two")))
        val mod=Files.write(temp.newFile().toPath(),bank(listOf("one","two"),prefix=12,gap=7,value=1))
        assertEquals(AudioBankQualifier.Status.STRUCTURAL_MATCH_ONLY,AudioBankQualifier.qualify(stock,mod))
        assertEquals(2L,AudioBankQualifier.inspect(stock).profile?.streams?.single()?.sampleCount)
    }

    @Test fun missingReorderedAndDifferentlyEncodedSamplesCannotBindByFilename() {
        val one=bank(listOf("one","two"))
        val stock=Files.write(temp.newFile().toPath(),one)
        for (invalid in listOf(bank(listOf("one")),bank(listOf("two","one")),bank(listOf("one","two"),codec=15))) {
            val path=Files.write(temp.newFile().toPath(),invalid)
            assertEquals(AudioBankQualifier.Status.STOCK_MISMATCH,AudioBankQualifier.qualify(stock,path))
        }
    }

    @Test fun mismatchLeavesExistingGenerationAndSkipsWholePackageOnColdLaunch() {
        val game=temp.newFolder().toPath().resolve("Assets")
        Files.createDirectories(game)
        val original=bank(listOf("one","two"))
        val source=Files.write(game.resolve(target),original)
        val store=ModStore(temp.newFolder().toPath())
        val prior=store.import(packageBytes("Localize/jp/JP_guard.json" to text("prior").toByteArray()).inputStream(),"prior.zip").item
        val a=ModActivation(store,false)
        val roots=mapOf("game" to game)
        store.select(prior.id,true);a.prepare(roots,"511")
        val active=store.root.resolve("active.json")
        val before=Files.readAllBytes(active)
        val p=packageWithBank(store,bank(listOf("two","one"),prefix=12))
        assertEquals(setOf(ModStore.Kind.BANK,ModStore.Kind.TEXT),p.kinds)
        val reject=assertThrows(ModActivation.Blocked::class.java) { a.prepareCandidate(p,roots,"511") }
        assertEquals(ModActivation.Category.INCOMPATIBLE_DATA,reject.category)
        assertEquals(setOf(p.id),reject.unavailable)
        assertArrayEquals(before,Files.readAllBytes(active))
        assertArrayEquals(original,Files.readAllBytes(source))
        store.select(p.id,true)
        assertTrue(a.prepareForLaunch(roots,"511"))
        assertEquals(1,a.launchOmitted())
        val runtime=requireNotNull(ModRuntime.open(store.root))
        assertNull(runtime.resolve(source.toString().replace(java.io.File.separatorChar,'/'),"bank"))
        assertTrue(runtime.translate("JP_guard",text("default"))!!.contains("prior"))
        assertTrue(store.list().all { it.enabled })
    }

    @Test fun activationPreservesBothBankAndTranslationWhenTheLayoutMatches() {
        val game=Files.createDirectories(temp.newFolder().toPath().resolve("Assets"))
        val stock=bank(listOf("one","two"),prefix=2)
        val donor=bank(listOf("one","two"),prefix=30,value=9)
        val source=Files.write(game.resolve(target),stock)
        val store=ModStore(temp.newFolder().toPath())
        val a=ModActivation(store,false)
        val p=packageWithBank(store,donor)
        store.select(p.id,true)
        val result=a.prepare(mapOf("game" to game),"511")
        val manifest=store.root.resolve("generations").resolve(requireNotNull(result.generation)).resolve("generation.json")
        assertEquals(3,ModStore.readObject(manifest).getInt("bankCompiler"))
        assertEquals(result.generation, a.prepare(mapOf("game" to game), "511").generation)
        val runtime=requireNotNull(ModRuntime.open(store.root))
        val resolved=requireNotNull(runtime.resolve(source.toString().replace(java.io.File.separatorChar,'/'),"bank"))
        assertArrayEquals(donor,Files.readAllBytes(Path.of(resolved)))
        assertArrayEquals(stock,Files.readAllBytes(source))
        assertTrue(runtime.translate("JP_guard",text("default"))!!.contains("inside_pack"))
    }
}
