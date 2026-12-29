package com.example.limbuszhcn.mods

import java.nio.file.Files
import java.nio.file.Path
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ParticleSpriteBundleTest {
    @get:Rule val tmp=TemporaryFolder()
    private val base="Assets/Prefab/Effect/PC/2_Rodion/Thumb_Up/"
    private val stem="FX_PC_2_Rodion_Thumb_Up_"
    private fun fixture(name:String,edge:Int,seed:Int=89):Path {
        val pixels=ByteArray(edge*edge*4){if(it%4==3)255.toByte() else seed.toByte()}
        return Files.write(tmp.root.toPath().resolve(name), ModPortraitImage.png(pixels,0,edge,edge))
    }
    private fun owner(root:String,icon:String)=JSONObject()
        .put("path_suffix",root+"/Pivot/Main")
        .put("uv_sprite",JSONObject().put("file",icon).put("pixels_to_units",100).put("pivot",JSONArray(listOf(.5,.5))))
    private fun requests(img:Path,group:JSONObject,unit:String="10916")=
        ParticleSpriteBundle.requests(unit,JSONObject().put("shared_bundle_patches",JSONArray().put(group))){
            if(it==img.fileName.toString())img to ModStore.digest(img) else null
        }

    @Test fun officialStatusSheetsAreNeverMappedAsSceneBundles() {
        // A rendered icon may outlive a selection, so its original backing
        // file must remain available when the hot override is withdrawn.
        val root=tmp.newFolder().toPath().resolve("files/UnityCache/Shared")
        val path="Assets/Resources_moved/Buf/FutureEyeOnRodion.png"
        val name="290e162f309dbff916f93be891dd02c2"
        val dir=Files.createDirectories(root.resolve(name).resolve("0".repeat(32)))
        Files.write(dir.resolve("__data"),byteArrayOf(1))
        val file=fixture("eye.png",128)
        val icon=ParticleSpriteBundle.Icon(file,ModStore.digest(file),null,null,null)
        val req=ParticleSpriteBundle.Request("10916",path,"test/icon",listOf(icon))
        assertTrue(ParticleSpriteBundle.locate(listOf(req),listOf(root)).isEmpty())
    }

    @Test fun scopedRequestsRequireDeclaredRootAndOwnAsset() {
        val img=fixture("sheet.png",128)
        val node=owner("Flame",img.fileName.toString())
        val group=JSONObject().put("scope_prefabs",JSONArray().put(base+"Flame.prefab"))
            .put("node_overrides",JSONArray().put(node).put(owner("Flame_2","sheet.png"))
                .put(owner("Flame","../sheet.png")).put(owner("Flame","other.png")))
        assertEquals("Flame/Pivot/Main",requests(img,group).single().suffix)
        node.getJSONObject("uv_sprite").put("pivot",JSONArray(listOf(-.1,1.1)))
        assertTrue(requests(img,group).isEmpty())
    }

    @Test fun partialSpriteListNeverChangesSlotNumbers() {
        val img=fixture("only.png",128)
        val node=JSONObject().put("path_suffix","Root/Fire").put("uv_sprites",JSONArray()
            .put(JSONObject().put("file","missing.png")).put(JSONObject().put("file","only.png")))
        val group=JSONObject().put("scope_prefabs",JSONArray().put(base+"Root.prefab"))
            .put("node_overrides",JSONArray().put(node))
        assertTrue(requests(img,group).isEmpty())
    }

    @Test fun onlyOneCoherentIconCanSupplyBothStates() {
        val img=fixture("art.png",128)
        val group=JSONObject().put("scope_prefabs",JSONArray((1..3).map{base+stem+"EyeDamage$it.prefab"}))
            .put("node_overrides",JSONArray((1..3).map{owner(stem+"EyeDamage$it","art.png")}))
        val set=requests(img,group)
        assertEquals(3,set.size)
        assertTrue(EffectStatusIcons.select(set.take(2)).isEmpty())
        assertTrue(EffectStatusIcons.select(requests(img,group,"10615")).isEmpty())
        assertTrue(EffectStatusIcons.select(set+set.first()).isEmpty())
        val keys=EffectStatusIcons.select(set)
        assertEquals(setOf("FutureEyeOnRodion","FutureEyeOffRodion"),keys.keys)
        val on=EffectStatusIcons.pixels("FutureEyeOnRodion",img)
        val off=EffectStatusIcons.pixels("FutureEyeOffRodion",img)
        assertArrayEquals(SkinPixels.rgba(img,false),on)
        assertTrue((on[0].toInt() and 255)>(off[0].toInt() and 255))
        assertEquals(on[3],off[3])
        assertFalse(EffectStatusIcons.recognizes("FutureEyeOn"))
        assertThrows(IllegalArgumentException::class.java){EffectStatusIcons.pixels("FutureEyeOff",img)}
    }

    @Test fun generatedImageIsTransparentOutsideTheAuthoredMark() {
        val image=ByteArray(256*256*4)
        image[0]=0xff.toByte();image[2]=77;image[3]=0xff.toByte()
        val src=Files.write(tmp.newFile().toPath(),ModPortraitImage.png(image,0,256,256))
        val actual=EffectStatusIcons.pixels("TeachersPreyRodion",src)
        assertEquals(128*128*4,actual.size)
        assertArrayEquals(byteArrayOf(-1,0,77,64),actual.copyOfRange(0,4))
        assertTrue(actual.drop(4).all{it==0.toByte()})
    }

    @Test fun exactPixelsRemainAvailableWhenNoPreparedSlotIsPresent() {
        val png=fixture("skin-0.png",1057)
        val rows=JSONArray().put(JSONObject().put("kind","FRAME").put("target","10916/skill1_1.png").put("file","skin-0.png"))
        val runtime=SkinRuntime(tmp.root.toPath(),rows)
        assertNull(runtime.request("skin-pixels","../skin-0.png"))
        assertNull(runtime.request("skin-pixels","file://$png"))
        assertNull(runtime.request("skin-pixels","skin-1.png"))
        assertEquals("$png|1057|1057",runtime.request("skin-pixels","skin-0.png"))
        val raw=requireNotNull(runtime.request("skin-raw","skin-0.png")).split('|')
        assertArrayEquals(SkinPixels.rgba(png,false),Files.readAllBytes(Path.of(raw.first())))
    }

    @Test fun genuineBundleKeepsUnrelatedNodesAndSwitchesOffWithoutTouchingOriginals() {
        val pack=System.getenv("BYBUS_SHEET_PACK")?.let(Path::of)
        val source=System.getenv("BYBUS_SHEET_BASE")?.let(Path::of)
        assumeTrue(pack!=null&&source!=null&&Files.isRegularFile(pack)&&Files.isRegularFile(source))
        val original=requireNotNull(source)
        val dir=tmp.newFolder().toPath()
        val root=dir.resolve("files/UnityCache/Shared")
        val file=root.resolve(original.parent.parent.fileName).resolve(original.parent.fileName).resolve("__data")
        Files.createDirectories(file.parent);Files.copy(original,file)
        val before=ModStore.digest(file)
        val hud=System.getenv("BYBUS_HUD_BASE")?.let(Path::of)?.let { src ->
            val target=root.resolve(src.parent.parent.fileName).resolve(src.parent.fileName).resolve("__data")
            Files.createDirectories(target.parent)
            Files.copy(src,target)
        }
        val hudBefore=hud?.let { ModStore.digest(it) }
        val store=ModStore(dir.resolve("mods"))
        val archive=requireNotNull(pack)
        val item=Files.newInputStream(archive).use {store.import(it,archive.fileName.toString()).item}
        store.select(item.id,true)
        val activation=ModActivation(store)
        val prepared=activation.prepare(mapOf("cache" to root),"514")
        val runtime=requireNotNull(ModRuntime.open(store.root))
        assertEquals(1,runtime.sheetCount)
        assertEquals(4,runtime.sheetNodes)
        assertEquals(4,runtime.requestedSheetNodes)
        assertEquals(0,runtime.appearanceCount)
        val selection=ModLiveGeneration.Selection(prepared.generation!!,runtime,true)
        val routes=ModReadRoutes(selection,false)
        fun path(x:Path)=x.toString().replace('\\','/')
        val output=requireNotNull(routes.cached(path(file)))
        assertNotEquals(before,ModStore.digest(Path.of(output)))
        assertEquals(output,routes.bundle(file.toUri().toASCIIString()))
        assertEquals(1,runtime.sheetReads)
        if(hud!=null) {
            assertNull(routes.cached(path(hud)))
            assertNull(routes.appearance(path(hud)))
            assertNull(routes.bundle(hud.toUri().toASCIIString()))
            assertEquals(3,runtime.portraitTargetShapes().split(';').count { it.startsWith("@") })
            assertEquals(0,runtime.requestedAppearanceCount)
            assertEquals(hudBefore,ModStore.digest(hud))
        }
        assertNull(routes.appearance(path(dir.resolve("other").resolve(file.fileName))))
        routes.publish(ModLiveGeneration.Selection("off",null,true))
        assertNull(routes.cached(path(file)))
        assertNull(routes.bundle(file.toUri().toASCIIString()))
        if(hud!=null)assertNull(routes.cached(path(hud)))
        routes.publish(selection)
        assertEquals(output,routes.cached(path(file)))
        assertEquals(before,ModStore.digest(file))
        Files.write(file,byteArrayOf(1,2,3))
        assertNull(routes.cached(path(file)))
    }
}
