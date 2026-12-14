package com.example.limbuszhcn.mods

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.CRC32
import java.util.zip.InflaterInputStream
import kotlin.math.abs

/** Read RGB(A)8 without Android's premultiplication. Unity raw textures start on the bottom row. */
internal object SkinPixels {
    private fun input(p:Path)=DataInputStream(Files.newInputStream(p).buffered())
    private fun header(s:DataInputStream):Pair<Int,Int> {
        require(s.readLong()==0x89504e470d0a1a0aUL.toLong() && s.readInt()==13 && s.readInt()==0x49484452)
        return s.readInt() to s.readInt()
    }
    fun size(p:Path,portrait:Boolean):Pair<Int,Int> = input(p).use { s ->
        val (w,h)=header(s)
        require(w in 1..4096 && h in 1..4096 && w*h<=8_388_608 && Files.size(p)<=32L*1024*1024)
        if(portrait)require(w in 32..2048 && h in 32..2048 && w*h<=ModPortraitImage.MAX_PIXELS)
        require(s.readUnsignedByte()==8 && s.readUnsignedByte() in setOf(2,6) && s.readUnsignedShort()==0 && s.readByte().toInt()==0){"请提供 8 位 RGB 或 RGBA 非交错 PNG"}
        w to h
    }
    fun rgba(p:Path, portrait:Boolean=true):ByteArray {
        val (w,h)=size(p,portrait)
        val packed=ByteArrayOutputStream()
        var channels=0
        input(p).use { s ->
            s.readLong()
            repeat(8192) {
                val n=s.readInt()
                require(n in 0..(16*1024*1024) && packed.size()+n<=16*1024*1024)
                val type=ByteArray(4); s.readFully(type)
                val bytes=ByteArray(n);s.readFully(bytes)
                require(s.readInt()==CRC32().apply{update(type);update(bytes)}.value.toInt()){"PNG 校验失败"}
                when(String(type,Charsets.US_ASCII)){
                    "IHDR"->{require(channels==0 && n==13);channels=if(bytes[9].toInt()==6)4 else 3}
                    "IDAT"->packed.write(bytes)
                    "IEND"->{require(n==0 && channels>0);return@use}
                    "tRNS"->error("请将带透明色键的立绘另存为 RGBA PNG")
                }
            }
            error("PNG 缺少结束标记")
        }
        val out=ByteArray(w*h*4)
        var prev=IntArray(w*channels)
        var curr=IntArray(prev.size)
        val scan=ByteArray(prev.size)
        DataInputStream(InflaterInputStream(ByteArrayInputStream(packed.toByteArray()))).use { s ->
            for(y in h-1 downTo 0){
                val filter=s.readUnsignedByte();s.readFully(scan)
                for(i in curr.indices) {
                    val a=if(i>=channels)curr[i-channels] else 0
                    val b=prev[i]
                    val c=if(i>=channels)prev[i-channels] else 0
                    val prediction=when(filter){
                        0->0
                        1->a
                        2->b
                        3->(a+b)/2
                        4->{
                            val da=abs(b-c);val db=abs(a-c);val dc=abs(a+b-2*c)
                            if(da<=db&&da<=dc)a else if(db<=dc)b else c
                        }
                        else->error("PNG 滤波无效")
                    }
                    curr[i]=(scan[i]+prediction) and 255
                }
                for(x in 0 until w) {
                    val dest=(y*w+x)*4
                    for(k in 0..2)out[dest+k]=curr[x*channels+k].toByte()
                    out[dest+3]=if(channels==4)curr[x*4+3].toByte() else (-1).toByte()
                }
                val old=prev;prev=curr;curr=old
            }
            require(s.read()==-1)
        }
        return out
    }
}
