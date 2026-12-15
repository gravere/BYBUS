package com.example.limbuszhcn.automation

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.Deflater
import java.util.zip.Inflater

/** Versioned BYBUS document; game team codes remain unchanged and never contain task settings. */
internal object CruiseShareCode {
    private const val LEGACY_PREFIX="BYBUS1:"
    private const val JSON_PREFIX="BYBUS2:"
    private const val PREFIX="BYBUS3:"
    private const val EVENTS_PREFIX = "BYBUS-E1:"
    private const val RULES_PREFIX = "BYBUS-P1:"
    fun encode(document:String):String = encodeBinary(document, PREFIX)
    fun encodeRules(document: String): String = encodeBinary(document, RULES_PREFIX)

    fun encodeEvents(document:String)=encodeBinary(document,EVENTS_PREFIX)
    fun decodeEvents(text:String)=decodePart(text,EVENTS_PREFIX)
    fun decodeRules(text:String)=decodePart(text,RULES_PREFIX)
    private fun decodePart(text:String,prefix:String):String {
        require(text.length <= AalcImport.MAX_BYTES)
        val pasted = text.trim().removePrefix("\uFEFF").trim()
        require(pasted.startsWith(prefix)) { "请核对分享码类型" }
        val data = pasted.removePrefix(prefix).filterNot { it.isWhitespace() || it == '\u200B' || it == '\uFEFF' }
        return CruiseBinaryShare.decode(inflate(Base64.getDecoder().decode(data), CruiseBinaryDictionary.v3))
            .toString(Charsets.UTF_8)
    }

    private fun encodeBinary(document:String, prefix:String):String {
        require(document.toByteArray(Charsets.UTF_8).size in 1..AalcImport.MAX_BYTES){"巡航配置过大"}
        val bytes=CruiseBinaryShare.encode(document)
        require(bytes.size in 1..AalcImport.MAX_BYTES){"巡航配置过大"}
        val out=ByteArrayOutputStream()
        val compressor=Deflater(Deflater.BEST_COMPRESSION)
        try {
            compressor.setDictionary(CruiseBinaryDictionary.v3)
            compressor.setInput(bytes);compressor.finish()
            val buffer=ByteArray(8192)
            while(!compressor.finished()) {
                val n=compressor.deflate(buffer);check(n>0){"无法生成分享码"};out.write(buffer,0,n)
            }
        } finally {compressor.end()}
        return (prefix+Base64.getEncoder().withoutPadding().encodeToString(out.toByteArray())).also {
            require(it.length<=AalcImport.MAX_BYTES){"分享码过长，请导出配置文件"}
        }
    }
    fun decode(text:String):ByteArray? {
        require(text.length<=AalcImport.MAX_BYTES){"分享码过长"}
        var pasted=text.trim().removePrefix("\uFEFF").trim()
        if(pasted.startsWith("```")) {
            val lines=pasted.lines()
            if(lines.size>=3&&lines.first().trim() in setOf("```","```text","```plaintext")&&lines.last().trim()=="```")
                pasted=lines.drop(1).dropLast(1).joinToString("\n").trim()
        }
        val prefix=listOf(PREFIX,JSON_PREFIX,LEGACY_PREFIX).firstOrNull{pasted.startsWith(it)}
        if(prefix==null) {
            require(!pasted.startsWith("BYBUS")){"BYBUS 分享码版本不支持"}
            return null
        }
        return try {
            // Messaging apps may wrap the code. Remove formatting, never guess missing bytes;
            // Every format verifies its checksum before the document can be imported.
            val payload=pasted.removePrefix(prefix).filterNot{it.isWhitespace()||it=='\u200B'||it=='\uFEFF'}
            val compressed=Base64.getDecoder().decode(payload)
            if(prefix==PREFIX)return CruiseBinaryShare.decode(inflate(compressed,CruiseBinaryDictionary.v3))
            if(prefix==JSON_PREFIX)return inflate(compressed,CruiseShareDictionary.v2)
            GZIPInputStream(compressed.inputStream()).use {input->
                val out=ByteArrayOutputStream();val buffer=ByteArray(8192)
                while(true) {
                    val n=input.read(buffer);if(n<0)break
                    require(out.size()+n<=AalcImport.MAX_BYTES){"分享码解压后过大"}
                    out.write(buffer,0,n)
                }
                out.toByteArray()
            }
        } catch(e:Exception){throw IllegalArgumentException("分享码不完整或已损坏，请重新复制，或导入原配置文件",e)}
    }

    private fun inflate(compressed:ByteArray,dictionary:ByteArray):ByteArray {
        val inflater=Inflater()
        try {
            inflater.setInput(compressed)
            val out=ByteArrayOutputStream();val buffer=ByteArray(8192)
            var dictionarySet=false
            while(!inflater.finished()) {
                val n=inflater.inflate(buffer)
                require(out.size()+n<=AalcImport.MAX_BYTES){"分享码解压后过大"}
                if(n>0)out.write(buffer,0,n)
                else if(inflater.needsDictionary()) {
                    require(!dictionarySet);inflater.setDictionary(dictionary);dictionarySet=true
                } else require(inflater.finished()){"分享码不完整"}
            }
            require(dictionarySet&&inflater.remaining==0&&out.size()>0){"分享码不完整或包含多余内容"}
            return out.toByteArray()
        } finally {inflater.end()}
    }

}
