package com.example.limbuszhcn.container

import java.security.MessageDigest

/**
 * Frozen evidence from the exact b506 EN/JP/KR and CN 2026120302 paired corpus.
 * Includes explicit-link consensus and independently checked passive clauses.
 * Passive recipes must prove the clause across every supported source locale,
 * preserving existing tags. See docs/player-passive-keyword-proof.md.
 * Each recipe is tied to the typed field, complete released bytes and all
 * observed original fingerprints; no localized word is treated as evidence.
 */
internal object CanonicalCachedKeywordProof {
    private data class Edit(val start: Int, val end: Int, val id: String)
    private data class Entry(val raw: String, val originals: Set<String>, val edits: List<Edit>)
    private fun hash(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }

    fun prove(row: TranslationIndexRecord, verifyOriginal: Boolean): String? {
        if (row.translation.toByteArray(Charsets.UTF_8).size !in 1..1024 ||
            (verifyOriginal && row.source.toByteArray(Charsets.UTF_8).size !in 1..1024)) return null
        val list = when {
            row.field == "desc" -> entries[row.stableId]
            KeywordModelScope.isSkillCoinSummary(row.stableId, row.field) -> summaries[row.stableId]
            else -> null
        } ?: return null
        val raw = hash(row.translation)
        val proof = list.singleOrNull { it.raw == raw } ?: return null
        if (verifyOriginal && hash(row.source) !in proof.originals) return null
        val output = StringBuilder(row.translation)
        for ((start, end, id) in proof.edits.asReversed()) {
            if (start < 0 || start >= end || end > output.length) return null
            output.replace(start, end, "[$id]")
        }
        return output.toString().takeIf { it.toByteArray(Charsets.UTF_8).size <= 1024 }
    }

    private val entries by lazy { parse(records) }
    private val summaries by lazy { parse(summaryRecords) }

