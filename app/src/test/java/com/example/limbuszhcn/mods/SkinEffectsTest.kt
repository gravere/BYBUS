package com.example.limbuszhcn.mods

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class SkinEffectsTest {
    private fun compile(json: String) = SkinEffects(JSONObject(json)) {
        if(it=="my.png") "/library/skin-5.png" else null
    }

    @Test fun portableColorChangesAreLocalUniqueAndCannotReplaceMaterials() {
        val layers = """{"portableVisuals":true,"portableParticleColors":[
            {"path_suffix":"Arm/Glimmer","start_color":[1,0.5,0,1]},
            {"path_suffix":"Arm/Flash","color_module":{"color_keys":[[0,1,0,0],[1,0,1,0]],"alpha_keys":[[0,1],[1,0]]}},
            {"path_suffix":"Arm/A","start_color":[1,0,0,1]},
            {"path_suffix":"Arm/A","start_color":[0,1,0,1]},
            {"path_suffix":"Arm/B","start_color":[1,0,0,1],"local_scale":[3,3,3]},
            {"path_suffix":"Arm/C","uv_sprite":{"file":"my.png"}},
            {"path_suffix":"Leaf","start_color":[1,0,0,1]}
        ]}"""
        val index=compile(layers)
        assertEquals("P|0|Arm/Glimmer\nP|1|Arm/Flash",index.paths())
        assertEquals("start,1.0,0.5,0.0,1.0",index.spec(0))
        assertTrue(index.spec(1)!!.startsWith("rgb,0.0,1.0,0.0,0.0,1.0,0.0,1.0,0.0|alpha,"))
        assertNull(index.spec(2))
        assertNull(compile(layers.replace("true","false")).paths())
    }

    @Test fun exactNodeAndScopedPrefabOnly() {
        val index=compile("""{
            "node_overrides":[{"path_suffix":"A/Hammer (1)","start_color":[1,0.5,0,1],"uv_sprite":{"file":"my.png"}}],
            "shared_bundle_patches":[{"scope_prefabs":["Assets/Prefab/FX1.prefab"],"node_overrides":[
                {"path_suffix":"FX1/Pivot/Spark","color_module":{"enabled":true,"color_keys":[[0,1,0,0],[1,0,1,0]],"alpha_keys":[[0,1],[1,0]]}},
                {"path_suffix":"FX11/Pivot/Spark","start_size":12},{"path_suffix":"Other/Fx","active":false}
            ]}]}""")
        assertEquals("N|0|A/Hammer (1)\nS|1|FX1/Pivot/Spark",index.paths())
        assertEquals("start,1.0,0.5,0.0,1.0|tex,/library/skin-5.png",index.spec(0))
        assertTrue(index.spec(1)!!.startsWith("rgb,0.0,1.0,0.0,0.0,1.0,0.0,1.0,0.0|alpha,"))
        assertNull(index.spec(2))
    }

    @Test fun onlyAllowKnownFilesAndFiniteKeys() {
        val index=compile("""{"node_overrides":[
           {"path_suffix":"../Fake","active":false},{"path_suffix":"A|N","active":false},
           {"path_suffix":"A/Spark","uv_sprite":{"file":"../my.png"},"start_size":99999,"color_module":{"color_keys":[[1,1,0,0],[0,0,1,0]]}},
           {"path_suffix":"B/Spark","uv_sprite":{"file":"wrong.png"},"start_speed":"NaN"}
        ]}""")
        assertEquals("N|0|A/Spark\nN|1|B/Spark",index.paths())
        assertNull(index.spec(0));assertNull(index.spec(1))
    }

    @Test fun readEmissionFromPackWithoutCopyingBehaviours() {
        val index=compile("""{"clone_materials":[{"name":"A","tex_overrides":{"_MainTex":{"file":"my.png"}}}],
           "clone_nodes":[{"parent_suffix":"Pivot/Fx","override":{"renderer_material_name":"A","start_size":[0.25,2],"start_lifetime":0.6,
             "emission":{"enabled":true,"bursts":[{"time":0,"count":4},{"time":0.2,"count":2}]},"unsafe_extra":"ignored"}},
             {"parent_suffix":"Pivot/Fx","override":{"renderer_material_name":"B"}}]}""")
        assertEquals("C|0|Pivot/Fx\nC|1|Pivot/Fx",index.paths())
        assertEquals("size,0.25,2.0|life,0.6,0.6|burst,0.0,4,1,0.0|burst,0.2,2,1,0.0|tex,/library/skin-5.png",index.spec(0))
        assertNull(index.spec(1))
    }

    @Test fun strongerStyleWinsAsAUnitAndCannotBorrowAnotherCharactersTexture() {
        val dir=Files.createTempDirectory("skin-fx")
        try {
            val cfg="""{"node_overrides":[{"path_suffix":"A/Spark","uv_sprite":{"file":"my.png"}}]}"""
            Files.write(dir.resolve("one.json"),cfg.toByteArray())
            Files.write(dir.resolve("two.json"),"""{"portableVisuals":true}""".toByteArray())
            val rows=JSONArray()
            fun add(kind:String,target:String,file:String){rows.put(JSONObject().put("kind",kind).put("file",file).put("target",target))}
            add("STYLE","10315/style.json","one.json")
            add("FX","10916/my.png","wrong.png")
            assertNull(SkinRuntime(dir,rows).request("skin-fx-spec","10315/0"))
            add("FX","10315/my.png","right.png")
            assertTrue(SkinRuntime(dir,rows).request("skin-fx-spec","10315/0")!!.endsWith("right.png"))
            add("STYLE","10315/style.json","two.json")
            val active=SkinRuntime(dir,rows)
            assertNull(active.request("skin-fx-index","10315"))
            assertNull(active.request("skin-fx-spec","10315/0"))
        } finally {
            Files.deleteIfExists(dir.resolve("one.json"));Files.deleteIfExists(dir.resolve("two.json"));Files.delete(dir)
        }
    }

    @Test fun originalSpriteReferencesNeedTheCorrectAppearanceAndRespectOverrides() {
        val s=JSONObject("""{"custom_sprites":[{"file":"custom.png","ext_sprite_pid":1617894919963744420}],
            "node_overrides":[{"path_suffix":"Fx_Hammer_1 s6/Hammer","uv_sprite":{"file":"stronger.png"}}]}""")
        val fx=SkinEffects(s,"10315"){ "/assets/$it" }
        val nodes=fx.paths()!!.lines()
        assertEquals(1,nodes.count { it.endsWith("Fx_Hammer_1 s6/Hammer") })
        assertEquals("tex,/assets/stronger.png",fx.spec(0))
        assertTrue(nodes.size>1)
        assertEquals("tex,/assets/custom.png",fx.spec(1))
        assertEquals(1,SkinEffects(s,"10916"){ "/assets/$it" }.paths()!!.lines().size)
    }

    @Test fun trailsOnlyReceiveBoundedPresentationFields() {
        val fx=compile("""{"node_overrides":[{"path_suffix":"Fx/Trail","zigzag_trail":{
            "_ratePerSecond":1.5,"_doesNotExist":2,"_widthMax":4000,"_straightDirection":[0,1,0]}}]}""")
        assertEquals("_straightDirection,0.0,1.0,0.0|_ratePerSecond,1.5",fx.spec(0))
    }

    @Test fun materialTextureAcceptsV2AndLegacySyntax() {
        val index=compile("""{"local_materials":[{"name":"Fx","texture_overrides":{"_MainTex":"my.png","garbage":"my.png"},
            "tex_overrides":{"_Mask":{"file":"my.png"}}}]}""")
        assertEquals("t,_MainTex,/library/skin-5.png|t,_Mask,/library/skin-5.png",index.material("Fx"))
        assertNull(index.material("Other"))
    }
}
