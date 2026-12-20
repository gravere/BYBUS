package com.example.limbuszhcn.mods

import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.zip.ZipFile
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Offline bridge fixture, not a way to install a subset of the original Mod. */
class LeNoirCompanionWireReplayTest {
    @get:Rule val temp=TemporaryFolder()

    private data class PairId(val cache:String,val author:String,val android:String,val sha:String,val changed:Int)
    private val pairs=listOf(
        PairId("558c071154fc23446f3f1b393f9b99e8","79e9e61953cd44fa8cf981b030499832",
            "0279690c48c23323414078a39f1e81b4","6f3cd7a2ab4a2ab5bc2049b133c248342803e812500669467c30fcaf421cdcb6",31),
        PairId("7f569558557f7c7d12be380ac0a0a464","4544154b8499f7cd20bd507f4cea7990",
            "ca513604a134acde4954b62d6a930bfa","318a2ac3985069412bd22e3d9173e6bc9449f96a9e5984721a6ee6495df02140",27)
    )

    private val main=PairId("a5ea16604ab6baf0071278f2ed5adbfd","5525911015a6c418be213c6f5842311b",
        "76464dacb02cd1538205a05809a4014a","66f1e1e2639a79790144a9527b29f0ebfaba491981cd803bec6d17a7a61f6131",0)

    private class SourceFields(source:UnityArchive.Source,row:UnityArchive.ObjectInfo) {
        private val bytes=source.bytes(row)
        private val buffer=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        private val nested=mutableListOf<Pair<String,IntRange>>()
        private val top=source.table.trees[row.type]!!.fields(bytes,true){name,range->nested+=name to range}
        fun field(name:String,start:IntRange?=null):IntRange =
            if(start==null)top.getValue(name) else nested.single {
                it.first==name && it.second.first>=start.first && it.second.last<=start.last
            }.second
        fun curve(name:String):List<Float> {
            val span=field(name,field("InitialModule"))
            return listOf(buffer.getInt(field("minMaxState",span).first).toFloat(),
                buffer.getFloat(field("scalar",span).first),buffer.getFloat(field("minScalar",span).first))
        }
        fun vector(span:IntRange):List<Float> = (0..2).map { buffer.getFloat(span.first+it*4) }
        fun dimensions():Float = buffer.get(field("size3D",field("InitialModule")).first).toFloat()
        fun owner():Long {
            val span=field("m_GameObject")
            assertEquals(0,buffer.getInt(span.first))
            return buffer.getLong(span.first+4).also{assertNotEquals(0L,it)}
        }
    }

    private fun bits(list:List<Float>)=list.map(Float::toRawBits)

    /** Independent field readback: before comes from the installed Android CAB,
     * after comes from the untouched author payload, never from extracted STYLE. */
    private fun expected(a:SourceFields,b:SourceFields,clazz:Int):Map<String,List<Float>> {
        val fields=linkedMapOf<String,List<Float>>()
        fun change(key:String,old:List<Float>,next:List<Float>) {
            if(bits(old)!=bits(next))fields[key]=old+next
        }
        if(clazz==4) {
            change("local_position",a.vector(a.field("m_LocalPosition")),b.vector(b.field("m_LocalPosition")))
        } else {
            assertEquals(198,clazz)
            val dimensions=listOf(a.dimensions(),b.dimensions())
            for((name,key) in listOf("startSize" to "size_x","startSizeY" to "size_y","startSizeZ" to "size_z"))
                change(key,a.curve(name),b.curve(name))
            if(fields.isNotEmpty() || bits(dimensions.take(1))!=bits(dimensions.drop(1)))
                fields["size_3d"]=dimensions
            change("shape_position",a.vector(a.field("m_Position",a.field("ShapeModule"))),
                b.vector(b.field("m_Position",b.field("ShapeModule"))))
        }
        assertTrue("An authored object must have required properties",fields.isNotEmpty())
        return fields
    }

