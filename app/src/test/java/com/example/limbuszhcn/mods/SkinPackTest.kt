package com.example.limbuszhcn.mods

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class SkinPackTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun skin(dir:String="images"):ByteArray {
        val png=ModPortraitImage.png(ByteArray(32*32*4) { (it/128).toByte() },0,32,32)
        val buf=ByteArrayOutputStream()
        ZipOutputStream(buf).use { zip ->
            fun part(name:String,data:ByteArray) { zip.putNextEntry(ZipEntry(name));zip.write(data);zip.closeEntry() }
            part("pack.json","""{"schema_version":2,"skins":["one"]}""".toByteArray())
            part("skins/one/manifest.json","""{"schema_version":2,"target":{"kind":"personality","personality_id":10110},"visual":{"illust_dir":"$dir","sd_frames_dir":"sd"},"locale":{"exclusive_dir":"texts","shared_optional_dir":"optional"}}""".toByteArray())
            part("skins/one/images/10110_normal.png",png)
            part("skins/one/images/10111_normal.png",png)
            part("skins/one/sd/idle.png",png)
            part("skins/one/texts/personalityList/example.json","""{"10110":{"id":"10110","name":"new"},"10111":{"id":"10111","name":"wrong"}}""".toByteArray())
            part("skins/one/optional/bufList/example.json","""{"Buff":{"id":"Buff","name":"optional"}}""".toByteArray())
            part("skins/one/private_server/main.dll",byteArrayOf(1))
        }
        return buf.toByteArray()
    }
    @Test fun oldRangeSpriteImportIsRepairedOnlyByAnExactSuperset() {
        val store=ModStore(tmp.newFolder().toPath())
        val png=ModPortraitImage.png(ByteArray(16*16*4){it.toByte()},0,16,16)
        fun load(extra:List<String>,variant:String="original"): ModStore.Package {
            val archive=ByteArrayOutputStream()
            ZipOutputStream(archive).use { zip ->
                fun add(file:String,data:ByteArray) {
                    zip.putNextEntry(ZipEntry(file));zip.write(data);zip.closeEntry()
                }
                add("pack.json","""{"schema_version":2,"skins":["demo"]}""".toByteArray())
                add("skins/demo/manifest.json","""{"schema_version":2,
                    "target":{"kind":"personality","personality_id":10110},
                    "visual":{"sd_frames_dir":"poses","frame_params":{"idle":{},
                        "skill1_2~5":{},"skill2_10~11":{}}}}""".toByteArray())
                add("skins/demo/poses/idle.png",if(variant=="original")png else
                    ModPortraitImage.png(ByteArray(16*16*4){(it+1).toByte()},0,16,16))
                for(key in extra)add("skins/demo/poses/$key.png",png)
            }
            return store.importLibrary(archive.toByteArray().inputStream(),"sample.zip").items.single().item
        }
        val needed=listOf("skill1_2~5","skill2_10~11")
        val old=load(emptyList())
        val partial=load(needed.take(1))
        val changed=load(needed,"other")
        val full=load(needed)
        assertEquals(needed.map{"10110/$it.png"}.toSet(),store.missingRanges(old))
        assertTrue(store.missingRanges(full).isEmpty())
        assertFalse(store.completes(partial,old))
        assertFalse(store.completes(changed,old))
        assertTrue(store.completes(full,old))
        store.select(old.id,true)
        val previous=store.list()
        assertThrows(IllegalArgumentException::class.java) {
            store.changeSelection({store.select(full.id,true)}) { throw IllegalArgumentException("unavailable") }
        }
        assertEquals(previous,store.list())
        store.select(full.id,true)
        val items=store.list()
        assertEquals(full.id,items.single { it.enabled }.id)
        assertEquals(previous.indexOfFirst { it.id==old.id },items.indexOfFirst { it.id==full.id })
        assertTrue(items.any { it.id==old.id && !it.enabled })
    }

    @Test fun staticArtworkIsNotReportedAsAnAwakenedReplacement() {
        val store=ModStore(tmp.newFolder().toPath())
        val p=store.import(skin().inputStream(),"test.zip").item
        assertTrue(p.portraitHint!!.contains("一破"))
        val other=p.assets.first { it.kind==ModStore.Kind.PORTRAIT }.copy(target="10110_gacksung")
        assertNull(p.copy(assets=p.assets+other).portraitHint)
        assertTrue(p.copy(assets=listOf(other)).portraitHint!!.contains("三破"))
        assertNull(p.copy(assets=p.assets.filterNot { it.kind==ModStore.Kind.PORTRAIT }).portraitHint)
    }

    @Test fun desktopAddonIsNotPresentedAsAnActiveMod() {
        val store=ModStore(tmp.newFolder().toPath())
        val data=ByteArrayOutputStream()
        ZipOutputStream(data).use { zip ->
            for(name in listOf("addon_info.json","scr.py","__pycache__/scr.pyc")) {
                zip.putNextEntry(ZipEntry("rule/$name"))
                zip.write("{}".toByteArray())
                zip.closeEntry()
            }
        }
        val failure=runCatching {store.import(data.toByteArray().inputStream(),"rules.zip")}.exceptionOrNull()
        assertTrue(failure?.message.orEmpty().contains("Python"))
        assertTrue(store.list().isEmpty())
    }

    @Test fun eachAttachmentUsesItsOwnAtlasPage() {
        val skeleton=JSONObject("""{"bones":[{"name":"root"}],"animations":{"idle":{}},
            "slots":[{"name":"a","bone":"root","attachment":"left"},{"name":"b","bone":"root","attachment":"right"}],
            "skins":[{"attachments":{"a":{"left":{"width":2,"height":2}},"b":{"right":{"width":2,"height":2}}}}]}""")
        val atlas="body.png\nsize:64,64\nleft\nbounds:1,2,4,4\n\nbody_2.png\nsize:64,64\nright\nbounds:3,5,8,8"
        val pose=SpinePose(skeleton,atlas)
        assertEquals(listOf("body.png","body_2.png"),pose.draws.map { it.page })
        assertEquals(3f,pose.draws.last().uv[0],0f)
        assertTrue(runCatching { SpinePose(skeleton,atlas.replace("body_2.png","../other.png")) }.isFailure)
        assertTrue(runCatching { SpinePose(skeleton,atlas.replace("right","left")) }.isFailure)
    }

    @Test fun alternatingFormsAndLayeredBodiesHaveDistinctIdleTargets() {
        val forms=JSONObject("""{"skins":[{"name":"1","attachments":{"a":{}}},{"name":"2","attachments":{"b":{}}}]}""")
        val frames=listOf("idle.png","idle_b.png")
        val targets=SkinIdle.layers("unit",null,frames,JSONObject(),forms)
        assertEquals(listOf("1","2"),targets.map { it.skin })
        assertEquals(frames,targets.map { it.frame })
        assertTrue(SkinIdle.layers("unit","illust",frames,JSONObject(),forms).isEmpty())
        assertTrue(SkinIdle.layers("unit",null,frames,JSONObject(),JSONObject()).isEmpty())
        val parts=listOf("idle_f1_l1_p2.png","idle_f1_l2_b.png")
        val style=JSONObject("""{"frame":{"idle_f1_l2_b":{}}}""")
        val body=SkinIdle.layers("sample_idle","sd",parts,style,JSONObject()).single()
        assertEquals("idle_f1_l2_b.png",body.frame)
        assertEquals("sample_idle.png",body.bodyPage)
        assertTrue(SkinIdle.layers("sample_idle","sd",parts,JSONObject(),JSONObject()).isEmpty())
        assertTrue(SkinIdle.layers("sample_idle","sd",parts+"idle_f1_l3_b.png",style,JSONObject()).isEmpty())
    }

    @Test fun pairedIdleFormsRequireTwoDistinctReciprocalMatches() {
        val wide=1171f/1229;val tall=526f/1540
        assertTrue(SkinIdle.reversedForms(wide,tall,tall,wide))
        assertFalse(SkinIdle.reversedForms(wide,tall,wide,tall))
        assertFalse(SkinIdle.reversedForms(wide,wide,wide,wide))
        assertFalse(SkinIdle.reversedForms(wide,tall,tall,0f))
    }

    @Test fun onlyBindsOneIdleLayerAndKeepsFrameOnFailure() {
        assertEquals("test_idle" to "idle.png",SkinIdle.target(listOf("test_idle"),null,listOf("hit.png","idle.png")))
        assertEquals("base" to "Default.png",SkinIdle.target(listOf("base"),JSONObject().put("base","sd"),listOf("Default.png")))
        assertNull(SkinIdle.target(listOf("old_idle","new_idle"),null,listOf("idle.png")))
        assertNull(SkinIdle.target(listOf("base_idle"),JSONObject().put("base_idle","illust"),listOf("idle.png")))
        assertNull(SkinIdle.target(listOf("test_idle"),null,listOf("hit.png")))
        val dir=tmp.newFolder().toPath()
        val row=JSONObject().put("kind","FRAME").put("target","10110/idle.png").put("file","frame.png")
        val list=org.json.JSONArray().put(row)
        assertEquals(4,SkinRuntime(dir,list).request("skin-frame","10110/idle")!!.split('|').size)
        val sheet=dir.resolve("idle-0.png")
        Files.write(sheet,ModPortraitImage.png(ByteArray(32*32*4),0,32,32))
        row.put("sheet","idle-0.png").put("cycle",2800).put("sheetSha",ModStore.digest(sheet))
        SkinIdle.verify(dir,row)
        val wire=SkinRuntime(dir,list).request("skin-frame","10110/idle")!!.split('|')
        assertEquals(listOf(sheet.toString(),"2800"),wire.drop(4))
        row.put("target","10110/hit.png")
        assertThrows(IllegalArgumentException::class.java){SkinIdle.verify(dir,row)}
        row.put("target","10110/idle.png").put("sheet","../idle-0.png")
        assertThrows(IllegalArgumentException::class.java){SkinIdle.verify(dir,row)}
    }

    @Test fun wardrobeIndexKeepsAllCardsAndAliasesBeyondTheOldBatchLimit() {
        val store=ModStore(tmp.newFolder().toPath())
        val png=ModPortraitImage.png(ByteArray(32*32*4){1},0,32,32)
        val ids=(10101..10114)
        val variants=listOf("","_info","_profile","_profile_support_personality")
        for(id in ids) {
            val buffer=ByteArrayOutputStream()
            ZipOutputStream(buffer).use { zip ->
                fun part(name:String,data:ByteArray) { zip.putNextEntry(ZipEntry(name));zip.write(data);zip.closeEntry() }
                part("pack.json","""{"schema_version":2,"skins":["one"]}""".toByteArray())
                part("skins/one/manifest.json","""{"schema_version":2,"target":{"kind":"personality","personality_id":$id},"visual":{"illust_dir":"images"}}""".toByteArray())
                for(v in variants)part("skins/one/images/${id}_normal$v.png",png)
            }
            val item=store.import(buffer.toByteArray().inputStream(),"$id.zip").item
            store.select(item.id,true)
        }
        val activation=ModActivation(store)
        val prepared=activation.prepare(emptyMap(),"509")
        assertEquals(14,prepared.packages)
        assertEquals(70,prepared.files) // four portraits plus each skin’s style
        val runtime=ModRuntime.open(store.root)!!
        val targets=runtime.portraitTargetShapes()
        assertEquals(112,targets.split(";").size)
        assertTrue(targets.length in 1025..65536)
        for(id in ids)for(v in variants)for(stage in listOf("normal","gacksung")) {
            val name="${id}_$stage$v"
            assertTrue(targets.contains("$name:32x32"))
            assertNotNull(runtime.portrait(name,32,32))
        }
        assertEquals(prepared.generation,activation.prepare(emptyMap(),"509").generation)
    }

    @Test fun onlyDeclaredResourcesAndBoundIds() {
        val store=ModStore(tmp.newFolder().toPath())
        val p=store.import(skin().inputStream(),"sample.zip").item
        assertEquals(5,p.assets.size)
        val activation=ModActivation(store)
        store.select(p.id,true)
        val first=activation.prepare(emptyMap(),"509").generation
        val r=ModRuntime.open(store.root)!!
        val file=r.portrait("10110_normal",32,32,true)!!
        assertArrayEquals(ByteArray(32*32*4) { (it/128).toByte() }, File(file).readBytes())
        assertNull(r.portrait("10111_normal",32,32,true))
        assertNotNull(r.portrait("10110_gacksung",32,32,true))
        assertNull(r.portrait("10110_gacksung_profile",32,32,true))
        assertNull(r.portrait("10110_gacksung",32,32,true) { false })
        assertNull(r.skins.request("skin-raw","../idle.png"))
        val frame = r.skins.request("skin-frame","10110/idle")!!.substringBefore('|')
        val raw = r.skins.request("skin-raw",File(frame).name)!!.split('|')
        assertEquals(listOf("32","32"),raw.drop(1))
        assertArrayEquals(SkinPixels.rgba(File(frame).toPath(),false),File(raw.first()).readBytes())
        assertNotNull(r.skins.request("skin-frame","10110/idle"))
        assertNull(r.skins.request("skin-frame","10111/idle"))
        val base="""{"dataList":[{"id":10110,"name":"old"},{"id":10111,"name":"other"}]}"""
        val text=r.translate("Localize/en/EN_Personalities.json",base)!!
        assertTrue(text.contains("new")&&text.contains("other")&&!text.contains("wrong"))
        val buff="""{"dataList":[{"id":"Buff","name":"base"}]}"""
        assertNull(r.translate("Localize/jp/JP_Bufs.json",buff))
        store.share(p.id,true)
        assertNotEquals(first,activation.prepare(emptyMap(),"509").generation)
        assertTrue(ModRuntime.open(store.root)!!.translate("Localize/jp/JP_Bufs.json",buff)!!.contains("optional"))
        val zip=ByteArrayOutputStream()
        store.export(p.id,zip)
        assertTrue(store.import(ByteArrayInputStream(zip.toByteArray()),"export.zip").duplicate)
        store.disableAll()
        activation.prepare(emptyMap(),"509")
        assertNull(ModRuntime.open(store.root))
    }
    @Test fun looseVoiceSubtitlesStayBoundToTheirPersonality() {
        val root=tmp.newFolder().toPath()
        val path=root.resolve("lines.json")
        val id="lobby_morning_10110_1"
        val json="""{"dataList":[{"id":"$id","dlg":"new"}]}"""
        Files.write(path,json.toByteArray())
        val part=SkinPack.voiceTable("Voice_Artist_10110.json",path)!!
        assertNull(SkinPack.voiceTable("Voice_Artist_10111.json",path))
        val rows=org.json.JSONArray().put(JSONObject().put("kind",part.kind.name)
            .put("target",part.target).put("file",path.fileName.toString()))
        val runtime=SkinRuntime(root,rows)
        val original=json.replace("new","old")
        val key="en/EN_Voice_Artist_10110.json"
        assertTrue(runtime.translate(key,original).contains("new"))
        assertEquals("new",runtime.request("skin-dialogue",id))
        assertNull(runtime.request("skin-dialogue",id.replace("10110","10111")))
        val other=original.replace("10110","10111")
        assertEquals(other,runtime.translate(key,other))
        assertEquals(original,runtime.translate("en/EN_Passives.json",original))
    }

    @Test fun rejectsManifestTraversal() {
        val store=ModStore(tmp.newFolder().toPath())
        assertThrows(IllegalArgumentException::class.java){store.import(skin("../images").inputStream(),"sample.zip")}
        assertTrue(store.list().isEmpty())
    }
    @Test fun tightAtlasDoesNotShowNeighbouringSprites() {
        val rgba=ByteArray(4*4*4) { 127 }
        val xs=floatArrayOf(0f,4f,0f)
        val ys=floatArrayOf(0f,0f,4f)
        PortableSkin.mask(rgba,4,4,xs,ys,intArrayOf(0,1,2))
        assertEquals(127,rgba[3].toInt())
        assertEquals(127,rgba[(1*4+1)*4+3].toInt())
        assertEquals(0,rgba.last().toInt())
        assertThrows(IllegalArgumentException::class.java) {
            PortableSkin.mask(rgba,4,4,xs,ys,intArrayOf(0,1,3))
        }
    }

    @Test fun repeatedPoseNamesSurviveAnExportedFrame() {
        val store=ModStore(tmp.newFolder().toPath())
        val name="10110/skill1_5,6.png"
        val header=JSONObject().put("schema",1).put("assets",org.json.JSONArray().put(
            JSONObject().put("kind","FRAME").put("target",name).put("file","pose.png")))
        val bytes=ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("bybus-mod.json"))
            zip.write(header.toString().toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("pose.png"))
            zip.write(ModPortraitImage.png(ByteArray(32*32*4),0,32,32))
            zip.closeEntry()
        }
        val p=store.import(bytes.toByteArray().inputStream(),"poses.zip").item
        assertEquals(name,p.assets.single().target)
    }

    // Lossless-only imports must still reject unsupported changes atomically.
    // The user-facing picker can return a separate, labelled visual conversion.
    private fun readVisualPack(store:ModStore, source:File):ModStore.Package {
        try {
            return source.inputStream().use { store.import(it,source.name).item }
        } catch (incomplete:PortableSkin.Incomplete) {
            assertTrue(store.list().isEmpty())
            assertFalse(Files.exists(store.root.resolve("active.json")))
            val batch=source.inputStream().use{store.importForGame(it,source.name,{emptyList()})}
            assertTrue(batch.skipped.isEmpty())
            val pack=batch.items.single().item
            assertEquals(ModStore.ARTWORK,pack.format)
            assertTrue(requireNotNull(pack.artworkNote).contains("未转换"))
            assertFalse(pack.enabled)
            return pack
        }
    }

    // Original Windows package with a reused prefab/controller, duplicate
    // idle names, and a negative X on the motion renderer, not on the atlas.
    @Test fun sharedRigFlipSurvivesPoseDeduplicationAndActivation() {
        val archive=System.getenv("BYBUS_SHARED_FLIP_PACK")?.let(::File)
        Assume.assumeTrue(archive?.isFile==true)
        val store=ModStore(tmp.newFolder().toPath())
        val source=checkNotNull(archive)
        val item=readVisualPack(store,source)
        val frames=item.assets.filter { it.kind==ModStore.Kind.FRAME }
        val style=item.assets.single { it.kind==ModStore.Kind.STYLE }
        val data=ModStore.readObject(store.assetPath(item,style)).getJSONObject("frame")
        val preview=SkinPlacement.preview(store,item,frames.first().target.substringBefore('/'))
        assertTrue(data.has("idle")&&data.has("move"))
        assertEquals(frames.size,data.length())
        store.select(item.id,true)
        ModActivation(store).prepare(emptyMap(),"509")
        val runtime=ModRuntime.open(store.root)!!.skins
        for(frame in frames) {
            val input=frame.target.removeSuffix(".png")
            val pose=input.substringAfter('/')
            val placement=data.getJSONObject(pose).getJSONObject("placement")
            assertTrue(pose,placement.getDouble("width")<0 && placement.getDouble("height")>0)
            val expected=preview.getValue(frame.target)
            assertEquals(placement.getDouble("width"),expected.width,0.0)
            assertEquals(placement.getDouble("height"),expected.height,0.0)
            val wire=runtime.request("skin-frame",input)!!.substringAfter("|G")
            assertEquals(listOf(expected.width,expected.height,expected.x,expected.y),wire.split(',').map { it.toDouble() })
        }
    }

    @Test fun displayAndBattleUseValidatedSignedGeometry() {
        fun pose(w:Double,h:Double,x:Double=0.5)=SkinPlacement.read(JSONObject().put("placement",
            JSONObject().put("width",w).put("height",h).put("x",x).put("y",0.0)))
        assertEquals(SkinPlacement(-1.34,4.0,0.5,0.0),pose(-1.34,4.0))
        assertEquals(SkinPlacement(1.34,-4.0,0.5,0.0),pose(1.34,-4.0))
        assertNull(pose(-97.0,1.0))
        assertNull(pose(0.0,1.0))
        assertNull(pose(-2.0,1.0,5.0))
        assertNull(SkinPlacement.read(JSONObject()))
    }

    @Test fun rendererAxesAreRelativeToTheBoundPrefab() {
        val base=PortableSkin.Axes().parent(.5f,.5f,0f,0f)
        val authored=PortableSkin.Axes().parent(-1f,1f,0f,0f).parent(.5f,.5f,0f,0f)
        val pos=authored.relativeTo(base).placement(647,1007,100f,.537561f,.065769f)!!
        assertEquals(-6.47,pos.getDouble("width"),.001)
        assertEquals(10.07,pos.getDouble("height"),.001)
        assertEquals(.537561,pos.getDouble("x"),.0001)
        assertEquals(.065769,pos.getDouble("y"),.0001)
        val both=authored.relativeTo(authored).placement(200,300,100f,.4f,.5f)!!
        assertEquals(2.0,both.getDouble("width"),.001)
        val shift=PortableSkin.Axes(-1f,1f,.2f,-.3f).placement(200,300,100f,.4f,.5f)!!
        assertEquals(.5,shift.getDouble("x"),.001)
        assertEquals(.6,shift.getDouble("y"),.001)
        assertNull(PortableSkin.Axes(Float.NaN,1f).placement(100,200,100f,.1f,.5f))
    }

    // Exercise the file picker separately from the lossless-only import API.
    // A desktop-only component must stay visible as an import limitation even
    // when all authored sprite poses and their motion intervals are available.
    @Test fun pickerRetainsDesktopMotionFramesAndReportsIncompleteComponents() {
        val archives=System.getenv("BYBUS_PICKER_MOTION_PACKS")?.split(File.pathSeparator).orEmpty()
        Assume.assumeTrue(archives.isNotEmpty())
        for (path in archives) {
            val file=File(path)
            val store=ModStore(tmp.newFolder().toPath())
            assertThrows(PortableSkin.Incomplete::class.java) {
                file.inputStream().use { store.import(it,file.name) }
            }
            assertTrue(store.list().isEmpty())
            val item=file.inputStream().use { store.importLibrary(it,file.name) }.items.single().item
            assertEquals(ModStore.ARTWORK,item.format)
            assertFalse(item.artworkNote.isNullOrBlank())
            val frames=item.assets.filter { it.kind==ModStore.Kind.FRAME }
            val unit=frames.map { it.target.substringBefore('/') }.distinct().single()
            val style=item.assets.single { it.kind==ModStore.Kind.STYLE }
            val data=ModStore.readObject(store.assetPath(item,style))
            val tracks=data.getJSONArray("motionTracks")
            val poses=data.getJSONObject("frame")
            if(ModStore.digest(file.toPath())=="40c9a43c9f87314c1f29f0dbad9c289a5545378a3881b01fa0a4a4d5ade47049") {
                val projected=(0 until tracks.length()).map { tracks.getJSONArray(it) }
                    .filter { it.getString(0)==SkinTimeline.BODY }
                assertTrue(projected.any { it.getString(1).endsWith("_S8_Timeline_3") })
                assertTrue(projected.any { it.getString(1).endsWith("_S5_Timeline_2") })
                assertTrue(projected.any { it.getString(1).endsWith("_S9_Timeline_3") })
                assertTrue(projected.map { it.getString(1) }.distinct().size>=40)
                assertFalse(frames.any { it.sha256=="0be5f3525ef1c3b8a4574cb31b6e709e9ec097d0828811a3555f8031fae69688" })
            }
            assertEquals(frames.size,poses.length())
            assertTrue(tracks.length()>0)
            val preview=SkinPlacement.preview(store,item,unit)
            store.select(item.id,true)
            ModActivation(store).prepare(emptyMap(),"511")
            val runtime=ModRuntime.open(store.root)!!.skins
            for (frame in frames) {
                val key=frame.target.removeSuffix(".png")
                assertTrue(key,poses.has(key.substringAfter('/')))
                val wire=checkNotNull(runtime.request("skin-frame",key))
                val expected=preview.getValue(frame.target)
                assertEquals(key,listOf(expected.width,expected.height,expected.x,expected.y),
                    wire.substringAfter("|G").split(',').map { it.toDouble() })
            }
            for (i in 0 until tracks.length()) {
                val row=tracks.getJSONArray(i)
                val time=(row.getDouble(2)+row.getDouble(3))/2
                val clock=String.format(java.util.Locale.ROOT,"%.6f",time)
                val target=row.getString(4)
                assertTrue(target,poses.has(target))
                assertEquals(row.toString(),target,runtime.request("skin-motion",
                    "$unit/"+row.getString(0)+"|"+row.getString(1)+"|"+clock))
            }
        }
    }

    @Test fun redirectedAppearanceAndSharedEffects() {
        val archive=System.getenv("BYBUS_PORTABLE_PACK")?.let(::File)
        Assume.assumeTrue(archive?.isFile==true)
        val store=ModStore(tmp.newFolder().toPath())
        val item=readVisualPack(store,requireNotNull(archive))
        assertEquals(setOf(ModStore.Kind.FRAME,ModStore.Kind.STYLE),item.kinds)
        val frames=item.assets.filter { it.kind==ModStore.Kind.FRAME }
        assertTrue(frames.any { it.target.endsWith("/Default.png") })
        val style=ModStore.readObject(store.assetPath(item,item.assets.single{it.kind==ModStore.Kind.STYLE}))
        val tracks=style.optJSONArray("motionTracks")
        val large=frames.maxOf {
            val (w,h)=SkinPixels.size(store.assetPath(item,it),false)
            w*h
        }
        // Flattened imports may still encode groups in the filename. A
        // retimed conversion must bind the motion intervals instead. Each
        // interval is sampled against the real runtime resolver below.
        if(item.format!=ModStore.ARTWORK)assertTrue(frames.any { ',' in it.target })
        else assertTrue(requireNotNull(tracks).length()>0)
        assertTrue(large>ModPortraitImage.MAX_PIXELS)
        store.select(item.id,true)
        ModActivation(store).prepare(emptyMap(),"509")
        val runtime=ModRuntime.open(store.root)!!.skins
        val unit=frames.first().target.substringBefore('/')
        assertEquals(unit,runtime.request("skin-units",""))
        if(tracks!=null) {
            val linked=mutableSetOf<String>()
            for(i in 0 until tracks.length()) {
                val row=tracks.getJSONArray(i)
                val time=(row.getDouble(2)+row.getDouble(3))/2.0
                val expected=row.getString(4)
                val live=runtime.request("skin-motion","$unit/${row.getString(0)}|${row.getString(1)}|$time")
                assertEquals(expected,live)
                assertNotNull(runtime.request("skin-frame","$unit/$expected"))
                linked+=expected
            }
            val timed=frames.map{it.target.substringAfter('/').removeSuffix(".png")}.filter{it.startsWith("motion_")}
            assertTrue(linked.containsAll(timed))
        }
        val effectNodes=runtime.request("skin-fx-index",unit)?.lines().orEmpty()
        assertTrue(effectNodes.isNotEmpty())
        for (line in effectNodes) {
            assertTrue(line.startsWith("S|") || line.startsWith("E|"))
            assertNotNull(runtime.request("skin-fx-spec",unit+"/"+line.split('|')[1]))
        }
        for(frame in frames) {
            val key=frame.target.removeSuffix(".png")
            val spec=runtime.request("skin-frame",key)!!
            val file=File(spec.substringBefore('|'))
            assertTrue(file.isFile)
            val (w,h)=SkinPixels.size(file.toPath(),false)
            assertEquals(w*h*4,SkinPixels.rgba(file.toPath(),false).size)
            assertNull(runtime.request("skin-frame","0/"+key.substringAfter('/')))
        }
    }

    @Test fun groupedFramesAreSparseAndPreserveTheLayerAndExactOverride() {
        val dir=tmp.newFolder().toPath()
        val rows=org.json.JSONArray()
        fun add(name:String) {
            rows.put(JSONObject().put("kind","FRAME").put("target","10315/$name.png").put("file","$name.png"))
        }
        add("skill1_5,7");add("skill1_5");add("skill3_6,8_p2_b")
        add("skill2_1,2");add("skill2_2,3")
        val runtime=SkinRuntime(dir,rows)
        fun file(key:String)=runtime.request("skin-frame",key)?.substringBefore('|')?.let { File(it).name }
        assertEquals("skill1_5.png",file("10315/skill1_5"))
        assertEquals("skill1_5,7.png",file("10315/skill1_7"))
        assertNull(file("10315/skill1_6"))
        assertNull(file("10315/skill2_2"))
        assertNull(file("10315/skill3_8"))
        assertNull(file("10316/skill3_8_p2_b"))
        assertEquals("skill3_6,8_p2_b.png",file("10315/skill3_8_p2_b"))
    }

    @Test fun bodyFallbackKeepsUnitLayerAndFrameBoundaries() {
        val dir=tmp.newFolder().toPath()
        val rows=org.json.JSONArray()
        for (name in listOf("idle_f1_l1_p2","idle_f1_l2_b","s1_f2_l2_b","s2_f1_l2_p1",
            "gud_f1_l2_b","gud","move_f1_l2_b","move_f1_l1_b","dmg_f2_l1_b")) {
            rows.put(JSONObject().put("kind","FRAME").put("target","11216/$name.png").put("file","$name.png"))
        }
        val runtime=SkinRuntime(dir,rows)
        fun file(key:String)=runtime.request("skin-frame",key)?.substringBefore('|')?.let { File(it).name }
        assertEquals("idle_f1_l2_b.png",file("11216/idle"))
        assertEquals("idle_f1_l1_p2.png",file("11216/idle_f1_l1_p2"))
        assertEquals("s1_f2_l2_b.png",file("11216/skill1_2"))
        assertEquals("gud.png",file("11216/gud"))
        for (key in listOf("11216/skill1_3","11216/skill2_1","11216/move","11216/dmg",
            "11216/idle_b","11215/idle")) assertNull(file(key))
    }

    @Test fun actionCacheUsesBottomUpAlphaAndRejectsChangedFiles() {
        val dir=tmp.newFolder().toPath()
        val rgba=ByteArray(32*32*4)
        for(y in 3..17) for(x in 4..23)rgba[(y*32+x)*4+3]=(-1).toByte()
        val pixels=SkinBattleFrames.Pixels(32,32,rgba)
        assertEquals(SkinBattleFrames.Box(4/32f,14/32f,24/32f,29/32f),SkinBattleFrames.box(pixels))
        val row=JSONObject().put("kind","FRAME").put("target","10315/Default.png").put("file","f.png")
        val rows=org.json.JSONArray().put(row)
        Files.write(dir.resolve("f.png"),ModPortraitImage.png(rgba,0,32,32))
        SkinBattleFrames.compile(dir,rows)
        SkinBattleFrames.verify(dir,row)
        val raw=dir.resolve(row.getJSONObject("render").getString("file"))
        Files.write(raw,ByteArray(32*32*4))
        assertThrows(IllegalArgumentException::class.java) { SkinBattleFrames.verify(dir,row) }
    }

    @Test fun originalPoseAndVoiceArchivesResolveThroughRuntime() {
        val files=System.getenv("BYBUS_SKIN_REPLAY")?.split(File.pathSeparator).orEmpty()
        Assume.assumeTrue(files.isNotEmpty())
        for(path in files) {
            val archive=File(path)
            val store=ModStore(tmp.newFolder().toPath().resolve("mods"))
            val item=archive.inputStream().use{store.import(it,archive.name)}.item
            store.select(item.id,true)
            ModActivation(store).prepareLocal { error("declarative skin") }
            val rt=ModRuntime.open(store.root)!!.skins
            val expected=java.util.zip.ZipFile(archive).use{z->
                z.entries().asSequence().filter{it.name.contains("/voice/")&&it.name.endsWith(".wav")}
                    .map{it.name.substringAfterLast('/').removeSuffix(".wav")}.toSet()
            }
            val voices=item.assets.filter{it.kind==ModStore.Kind.VOICE}
            assertEquals(expected,voices.map{it.target.substringAfter('/')}.toSet())
            expected.forEach { assertNotNull(rt.request("skin-voice","Voice/"+it)) }
            val frames=item.assets.filter{it.kind==ModStore.Kind.FRAME}
            assertTrue(frames.isNotEmpty())
            frames.forEach { asset ->
                val wire=requireNotNull(rt.request("skin-frame",asset.target.removeSuffix(".png")))
                val pose=asset.target.substringAfter('/')
                if(pose=="idle.png")assertTrue(wire.contains("|I"))
                val opening=pose.matches(Regex("skill[0-9]+_[01][.]png"))
                if(!SkinBattleFrames.grounded(pose) && !opening)assertFalse(wire.contains("|I"))
                if("Kanade" in archive.name && pose=="skill1_1.png")assertTrue(wire.contains("|I"))
                if("Kanade" in archive.name && pose in setOf("skill1_2.png","skill2_4,6,14.png","move.png")) {
                    val bottom=wire.substringAfter("|B").substringBefore("|").toDouble()
                    assertTrue(bottom in 0.75..0.91)
                    assertFalse(wire.contains("|I"))
                }
            }
            println("skin replay poses="+frames.size+" voices="+voices.size)
        }
    }

    @Test fun originalMotionArchiveRetainsAllPosesAndReusesPreparedPixels() {
        val archive=System.getenv("BYBUS_MOTION_PACK")?.let(::File)
        Assume.assumeTrue(archive?.isFile==true)
        val store=ModStore(tmp.newFolder().toPath().resolve("mods"))
        val pack=checkNotNull(archive)
        val expected=java.util.zip.ZipFile(pack).use { z ->
            z.entries().asSequence().filter { it.name.endsWith(".png") && "/sd_frames/" in it.name }
                .map { it.name.substringAfterLast('/') }.toSet()
        }
        val item=store.import(pack.inputStream(),pack.name).item
        val frames=item.assets.filter { it.kind==ModStore.Kind.FRAME }
        assertEquals(expected,frames.map { it.target.substringAfter('/') }.toSet())
        assertTrue(frames.isNotEmpty())
        store.select(item.id,true)
        val plan=ModActivation(store)
        val active=plan.prepareLocal { error("standalone images") }
        val r=ModRuntime.open(store.root)!!.skins
        var bytes=0L
        for (f in frames) {
            val key=f.target.removeSuffix(".png")
            val wire=checkNotNull(r.request("skin-frame",key))
            if(SkinBattleFrames.grounded(key.substringAfter('/')+".png"))
                assertTrue("expected grounded frame $key",wire.contains("|I"))
            val file=File(wire.substringBefore('|'))
            val (sw,sh)=SkinPixels.size(file.toPath(),false)
            assertEquals("${sw}x$sh",wire.substringAfterLast('|'))
            val data=checkNotNull(r.request("skin-raw",file.name))
            val cache=File(data.substringBefore('|'))
            assertTrue(cache.name.startsWith(".visual-"))
            assertEquals(data,r.request("skin-raw",file.name))
            val (w,h)=data.split('|').drop(1).map(String::toInt)
            assertTrue(w in 1..minOf(2048,sw) && h in 1..minOf(2048,sh))
            if("Kanade" in pack.name)assertEquals(sw to sh,w to h)
            assertEquals(w*h*4L,cache.length())
            bytes+=cache.length()
        }
        assertEquals(active.generation,plan.prepareLocal { error("cached") }.generation)
        println("motion-archive poses=${frames.size} rawBytes=$bytes")
    }

    @Test fun locallySuppliedSkins() {
        val root=System.getenv("BYBUS_SKIN_PACKS")?.let(::File)
        Assume.assumeTrue(root!=null)
        val files=root!!.listFiles()!!.filter { it.name.startsWith("Limbus-")&&it.extension=="zip" }
        assertTrue(files.isNotEmpty())
        val errors=mutableListOf<String>()
        for(f in files) {
            val dir=tmp.newFolder()
            try {
                val store=ModStore(dir.toPath())
                val p=store.import(f.inputStream(),f.name).item
                store.select(p.id,true)
                ModActivation(store).prepare(emptyMap(),"509")
                val r=ModRuntime.open(store.root)!!
                val portraits=p.assets.filter { it.kind==ModStore.Kind.PORTRAIT }
                assertTrue(portraits.size>=4)
                for(img in portraits) {
                    val (w,h)=SkinPixels.size(store.assetPath(p,img),true)
                    assertNotNull(r.portrait(img.target,w,h,true))
                }
                assertNotNull(r.skins.request("skin-units",""))
                for(sp in p.assets.filter { it.kind==ModStore.Kind.SPINE && it.target.endsWith(".json") }) {
                    val atlas=p.assets.single {it.target==sp.target.removeSuffix(".json")+".atlas"}
                    val pose=runCatching{SpinePose(ModStore.readObject(store.assetPath(p,sp)),String(Files.readAllBytes(store.assetPath(p,atlas))))}.getOrNull()
                    if(pose!=null) {
                        val before=pose.draws.map{it.xy.clone()}
                        pose.seek(pose.duration*.38f)
                        assertTrue(pose.draws.all { d->d.xy.all(Float::isFinite) })
                        println("animated "+sp.target+" "+before.indices.any{!before[it].contentEquals(pose.draws[it].xy)})
                    } else println("atlas-only "+sp.target)
                }
                if(p.assets.any { it.kind==ModStore.Kind.VOICE })assertNotNull(r.skins.request("skin-voices","0"))
                println("${f.name.take(12)} ${p.summary}")
            } catch(e:Throwable) { errors.add(f.name.take(12)+" "+e.toString()+" "+e.stackTrace.first()) }
            finally { dir.deleteRecursively() }
        }
        assertEquals(emptyList<String>(),errors)
    }

    @Test fun uploadBudgetCountsRealPixelsAndBoundsLargerCollections() {
        val source=List(39){2047 to 1152}
        assertEquals(2048,SkinBattleFrames.edgeLimit(source,2_000_000_000L))
        val group=List(128){2048 to 2048}
        val cap=SkinBattleFrames.edgeLimit(group,2_000_000_000L)
        assertTrue(cap in 513..2047)
        assertTrue(128L*cap*cap<=96L*1024*1024)
        assertTrue(SkinBattleFrames.edgeLimit(group,12L*1024*1024)<=128)
    }
}
