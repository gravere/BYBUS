package com.example.limbuszhcn.mods

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class ParticleExactCompatibilityTest {
    @get:Rule val tmp=TemporaryFolder()
    private fun style(exact:JSONObject, extra:Pair<String,Any>?=null):JSONObject {
        val node=JSONObject().put("path_suffix","fx_test/child").put("particle_exact_v1",exact)
        extra?.let{node.put(it.first,it.second)}
        return JSONObject().put("shared_bundle_patches",JSONArray().put(JSONObject()
            .put("scope_prefabs",JSONArray(listOf("fx_test.prefab")))
            .put("node_overrides",JSONArray().put(node))))
    }
    private fun spec(exact:JSONObject):String? {
        if(exact.keys().asSequence().any { it in setOf("size_x","size_y","size_z") })exact.put("size_3d",JSONArray(listOf(0,0)))
        return SkinEffects(style(exact),"10315"){null}.spec(0)
    }

    @Test fun exactConstantsKeepModeMinAndSize190WithoutLegacyClamping() {
        val value=PortableSkin.exactParticleCurve(0,95f,1f,0,190f,2f)
        assertEquals(listOf(0.0,95.0,1.0,0.0,190.0,2.0),(0 until 6).map { value.getDouble(it) })
        val wire=spec(JSONObject().put("size_z",value))!!
        assertEquals("exact_v1,1,2|exact_size_3d,0,0|exact_size_z,0.0,95.0,1.0,0.0,190.0,2.0",wire)
    }
    @Test fun twoConstantsAndDormantMinSurviveIndependently() {
        val a=PortableSkin.exactParticleCurve(3,10f,2f,3,12f,3f)
        val b=PortableSkin.exactParticleCurve(0,10f,1f,0,10f,2f)
        assertTrue(spec(JSONObject().put("size_x",a).put("size_y",b))!!.contains("exact_size_y,0.0,10.0,1.0,0.0,10.0,2.0"))
    }
    @Test fun curveModesAndInvalidConstantsFailInsteadOfFlattening() {
        for(mode in listOf(1,2,4,-1))assertThrows(PortableSkin.Incomplete::class.java) {
            PortableSkin.exactParticleCurve(mode,1f,0f,0,1f,0f)
        }
        for(value in listOf(-1f,Float.NaN,Float.POSITIVE_INFINITY))assertThrows(PortableSkin.Incomplete::class.java) {
            PortableSkin.exactParticleCurve(0,1f,0f,0,value,0f)
        }
    }
    @Test fun shapeOffsetAndTransformOffsetStayDifferentAndKeepTinyFloatChanges() {
        val v=PortableSkin.exactParticleVector(listOf(0f,1.15f,0f),listOf(0f,1.1500001f,0f))
        val wire=spec(JSONObject().put("shape_position",v).put("local_position",v))!!
        assertTrue(wire.contains("exact_shape_position,"));assertTrue(wire.contains("exact_local_position,"))
        assertNotEquals(v.getDouble(1),v.getDouble(4))
    }
    @Test fun invalidOneRequiredPropertyRejectsEntireNode() {
        val value=PortableSkin.exactParticleCurve(0,1f,0f,0,2f,0f)
        assertNull(spec(JSONObject().put("size_x",value).put("size_z",JSONArray(listOf(1,2)))))
        assertNull(spec(JSONObject().put("size_x",value).put("unknown",value)))
        assertNull(spec(JSONObject().put("size_x",JSONArray(listOf("0",1,0,0,2,0)))))
        assertNull(spec(JSONObject().put("size_x",JSONArray(listOf(0,1,0,0,1e100,0)))))
    }
    @Test fun exactNodeCannotSilentlyMixWithLegacyOrUnscopedOperations() {
        val value=JSONObject().put("size_x",PortableSkin.exactParticleCurve(0,1f,0f,0,2f,0f))
        assertNull(SkinEffects(style(value,"start_size" to 5),"10315"){null}.spec(0))
        val node=JSONObject().put("path_suffix","fx_test/child").put("particle_exact_v1",value)
        assertNull(SkinEffects(JSONObject().put("node_overrides",JSONArray().put(node)),"10315"){null}.spec(0))
    }
    @Test fun unknownChangedCurveBytesAreNotCoveredByItsConstants() {
        val a=ByteArray(20);val b=a.copyOf().apply { this[15]=1 }
        assertThrows(PortableSkin.Incomplete::class.java) {
            PortableSkin.requireCoveredChanges(a,b,listOf(0..3,4..7,8..11),"curve")
        }
    }
    @Test fun extremeValuesAndMissingDimensionalGuardReject() {
        for(x in listOf(256.01f,Float.MAX_VALUE))assertThrows(PortableSkin.Incomplete::class.java) {
            PortableSkin.exactParticleCurve(0,95f,1f,0,x,2f)
        }
        for(x in listOf(64.01f,Float.MAX_VALUE))assertThrows(PortableSkin.Incomplete::class.java) {
            PortableSkin.exactParticleVector(listOf(0f,0f,0f),listOf(x,0f,0f))
        }
        val unguarded=JSONObject().put("size_z",PortableSkin.exactParticleCurve(0,95f,1f,0,190f,2f))
        assertNull(SkinEffects(style(unguarded),"10315"){null}.spec(0))
    }
    @Test fun negativeZeroSurvivesWireAsAFloatNotAFalseChangeToPositiveZero() {
        val v=PortableSkin.exactParticleVector(listOf(0f,0f,0f),listOf(-0.0f,0f,0f))
        val wire=spec(JSONObject().put("shape_position",v))!!
        assertTrue(wire.contains(",-0.0,"))
    }
    @Test fun requiredCompanionOutsideRuntimeScopeCannotBecomePartialImport() {
        val v=JSONObject().put("shape_position",PortableSkin.exactParticleVector(listOf(0f,0f,0f),listOf(0f,1f,0f)))
        val good=style(v)
        SkinEffects.requireCompleteExact(good,"10315")
        val wrong=JSONObject(good.toString())
        wrong.getJSONArray("shared_bundle_patches").getJSONObject(0).put("scope_prefabs",JSONArray(listOf("fx_other.prefab")))
        assertThrows(PortableSkin.Incomplete::class.java){SkinEffects.requireCompleteExact(wrong,"10315")}
        val duplicate=JSONObject().put("shared_bundle_patches",JSONArray(List(2){good.getJSONArray("shared_bundle_patches").getJSONObject(0)}))
        assertThrows(PortableSkin.Incomplete::class.java){SkinEffects.requireCompleteExact(duplicate,"10315")}
        val tooMany=JSONObject().put("shared_bundle_patches",JSONArray(List(17){good.getJSONArray("shared_bundle_patches").getJSONObject(0)}))
        assertThrows(PortableSkin.Incomplete::class.java){SkinEffects.requireCompleteExact(tooMany,"10315")}
    }
    @Test fun sameNamedOwnersCannotBeMergedWhenOnlyTheirOverlapAgrees() {
        val shape=PortableSkin.exactParticleVector(listOf(0f,0f,0f),listOf(.1f,0f,0f))
        val local=PortableSkin.exactParticleVector(listOf(0f,0f,0f),listOf(0f,1f,0f))
        val first=JSONObject().put("shape_position",shape).put("local_position",local)
        val second=JSONObject().put("local_position",local)
        assertThrows(PortableSkin.Incomplete::class.java){PortableSkin.repeatedExactOwners(listOf(first,second))}
        second.put("shape_position",shape)
        assertSame(first,PortableSkin.repeatedExactOwners(listOf(first,second)))
    }

    @Test fun realLeNoirCompanionsCoverEveryChangedObjectAndEveryWireProperty() {
        val archive=System.getenv("BYBUS_LENOIR_PACK")?.let(::File)
        Assume.assumeTrue("Optional original LeNoir community archive",archive?.isFile==true)
        assertEquals("6555483906c044a9d78b1bbcf595c5eb744702df52bdb048e05a62514966bfac",ModStore.digest(archive!!.toPath()))
        val root=System.getenv("BYBUS_LENOIR_EXTRACTED")?.let{File(it).toPath()} ?: tmp.newFolder().toPath()
        val paths=ZipFile(archive).use{zip->zip.entries().asSequence().filterNot{it.isDirectory}.map{e->
            val name=ModStore.safePath(e.name);val dest=root.resolve(name).normalize();require(dest.startsWith(root))
            if(!Files.exists(dest)){Files.createDirectories(dest.parent);zip.getInputStream(e).use{s->Files.newOutputStream(dest).use{s.copyTo(it)}}}
            name
        }.toList()}
        var companions=0;var totalNodes=0;var totalFields=0;var saw190=false;val kinds=mutableSetOf<String>()
        for(pair in InstallerBundles.find(paths)) {
            val patch=PortableSkin.particleCompanion(root,pair) ?: continue
            companions++
            val nodes=patch.getJSONArray("node_overrides");val covered=mutableSetOf<Long>()
            val effect=SkinEffects(JSONObject().put("shared_bundle_patches",JSONArray().put(patch)),"10315"){null}
            for(i in 0 until nodes.length()) {
                val node=nodes.getJSONObject(i);val refs=node.getJSONArray("source_objects")
                for(j in 0 until refs.length())assertTrue(covered.add(refs.getString(j).toLong()))
                val data=node.getJSONObject("particle_exact_v1");val keys=data.keys().asSequence().toSet();kinds+=keys
                val wire=effect.spec(i);assertNotNull("Required node ${node.getString("path_suffix")}",wire)
                val rows=wire!!.split('|');assertEquals(keys.size+1,rows.size)
                assertEquals("exact_v1,1,${keys.size}",rows.first())
                assertEquals(keys.map{"exact_$it"}.toSet(),rows.drop(1).map{it.substringBefore(',')}.toSet())
                for(key in keys){val v=data.getJSONArray(key);if(key!="size_3d"&&key.startsWith("size_")&&v.getDouble(1)==95.0&&v.getDouble(4)==190.0)saw190=true}
                totalFields+=keys.size
            }
            totalNodes+=nodes.length()
            RandomAccessFile(root.resolve(pair.path).toFile(),"r").use{mf->RandomAccessFile(root.resolve(pair.reference!!).toFile(),"r").use{bf->
                val mod=UnityArchive.Source(mf);val base=UnityArchive.Source(bf)
                val changed=mod.table.objects.filter{!mod.bytes(it).contentEquals(base.bytes(base.objects.getValue(it.pathId)))}
                assertEquals(changed.map{it.pathId}.toSet(),covered)
                assertTrue(changed.all{it.classId in setOf(198,4)})
                // The native discovery walks real ParticleSystem ancestors;
                // prove that every changed transform can be reached that way.
                fun fields(o:UnityArchive.ObjectInfo):Pair<ByteBuffer,Map<String,IntRange>> {
                    val bytes=mod.bytes(o);val f=mod.table.trees[o.type]!!.fields(bytes,true)
                    return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN) to f
                }
                fun ByteBuffer.ref(at:Int):Long {assertEquals(0,getInt(at));return getLong(at+4)}
                val reachable=mutableSetOf<Long>()
                for(ps in mod.table.objects.filter{it.classId==198}) {
                    val(pd,pf)=fields(ps);val go=mod.objects.getValue(pd.ref(pf.getValue("m_GameObject").first))
                    val(gd,gf)=fields(go);var id=gd.ref(gf.getValue("m_Component").first+4)
                    repeat(18){if(id!=0L){reachable+=id;val(t,tf)=fields(mod.objects.getValue(id));id=t.ref(tf.getValue("m_Father").first)}}
                }
                assertTrue("Every changed transform has a real particle descendant",reachable.containsAll(changed.filter{it.classId==4}.map{it.pathId}))
            }}
            println("LENoir companion=${pair.target} objects=${covered.size} nodes=${nodes.length()}")
        }
        assertEquals(2,companions);assertTrue(saw190)
        assertEquals(setOf("size_3d","size_x","size_y","size_z","shape_position","local_position"),kinds)
        println("LENoir complete companion ledger nodes=$totalNodes fields=$totalFields")
    }
    @Test fun provenCompanionsDoNotAuthorizeTheIncompleteOriginalMainGraph() {
        val archive=System.getenv("BYBUS_LENOIR_PACK")?.let(::File)
        Assume.assumeTrue("Optional original LeNoir community archive",archive?.isFile==true)
        requireNotNull(archive)
        val sha="6555483906c044a9d78b1bbcf595c5eb744702df52bdb048e05a62514966bfac"
        assertEquals(sha,ModStore.digest(archive.toPath()))
        val store=ModStore(tmp.newFolder().toPath().resolve("mods"))
        val blocked=assertThrows(PortableSkin.Incomplete::class.java) {
            archive.inputStream().use{store.import(it,archive.name)}
        }
        assertTrue(blocked.message.orEmpty().contains("Fx_Hammer_1_S9 (1)"))
        assertTrue(store.list().isEmpty())
        assertFalse(Files.exists(store.root.resolve("active.json")))
        assertEquals(sha,ModStore.digest(archive.toPath()))
    }
}