    private fun extractPair(archive:Path,dest:Path,pair:PairId):InstallerBundles.Entry {
        val (patched,original)=ZipFile(archive.toFile()).use { zip ->
            listOf("Installation","Uninstallation").map { role ->
                val suffix="/Assets/$role/${pair.cache}/${pair.author}/__data"
                val entry=zip.entries().asSequence().single{!it.isDirectory&&it.name.endsWith(suffix)}
                val name=ModStore.safePath(entry.name)
                val file=dest.resolve(name).normalize()
                require(file.startsWith(dest));Files.createDirectories(file.parent)
                zip.getInputStream(entry).use{Files.copy(it,file)}
                name
            }
        }
        return InstallerBundles.Entry(patched,pair.author,original)
    }

    @Test fun unchangedLeNoirSiblingWithExactlyMatchingStockValuesBlocksTheRule() {
        val archive=System.getenv("BYBUS_LENOIR_PACK")?.let(Path::of)
        assumeTrue("Original LeNoir is optional",archive!=null)
        requireNotNull(archive)
        val zipSha="6555483906c044a9d78b1bbcf595c5eb744702df52bdb048e05a62514966bfac"
        assertEquals(zipSha,ModStore.digest(archive))
        val dest=temp.newFolder().toPath()
        val entry=extractPair(archive,dest,pairs.last())
        val path="Fx_Mon_Cp10_LanoirCaptain_Buff_NoirShieldPiece_Team_2/pivot/Shield_1"
        val victim=-1130570071589430386L
        val sibling=-7446384868693812338L
        val original=dest.resolve(entry.reference!!)
        val authored=dest.resolve(entry.path)
        val originalVictim=RandomAccessFile(original.toFile(),"r").use{file->
            val source=UnityArchive.Source(file)
            val x=source.objects.getValue(victim)
            val y=source.objects.getValue(sibling)
            val a=SourceFields(source,x);val b=SourceFields(source,y)
            assertEquals(198,x.classId);assertEquals(198,y.classId);assertNotEquals(a.owner(),b.owner())
            assertEquals(a.dimensions(),b.dimensions())
            for(key in listOf("startSize","startSizeY","startSizeZ"))
                assertEquals(bits(a.curve(key)),bits(b.curve(key)))
            source.bytes(x)
        }
        val bundle=UnityArchive.read(Files.readAllBytes(authored))
        val main=bundle.entries.indexOfFirst{it.name.startsWith("CAB-")&&!it.name.endsWith(".resS")}
        assertTrue(main>=0)
        val oldEntry=bundle.entries[main]
        val edited=oldEntry.bytes.copyOf()
        val table=UnityArchive.Serialized(edited)
        val row=table.objects.single{it.pathId==victim}
        assertEquals(originalVictim.size,row.size)
        assertFalse(originalVictim.contentEquals(edited.copyOfRange(row.start,row.start+row.size)))
        originalVictim.copyInto(edited,row.start)
        val changed=bundle.entries.toMutableList()
        changed[main]=oldEntry.copy(bytes=edited)
        val scratch="fixture-only-restore-one-sibling.bundle"
        Files.write(dest.resolve(scratch),UnityArchive.write(bundle.copy(entries=changed)))
        val e=assertThrows(PortableSkin.Incomplete::class.java) {
            PortableSkin.particleCompanion(dest,entry.copy(path=scratch))
        }
        assertTrue(e.message.orEmpty(),e.message.orEmpty().contains(path))
        assertEquals(zipSha,ModStore.digest(archive))
    }

