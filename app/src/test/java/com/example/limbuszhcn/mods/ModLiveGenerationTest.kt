package com.example.limbuszhcn.mods

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path

class ModLiveGenerationTest {
    @get:org.junit.Rule val files = org.junit.rules.TemporaryFolder()
    private val raw = """{"dataList":[{"id":"TipA","content":"Original"}]}"""
    private fun generation(root:Path,id:String,text:String):Path {
        val dir=root.resolve("generations").resolve(id)
        Files.createDirectories(dir)
        val file=dir.resolve("text-0.json")
        Files.write(file,raw.replace("Original",text).toByteArray())
        ModStore.writeJson(dir.resolve("generation.json"),JSONObject().put("schema",1)
            .put("resources",JSONArray()).put("texts",JSONArray().put(JSONObject()
                .put("target","jp/JP_Tips.json").put("file","text-0.json").put("sha256",ModStore.digest(file)))))
        return file
    }
    private fun publish(root:Path,id:String?) = ModStore.writeJson(root.resolve("active.json"),
        JSONObject().put("schema",1).put("enabled",id!=null).apply { id?.let{put("generation",it)} })

    @Test fun readerSwitchesOnAndOffWithoutDroppingInFlightGeneration() {
        val root=files.newFolder().toPath(); val one="a".repeat(64); val two="b".repeat(64)
        generation(root,one,"Mod A"); generation(root,two,"Mod B")
        val watcher=ModLiveGeneration(root)
        assertNull(watcher.refresh().runtime)
        publish(root,one); val active=watcher.refresh(); assertTrue(active.accepted)
        assertTrue(active.runtime!!.translate("Localize/jp/JP_Tips.json",raw)!!.contains("Mod A"))
        publish(root,two)
        assertTrue(watcher.refresh().runtime!!.translate("Localize/jp/JP_Tips.json",raw)!!.contains("Mod B"))
        publish(root,null)
        assertNull(watcher.refresh().runtime)
        assertTrue(active.runtime.translate("Localize/jp/JP_Tips.json",raw)!!.contains("Mod A"))
    }

    @Test fun invalidGenerationDoesNotLeakAnyReplacementAndNextSelectionRecovers() {
        val root=files.newFolder().toPath(); val one="a".repeat(64); val two="b".repeat(64)
        generation(root,one,"Mod"); val tampered=generation(root,two,"Bad")
        Files.write(tampered,"invalid".toByteArray())
        val watcher=ModLiveGeneration(root);publish(root,one);assertTrue(watcher.refresh().accepted)
        publish(root,two); assertFalse(watcher.refresh().accepted);assertNull(watcher.selection.runtime)
        publish(root,one);assertNotNull(watcher.refresh().runtime)
    }

