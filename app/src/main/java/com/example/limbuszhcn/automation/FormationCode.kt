package com.example.limbuszhcn.automation

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.GZIPInputStream

internal data class FormationMember(val sinner:Int,val identity:Int,val order:Int,val egos:List<Int>)
internal data class Formation(val format:String,val members:List<FormationMember>) {
    val active get()=members.filter {it.order>0}
    // A formation records twelve loadouts independently from the last battle's
    // selection. Keep the original zero ranks for round trips and comparison.
    val usable:Boolean get() {
        val selected=active
        return members.any{it.identity>0} && selected.all{it.identity>0 && it.order<=12} &&
            selected.distinctBy{it.order}.size==selected.size
    }
    val deployment get()=active.sortedBy{it.order}.ifEmpty{members.filter{it.identity>0}}
}
internal sealed class FormationRead {
    data class Known(val formation:Formation):FormationRead()
    data class Unrecognized(val reason:String):FormationRead()
}

/** Standard formation-code reader/writer. Unknown encodings are never guessed or rewritten.
 * Format reference: R894/LimbusTeamCodes (MIT); see docs/licenses/LimbusTeamCodes-MIT.txt.
 */
internal object FormationCode {
    fun write(formation:Formation):String {
        require(formation.members.size==12 && formation.members.map{it.sinner}==(1..12).toList())
        val raw=ByteArray(70);var bit=1
        fun bits(value:Int,n:Int){require(value in 0 until (1 shl n));for(i in n-1 downTo 0){
            if(value and (1 shl i)!=0)raw[bit/8]=(raw[bit/8].toInt() or (1 shl (7-bit%8))).toByte();bit++}}
        formation.members.forEach {m->
            require(m.identity==0 || m.identity/100==100+m.sinner && m.identity%100>0)
            require(m.egos.size==5 && m.egos.all{it==0 || it/100==200+m.sinner && it%100>0})
            bits(m.identity%100,7);bits(m.order,4);m.egos.forEach{bits(it%100,7)}
        }
        val out=ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(out).use{it.write(Base64.getEncoder().encode(raw))}
        return Base64.getEncoder().encodeToString(out.toByteArray())
    }
    fun read(code:String):FormationRead {
        if(code.length !in 1..8192||code.any {it.isWhitespace()||it.isISOControl()})
            return FormationRead.Unrecognized("编队码格式不正确")
        return try {
            val outer=Base64.getDecoder().decode(code)
            if(outer.size<18||outer[0]!=0x1f.toByte()||outer[1]!=0x8b.toByte())
                return FormationRead.Unrecognized("暂不支持此编队码格式，已保留原码")
            val inner=GZIPInputStream(ByteArrayInputStream(outer)).use {input->
                val out=ByteArrayOutputStream();val buffer=ByteArray(256)
                while(true) {
                    val n=input.read(buffer);if(n<0)break
                    require(out.size()+n<=2048);out.write(buffer,0,n)
                }
                out.toByteArray()
            }
            require(inner.all {it.toInt() in 32..126})
            val raw=Base64.getDecoder().decode(inner)
            // Public game/community encoders use both leading-bit values. It is not a
            // verified version discriminator; do not reject a real code because it is zero.
            if(raw.size!=70||(raw.last().toInt() and 0x7f)!=0)
                return FormationRead.Unrecognized("编队码使用了新格式，暂时无法预评，原码可继续保存")
            var bit=1
            fun readBits(count:Int):Int {
                var value=0
                repeat(count) {value=(value shl 1) or ((raw[bit/8].toInt() ushr (7-bit%8)) and 1);bit++}
                return value
            }
            // 7-bit ordinals above 99 cannot be represented by the current
            // two-digit ID suffix. Do not silently roll into the next sinner.
            fun ordinal()=readBits(7).also{require(it<=99)}
            val members=(1..12).map {sinner->
                val identity=ordinal().let {if(it==0)0 else 10000+sinner*100+it}
                val order=readBits(4)
                FormationMember(sinner,identity,order,List(5){ordinal().let {if(it==0)0 else 20000+sinner*100+it}})
            }
            FormationRead.Known(Formation("bitset-553",members))
        } catch (_:Exception) {
            FormationRead.Unrecognized("无法完整解码，可能是编队码损坏或格式更新；未修改原码")
        }
    }
}
