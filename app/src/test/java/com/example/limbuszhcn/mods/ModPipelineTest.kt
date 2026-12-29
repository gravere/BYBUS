package com.example.limbuszhcn.mods

import com.example.limbuszhcn.container.GameImportRequest
import com.example.limbuszhcn.container.LocalContainerRuntime
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ModPipelineTest {
    @get:org.junit.Rule val temporary = org.junit.rules.TemporaryFolder()
    @Test fun importsFullPhilipBundleWithoutPublishingIt() {
        val sample = System.getenv("BYBUS_PHILIP_FULL_FIXTURES")
        org.junit.Assume.assumeNotNull(sample)
        val root = java.nio.file.Paths.get(requireNotNull(sample))
        val full = root.resolve("whole-android-offline/Philip-Android-STRUCTURAL-ONLY.bundle")
        val stock = root.resolve("p11009-android.bundle")
        assertEquals("36a603fe52095a133cc8158853774abd90862980208adb2347b7a7bfeb42c8d0", ModStore.digest(full))
        assertEquals(514_063_756L, UnityArchive.expandedSize(full))
        val s = store()
        val later = ModActivation(s)
        val activeText = s.import(ByteArrayInputStream(zip("Localize/jp/JP_first.json" to
            json("""{"dataList":[{"id":"a","content":"changed"}]}"""))),"active-text.zip").item
        s.select(activeText.id,true)
        val cache = temporary.newFolder("full-philip-android").toPath()
        val before = later.prepare(mapOf("assets" to cache), "1.120.1").generation
        val original = cache.resolve("49a5821b6328ef1b0057ef20ffee1d26").resolve("__data")
        Files.createDirectories(original.parent)
        Files.copy(stock, original)
        val imported = s.import(Files.newInputStream(full),"49a5821b6328ef1b0057ef20ffee1d26.bundle").item
        assertFalse(imported.enabled)
        assertEquals(ModStore.Kind.BUNDLE, imported.assets.single().kind)
        assertEquals(ModStore.digest(full), ModStore.digest(s.assetPath(imported, imported.assets.single())))
        val error = assertThrows(ModActivation.Blocked::class.java) {
            later.prepareCandidate(imported,mapOf("assets" to cache),"1.120.1")
        }
        // File-backed adaptation inspects this 514 MB expansion without
        // allocating it in memory. Its mismatched CAB table is the blocker.
        assertEquals(ModActivation.Category.INCOMPATIBLE_DATA,error.category)
        assertTrue(error.message.orEmpty().contains("外部 CAB 引用表"))
        assertEquals(ModStore.digest(stock),ModStore.digest(original))
        assertEquals(listOf(activeText.id),s.list().filter { it.enabled }.map { it.id })
        assertEquals(before, ModStore.readObject(s.root.resolve("active.json")).getString("generation"))
    }

    @Test fun privatelyStagesExactCompleteAndroidBundleWithoutRewriting() {
        val env = System.getenv("BYBUS_PHILIP_FULL_FIXTURES")
        org.junit.Assume.assumeNotNull(env)
        val fixtures=java.nio.file.Paths.get(requireNotNull(env))
        val stock=fixtures.resolve("p11009-android.bundle")
        val input=fixtures.resolve("whole-android-offline/Philip-Android-STRUCTURAL-ONLY.bundle")
        val id="49a5821b6328ef1b0057ef20ffee1d26"
        val root=temporary.newFolder("philips-cache").toPath().resolve("files/UnityCache/Shared")
        val source=root.resolve("8a58254572d83d9e21a8458bba0b166f/$id/__data")
        Files.createDirectories(source.parent)
        Files.copy(stock,source)
        val s=store()
        val pack=s.import(Files.newInputStream(input),"$id.bundle").item
        val prep=ModActivation(s,allowCompleteBundleQa=true)
        prep.prepareCandidate(pack,mapOf("ext-files-cache" to root),"506")
        assertNull(ModRuntime.open(s.root))
        assertFalse(s.list().single().enabled)
        s.select(pack.id,true)
        prep.prepare(mapOf("ext-files-cache" to root),"506")
        val gamePath=source.toString().replace('\\','/')
        val runtime=requireNotNull(ModRuntime.open(s.root))
        assertNull(runtime.resolveCacheRead(gamePath, allowCompleteQa=false))
        assertNull(runtime.resolve(gamePath,"bundle"))
        val out=java.nio.file.Paths.get(requireNotNull(runtime.resolveCacheRead(gamePath, allowCompleteQa=true)))
        assertEquals(ModStore.digest(input),ModStore.digest(out))
        assertEquals(514_063_756L,UnityArchive.expandedSize(out))
        assertEquals(ModStore.digest(stock),ModStore.digest(source))
        assertThrows(ModActivation.Blocked::class.java) {
            ModActivation(s,allowCompleteBundleQa=false).prepare(mapOf("ext-files-cache" to root),"506")
        }
        s.disableAll()
        prep.prepare(mapOf("ext-files-cache" to root),"506")
        assertNull(ModRuntime.open(s.root))
    }

    @Test fun streamsLargeRealAndroidPortraitBundleWithoutActivatingIt() {
        val fixture=System.getenv("BYBUS_ANDROID_VISUAL_FIXTURES")
        org.junit.Assume.assumeNotNull(fixture)
        val root=java.nio.file.Paths.get(requireNotNull(fixture))
        val original=root.resolve("p10807_assets_all_6fcedd077873cdc4d02e2d004da38936.bundle")
        val port=root.resolve("Censored-Android-Portrait-QA.bybus-mod.zip")
        assertEquals("b2e212abd682378e07d5659a01bee792747bdc0660f2d945a0a68f825dde31b9",ModStore.digest(original))
        assertEquals("dc4bdf3d38edad5b95618384b1386067e0295ac65ae37565ca1910da77e41a76",ModStore.digest(port))
        val cache=temporary.newFolder("visual_stock").toPath()
        val gameFile=cache.resolve("6fcedd077873cdc4d02e2d004da38936").resolve("__data")
        Files.createDirectories(gameFile.parent)
        Files.copy(original,gameFile)
        val s=store()
        val p=s.import(Files.newInputStream(port),port.fileName.toString()).item
        val r=ModActivation(s).prepareCandidate(p,mapOf("assets" to cache),"10807-test")
        val output=s.root.resolve("generations").resolve(requireNotNull(r.generation)).resolve("resource-0")
        assertEquals(2,r.files)
        assertTrue(Files.size(output)>100_000_000)
        UnityArchive.checkFile(output)
        assertEquals(ModStore.digest(original),ModStore.digest(gameFile))
        assertFalse(s.list().single().enabled)
        assertNull(ModRuntime.open(s.root))
    }

    @Test fun cacheReadSelectsOnlyExactActiveOriginalAndNeverWritesOriginal() {
        val fixture = System.getenv("BYBUS_ANDROID_VISUAL_FIXTURES")
        org.junit.Assume.assumeNotNull(fixture)
        val source = java.nio.file.Paths.get(requireNotNull(fixture))
        val archive = source.resolve("Censored-Android-Portrait-QA.bybus-mod.zip")
        val stock = source.resolve("p10807_assets_all_6fcedd077873cdc4d02e2d004da38936.bundle")
        val s = store()
        val cache = temporary.newFolder("container").toPath().resolve("files/UnityCache/Shared")
        val suffix = "d20136a6c40864f1b4f722145ab5bb0c/6fcedd077873cdc4d02e2d004da38936/__data"
        val gameFile = cache.resolve(suffix)
        Files.createDirectories(gameFile.parent)
        Files.copy(stock,gameFile)
        val originalDigest = ModStore.digest(gameFile)
        val p = s.import(Files.newInputStream(archive),archive.fileName.toString()).item
        val act = ModActivation(s)
        assertNull(ModRuntime.open(s.root))
        s.select(p.id, true)
        act.prepare(mapOf("external-files-unity-cache" to cache),"10807-test")
        val runtime = requireNotNull(ModRuntime.open(s.root))
        val input = gameFile.toString().replace('\\','/')
        val output = java.nio.file.Paths.get(requireNotNull(runtime.resolveCacheRead(input)))
        assertNotEquals(gameFile, output)
        assertNotEquals(originalDigest,ModStore.digest(output))
        assertNull(runtime.resolveCacheRead(input.replace("container", "other-container")))
        assertNull(runtime.resolveCacheRead(input.replace("/__data","/__info")))
        assertNull(runtime.resolveCacheRead(input.replace("/__data","/../__data")))
        assertEquals(originalDigest,ModStore.digest(gameFile))
        s.disableAll()
        act.prepare(mapOf("external-files-unity-cache" to cache),"10807-test")
        assertNull(ModRuntime.open(s.root))
        assertEquals(originalDigest,ModStore.digest(gameFile))
    }

    @Test fun convertsOriginalCommunityZipWrappingCarra2WithoutActivation() {
        val root = System.getenv("BYBUS_COMMUNITY_LANG_FIXTURES")
        org.junit.Assume.assumeNotNull(root)
        val path = java.nio.file.Paths.get(requireNotNull(root)).resolve("Vergilius_Wildhunt.zip")
        org.junit.Assume.assumeTrue(Files.isRegularFile(path))
        assertEquals("1e238b407461ec86db067a99ce918e955a13c209487a2ebb2b2de18af202ad18", ModStore.digest(path))
        val s = store()
        val imported = s.import(Files.newInputStream(path),path.fileName.toString())
        assertEquals(1,imported.convertedArchives)
        assertTrue(imported.item.assets.size > 10)
        assertTrue(imported.item.assets.all { it.kind==ModStore.Kind.OBJECT })
        val error=assertThrows(ModActivation.Blocked::class.java) {
            ModActivation(s).prepareCandidate(imported.item,emptyMap(),"1")
        }
        assertEquals(ModActivation.Category.UNVERIFIED_TARGET,error.category)
        assertNull(ModAiCompatibility.issueFor(error.category))
        assertTrue(error.message.orEmpty().contains("无法判断"))
        assertFalse(s.list().single().enabled)
        assertNull(ModRuntime.open(s.root))
    }

    @Test fun checksRecentPhilipSkinInstallerWithoutRunningIt() {
        val sample = System.getenv("BYBUS_PHILIP_SKIN_FIXTURE")
        org.junit.Assume.assumeNotNull(sample)
        val path = java.nio.file.Paths.get(requireNotNull(sample))
        assertEquals("add98da3141f4a1140c02ccf60e3cbd94ca308f25f07cd6a6bbef06638ee7f03", ModStore.digest(path))
        val s = store()
        // Strict import cannot strip the authored Spine data. The picker
        // can separately offer an explicitly marked portrait projection.
        assertThrows(PortableSkin.Incomplete::class.java) {
            Files.newInputStream(path).use { s.import(it,path.fileName.toString()) }
        }
        val imported=Files.newInputStream(path).use{s.importLibrary(it,path.fileName.toString()).items.single()}
        assertNotNull(imported.item.artworkNote)
        // This installer now yields eight portable portraits. Keep testing the
        // unpaired desktop bundle separately; it must still fail closed on Android.
        val portraits=imported.item.assets.filter { it.kind==ModStore.Kind.PORTRAIT }
        assertEquals(8, portraits.size)
        assertTrue(portraits.all { it.target.startsWith("11009_") })
        assertEquals("11009/style.json", imported.item.assets.single { it.kind==ModStore.Kind.STYLE }.target)
        assertEquals(9, imported.item.assets.size)
        val raw=java.util.zip.ZipFile(path.toFile()).use { archive ->
            val entry=InstallerBundles.find(archive.entries().asSequence().map{it.name}.toList()).single()
            assertNotNull(entry.reference)
            assertTrue(entry.path.contains("/Assets/Installation/"))
            val bytes=archive.getInputStream(archive.getEntry(entry.path)).use { it.readBytes() }
            s.import(ByteArrayInputStream(zip(entry.path to bytes)), "unpaired.zip").item
        }
        val asset=raw.assets.single()
        assertEquals(ModStore.Kind.BUNDLE, asset.kind)
        assertEquals("16937fc73f3d692892eb73654eb70ca5", asset.target)
        assertEquals(19_290_779L, asset.bytes)
        val cache = temporary.newFolder("philip_android_versions").toPath()
        // Resource ID read from the Android catalog for the same persona. Do not relabel it as the PC target.
        val android = cache.resolve("8a58254572d83d9e21a8458bba0b166f").resolve("49a5821b6328ef1b0057ef20ffee1d26").resolve("__data")
        Files.createDirectories(android.parent)
        val original = byteArrayOf(1, 2, 3)
        Files.write(android, original)
        val error = assertThrows(ModActivation.Blocked::class.java) {
            ModActivation(s).prepareCandidate(raw, mapOf("assets" to cache), "1.120.1")
        }
        assertEquals(ModActivation.Category.UNVERIFIED_TARGET, error.category)
        assertTrue(s.list().none { it.enabled })
        assertNull(ModRuntime.open(s.root))
        assertArrayEquals(original, Files.readAllBytes(android))
    }

    @Test fun preparingImportNeverChangesExistingActiveSelection() {
        val s=store()
        val rows=json("""{"dataList":[{"id":"a","content":"changed"}]}""")
        val first=s.import(ByteArrayInputStream(zip("Localize/jp/JP_first.json" to rows)),"first.zip").item
        val second=s.import(ByteArrayInputStream(zip("Localize/jp/JP_second.json" to rows)),"second.zip").item
        val activation=ModActivation(s)
        s.select(first.id,true)
        val before=activation.prepare(emptyMap(),"1").generation
        val candidate=activation.prepareCandidate(second,emptyMap(),"1").generation
        assertNotEquals(before,candidate)
        assertEquals(listOf(first.id),s.list().filter{it.enabled}.map{it.id})
        assertEquals(before,ModStore.readObject(s.root.resolve("active.json")).getString("generation"))
        s.select(second.id,true); s.select(first.id,false)
        assertEquals(candidate,activation.prepare(emptyMap(),"1").generation)
    }

    @Test fun rejectsNestedTraversalWithoutSavingAnyMod() {
        val s=store()
        val inner=zip("../escape" to json("data"))
        assertThrows(IllegalArgumentException::class.java) {
            s.import(ByteArrayInputStream(zip("package.carra2" to inner)),"envelope.zip")
        }
        assertTrue(s.list().isEmpty())
    }
    @Test fun importsPinnedCommunityCarraSampleWhenProvided() {
        val fixture=System.getenv("BYBUS_MOD_FIXTURE")
        org.junit.Assume.assumeTrue("Optional private community fixture",fixture!=null)
        val path=java.nio.file.Paths.get(requireNotNull(fixture))
        assertEquals("05bcd6e23eb561d5e64c6dc07489959109722a517498fbadb6c0f17a59277745",ModStore.digest(path))
        val p=store().import(Files.newInputStream(path),"DonQ_WildHunt.carra2").item
        assertEquals(100,p.assets.size);assertTrue(p.assets.all{it.kind==ModStore.Kind.OBJECT});assertFalse(p.enabled)
    }
    @Test fun importsOriginalLegacyCarraReleasesWithoutInventingTypeIndexes() {
        val fixture = System.getenv("BYBUS_COMMUNITY_LANG_FIXTURES")
        org.junit.Assume.assumeNotNull(fixture)
        val root = java.nio.file.Paths.get(requireNotNull(fixture))
        listOf(
            Triple("NekoArk.carra", "3ade73ede3fc153ffcd0c9c316c5eb74a68c3c2710a01a85e652809b9b9000e0", 21),
            Triple("Zwei_Bari.carra", "5128016228938fd152db22355e459ed66dff012892c639e670bbfdb49ed54128", 4)
        ).forEach { (name, sha, count) ->
            val path = root.resolve(name)
            org.junit.Assume.assumeTrue(Files.isRegularFile(path))
            assertEquals(sha, ModStore.digest(path))
            val s = store()
            val imported = s.import(Files.newInputStream(path), name).item
            assertEquals(count, imported.assets.size)
            assertTrue(imported.assets.all { it.kind == ModStore.Kind.OBJECT && it.target.split('/').size == 3 })
            assertFalse(imported.enabled)
        }
    }

    @Test fun importsOnlyInstallationPayloadFromUnmodifiedCommunityInstaller() {
        val fixture = System.getenv("BYBUS_COMMUNITY_LANG_FIXTURES")
        org.junit.Assume.assumeNotNull(fixture)
        val path = java.nio.file.Paths.get(requireNotNull(fixture)).resolve("catherineboatworks.zip")
        org.junit.Assume.assumeTrue(Files.isRegularFile(path))
        assertEquals("50175a3e7c502fa7a306c9435293e30c94cd05464bcfd8109ca0be6e01f09a05", ModStore.digest(path))
        val s = store()
        // Only the installation payload is a candidate. The stock file is a
        // reference for the portable converter, never a second installation.
        java.util.zip.ZipFile(path.toFile()).use { zip ->
            val entry=InstallerBundles.find(zip.entries().asSequence().map{it.name}.toList()).single()
            assertEquals("98801144caefb134e292c465ea03f8d5",entry.target)
            assertTrue(entry.path.contains("/Assets/Installation/"))
            assertEquals(138496920L,zip.getEntry(entry.path).size)
            val reference=requireNotNull(entry.reference)
            assertTrue(reference.contains("/Assets/Uninstallation/"))
            assertEquals(19413934L,zip.getEntry(reference).size)
        }
        // This pair also changes the authored Spine data. The strict API must
        // refuse it; exercise the same, explicitly labelled projection as the picker.
        assertThrows(PortableSkin.Incomplete::class.java) {
            Files.newInputStream(path).use { s.import(it,path.fileName.toString()) }
        }
        assertTrue(s.list().isEmpty())
        val imported=Files.newInputStream(path).use {s.importLibrary(it,path.fileName.toString())}.items.single().item
        assertEquals(ModStore.ARTWORK,imported.format)
        assertFalse(imported.artworkNote.isNullOrBlank())
        val portraits=imported.assets.filter{it.kind==ModStore.Kind.PORTRAIT}
        val frames=imported.assets.filter{it.kind==ModStore.Kind.FRAME}
        val style=imported.assets.single{it.kind==ModStore.Kind.STYLE}
        assertEquals(83,imported.assets.size)
        assertEquals(8,portraits.size)
        assertTrue(portraits.all{it.target.startsWith("10807_")})
        assertEquals(74,frames.size)
        assertTrue(frames.all { it.target.startsWith("10807/") && it.target.endsWith(".png") })
        val actions=frames.map { it.target.substringAfter('/').removeSuffix(".png") }.toSet()
        assertEquals(frames.size,actions.size)
        assertTrue(actions.containsAll(listOf("dmg","miss","idle","mov","dead")))
        for (skill in 1..3) assertTrue(actions.any { it.startsWith("skill"+skill+"_") })
        assertEquals("10807/style.json",style.target)
        val meta=ModStore.readObject(s.assetPath(imported,style))
        assertTrue(meta.getBoolean("portableVisuals"))
        assertEquals(actions,meta.getJSONObject("frame").keys().asSequence().toSet())
        val tracks=meta.getJSONArray("motionTracks")
        assertEquals(40,tracks.length())
        for (i in 0 until tracks.length()) {
            val track=tracks.getJSONArray(i)
            assertTrue(track.getString(4) in actions)
            assertTrue(track.getDouble(2)<track.getDouble(3))
        }
        assertFalse(imported.enabled)
    }

    @Test fun fileBackedBundleCheckRejectsTruncatedArchive() {
        val bytes = UnityArchive.write(UnityArchive.Bundle(8, "5.x.x", "6000.0.37f1",
            listOf(UnityArchive.Entry("CAB-a", 4, ByteArray(135000)))))
        val path = temporary.newFile().toPath()
        Files.write(path, bytes)
        UnityArchive.checkFile(path)
        Files.write(path, bytes.copyOf(bytes.size - 1))
        assertTrue(runCatching { UnityArchive.checkFile(path) }.isFailure)
    }

    @Test fun importsAndActivatesTwoUnmodifiedCommunityLanguageReleases() {
        val fixture = System.getenv("BYBUS_COMMUNITY_LANG_FIXTURES")
        org.junit.Assume.assumeNotNull(fixture)
        val candidates = listOf(
            Triple("LCSTT-10.0.3.zip", "d2a1b27949e2756f833006383107e68b3934b91e5e7704551fa22219da08457b", "Pecadores"),
            Triple("sweeper_250724.zip", "f9f01d1ec4f4720683af4ef4c6a401b08f803ea60064e227def96b37fa8e8e7f", "2777232")
        )
        candidates.forEach { (file, checksum, expected) ->
            val path = java.nio.file.Paths.get(requireNotNull(fixture)).resolve(file)
            assertEquals(checksum, ModStore.digest(path))
            val s = store()
            val imported = s.import(Files.newInputStream(path), file).item
            assertTrue(imported.assets.size > 1000)
            assertTrue(imported.assets.all { it.kind == ModStore.Kind.TEXT })
            assertFalse(imported.enabled)
            assertTrue(imported.assets.any { it.target == "jp/JP_BattleHint.json" })
            s.select(imported.id, true)
            assertNotNull(ModActivation(s).prepare(emptyMap(), "1").generation)
            val live = requireNotNull(ModRuntime.open(s.root))
            val source = """{"dataList":[{"id":"mainui_main_button1","content":"Sinners","cost":5}]}"""
            val actual = org.json.JSONObject(requireNotNull(live.translate("EN_MainUIText", source)))
                .getJSONArray("dataList").getJSONObject(0)
            assertEquals(expected, actual.getString("content"))
            assertEquals(5, actual.getInt("cost"))
        }
    }

    @Test fun communityLanguageOnlyImportsTablesFromOnePack() {
        val rows = json("""{"dataList":[{"id":"id","content":"Text"}]}""")
        val archive = zip("Lang/sample/MainUIText.json" to rows, "Lang/sample/BattleHint.json" to rows,
            "Lang/sample/ChapterBannerConfig.json" to json("{}"), "Lang/config.json" to json("{}"),
            "Lang/sample/Font/test.bundle" to json("not an asset"))
        val s = store()
        val p = s.import(ByteArrayInputStream(archive), "sample.zip").item
        assertEquals(setOf("jp/JP_MainUIText.json", "jp/JP_BattleHint.json"), p.assets.map { it.target }.toSet())
        assertEquals("LANG", p.format)
        val second = zip("Lang/one/MainUIText.json" to rows, "Lang/one/BattleHint.json" to rows,
            "Lang/two/MainUIText.json" to rows, "Lang/two/BattleHint.json" to rows)
        assertThrows(IllegalArgumentException::class.java) { s.import(ByteArrayInputStream(second), "mixed.zip") }
        assertEquals(1, s.list().size)
    }

    private fun zip(vararg entries:Pair<String,ByteArray>):ByteArray {
        val out=ByteArrayOutputStream();ZipOutputStream(out).use{z->entries.forEach{(name,b)->z.putNextEntry(ZipEntry(name));z.write(b);z.closeEntry()}};return out.toByteArray()
    }
    private fun json(text:String)=text.toByteArray()
    private fun store()=ModStore(temporary.newFolder().toPath().resolve("mods"))
    @Test fun localDocumentImportAndRetryDoNotRequireContainerOrPublishSelection() {
        val s = store()
        val archive = zip(
            "./" to byteArrayOf(),
            "./Wrapped/BYBUS-MOD.JSON" to json("""{"schema":1,"assets":[{"kind":"TEXT","target":"jp/JP_UI.json","file":"./Localize\\jp\\JP_UI.json"}]}"""),
            "./Wrapped/Localize/JP/jp_ui.json" to json("""{"dataList":[{"id":1,"content":"替换"}]}""")
        )
        fun pick() = s.import(archive.inputStream(), "Mod.zip")
        val first = pick()
        val activation = ModActivation(s)
        assertFalse(first.duplicate)
        assertFalse(first.item.enabled)
        val retry = pick()
        assertTrue(retry.duplicate)
        assertEquals(first.item.id, retry.item.id)
        assertEquals(1, activation.prepareLocal(retry.item) { error("no game service") }.files)
        assertFalse(Files.exists(s.root.resolve("active.json")))
        s.changeSelection({ s.select(first.item.id, true) }) { activation.prepareLocal { error("no game service") } }
        val active = Files.readAllBytes(s.root.resolve("active.json"))
        val same = pick()
        assertTrue(same.duplicate)
        assertTrue(same.item.enabled)
        assertEquals(1, s.list().size)
        assertArrayEquals(active, Files.readAllBytes(s.root.resolve("active.json")))
        assertTrue(ModRuntime.open(s.root)!!.translate("JP_UI","""{"dataList":[{"id":1,"content":"old"}]}""")!!.contains("替换"))
    }

    @Test fun zipAliasesCannotEscapeManifestOrOverwriteFiles() {
        val s = store()
        val bytes = json("""{"dataList":[]}""")
        val target = "Localize/jp/JP_UI.json"
        fun reject(vararg files: Pair<String,ByteArray>) {
            assertThrows(IllegalArgumentException::class.java) { s.import(zip(*files).inputStream(), "Mod.zip") }
            assertTrue(s.list().isEmpty())
        }
        reject("./../outside" to bytes)
        reject(".\\..\\outside" to bytes)
        reject(".//absolute" to bytes)
        reject("C:\\absolute" to bytes)
        reject("./$target" to bytes, target to bytes)
        reject(target.uppercase() to bytes, target to bytes)
        val manifest = json("""{"schema":1,"assets":[{"kind":"TEXT","target":"jp/JP_UI.json","file":"$target"}]}""")
        reject("sub/bybus-mod.json" to manifest, target to bytes)
        reject("sub/bybus-mod.json" to manifest, "sub/other/JP_UI.json" to bytes)
        reject("sub/bybus-mod.json" to manifest, "sub/BYBUS-MOD.JSON" to manifest, "sub/$target" to bytes)
        assertFalse(Files.exists(s.root.parent.resolve("outside")))
    }

    @Test fun assetCheckCanFailAndRetryAfterWorkspaceImportWithoutChangingLiveSelection() {
        val s = store()
        val activation = ModActivation(s)
        val text = s.import(zip("Localize/jp/JP_UI.json" to json("""{"dataList":[]}""")).inputStream(), "base.zip").item
        s.select(text.id, true)
        activation.prepareLocal { error("local text") }
        val pointer = s.root.resolve("active.json")
        val active = Files.readAllBytes(pointer)
        val manifest = json("""{"schema":1,"assets":[{"kind":"OBJECT","target":"0123456789abcdef0123456789abcdef/1.2","file":"one"}]}""")
        val patch = s.import(zip("bybus-mod.json" to manifest, "one" to byteArrayOf(1,2,3)).inputStream(), "patch.zip").item
        val missing = assertThrows(ModActivation.Blocked::class.java) {
            activation.prepareLocal(patch) { error("no installed game") }
        }
        assertEquals(ModActivation.Category.MISSING_GAME_RESOURCE, missing.category)
        assertFalse(s.list().single { it.id == patch.id }.enabled)
        assertArrayEquals(active, Files.readAllBytes(pointer))
        val workspace = LocalContainerRuntime(s.root.resolveSibling("container-workspace"))
        val source = temporary.newFile("base.apk").toPath().also { Files.write(it, byteArrayOf(1)) }
        workspace.importGame(GameImportRequest(listOf(source.toString()), 509, "installed"))
        val noTarget = assertThrows(ModActivation.Blocked::class.java) {
            activation.prepareLocal(patch) { emptyMap() }
        }
        assertEquals(ModActivation.Category.UNVERIFIED_TARGET, noTarget.category)
        assertThrows(IllegalStateException::class.java) {
            s.changeSelection({ s.select(patch.id, true) }) {
                activation.prepareLocal { error("resource provider unavailable") }
            }
        }
        assertEquals(listOf(text.id), s.list().filter { it.enabled }.map { it.id })
        assertArrayEquals(active, Files.readAllBytes(pointer))
        val local = activation.prepareLocal { error("text only") }
        assertEquals(activation.prepare(emptyMap(),"509").generation, local.generation)
    }

    @Test fun preflightResolvesEnabledDependenciesWithoutActivatingTheCandidate() {
        val s = store()
        val base = s.import(zip("Localize/jp/JP_base.json" to json("""{"dataList":[]}""")).inputStream(), "base.zip").item
        val manifest = json("""{"schema":1,"dependencies":["${base.id}"],"assets":[{"kind":"TEXT","target":"jp/JP_UI.json","file":"text.json"}]}""")
        val dependent = s.import(zip("bybus-mod.json" to manifest,"text.json" to json("""{"dataList":[]}""")).inputStream(), "extra.zip").item
        val activation = ModActivation(s)
        val blocked = assertThrows(ModActivation.Blocked::class.java) {
            activation.prepareLocal(dependent) { error("text only") }
        }
        assertEquals(ModActivation.Category.MISSING_DEPENDENCY, blocked.category)
        assertTrue(blocked.message!!.contains(base.name))
        assertNull(ModAiCompatibility.issueFor(blocked.category))
        s.select(base.id, true)
        activation.prepareLocal { error("text only") }
        val pointer = s.root.resolve("active.json")
        val published = Files.readAllBytes(pointer)
        assertEquals(1, activation.prepareLocal(dependent) { error("text only") }.files)
        assertArrayEquals(published, Files.readAllBytes(pointer))
        assertFalse(s.list().single { it.id == dependent.id }.enabled)
        s.select(dependent.id, true)
        assertEquals(2, activation.prepareLocal { error("text only") }.packages)
    }

    @Test fun importsTextWithExactLocaleAndContentDeduplication() {
        val s=store();val bytes=zip("Localize/jp/JP_UI.json" to json("{\"dataList\":[{\"id\":1,\"content\":\"自定义\"}]}"))
        val first=s.import(ByteArrayInputStream(bytes),"A.zip");val second=s.import(ByteArrayInputStream(bytes),"另一个文件名.zip")
        assertFalse(first.duplicate);assertTrue(second.duplicate);assertEquals(1,s.list().size);assertFalse(s.list().single().enabled)
        assertEquals("jp/JP_UI.json",first.item.assets.single().target)
    }
    @Test fun rejectsTraversalAndLeavesNoImportedPackage() {
        val s=store();assertThrows(IllegalArgumentException::class.java){s.import(ByteArrayInputStream(zip("../outside" to json("x"))),"x.zip")};assertTrue(s.list().isEmpty())
        assertFalse(Files.exists(s.root.parent.resolve("outside")))
    }
    @Test fun exportedPackageImportsWithSameFingerprint() {
        val s=store();val p=s.import(ByteArrayInputStream(zip("Localize/jp/JP_UI.json" to json("{\"dataList\":[]}"))),"x.zip").item
        val bytes=ByteArrayOutputStream();s.export(p.id,bytes);val other=store();val imported=other.import(ByteArrayInputStream(bytes.toByteArray()),"export.zip")
        assertEquals(p.id,imported.item.id);assertEquals(p.name,imported.item.name)
    }
    @Test fun rejectsCaseCollidingNames() {
        val s=store();assertThrows(IllegalArgumentException::class.java){s.import(ByteArrayInputStream(zip("A.txt" to json("a"),"a.txt" to json("b"))),"x.zip")}
    }
    @Test fun rejectsJsonRecursionBeforeParsing() {
        val s=store();val document="[".repeat(80)+"0"+"]".repeat(80)
        assertThrows(IllegalArgumentException::class.java){s.import(ByteArrayInputStream(zip("Localize/jp/JP_UI.json" to json(document))),"deep.zip")}
    }
    @Test fun disabledModDoesNotScanGameStorageOrCreateActivation() {
        val s=store();val result=ModActivation(s).prepare(mapOf("missing" to s.root.resolve("never-created")),"1")
        assertEquals(0,result.packages);assertFalse(Files.exists(s.root.resolve("active.json")))
    }
    @Test fun textActivationPreservesUnknownIdsAndNumericValues() {
        val s=store();val p=s.import(ByteArrayInputStream(zip("Localize/jp/JP_UI.json" to json("{\"dataList\":[{\"id\":1,\"content\":\"自定义\",\"power\":999},{\"id\":2,\"content\":\"不能串词\"}]}"))),"text.zip").item
        s.select(p.id,true);ModActivation(s).prepare(emptyMap(),"1");val runtime=requireNotNull(ModRuntime.open(s.root))
        val output=requireNotNull(runtime.translate("EN_UI","{\"dataList\":[{\"id\":1,\"content\":\"original\",\"power\":5},{\"id\":3,\"content\":\"untouched\"}]}"))
        assertTrue(output.contains("自定义"));assertTrue(output.contains("untouched"));assertFalse(output.contains("999"));assertFalse(output.contains("不能串词"))
        assertNull(runtime.translate("EN_Other","{\"dataList\":[{\"id\":1,\"content\":\"original\"}]}"))
    }
    // Bounded test FEV frame with distinguishable data, not a playable bank.
    private fun testBank(v: Int): ByteArray =
        java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
            put(json("RIFF")); putInt(36); put(json("FEV "))
            put(json("FMT ")); putInt(8); putInt(142); putInt(140)
            put(json("LIST")); putInt(8); put(json("PROJ")); putInt(v)
        }.array()

    @Test fun renamedWaveDoesNotImportAsBankOrPublishSelection() {
        val s = store()
        val error = assertThrows(IllegalArgumentException::class.java) {
            s.import(ByteArrayInputStream(zip("test.bank" to json("RIFF0000WAVE"))), "test.bank")
        }
        assertTrue(error.message.orEmpty().contains("WAV"))
        assertTrue(s.list().isEmpty())
        assertFalse(Files.exists(s.root.resolve("active.json")))
    }

    @Test fun fontRolesRoundTripAndCorruptionCannotReplaceBundledFont() {
        val s=store()
        val path=java.nio.file.Paths.get("src/main/assets/runtime/ChineseFont.ttf")
        val body=s.import(Files.newInputStream(path),"正文.TTF").item
        val title=s.import(java.io.SequenceInputStream(Files.newInputStream(path),
            ByteArrayInputStream(ByteArray(4))),"标题.ttf").item
        assertNotEquals(body.id,title.id)
        val output=ByteArrayOutputStream()
        s.export(body.id,output)
        assertTrue(s.import(output.toByteArray().inputStream(),"正文.bybus-mod.zip").duplicate)
        s.select(body.id,true)
        s.setFontRoles(title.id,GameFonts.TITLE)
        assertEquals(mapOf(body.id to GameFonts.BODY,title.id to GameFonts.TITLE),
            ModStore(s.root).list().associate { it.id to it.fontRoles })
        assertEquals(0,ModActivation(s).prepare(emptyMap(),"1").files)
        val dir=temporary.newFolder().toPath()
        val builtin=Files.write(dir.resolve("ChineseFont-a56a06f1.ttf"),byteArrayOf(1,2,3))
        val pointer=dir.resolve("bybus-fonts.txt")
        assertTrue(GameFonts.prepare(s,dir))
        val names=Files.readAllLines(pointer)
        assertEquals(listOf(body,title).map { "bybus-${it.font!!.sha256}.ttf" },names)
        s.resetFonts()
        assertTrue(GameFonts.prepare(s,dir,live=true))
        assertFalse(Files.exists(pointer))
        assertTrue(names.all { Files.isRegularFile(dir.resolve(it)) })
        s.select(body.id,true)
        s.setFontRoles(title.id,GameFonts.TITLE)
        assertTrue(GameFonts.prepare(s,dir,live=true))
        Files.write(s.assetPath(title,title.font!!),byteArrayOf(3))
        assertFalse(GameFonts.prepare(s,dir,live=true))
        assertEquals(names,Files.readAllLines(pointer))
        assertFalse(GameFonts.prepare(s,dir))
        assertEquals(listOf(names[0],"-"),Files.readAllLines(pointer))
        assertFalse(Files.exists(dir.resolve(names[1])))
        s.resetFonts()
        assertFalse(s.list().any { it.enabled })
        assertTrue(GameFonts.prepare(s,dir))
        assertFalse(Files.exists(pointer))
        assertFalse(Files.exists(dir.resolve(names[0])))
        assertArrayEquals(byteArrayOf(1,2,3),Files.readAllBytes(builtin))
        s.select(body.id,true)
        s.disableAll()
        assertTrue(s.list().all { it.fontRoles==0 && !it.enabled })
        s.remove(title.id) {}
        assertEquals(body.id,s.list().single().id)
    }

    @Test fun truncatedFontDoesNotEnterTheLibrary() {
        val s = store()
        val error = assertThrows(IllegalArgumentException::class.java) {
            s.import(ByteArrayInputStream(byteArrayOf(0, 1, 0, 0)), "mock.ttf")
        }
        assertTrue(error.message.orEmpty().contains("独立字体"))
        assertTrue(s.list().isEmpty())
    }

    @Test fun brokenEnableKeepsPreviousActivationAndOriginalResource() {
        val s=store();val p=s.import(ByteArrayInputStream(zip("Localize/jp/JP_UI.json" to json("{\"dataList\":[{\"id\":1,\"content\":\"正常\"}]}"))),"text.zip").item
        s.select(p.id,true);ModActivation(s).prepare(emptyMap(),"1");val before=Files.readAllBytes(s.root.resolve("active.json"))
        val bank=s.import(ByteArrayInputStream(zip("missing.bank" to testBank(0))),"bank.zip").item;s.select(bank.id,true)
        assertThrows(IllegalArgumentException::class.java){ModActivation(s).prepare(emptyMap(),"1")}
        assertArrayEquals(before,Files.readAllBytes(s.root.resolve("active.json")))
    }
    @Test fun bankActivationRebindsAfterResourceMoveEvenWhenBytesAreUnchanged() {
        val s=store()
        val game=temporary.newFolder().toPath()
        val first=Files.createDirectories(game.resolve("old").resolve("Assets"))
        val newRoot=Files.createDirectories(game.resolve("new").resolve("Assets"))
        val original=Files.write(first.resolve("test.bank"),testBank(0))
        val p=s.import(ByteArrayInputStream(zip("test.bank" to testBank(1))),"audio.zip").item
        s.select(p.id,true)
        val plan=ModActivation(s)
        val firstId=plan.prepare(mapOf("assets" to first),"1").generation
        val moved=Files.copy(original,newRoot.resolve("test.bank"))
        val secondId=plan.prepare(mapOf("assets" to newRoot),"1").generation
        assertNotEquals(firstId,secondId)
        Files.delete(original)
        val patched=requireNotNull(ModRuntime.open(s.root)?.resolve(moved.toString().replace('\\','/'),"bank"))
        assertArrayEquals(testBank(1),Files.readAllBytes(java.nio.file.Paths.get(patched)))
        assertArrayEquals(testBank(0),Files.readAllBytes(moved))
    }
    @Test fun bankActivationRevalidatesTimestampAndDigestAtTheSameVersion() {
        val s=store()
        val root=Files.createDirectories(temporary.newFolder().toPath().resolve("Assets"))
        val original=Files.write(root.resolve("test.bank"),testBank(0))
        val p=s.import(ByteArrayInputStream(zip("test.bank" to testBank(1))),"audio.zip").item
        s.select(p.id,true)
        val plan=ModActivation(s)
        val roots=mapOf("assets" to root)
        val first=plan.prepare(roots,"1").generation
        val modified=java.nio.file.attribute.FileTime.fromMillis(Files.getLastModifiedTime(original).toMillis()+60000)
        Files.setLastModifiedTime(original,modified)
        val rebound=plan.prepare(roots,"1").generation
        assertNotEquals(first,rebound)
        assertEquals(rebound,plan.prepare(roots,"1").generation)
        Files.write(original,testBank(2))
        Files.setLastModifiedTime(original,modified)
        val recalculated=plan.prepare(roots,"1").generation
        assertNotEquals(rebound,recalculated)
        assertNotNull(ModRuntime.open(s.root)?.resolve(original.toString().replace('\\','/'),"bank"))
        assertArrayEquals(testBank(2),Files.readAllBytes(original))
    }
    @Test fun coldLaunchTemporarilyBypassesAnInvalidSelectionAndRecoversAutomatically() {
        val s=store()
        val root=Files.createDirectories(temporary.newFolder().toPath().resolve("Assets"))
        val original=Files.write(root.resolve("test.bank"),testBank(0))
        val p=s.import(ByteArrayInputStream(zip("test.bank" to testBank(1))),"audio.zip").item
        s.select(p.id,true)
        val roots=mapOf("assets" to root)
        val plan=ModActivation(s)
        assertTrue(plan.prepareForLaunch(roots,"1"))
        val oldId=ModStore.readObject(s.root.resolve("active.json")).getString("generation")
        Files.delete(original)
        assertFalse(plan.prepareForLaunch(roots,"2"))
        assertNull(ModRuntime.open(s.root))
        assertTrue(plan.launchSkipped())
        assertTrue(s.list().single().enabled)
        assertTrue(Files.isDirectory(s.root.resolve("generations").resolve(oldId)))
        Files.write(original,testBank(2))
        assertTrue(plan.prepareForLaunch(roots,"2"))
        assertFalse(plan.launchSkipped())
        assertNotNull(ModRuntime.open(s.root)?.resolve(original.toString().replace('\\','/'),"bank"))
        assertArrayEquals(testBank(2),Files.readAllBytes(original))
    }
    @Test fun coldLaunchIsolatesMissingSourcesAndDependentsOnlyAndRetriesNextTime() {
        val s = store()
        val root = Files.createDirectories(temporary.newFolder().toPath().resolve("Assets"))
        val audio = s.import(ByteArrayInputStream(zip("test.bank" to testBank(1))), "audio.zip").item
        fun content(text: String) = """{"dataList":[{"id":1,"content":"$text"}]}"""
        val good = s.import(ByteArrayInputStream(zip("Localize/jp/JP_UI.json" to json(content("good")))), "good.zip").item
        val manifest = """{"schema":1,"name":"dependent","dependencies":["${audio.id}"],"assets":[{"kind":"TEXT","target":"jp/JP_UI.json","file":"text.json"}]}"""
        val linked = s.import(ByteArrayInputStream(zip("bybus-mod.json" to json(manifest),
            "text.json" to json(content("linked")))), "linked.zip").item
        listOf(good, audio, linked).forEach { s.select(it.id, true) }
        val loader = ModActivation(s)
        val roots = mapOf("assets" to root)
        fun result() = ModRuntime.open(s.root)!!.translate("JP_UI", content("original"))!!
        assertTrue(runCatching { loader.prepare(roots, "1") }.isFailure)
        repeat(2) {
            assertTrue(loader.prepareForLaunch(roots, "1"))
            assertTrue(result().contains("good"))
            assertEquals(2, loader.launchOmitted())
            assertTrue(s.list().all { it.enabled })
        }
        Files.write(root.resolve("test.bank"), testBank(0))
        assertTrue(loader.prepareForLaunch(roots, "1"))
        assertEquals(0, loader.launchOmitted())
        assertTrue(result().contains("linked"))
    }

    @Test fun priorityChangesTakeEffectOnlyAfterCommit() {
        val s=store();fun add(value:String):ModStore.Package=s.import(ByteArrayInputStream(zip("Localize/jp/JP_UI.json" to json("{\"dataList\":[{\"id\":1,\"content\":\"$value\"}]}"))),"$value.zip").item
        val a=add("甲");val b=add("乙");s.select(a.id,true);s.select(b.id,true)
        val plan=ModActivation(s);assertEquals(1,plan.conflicts().size);plan.prepare(emptyMap(),"1")
        val input="{\"dataList\":[{\"id\":1,\"content\":\"original\"}]}"
        val old=requireNotNull(ModRuntime.open(s.root));assertTrue(old.translate("JP_UI",input)!!.contains("乙"))
        s.move(a.id,1);plan.prepare(emptyMap(),"1");assertTrue(ModRuntime.open(s.root)!!.translate("JP_UI",input)!!.contains("甲"))
        assertTrue(old.translate("JP_UI",input)!!.contains("乙"))
    }
    @Test fun failedSelectionOrDependencyRemovalRestoresSelectedPackages() {
        val s=store()
        val base=s.import(ByteArrayInputStream(zip("Localize/jp/JP_UI.json" to json("{\"dataList\":[{\"id\":1,\"content\":\"base\"}]}"))),"base.zip").item
        val manifest="""{"schema":1,"name":"dependent","dependencies":["${base.id}"],"assets":[{"kind":"TEXT","target":"jp/JP_UI.json","file":"text.json"}]}"""
        val dependent=s.import(ByteArrayInputStream(zip("bybus-mod.json" to json(manifest),"text.json" to json("{\"dataList\":[{\"id\":1,\"content\":\"dependent\"}]}"))),"dependent.zip").item
        val plan=ModActivation(s);s.select(base.id,true);s.select(dependent.id,true);plan.prepare(emptyMap(),"1")
        val before=Files.readAllBytes(s.root.resolve("active.json"))
        assertThrows(IllegalArgumentException::class.java){s.changeSelection({s.select(base.id,false)},{plan.prepare(emptyMap(),"1")})}
        assertTrue(s.list().all{it.enabled});assertArrayEquals(before,Files.readAllBytes(s.root.resolve("active.json")))
        assertThrows(IllegalArgumentException::class.java){s.remove(base.id){plan.prepare(emptyMap(),"1")}}
        assertEquals(2,s.list().size);assertTrue(s.list().all{it.enabled});assertArrayEquals(before,Files.readAllBytes(s.root.resolve("active.json")))
        s.remove(dependent.id){plan.prepare(emptyMap(),"1")}
        assertEquals(base.id,s.list().single().id)
        assertTrue(ModRuntime.open(s.root)!!.translate("JP_UI","{\"dataList\":[{\"id\":1,\"content\":\"original\"}]}")!!.contains("base"))
    }
    @Test fun tamperedPackageFailsBeforeActivation() {
        val s=store();val p=s.import(ByteArrayInputStream(zip("Localize/jp/JP_UI.json" to json("{\"dataList\":[]}"))),"x.zip").item
        Files.write(s.packages.resolve(p.id).resolve(p.assets.first().file),json("{}"));s.select(p.id,true)
        assertThrows(IllegalArgumentException::class.java){ModActivation(s).prepare(emptyMap(),"1")}
    }
    @Test fun unityArchiveRoundTripsMultipleEntriesAndRejectsTruncation() {
        val bundle=UnityArchive.Bundle(8,"5.x.x","6000.0.37f1",listOf(UnityArchive.Entry("CAB-a",4,ByteArray(170000){(it%251).toByte()}),UnityArchive.Entry("CAB-a.resS",0,json("stream"))))
        val bytes=UnityArchive.write(bundle);val result=UnityArchive.read(bytes)
        assertEquals(bundle.engine,result.engine);bundle.entries.zip(result.entries).forEach{(a,b)->assertEquals(a.name,b.name);assertArrayEquals(a.bytes,b.bytes)}
        assertThrows(IllegalArgumentException::class.java){UnityArchive.read(bytes.copyOf(bytes.size-1))}
    }
    @Test fun serializedPatchesKeepOriginalShaderAndUnmodifiedObjects() {
        val source=serialized();val before=UnityArchive.Serialized(source)
        val after=UnityArchive.Serialized(before.patch(listOf(UnityArchive.Patch(1,0,json("new texture name")),UnityArchive.Patch(2,1,json("windows shader")))))
        fun get(file:UnityArchive.Serialized,id:Long):String {val row=file.objects.single{it.pathId==id};return String(file.input,row.start,row.size)}
        assertEquals("new texture name",get(after,1));assertEquals("android shader",get(after,2));assertEquals(13,after.platform)
        assertThrows(IllegalArgumentException::class.java){before.patch(listOf(UnityArchive.Patch(1,1,json("bad type"))))}
    }
    @Test fun clonedEffectComponentsRequireTheExactTypeAndScriptReference() {
        val bytes=serialized(mono=true)
        val base=UnityArchive.Serialized(bytes)
        fun bundle(cab:ByteArray)=UnityArchive.Bundle(8,"5.x.x","6000.0.37f1",listOf(UnityArchive.Entry("CAB-fx",4,cab)))
        fun adapted(script:String,index:Int=0):UnityArchive.Serialized {
            val extra=UnityArchive.Patch(3,index,json("A".repeat(16)+script+"new"))
            val result=UnityArchive.adapt(bundle(bytes),bundle(base.patch(listOf(extra))))
            return UnityArchive.Serialized(result.entries.single().bytes)
        }
        assertEquals(0,adapted("B".repeat(12)).objects.single{it.pathId==3L}.type)
        assertThrows(IllegalArgumentException::class.java){adapted("Z".repeat(12))}
        assertThrows(IllegalArgumentException::class.java){adapted("B".repeat(12),1)}
    }

    @Test fun sidecarIsRetainedUntilTheLastReferenceIsGone() {
        val cab=serialized()
        val side=UnityArchive.Entry("CAB-fx.resS",0,ByteArray(96))
        val original=UnityArchive.Bundle(8,"5.x.x","6000.0.37f1",listOf(UnityArchive.Entry("CAB-fx",4,cab),side))
        fun repack(text:String):UnityArchive.Bundle {
            val mod=UnityArchive.Serialized(cab).patch(listOf(UnityArchive.Patch(1,0,json(text))))
            return UnityArchive.adapt(original,original.copy(entries=listOf(UnityArchive.Entry("CAB-fx",4,mod))))
        }
        assertEquals(1,repack("inline").entries.size)
        assertEquals(2,repack("archive:/CAB-fx/CAB-fx.resS").entries.size)
        assertEquals(2,repack("archive:/CAB-fx/CAB-fx.RESS").entries.size)
    }

    @Test fun extraShaderAliasesMustCopyOriginalAndroidBytes() {
        val bytes=serialized()
        val base=UnityArchive.Serialized(bytes)
        val shader=json("android shader")
        val output=base.patch(listOf(UnityArchive.Patch(3,1,shader)))
        val source=UnityArchive.Bundle(8,"5.x.x","6000.0.37f1",listOf(UnityArchive.Entry("CAB-fx",4,bytes)))
        fun adapt()=UnityArchive.adapt(source,source.copy(entries=listOf(UnityArchive.Entry("CAB-fx",4,output))))
        val entries=UnityArchive.Serialized(adapt().entries.single().bytes)
        val alias=entries.objects.single{it.pathId==3L}
        assertArrayEquals(shader,entries.input.copyOfRange(alias.start,alias.start+alias.size))
        output[UnityArchive.Serialized(output).objects.single{it.pathId==3L}.start]=0
        assertThrows(IllegalArgumentException::class.java){adapt()}
    }

    @Test fun dxtOneAndFiveDecodeColorsAlphaAndPartialEdges() {
        val red=byteArrayOf(0,0xf8.toByte(),0,0,0,0,0,0)
        val rgba=UnityTexture.decodeDxt(red,3,2,1,false);assertEquals(24,rgba.size)
        for(i in rgba.indices step 4)assertArrayEquals(byteArrayOf(0xff.toByte(),0,0,0xff.toByte()),rgba.copyOfRange(i,i+4))
        val alpha=byteArrayOf(127,0,0,0,0,0,0,0)+red
        val bc3=UnityTexture.decodeDxt(alpha,4,4,1,true);assertEquals(127,bc3[3].toInt())
        assertThrows(IllegalArgumentException::class.java){UnityTexture.decodeDxt(red,8,8,1,false)}
    }
    @Test fun windowsBundleAdaptationRestoresAndroidShader() {
        val base=UnityArchive.Bundle(8,"5.x.x","6000.0.37f1",listOf(UnityArchive.Entry("CAB-base",4,serialized())))
        val modified=UnityArchive.Serialized(serialized()).patch(listOf(UnityArchive.Patch(1,0,json("mod texture"))))
        val serial=UnityArchive.Serialized(modified);ByteBuffer.wrap(modified).order(ByteOrder.LITTLE_ENDIAN).putInt(serial.platformAt,19)
        val incoming=base.copy(entries=listOf(UnityArchive.Entry("CAB-pc",4,modified)))
        val adapted=UnityArchive.adapt(base,incoming);assertEquals("CAB-base",adapted.entries.single().name)
        assertEquals(13,UnityArchive.Serialized(adapted.entries.single().bytes).platform)
    }
    @Test fun textureConversionUsesFieldTreeAndRewritesImageMetadata() {
        val strings=ByteArrayOutputStream()
        fun node(name:String,level:Int=1,size:Int=4,flags:Int=0,meta:Int=0):UnityTypeTree.Node {
            val at=strings.size();strings.write(json(name+"\u0000"));return UnityTypeTree.Node(level,flags,0,at,size,meta)
        }
        val nodes=listOf(node("Texture2D",0,-1),node("m_Width"),node("m_Height"),node("m_CompleteImageSize"),node("m_TextureFormat"),node("m_MipCount"),
            node("image data",1,-1,1,0x4000),node("size",2),node("data",2,1),node("m_StreamData",1,16))
        val raw=ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN)
        listOf(4,4,8,10,1,8).forEach{raw.putInt(it)};raw.put(byteArrayOf(0,0xf8.toByte(),0,0,0,0,0,0))
        val tree=UnityTypeTree(nodes,strings.toByteArray());val converted=UnityTexture.normalize(raw.array(),tree,true)
        val result=ByteBuffer.wrap(converted).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(4,result.getInt(12));assertEquals(64,result.getInt(8));assertEquals(64,result.getInt(20));assertEquals(104,converted.size)
        assertEquals(255,converted[24].toInt()and 255)
        assertThrows(IllegalArgumentException::class.java){UnityTypeTree(listOf(node("bad",65)),strings.toByteArray())}
    }
    @Test fun readsSparseUnityStreamLargerThanHalfAGigabyteWithoutWholeFileAllocation() {
        val cab = serialized()
        val engine = "6000.0.37f1"
        val id = "CAB-sparse"
        val stub = UnityArchive.write(UnityArchive.Bundle(8, "5.x.x", engine, listOf(
            UnityArchive.Entry(id,4,cab), UnityArchive.Entry("$id.resS",0,byteArrayOf(0))
        )))
        val header = ByteBuffer.wrap(stub)
        val sizeField = 8 + 4 + 6 + engine.length + 1
        val info = (sizeField + 20 + 15) / 16 * 16
        val body = stub.size - cab.size - 1
        fun archive(streamBytes: Int): java.nio.file.Path {
            val total = cab.size + streamBytes
            header.putLong(sizeField, body.toLong()+total)
            header.putInt(info+20,total).putInt(info+24,total)
            header.putLong(info+34+21+id.length+8, streamBytes.toLong())
            val path = temporary.root.toPath().resolve("sparse-$total")
            java.nio.channels.FileChannel.open(path, java.nio.file.StandardOpenOption.CREATE_NEW,
                java.nio.file.StandardOpenOption.SPARSE,java.nio.file.StandardOpenOption.WRITE).use { out ->
                val data=ByteBuffer.wrap(stub)
                while (data.hasRemaining()) out.write(data)
                out.write(ByteBuffer.wrap(byteArrayOf(99)), body.toLong()+total-1)
            }
            return path
        }
        val n = 600 * 1024 * 1024
        val path = archive(n)
        UnityArchive.checkFile(path)
        assertEquals(n.toLong()+cab.size, UnityArchive.expandedSize(path))
        java.io.RandomAccessFile(path.toFile(),"r").use {
            val source = UnityArchive.Source(it)
            assertEquals("original text",String(source.bytes(source.objects.getValue(1L))))
            assertArrayEquals(byteArrayOf(0,99),source.texture("$id.resS",n-2L,2))
            assertThrows(IllegalArgumentException::class.java) { source.texture("$id.resS",n-1L,2) }
        }
        assertThrows(IllegalArgumentException::class.java) { UnityArchive.checkFile(archive(1024*1024*1024)) }
        assertTrue(UnityArchive.rewriteByteBudget() <= 64L*1024*1024)
    }

    private fun serialized(mono:Boolean=false):ByteArray {
        val meta=ByteArrayOutputStream()
        fun n(value:Long,size:Int=4){val b=ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);if(size==8)b.putLong(value)else b.putInt(value.toInt());meta.write(b.array())}
        meta.write(json("6000.0.37f1\u0000"));n(13);meta.write(0);n(2)
        if(mono)repeat(2){n(114);meta.write(ByteArray(3+16+16))}
        else listOf(49,48).forEach{n(it.toLong());meta.write(ByteArray(3+16))}
        n(2);while((48+meta.size())%4!=0)meta.write(0)
        val strings=if(mono)listOf("A".repeat(16)+"B".repeat(12),"A".repeat(16)+"C".repeat(12))
            else listOf("original text","android shader")
        var start=0
        strings.forEachIndexed{i,s->n((i+1).toLong(),8);n(start.toLong(),8);n(s.length.toLong());n(i.toLong());start=(start+s.length+7)/8*8}
        repeat(4){n(0)}
        val dataAt=(48+meta.size()+15)/16*16;val out=ByteArray(dataAt+start)
        val h=ByteBuffer.wrap(out);h.putInt(8,22);h.putInt(20,meta.size());h.putLong(24,out.size.toLong());h.putLong(32,dataAt.toLong())
        meta.toByteArray().copyInto(out,48);start=dataAt;strings.forEach{json(it).copyInto(out,start);start=(start+it.length+7)/8*8}
        return out
    }
}