    @Test fun staleSwitchIsNeverPublishedIfChangedDuringValidation() {
        val root=files.newFolder().toPath(); val one="a".repeat(64)
        generation(root,one,"Mod")
        val watcher=ModLiveGeneration(root) { dir ->
            publish(root,null)
            ModRuntime.openGeneration(dir)
        }
        publish(root,one)
        assertEquals("off",watcher.refresh().key)
        assertNull(watcher.selection.runtime)
    }
    @Test fun staleDrawCannotAcknowledgeAnotherGenerationOrAReactivatedOne() {
        val root = files.newFolder().toPath()
        val key = "a".repeat(64)
        generation(root, key, "Mod A")
        val watcher = ModLiveGeneration(root)
        val receipt = ModPortraitReceipt()
        publish(root, key)
        val first = watcher.refresh().portraitReceiptToken
        receipt.record("$first|detail-applied", first)
        assertEquals("detail-applied", receipt.statusFor(first))

        publish(root, null)
        val off = watcher.refresh().portraitReceiptToken
        receipt.record("$first|detail-applied", off)
        assertEquals("", receipt.statusFor(off))
        receipt.record("$off|detail-restored", off)
        assertEquals("detail-restored", receipt.statusFor(off))

        publish(root, key)
        val again = watcher.refresh().portraitReceiptToken
        assertNotEquals(first, again)
        receipt.record("$first|detail-applied", again)
        receipt.record("detail-applied", again)
        assertEquals("", receipt.statusFor(again))
        receipt.record("$again|detail-waiting", again)
        assertEquals("detail-waiting", receipt.statusFor(again))
    }
    @Test fun missedOffOnPublicationStillInvalidatesRenderAndOverlayReceipts() {
        val root = files.newFolder().toPath()
        val store = ModStore(root)
        val zip=java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(zip).use {
            it.putNextEntry(java.util.zip.ZipEntry("Localize/jp/JP_Tips.json"))
            it.write(raw.replace("Original","Mod").toByteArray())
            it.closeEntry()
        }
        val item = store.import(zip.toByteArray().inputStream(),"mod.zip").item
        store.select(item.id,true)
        val activation = ModActivation(store)
        val generation = activation.prepare(emptyMap(),"1").generation
        val watcher = ModLiveGeneration(root)
        val first = watcher.refresh()
        val firstPointer = ModLivePointer.read(root)
        assertEquals(32,firstPointer.revision.length)
        activation.prepare(emptyMap(),"1")
        assertEquals(firstPointer,ModLivePointer.read(root))
        val receipt = JSONObject().put("schema",2).put("key",first.key).put("revision",firstPointer.revision)
            .put("pid",42).put("elapsed",1000)
        assertTrue(isCurrentModReceipt(receipt,firstPointer,1001,42))

        store.select(item.id,false)
        activation.prepare(emptyMap(),"1")
        store.select(item.id,true)
        assertEquals(generation,activation.prepare(emptyMap(),"1").generation)
        val current = ModLivePointer.read(root)
        assertEquals(firstPointer.key,current.key)
        assertNotEquals(firstPointer.revision,current.revision)
        assertFalse(isCurrentModReceipt(receipt,current,1001,42))
        val refreshed = watcher.refresh()
        assertSame(first.runtime,refreshed.runtime)
        assertNotEquals(first.portraitReceiptToken,refreshed.portraitReceiptToken)
    }

    @Test fun proofValidatedAcrossInterruptedRepublishIsDiscarded() {
        val root=files.newFolder().toPath()
        val id="a".repeat(64)
        generation(root,id,"replacement")
        fun stamp(id: String?) {
            val p=JSONObject().put("schema",1).put("enabled",id!=null)
            if(id!=null)p.put("generation",id)
            ModStore.writeJson(root.resolve("active.json"),ModLivePointer.stamp(p))
        }
        stamp(id)
        var loads=0
        val watcher=ModLiveGeneration(root) { dir ->
            if(loads++==0) {
                stamp(null)
                stamp(id)
            }
            ModRuntime.openGeneration(dir)
        }
        assertNull(watcher.refresh().runtime)
        assertNotNull(watcher.refresh().runtime)
        assertEquals(2,loads)
    }

    @Test fun samePortraitNameDoesNotReuseAnotherStockAssetVerification() {
        val root=files.newFolder().toPath()
        val valid=Files.write(root.resolve("stock-valid"),byteArrayOf(1,2,3))
        val invalid=Files.write(root.resolve("stock-modified"),byteArrayOf(3,2,1))
        val replacement=Files.write(root.resolve("portrait.png"),byteArrayOf(5))
        val expected=ModStore.digest(valid)
        fun row(w:Int,stock:Path)=JSONObject().put("name","10807_gacksung").put("width",w).put("height",64)
            .put("source",stock.toString()).put("sourceSize",Files.size(stock))
            .put("sourceModified",Files.getLastModifiedTime(stock).toMillis()).put("sourceHash",expected)
            .put("file",replacement.fileName.toString()).put("sha256",ModStore.digest(replacement))
        ModStore.writeJson(root.resolve("generation.json"),JSONObject().put("schema",1)
            .put("resources",JSONArray()).put("texts",JSONArray())
            .put("portraits",JSONArray().put(row(64,valid)).put(row(96,invalid))))
        with(ModRuntime.openGeneration(root)){
            assertNotNull(portrait("10807_gacksung",64,64))
            assertNull(portrait("10807_gacksung",96,64))
        }
        with(ModRuntime.openGeneration(root)){
            assertNull(portrait("10807_gacksung",96,64))
            assertNotNull(portrait("10807_gacksung",64,64))
        }
    }
}
