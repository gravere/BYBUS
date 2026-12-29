package com.example.limbuszhcn.mods

import java.nio.file.Path

/**
 * Status icons are separate named UI sprites, not particles. Only project
 * game-defined links with a unit-specific status, a unique authored image,
 * and an exact effect address. A similar name on an enemy is not a match.
 */
internal object EffectStatusIcons {
    // From battle-effect-personality-09 and ally-skill-buff. The key is
    // the game's effect keyword, never a pack name or an imported asset ID.
    private const val base="Assets/Prefab/Effect/PC/2_Rodion/Thumb_Up/FX_PC_2_Rodion_Thumb_Up_"
    private data class Family(val unit:String,val addresses:List<String>,val statuses:List<String>)
    private val families=listOf(
        Family("10916",(1..3).map { base+"EyeDamage$it.prefab" },
            listOf("FutureEyeOnRodion","FutureEyeOffRodion")),
        Family("10916",listOf(base+"Debuff1.prefab"),listOf("TeachersPreyRodion"))
    )
    private val allowed=families.flatMap{it.statuses}.toSet()
    const val EDGE=128
    fun recognizes(name:String)=name in allowed
    fun select(requests:List<ParticleSpriteBundle.Request>):Map<String,ParticleSpriteBundle.Icon> = buildMap {
        for(family in families){
            val chosen=family.addresses.mapNotNull { path->
                requests.singleOrNull{it.unit==family.unit && it.prefab==path}?.icons?.singleOrNull()
            }
            if(chosen.size!=family.addresses.size || chosen.distinctBy{it.digest}.size!=1)continue
            val icon=chosen.first()
            val (w,h)=SkinPixels.size(icon.file,false)
            if(w!=h || w !in EDGE..1024 || w%EDGE!=0)continue
            for(status in family.statuses)put(status,icon)
        }
    }

    // The authored active state is preserved. Its disabled counterpart needs
    // to stay distinguishable even at small sizes. Downsample in premultiplied
    // space so transparent black cannot add a fringe around the mark.
    fun pixels(name:String,path:Path):ByteArray {
        require(recognizes(name))
        val (width,height)=SkinPixels.size(path,false)
        require(width==height && width in EDGE..1024 && width%EDGE==0)
        val rgba=SkinPixels.rgba(path,false)
        val dim=name=="FutureEyeOffRodion"
        val k=width/EDGE
        if(k==1 && !dim)return rgba
        val dst=ByteArray(EDGE*EDGE*4)
        for(y in 0 until EDGE)for(x in 0 until EDGE) {
            var a=0;var r=0;var g=0;var b=0
            for(j in 0 until k)for(i in 0 until k) {
                val p=((y*k+j)*width+x*k+i)*4
                val opacity=rgba[p+3].toInt() and 255
                r+=(rgba[p].toInt() and 255)*opacity
                g+=(rgba[p+1].toInt() and 255)*opacity
                b+=(rgba[p+2].toInt() and 255)*opacity
                a+=opacity
            }
            if(a==0)continue
            val offset=4*(y*EDGE+x)
            fun channel(value:Int)=if(dim)((value/a)*55/100).toByte() else ((value+a/2)/a).toByte()
            dst[offset]=channel(r);dst[offset+1]=channel(g);dst[offset+2]=channel(b)
            dst[offset+3]=((a+k*k/2)/(k*k)).toByte()
        }
        return dst
    }
}
