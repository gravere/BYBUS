package com.example.limbuszhcn.mods

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream

/** Only exact Android Texture2D portrait replacements with a complete first mip. */
internal object ModPortraitImage {
    data class Image(val name:String,val width:Int,val height:Int,val png:ByteArray,val rgba:ByteArray)
    val validName=Regex("[0-9]{5}_(normal|gacksung)(_(info|profile|profile_support_personality))?")
    const val MAX_PIXELS=2_100_000
    fun prepare(original:ByteArray,changed:ByteArray,tree:UnityTypeTree?,little:Boolean):Image? {
        if(tree==null||original.size>8*1024*1024||changed.size>8*1024*1024)return null
        return runCatching {
            val order=if(little)ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
            class Texture(val bytes:ByteArray) {
                val fields=tree.fields(bytes,little)
                val b=ByteBuffer.wrap(bytes).order(order)
                fun int(name:String)=b.getInt(fields.getValue(name).first)
                val name:String get() {
                    val at=fields.getValue("m_Name").first
                    val length=b.getInt(at)
                    require(length in 1..40&&at+4+length<=bytes.size)
                    return String(bytes,at+4,length,Charsets.UTF_8)
                }
            }
            val old=Texture(original);val new=Texture(changed)
            val name=old.name
            if(!validName.matches(name)||name!=new.name)return null
            val w=new.int("m_Width");val h=new.int("m_Height")
            if(w !in 32..2048||h !in 32..2048||w*h>MAX_PIXELS||w!=old.int("m_Width")||h!=old.int("m_Height")||
                new.int("m_TextureFormat")!=4||new.int("m_MipCount")!=1)return null
            val field=new.fields.getValue("image data")
            val count=new.b.getInt(field.first)
            require(count==w*h*4&&field.first+4+count<=changed.size&&count<=field.last-field.first-3)
            Image(name,w,h,png(changed,field.first+4,w,h),changed.copyOfRange(field.first+4,field.first+4+count))
        }.getOrNull()
    }
    internal fun png(bytes:ByteArray,offset:Int,width:Int,height:Int):ByteArray {
        require(width in 1..2048&&height in 1..2048&&offset>=0&&offset.toLong()+width*height*4L<=bytes.size)
        val image=ByteArrayOutputStream()
        DeflaterOutputStream(image).use { out ->
            // Unity serializes the lower row first; PNG starts at the top.
            for (y in height-1 downTo 0) {out.write(0);out.write(bytes,offset+y*width*4,width*4)}
        }
        val result=ByteArrayOutputStream()
        val png=DataOutputStream(result)
        png.write(byteArrayOf(0x89.toByte(),80,78,71,13,10,26,10))
        fun chunk(name:String,data:ByteArray) {
            val tag=name.toByteArray(Charsets.US_ASCII)
            png.writeInt(data.size);png.write(tag);png.write(data)
            png.writeInt(CRC32().apply{update(tag);update(data)}.value.toInt())
        }
        chunk("IHDR",ByteBuffer.allocate(13).putInt(width).putInt(height).put(8).put(6).array())
        chunk("IDAT",image.toByteArray());chunk("IEND",byteArrayOf())
        return result.toByteArray()
    }
}
