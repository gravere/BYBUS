package com.example.limbuszhcn.mods

/**
 * External sprite/material references from original Unity prefab dependency
 * tables (not instance IDs). PC path IDs cannot be treated as Android instance
 * IDs. Local lookups still require the matching actor, shared ones the exact
 * prefab allowed by the manifest. A node override has priority over this map.
 */
internal object SkinEffectRefs {
    private val byId = mapOf(
        "L10315/-5604023742240765560" to listOf(
            "Fx_Nail (1)/pivot/Nail",
            "Fx_Nail (2)/pivot/Nail",
            "Fx_Nail (3)/pivot/Nail",
            "Fx_Nail (4)/pivot/Nail",
            "Fx_Nail (5)/pivot/Nail",
            "Fx_Nail/pivot/Nail",
            "Fx_Nail_In (1)/pivot/Nail",
            "Fx_Nail_In (4)/pivot/Nail",
            "Fx_Nail_In (5)/pivot/Nail",
            "Fx_Nail_In/pivot/Nail",
            "Fx_Nail_S9 (1) Upgrade/pivot (1)/Nail",
            "Fx_Nail_S9 (1) Upgrade/pivot/Nail",
            "Fx_Nail_S9 (1)/pivot (1)/Nail",
            "Fx_Nail_S9 (1)/pivot/Nail",
            "Fx_Nail_S9/pivot (1)/Nail",
            "Fx_Nail_S9/pivot/Nail",
            "Fx_Nail_S9_Upgrade/pivot (1)/Nail",
            "Fx_Nail_S9_Upgrade/pivot/Nail",
            "Fx_Nail_Start (1)/pivot/Nail",
            "Fx_Nail_Start/pivot/Nail"
        ),
        "L10315/1088186559776947594" to listOf(
            "Fx_Mon_Cp10_LanoirCaptain_S6_Buff (1)/Pivot/Halo"
        ),
        "L10315/1617894919963744420" to listOf(
            "Fx_Hammer_1 s2/Hammer",
            "Fx_Hammer_1 s3/Hammer",
            "Fx_Hammer_1 s6/Hammer",
            "Fx_Hammer_1_S3/Hammer"
        ),
        "L10315/7748432733386485282" to listOf(
            "Fx_Hammer_1/Hammer"
        ),
        "L10315/8129941631844882596" to listOf(
            "Fx_Hammer_1 s6/Hammer/Hammer (1)"
        ),
        "S/-5604023742240765560" to listOf(
            "Fx_PC_Cp10_Donquixote_LanoirCaptain_Buff_NoirNail_Target/Fx_Nail_PreHit/pivot/Nail_1",
            "Fx_PC_Cp10_Donquixote_LanoirCaptain_Buff_NoirNail_Target/Fx_Nail_PreHit/pivot/Nail_2"
        ),
        "S/1088186559776947594" to listOf(
            "Fx_PC_Cp10_Donquixote_LanoirCaptain_Buff_Halo_Self/Pivot/Halo",
            "Fx_PC_Cp10_Donquixote_LanoirCaptain_Buff_Halo_Team/Pivot/Halo"
        ),
        "S/7944677090518613047" to listOf(
            "Fx_PC_Cp10_Donquixote_LanoirCaptain_Buff_NoirShieldPiece_Self/pivot/Shield_1 (1)",
            "Fx_PC_Cp10_Donquixote_LanoirCaptain_Buff_NoirShieldPiece_Self_Broken/pivot/Shield_1 (1)",
            "Fx_PC_Cp10_Donquixote_LanoirCaptain_Buff_NoirShieldPiece_Self_Hit/pivot/Shield_1 (1)"
        ),
    )
    fun paths(unit: String, shared: Boolean, id: String): List<String> =
        byId[(if(shared) "S" else "L$unit") + "/" + id].orEmpty()
}
