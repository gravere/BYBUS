package com.example.limbuszhcn.automation

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** BYBUS3's bounded, ordered JSON value encoding. Tokens describe values, not app defaults.
 * Unknown keys remain literal strings; future fields survive without extending the dictionary.
 */
internal object CruiseBinaryShare {
    private const val MAX_NODES=20000
    private const val MAX_DEPTH=12
    private const val MAX_STRING=8192
    private val words by lazy{CruiseBinaryDictionary.words.withIndex().associate{it.value to it.index}}

    fun encode(document:String):ByteArray {
        val values=CruiseJsonImport(document,preserveNumbers=true).read()
        val writer=Writer()
        writer.value(values,0)
        return writer.result()
    }

    fun decode(bytes:ByteArray):ByteArray {
        require(bytes.size in 1..AalcImport.MAX_BYTES)
        val reader=Reader(bytes)
        val result=reader.document()
        require(result.size<=AalcImport.MAX_BYTES){"分享码解压后过大"}
        return result
    }

    private class Writer {
        private val out=ByteArrayOutputStream()
        private var nodes=0
        fun result()=out.toByteArray()
        private fun size(){require(out.size()<=AalcImport.MAX_BYTES){"配置内容过多"}}
        private fun unsigned(value:Long) {
            require(value>=0)
            var n=value
            while(n>=128){out.write((n.toInt() and 127) or 128);n=n ushr 7}
            out.write(n.toInt())
        }
        private fun literal(text:String) {
            require(text.length<=MAX_STRING&&!text.contains('\u0000'))
            // Reject invalid surrogate pairs instead of silently replacing them with '?'.
            val buffer=Charsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).encode(java.nio.CharBuffer.wrap(text))
            val bytes=ByteArray(buffer.remaining());buffer.get(bytes)
            unsigned(bytes.size.toLong());out.write(bytes);size()
        }
        private fun string(text:String) {
            val word=words[text]
            if(word==null){out.write(6);literal(text)}else{out.write(7);unsigned(word.toLong())}
        }
        fun value(value:Any?,depth:Int) {
            require(depth<=MAX_DEPTH&&++nodes<=MAX_NODES){"配置内容过多"}
            when(value) {
                null->out.write(0)
                false->out.write(1)
                true->out.write(2)
                is Long->{out.write(if(value>=0)3 else 4);unsigned(if(value>=0)value else -(value+1))}
                is CruiseJsonNumber->{out.write(5);literal(value.text)}
                is String->string(value)
                is List<*>->{out.write(8);unsigned(value.size.toLong());value.forEach{value(it,depth+1)}}
                is Map<*,*>->{out.write(9);unsigned(value.size.toLong());value.forEach{(k,v)->string(k as String);value(v,depth+1)}}
                else->error("不支持的配置内容")
            }
            size()
        }
    }

    private class Reader(private val bytes:ByteArray) {
        private var at=0
        private var nodes=0
        private val out=StringBuilder()
        private fun byte():Int {require(at<bytes.size){"分享码不完整"};return bytes[at++].toInt() and 255}
        private fun unsigned():Long {
            var result=0L
            for(index in 0..8) {
                val b=byte()
                result=result or ((b and 127).toLong() shl (index*7))
                if(b<128){require(index==0||b!=0){"非规范数字"};return result}
            }
            throw IllegalArgumentException("分享码数字超出范围")
        }
        private fun count(maximum:Int)=unsigned().also{require(it<=maximum)}.toInt()
        private fun literal():String {
            val length=count(MAX_STRING*4)
            require(length<=bytes.size-at)
            val text=Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes,at,length)).toString()
            at+=length
            require(text.length<=MAX_STRING&&!text.contains('\u0000'))
            return text
        }
        private fun string(tag:Int):String=when(tag) {
            6->literal()
            7->CruiseBinaryDictionary.words[count(CruiseBinaryDictionary.words.lastIndex)]
            else->throw IllegalArgumentException("分享码文字格式错误")
        }
        fun document():ByteArray {
            require(bytes.first().toInt()==9){"分享码必须是配置对象"}
            value(0)
            require(at==bytes.size){"分享码包含多余内容"}
            return out.toString().toByteArray(Charsets.UTF_8)
        }
        private fun value(depth:Int) {
            require(depth<=MAX_DEPTH&&++nodes<=MAX_NODES){"配置内容过多"}
            when(val tag=byte()) {
                0->out.append("null")
                1->out.append("false")
                2->out.append("true")
                3->out.append(unsigned())
                4->out.append(-unsigned()-1)
                5->{val text=literal();require(CruiseJsonImport.NUMBER.matches(text)&&text.toDoubleOrNull()?.isFinite()==true);out.append(text)}
                6,7->out.append(JSONObject.quote(string(tag)))
                8->{val count=count(MAX_NODES);out.append('[');repeat(count){if(it>0)out.append(',');value(depth+1)};out.append(']')}
                9->{val count=count(MAX_NODES);val seen=HashSet<String>();out.append('{')
                    repeat(count){
                        val key=string(byte());require(key.length in 1..160&&seen.add(key)){"配置键无效或重复"}
                        if(it>0)out.append(',')
                        out.append(JSONObject.quote(key)).append(':');value(depth+1)
                    };out.append('}')}
                else->throw IllegalArgumentException("分享码内容类型错误")
            }
            require(out.length<=AalcImport.MAX_BYTES){"分享码解压后过大"}
        }
    }
}
