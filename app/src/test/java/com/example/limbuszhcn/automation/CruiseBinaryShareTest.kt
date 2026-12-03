package com.example.limbuszhcn.automation

import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest
import java.util.zip.Adler32

class CruiseBinaryShareTest {
    @Test fun frozenVocabularyAndDictionaryCannotDriftWithNewAppDefaults() {
        assertEquals(256,CruiseBinaryDictionary.words.size)
        assertEquals(256,CruiseBinaryDictionary.words.distinct().size)
        val hash=MessageDigest.getInstance("SHA-256").digest(CruiseBinaryDictionary.words.joinToString("\n").toByteArray())
            .joinToString(""){"%02x".format(it)}
        assertEquals("59275a6e7d81fdbe626f12ecd82e6c7224d89a1d42b2ac6a3c2763ee9ae05a46",hash)
        assertEquals(0x0fb621f8L,Adler32().apply{update(CruiseBinaryDictionary.v3)}.value)
    }
    @Test fun unknownFieldsOrderLargeNumbersAndStringWhitespaceSurviveExactly() {
        val input="""{"future":{"第二规则":922337203685477580812345,"先规则":-9223372036854775808,"末规则":9223372036854775807,"decimal":1.230000000000000000004,"exp":1e-305},"remark":" A  B \"备注\" \\ 🚍\n","bools":[false,true,null],"empty":{},"zero":0,"negative":-1}"""
        val decoded=String(CruiseShareCode.decode(CruiseShareCode.encode(input))!!,Charsets.UTF_8)
        assertEquals(input,decoded)
    }
    @Test fun malformedBinaryNeverBecomesAPartialConfiguration() {
        fun reject(vararg bytes:Int)=assertThrows(Exception::class.java){CruiseBinaryShare.decode(bytes.map(Int::toByte).toByteArray())}
        reject(8,0) // Not an object.
        reject(9,1,6,1,120,3,128,0) // Overlong varint.
        reject(9,1,6,1,120,3,255,255,255,255,255,255,255,255,255,1) // Long overflow.
        reject(9,1,7,128,2,0) // Unknown word index.
        reject(9,1,6,2,195,40,0) // Invalid UTF-8 key.
        reject(9,1,6,1,120,5,4,110,117,108,108) // Number containing JSON null.
        reject(9,2,6,1,120,0,6,1,120,1) // Duplicate key.
        reject(9,0,0) // Extra content.
        reject(9,1,6,1,120,8,255,255,127) // Oversized list.
        reject(9,1,6,1,120,99) // Unknown type.
    }
    @Test fun boundedDepthAndTextApplyToEncodingAndDecoding() {
        val deep="{\"x\":"+"[".repeat(13)+"0"+"]".repeat(13)+"}"
        assertThrows(IllegalArgumentException::class.java){CruiseShareCode.encode(deep)}
        assertThrows(IllegalArgumentException::class.java){CruiseShareCode.encode("{\"remark\":\""+"a".repeat(8193)+"\"}")}
        assertThrows(Exception::class.java){CruiseShareCode.encode("{\"remark\":\"\\ud800\"}")}
        val deepBinary=byteArrayOf(9,1,6,1,120)+List(13){byteArrayOf(8,1)}.fold(byteArrayOf()){a,b->a+b}+byteArrayOf(0)
        assertThrows(IllegalArgumentException::class.java){CruiseBinaryShare.decode(deepBinary)}
    }
}