    @Test fun realAppWireCarriesEveryVerifiedAndroidAndAuthorProperty() {
        val archive=System.getenv("BYBUS_LENOIR_PACK")?.let(Path::of)
        val stock=System.getenv("BYBUS_LENOIR_ANDROID_STOCK")?.let(Path::of)
        assumeTrue("Original LeNoir and verified b511 Android bases are optional",archive!=null&&stock!=null)
        requireNotNull(archive);requireNotNull(stock)
        val zipSha="6555483906c044a9d78b1bbcf595c5eb744702df52bdb048e05a62514966bfac"
        assertEquals(zipSha,ModStore.digest(archive))
        val dest=temp.newFolder().toPath()
        val groups=JSONArray()
        val companionPatches=linkedMapOf<InstallerBundles.Entry,JSONObject>()
        val androidGraphs=mutableListOf<Pair<InstallerBundles.Entry,ParticleCompanionOwners.Inventory>>()
        val cases=linkedMapOf<String,Map<String,List<Float>>>()
        var additionalOwners=0
        for(pair in pairs) {
            val android=stock.resolve("${pair.cache}/${pair.android}/__data")
            assertEquals(pair.sha,ModStore.digest(android))
            val entry=extractPair(archive,dest,pair)
            val patched=entry.path;val original=requireNotNull(entry.reference)
            val patch=requireNotNull(PortableSkin.particleCompanion(dest,entry))
            groups.put(patch);companionPatches[entry]=patch
            RandomAccessFile(android.toFile(),"r").use{androidFile->
            RandomAccessFile(dest.resolve(original).toFile(),"r").use{originalFile->
            RandomAccessFile(dest.resolve(patched).toFile(),"r").use{patchedFile->
                val from=UnityArchive.Source(androidFile)
                val rollback=UnityArchive.Source(originalFile)
                val author=UnityArchive.Source(patchedFile)
                assertEquals(13,from.table.platform)
                assertEquals(19,rollback.table.platform)
                assertEquals(19,author.table.platform)
                assertEquals(from.cabName,rollback.cabName)
                assertEquals(from.cabName,author.cabName)
                assertArrayEquals(rollback.table.externalTable(),from.table.externalTable())
                assertArrayEquals(rollback.table.externalTable(),author.table.externalTable())
                val allChanged=author.objects.values.filter{
                    !author.bytes(it).contentEquals(rollback.bytes(rollback.objects.getValue(it.pathId)))
                }.map{it.pathId}.toSet()
                assertEquals(pair.changed,allChanged.size)
                val accounted=hashSetOf<Long>()
                val mobileOwners=ParticleCompanionOwners.scan(from)
                androidGraphs+=entry to mobileOwners
                val nodes=patch.getJSONArray("node_overrides")
                for(i in 0 until nodes.length()) {
                    val node=nodes.getJSONObject(i)
                    val refs=node.getJSONArray("source_objects")
                    val byOwner=linkedMapOf<Long,MutableMap<String,List<Float>>>()
                    val ownRefs=linkedMapOf<Long,MutableSet<Long>>()
                    for(j in 0 until refs.length()) {
                        val ref=refs.getString(j).toLong()
                        assertTrue(accounted.add(ref));assertTrue(ref in allChanged)
                        val a=from.objects.getValue(ref);val b=author.objects.getValue(ref)
                        val o=rollback.objects.getValue(ref)
                        assertEquals(o.classId,a.classId);assertEquals(o.classId,b.classId)
                        assertEquals(o.type,a.type);assertEquals(o.type,b.type)
                        assertArrayEquals(rollback.bytes(o),from.bytes(a))
                        val androidFields=SourceFields(from,a);val authorFields=SourceFields(author,b)
                        assertEquals(androidFields.owner(),authorFields.owner())
                        val fields=byOwner.getOrPut(androidFields.owner()){linkedMapOf()}
                        ownRefs.getOrPut(androidFields.owner()){linkedSetOf()}.add(ref)
                        for((k,v) in expected(androidFields,authorFields,a.classId)) {
                            assertFalse("Multiple components on one owner specify $k",fields.containsKey(k));fields[k]=v
                        }
                    }
                    val path=node.getString("path_suffix")
                    val first=byOwner.values.first()
                    val rule=PortableSkin.companionRule(path,node.getJSONObject("particle_exact_v1"))
                    mobileOwners.requireExact(rule,ownRefs)
                    for(fields in byOwner.values)assertEquals(path,first.mapValues{bits(it.value)},fields.mapValues{bits(it.value)})
                    additionalOwners+=byOwner.size-1
                    if(byOwner.size>1)println("LeNoir identical complete rule: $path x${byOwner.size}")
                    assertNull("Ambiguous emitted node $path",cases.put(path,first))
                }
                assertEquals(allChanged,accounted)
            }}}
            assertEquals(pair.sha,ModStore.digest(android))
        }
        val authoredMain=extractPair(archive,dest,main)
        PortableSkin.requireDisjointCompanionScopes(dest,companionPatches.keys.toList()+authoredMain,companionPatches)
        val androidMain=stock.resolve("${main.cache}/${main.android}/__data")
        assertEquals(main.sha,ModStore.digest(androidMain))
        // The main CAB does not inherit any side-CAB particle rule, including
        // a matching suffix under one of its other authored prefab roots.
        RandomAccessFile(androidMain.toFile(),"r").use { file->
            val graph=ParticleCompanionOwners.scan(UnityArchive.Source(file))
            for(patch in companionPatches.values) {
                val nodes=patch.getJSONArray("node_overrides")
                for(i in 0 until nodes.length()) {
                    val node=nodes.getJSONObject(i)
                    graph.requireExact(PortableSkin.companionRule(node.getString("path_suffix"),
                        node.getJSONObject("particle_exact_v1")),emptyMap())
                }
            }
        }
        assertEquals(main.sha,ModStore.digest(androidMain))
        // Each Android companion must also be disjoint from the other CAB's
        // formal suffixes, not just from the other CAB's changed records.
        for((entry,graph) in androidGraphs)for((owner,patch) in companionPatches)if(owner!=entry){
            val nodes=patch.getJSONArray("node_overrides")
            for(i in 0 until nodes.length()) {
                val node=nodes.getJSONObject(i)
                graph.requireExact(PortableSkin.companionRule(node.getString("path_suffix"),
                    node.getJSONObject("particle_exact_v1")),emptyMap())
            }
        }
        assertEquals(46,cases.size)
        assertEquals("Duplicate paths with independent but identical source plans",2,additionalOwners)
        assertEquals(182,cases.values.sumOf{it.size})
        val style=JSONObject().put("shared_bundle_patches",groups)
        SkinEffects.requireCompleteExact(style,"10315")
        ModStore.writeJson(dest.resolve("proof-style.json"),style)
        val runtime=SkinRuntime(dest,JSONArray().put(JSONObject().put("file","proof-style.json")
            .put("kind","STYLE").put("target","10315/style.json")))
        val rows=requireNotNull(runtime.request("skin-fx-index","10315")).lines()
        assertEquals(cases.keys,rows.map{it.split('|')[2]}.toSet())
        val wireFixture=rows.map { row ->
            val (mode,key,path)=row.split('|')
            assertEquals("E",mode)
            val want=cases.getValue(path)
            val live=requireNotNull(runtime.request("skin-fx-spec","10315/$key"))
            val expectedWire=(listOf("exact_v1,1,${want.size}")+want.map{(name,v)->"exact_$name,"+v.joinToString(",")})
                .joinToString("|")
            fun bitsOf(spec:String)=spec.split('|').associate { line->
                val fields=line.split(',')
                fields[0] to fields.drop(1).map{it.toFloat().toRawBits()}
            }
            assertEquals(path,bitsOf(expectedWire),bitsOf(live))
            "$path\t$live\t$expectedWire"
        }
        System.getenv("BYBUS_LENOIR_WIRE_OUT")?.let {
            Files.write(Path.of(it),wireFixture.joinToString("\n",postfix="\n").toByteArray(Charsets.UTF_8),StandardOpenOption.CREATE_NEW)
        }
        assertEquals(zipSha,ModStore.digest(archive))
        println("LeNoir witness: 2 companion CABs, 58 objects, ${cases.size} rules, 182 properties; no cross-CAB alias in the 3 paired resources")
    }
}