    private fun parse(input: String) =
        input.lineSequence().filter(String::isNotBlank).map { line ->
            val parts = line.split(' ')
            require(parts.size >= 4)
            val edits = parts.drop(3).map {
                val (a, b, id) = it.split(':')
                Edit(a.toInt(), b.toInt(), id)
            }
            require(edits.zipWithNext().all { (a, b) -> a.end <= b.start })
            parts[0] to Entry(parts[1], parts[2].split(',').toSet(), edits)
        }.groupBy({ it.first }, { it.second })
    // EN/JP/KR confirm the actual b506 coin-summary order and the distinct
    // Tremor Burst, Potency/Count and Charge Count effects. The source and
    // release fingerprints are deliberately independent of the full desc.
    private val summaryRecords = """
@skill:1050503/level:3/coin:3/text:0 423a88d46f08e732758d7f80751743ab92848fc00fc55537acc15317a991424e 00519bb1e1e84ce843d1948ae365ea3e103ae44b96fcf45c0ca08c088b6cb79b,218b63a65c0b366a3dac534623e516595f44a848452e56a2f5e968fd0e0e770f,eed1a0cc6ace378cb0e1b7a84a769f7132638910d67bcd4b8cbfd57dab073b33 47:49:Vibration 59:61:Charge
@skill:1050503/level:4/coin:3/text:0 423a88d46f08e732758d7f80751743ab92848fc00fc55537acc15317a991424e 00519bb1e1e84ce843d1948ae365ea3e103ae44b96fcf45c0ca08c088b6cb79b,218b63a65c0b366a3dac534623e516595f44a848452e56a2f5e968fd0e0e770f,eed1a0cc6ace378cb0e1b7a84a769f7132638910d67bcd4b8cbfd57dab073b33 47:49:Vibration 59:61:Charge
@skill:1090502/level:1/coin:1/text:0 49a745345f483e9a5648d58092468b554bd38cfa83a11f13b315454fd7e34322 1656791e38be41011b12c1252bc683922a173e10f8b2495b1335b15cc7614eca,3e10a9e4e26a05a9253b2e0745758a169d56c6c75a0dfb13a55134e3ff52b834,bab9fcb241c2b78b4f0be2984089df7296f0fe63907041a90640a24d0f6c2b0b 21:25:VibrationExplosion 56:58:Vibration 75:79:VibrationExplosion 86:88:Vibration
@skill:1090502/level:2/coin:1/text:0 49a745345f483e9a5648d58092468b554bd38cfa83a11f13b315454fd7e34322 1656791e38be41011b12c1252bc683922a173e10f8b2495b1335b15cc7614eca,3e10a9e4e26a05a9253b2e0745758a169d56c6c75a0dfb13a55134e3ff52b834,bab9fcb241c2b78b4f0be2984089df7296f0fe63907041a90640a24d0f6c2b0b 21:25:VibrationExplosion 56:58:Vibration 75:79:VibrationExplosion 86:88:Vibration
@skill:1090502/level:4/coin:1/text:0 49a745345f483e9a5648d58092468b554bd38cfa83a11f13b315454fd7e34322 1656791e38be41011b12c1252bc683922a173e10f8b2495b1335b15cc7614eca,3e10a9e4e26a05a9253b2e0745758a169d56c6c75a0dfb13a55134e3ff52b834,df45d9c110ce9bdbaf7364fa4a0d44f1d4af38638ae0c74f22c4644e960421b4 21:25:VibrationExplosion 56:58:Vibration 75:79:VibrationExplosion 86:88:Vibration
    """.trimIndent()
    private val records = """
@passive:1010101 5944cfdc1eadde8035182da5d32ac611e17e57f44478c16969baa601ce33009e 6c11882162ee253675d1837e75ff7c2c099ef3d526efa7b1811d38e62effa3ec,b2de5693b568c8a91c76e22e858b2b074f095ccaf96d8a4a70f7c994a931da53,f94e91b68b8aaa3bef5852e8f16574e675ee9d4c400c708e000f16ef443f3d19 22:26:AttackDmgUp
@passive:1010721 083d41eaf6125372a829f52ab1f2e955d00973387566e4cdd510d1bb94ff1930 0bc17bb7d1d152711be1648569d3f0115bf2985338099ce0e430f0deb055143a,78da0c039fa70c5604a43dad09e57241633f4c6e000531618e0db0607d18161c,a58363a8468bba0b60d7cecfd8f9c8c542c7320f70e9211d4370a5d9e6b13163 35:37:Laceration
@passive:1110521 e5f2cf97b9fb98660f18196cf29ddb8422fd89755c17fa72ff6fd0077338267d 388d18ff4d3a6deb0c77639a3c6bf025ef2dad2fca31d7390025cf4bce8b91e4,696621048ebe661b65862849d60fab8458cda736194765e909a9c1ee98b9d592,92e8f0c42a9f0f355a80ff6f99f2cae73258cf2b0fd81eb48c0def3fc6b6acd6 1:3:Vibration 27:29:Vibration
@passive:1010701 6a17a5446da0a8a89be7d3a0a199af3837b8dddd3a71b052223e8184878c1b5e 820bd350678e66d7401c9fbc507d489d5e58ec39f6a6fce8dcf1d590621fc17d,83c464554849290b01a733ffe50575bf90aff3e9367aa691ec42beb354b0278c,b4bd380d1e62152441c2e72edaf637897b606dd8cd1f1ac19503fe63c322ec46 13:15:Laceration
@passive:1101001 0eb5ca9c8bc6607f5d38e9ab0059b391647599375b2f0d0d39104d58e4a22c9a 8c6a2891ea59edb9d07da78d6400019c12ca0350631999b05b2c88204fc75e23,94eb9ec74e28aefae508e55e016bd6b910ea96c970a6953eddc31ccc1c024b96,ca797e677cbdfb32445efaa6659f6fcd219a3b31d2676cd6842f26e2325414a2 18:20:Vibration
@passive:2100111 79428d93f1b8ae0b7826e524505e4f8cc7ce16623dac6a279b79be8b859969a6 0fb815058730e5b7a9febbabd2f15ed4887e1c27c0da5c49725d14cab03de1fe,6880555e8a182209163f7b8ba158170c7b1ca4c6f2c87c29f6ecdc4614e0dd15,cd45be067d37331ffd299235d19ad30dc2b4ab1a7151da29492af5dae7b20e6b 41:45:AttackDmgUp
@passive:1040601 4f69d8839bbdd5dd362e1a8596263fae10ce71363b48b492ab93a6d76fc4c486 36e1a2597c724b457a8466f0c1e3ef13dbf7bd199b970ff6b903e45a1acb4a74,9caf4adf1b6ed236d99bf8dec6be3385a86fa34e52407ce00ebea36cc0930fe0,f18877e4d4042e03bc3de058bcd2e1394e7476fb2e7ae9049eef55b6e33fc214 10:13:Breath
@passive:1040602 d169879b49fc85d9b0878bff54deb100e6b206d3818b8afa00b57f473cda9fd0 0d6aa15cb23c7b9b629ae51f647183714e0d607a385b32d67a5fd8c21dc8535c,b022476258c1d7718c57e9205217459bd8c9bb79b4b77238475129fef8b4db9c,f7da5101e2a5a88f4d9e43bf243c2853c8b44ba197a630fa0a4d65ee563d79f5 58:61:Breath
@passive:1040611 e252a0b590f2a3af2f99dfad21337571e49949ca97854ba6729ae059d0f95250 532dabfea19dc681e5851853c6a8981a995d29308d39bd2202861112d2a419cc,63156209b9b9ece60c40e623d32f656400439502a9c28767f7fb1108bf97f4a5,cf25e5f084e5bb6aa4005daacbf87cda49b010cfb7c28879c9ab4b31e83e7cdf 33:36:Breath
@passive:1090701 a5f6bd19a9b28a2f9c03c733cfe16361c00f935abbc101eedbc718685889fbf8 4cd04fdbcf257ec0312e801223c398e3f62e241b7444c4eca1fe9ba5d11aef3c,4f32aca6136666feb45730b53fd7110024b0e2d8f57d72b289b6e0d4c484ea6a,771b389c623e93025f8c73c10026140ba2e01861e74613c1f7259ef68309054f 26:32:HitDamageUp
@passive:1090721 4a1e5223bbaae28815fc2b2f2bcfa753f669c6602b5b1998bd33f7e5a354b34e 44839ea54f119ba1955b37454be0f9c0e0db821a6fc07839f9dfc84257031b99,56802a22c496d45b205da510d147c01128b2304107cf533bcae4bcaa1c13420c,cfa7fdbe18a6fff61527ded165ab1e6f963da176268e7d7e3d2e2aeb78ebc7ae 36:42:HitDamageUp
@passive:1120701 d11819dd33cb443c57d17fd9a9ef76e483af75d1ca7bfe6f08eb45c6e4134252 1583ec838d5c37a2cbbcc201184a8c2533ee6c01d46650b2926f07b820226d52,1ab177b0907bda1abaac0b34bfeee650488f8f7f14654d81dd9eda6dfe7580f4,fbed70431eec01b2842a1f7b68b6abeef363fd9d1d5a7ecee84355fb4ff77c03 67:71:Unjust_Enrichment 92:96:Unjust_Enrichment
@skill:1020601/level:2 43df2508c4d8198cf2aa08c61c9b64373b82568485ffda4833daba151df7d76f 7e7ad8d39f578baba638105cd84de3af738366921b03d3222586e99925f40dbe,c1d397503ff37680149f1270272042fd481bd8e07b1e1b0b5a5e646a8054d2d5,c8aba454d4698ae6952462246bc35d33d3ee8b0b5ec4a2c5f8242cddcd7d6267 4:6:Burst
@skill:1020802/level:2/coin:1/text:1 0211591395283f5f77dcc28e28d151a924470cc2ac954709bf8fa4e1d182eb7b 04ec0c2ae2af776427fb0f49b57c427050856f275fcf73df68659def14e6660a,1d63882bca49d295c85baba50b31b90ad034d7656cc4a27d4b66e55656b6e4f0,dc4e592fa41659ec5c41c3740a371f3a5873342b7c82dbb74ef5329db3077b95 33:35:RedApricotBlossom
@skill:1020802/level:4/coin:1/text:1 0211591395283f5f77dcc28e28d151a924470cc2ac954709bf8fa4e1d182eb7b 04ec0c2ae2af776427fb0f49b57c427050856f275fcf73df68659def14e6660a,1d63882bca49d295c85baba50b31b90ad034d7656cc4a27d4b66e55656b6e4f0,dc4e592fa41659ec5c41c3740a371f3a5873342b7c82dbb74ef5329db3077b95 33:35:RedApricotBlossom
@skill:1030903/level:4/coin:3/text:2 decf07534fdcfb06430d0d2ab6a27e5387bf7c9e91251819e50b17b3ee29cebf 49b8c723bb2b21ca855125ad953129f774a9e7ceea6770ade0a41804a38cc7d8,5577988df321080807cd34d9fdb0b913e2237e7699183e4f9e5f6fb9d02c2d0c,8f5f1c9dc9a2735834996728b7fe24f9550f9ad8d12e46d51f6c4ce6e0bf48ec 34:38:Switch_Vibration
@skill:1040602/level:4 e993444e5300dea8cf1941dbe1e7e3370f2ed74184c35c458798b055b82d64de 8900695f96383621840b0a72e88ef5766679a74913d21ff033787c3e5bc8ebc1,8c93310cb9e19f334122108aed3e0fcfcac286fb28e2ccc52cd028120690c426,f7416c82b97b5c35b537a9214c83a2fd528b4a69092ee43d5868d335ae08fe33 4:7:Breath
@skill:1040603/level:3 6eba6f8aa76812fd9d58347af9158bc5674935913e0cb4df6c1142f7e9ce1ca1 95d2934f052b86ecc7585f07aab6e78f6a91f821a49bbd10f3c6243a930cac7d,c98d0e201474b4617ceed752ab8598d77c22147f94c5f56189cdc63e254a8ed5,cc61d4f8300e2f35ddb7660cc87587cc6eba545f677401d85b0764735a21dbb9 28:31:Breath
@skill:1060602/level:1/coin:1/text:0 615bedfca0961bc64b86d0d76c04e302d72c7501120ce0adb18d51e65ee1b2ea 52dc17abead9d702f403aec94caca079ecdac8d10b71c1bebe3991d40bd2578a,73e45829f095b0985a9bef5f09d47b852978ae0fc4db761247822a7ade3f25f1,ea50a4281fa312c8dd2929b83ac574461c33a81834fc2f8fbc599a6198aa0947 49:53:ChargeForceField
@skill:1060602/level:2/coin:1/text:0 346ee5b2376ec598e5528eb98bcf45c97eaa250cc423c30cd5ad83f06baaabdf 326b3f1d7b9c191a057b74fc0b01aa6302f392e4a453e98ba7beac558a42c8bd,7d5d9ca4817f3443666b1ac5f2bde0d6477b547db6346fc6c15b4cdd3756d24f,a710b79a4061edd676d1a69fe71edeaef5781239aeaa4ddc6461f5fd6509cf2b 45:49:ChargeForceField
@skill:1060603/level:3 3cd11ec922e18051c7b73e924f7212723fd31c71bde249a2b367aa777899a26e 4287ece3f389bebf4dc1fe0fdf128801c14c12a31b0ed4915395aacb55469da0,4a0bd30236f8ef14b0acedcb80559bb6770f87184a4ee8009854b581abf34ea3,875d0bd6ad7facbcf1d7988f2fdae599c7028c0781648fe46a34f8774d1d2887 68:72:ChargeForceField
@skill:1060603/level:3/coin:2/text:1 cbf5023e738db9974df8200e874566ae1a5e9186b797b2ae5f48d63e69c281c3 1ccdd73706f2bcf012dbc92f83621697a8d3cbdd7014a3f09d710fb97afcab52,9ec899e0a3fce78ec79b2dd3cd3553d148f00093475d60446fdb2f4dd6b090ee,f64f2717fcca33771ccb8eee92903ee8355f8a34ffe6dd6a3f8a8a3cd77e282e 28:32:ChargeForceField
@skill:1060603/level:4 3cd11ec922e18051c7b73e924f7212723fd31c71bde249a2b367aa777899a26e 4287ece3f389bebf4dc1fe0fdf128801c14c12a31b0ed4915395aacb55469da0,4a0bd30236f8ef14b0acedcb80559bb6770f87184a4ee8009854b581abf34ea3,875d0bd6ad7facbcf1d7988f2fdae599c7028c0781648fe46a34f8774d1d2887 68:72:ChargeForceField
@skill:1060603/level:4/coin:2/text:1 cbf5023e738db9974df8200e874566ae1a5e9186b797b2ae5f48d63e69c281c3 1ccdd73706f2bcf012dbc92f83621697a8d3cbdd7014a3f09d710fb97afcab52,9ec899e0a3fce78ec79b2dd3cd3553d148f00093475d60446fdb2f4dd6b090ee,f64f2717fcca33771ccb8eee92903ee8355f8a34ffe6dd6a3f8a8a3cd77e282e 28:32:ChargeForceField
@skill:1070601/level:4 bbed3ff2aaa62f54c80389fe5ec7b44d03a8a2ed5ce0bf643922e292f3d4da3b 46543faa4730539d325c22d5c5d6c7cf10c47ed466bd3cba5b80a5627dfb3496,93c07906cbcef09adb8250f5055ea560bcabee6bdb79ce5e1759f000299edcc4,93c0e8c3f71788b3bbdf61b12e3a727f939587c43774643eb3e7b674e2f4c952 4:6:Burst
@skill:1070603/level:4 bbed3ff2aaa62f54c80389fe5ec7b44d03a8a2ed5ce0bf643922e292f3d4da3b 93c07906cbcef09adb8250f5055ea560bcabee6bdb79ce5e1759f000299edcc4,93c0e8c3f71788b3bbdf61b12e3a727f939587c43774643eb3e7b674e2f4c952,9492ffcf99c51460090b6a793c2594fb1633fa981bf330d2b6f458bbbf718081 4:6:Burst
@skill:1070902/level:2/coin:2/text:0 cbe7e0634185018a7714465a489227c94d6b0d076ce77827b0d6603359ae3420 79acdad7853a37e38842acfaf98c2d3251449777212bb482a13ee5f36df93035,8d3fbe343fbceee3e83d107daf3c17d823ad4e069c2f10562fa5b47589d47f4f,c5d7f5c62cdc2bdcc78666c8f1e9697ae69341f8019d6f653a00ecafeab0acc1 44:50:TakeHpHealReduce
@skill:1070902/level:4/coin:2/text:0 7847ab1e1370bcd4707bede2c477add156bccdbccddc8dd0aed366111e205037 2b143007e277e3029872fde71da20778ee7c12022d56a64f1815bda759714a34,3b899c16c1bb6a04e227b2a6cb73fd3e465894156fb786975fe728c83264ed64,80aba29dab417f0cdd2223db770f3ef75fcb23bf33ff6e1a7ede2288cde38bf7 52:58:TakeHpHealReduce
@skill:1081003/level:4 45338c63d1a79b769d3f7a5030b694365e6cb09f956232288c2f98bac2d17caf 05e7bbfa8cc0a60254dda09e0362f899a9af10bf10837760ac9a6de8f46f3285,0e581673c14e4691d72f2ac08f03c3856dffba98cd5286bb51e18e6bbba96117,aee05911e5b8d8a439914621b897aac9f3f728da3c590f638249090d9d279025 96:100:DefensiveStance
@skill:1101105/level:4 2918c79725923eca8e0c325592034648c4464b2a6b499a763f4863ec05892fe8 878e5e2056ef19797bd02394cd2c3bb688776c49cc99ea10cd99ff6b2727839f,923d6f206e5758b9226a51b44617578433a89922fc65813b86224bd632b6458c,94ea0bc987b6459414ed58413ba9a875eba0bc5117264bf4c50b125ec0212228 159:168:Retreat
@skill:2060711/level:4/coin:2/text:0 e44a7980af3b17208ece78444e05619172411e499a8e63198665aeb6f7abb4e9 453303750b657ac707f4de956b5dd431003c6c1eb147b32b42a44bb7ebc26c6a,9537a5ac3d47283a8613b663bab01b0a018aa1ed9e9973454dff00db4d14388d,b03c19769e310110fb8ff19b9e5276b79b3e5edab6fad7a45d72150055ef6974 47:53:TakeHpHealReduce
@skill:2060721/level:4/coin:1/text:0 2843aeca5ed9e9da1ab0a252e3288f1fc48c10aa141a7e209870a7be34352770 53750fba43e41672b2271fb83cccacf7367d4a93b08d268ffcb7f14a628967e1,74eccc387b47f8da827adbe3fdbc6b63cf5779c3f9318e0467816f52069d71e1,a5b6dde0a43d8937cf7dcb8e8b6798af06b049b3d1babc5e910ef90ec5b05320 47:53:TakeHpHealReduce
    """.trimIndent()
}
