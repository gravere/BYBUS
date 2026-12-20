package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.random.Random

class CruiseStructuredShareTest {
    private fun binary(s:String)=CruiseBinaryShare.encode(s)
    private fun round(s:String):ByteArray {
        val input=binary(s)
        val wire=CruiseStructuredShare.encode(input)
        assertTrue(CruiseStructuredShare.isEncoded(wire))
        val output=CruiseStructuredShare.decode(wire)
        assertArrayEquals(input,output)
        assertArrayEquals(CruiseBinaryShare.decode(input),CruiseBinaryShare.decode(output))
        return wire
    }
    @Test fun orderedScalarRowsRemainByteIdenticalIncludingDecimalsAndExtremeLongs() {
        val rows=(0..63).joinToString(","){i->
            val n=listOf("null","true","false","-9223372036854775808","9223372036854775807","1.7500E-02",
                "922337203685477580800","0")[i%8]
            """{"lateText":"未收录🙂 ${i%7}","ord":"e\u0301","small":${i%7-5},"literal":$n,"nullable":null}"""
        }
        val wire=round("""{"before":[],"rows":[$rows],"after":{"explicit":null,"empty":[]}}""")
        assertTrue(wire.size<binary("""{"before":[],"rows":[$rows],"after":{"explicit":null,"empty":[]}}""").size)
    }

    @Test fun exactOrderMixedRowShapesAndNestedArraysDoNotLoseUnknownData() {
        val child=(0..23).joinToString(","){"""{"id":$it,"text":"${if(it%2==0)"选项甲" else "选项乙"}"}"""}
        val mixed=(0..9).joinToString(","){
            when(it%3){0->"""{"a":0,"b":null}""";1->"""{"b":null,"a":0}""";else->"""{"q":false}"""}
        }
        round("""{"q":[1,"1",1e0],"mx":[$mixed],"outer":[{"xyz":{"event":[$child]}},{}]}""")
    }

    @Test fun repeatedLabelsTiedToEventIDsKeepOverridesAndOriginalInputOrder() {
        val random=Random(4402)
        val rows=(0..511).map{Triple(1000+it/64,9000+it%64,if(it%37==0)"改选 ${it%13}" else "沿用原选择 ${it%64}")}
            .shuffled(random).joinToString(","){(p,e,t)->"""{"text":"$t","pack":$p,"event":$e}"""}
        val json="""{"choices":[$rows]}"""
        assertTrue(round(json).size<binary(json).size/2)
    }

    @Test fun sharedAndPerPackRowsRemainInterleavedInExactUserOrder() {
        val rows=(0 until 400).joinToString(","){i->
            if(i%4==0)"""{"shared":true,"text":"stage ${i%19}","event":${912000+i}}"""
            else """{"pack":${1100+i%17},"event":${912000+i},"text":"stage ${i%19}"}"""
        }
        val src="""{"events":[$rows]}"""
        val wire=round(src)
        assertTrue(wire.size<binary(src).size/2)
        assertTrue(wire.contains(11.toByte()))
    }

    @Test fun aWideGalleryOfOpaqueDocumentsRoundTrips() {
        val r=Random(99387)
        repeat(48){n->
            val cols=r.nextInt(1,13);val rows=r.nextInt(1,50)
            val data=(1..rows).joinToString(","){row->
                (1..cols).joinToString(",","{","}"){col->
                    val name=if(n%3==0)"未知_${cols-col}" else "unknown_$col"
                    val atom=when(col%6){0->"null";1->(row%8).toString();2->if(row%3==0)"false" else "true"
                        3->(r.nextInt(-20,17)).toString();4->JSONObject.quote("标签${row%8}");else->"2.500e-1"}
                    JSONObject.quote(name)+":"+atom
                }
            }
            round("""{"未知数组":[$data]}""")
        }
    }

    @Test fun allDefinedColumnLayoutsDecodeAndCanonicalPaddingIsChecked() {
        val b=ByteArrayOutputStream()
        fun write(vararg ns:Int){ns.forEach(b::write)}
        fun key(k:Int)=write(6,1,k)
        // Root={q:[{"a":10,"b":"y","c":true,"d":0..7,"e":null}, ...]}
        write(0x43,0x34,1,9,1);key('q'.code);write(10,8,5);for(c in 'a'..'e')key(c.code)
        write(0,1,2,3,4) // physical columns follow the explicitly stored order
        write(1,3,10) // same: positive integer 10
        write(4,0,127,6,1,'y'.code) // depends on column a; seven following repeats, all exact
        write(2,2,1,2,0xff) // pool [false,true], using index 1 for all
        write(3,3,0,3,0x88,0xc6,0xfa) // non-negative range, packed 0..7
        write(0);repeat(8){write(0)}
        val good=b.toByteArray()
        val expected=(0..7).joinToString(","){"""{"a":10,"b":"y","c":true,"d":$it,"e":null}"""}
        assertArrayEquals(binary("""{"q":[$expected]}"""),CruiseStructuredShare.decode(good))
        val wrong=good.copyOf();val pred=good.indices.first{it>25&&good[it]==127.toByte()};wrong[pred]=(-1).toByte()
        assertThrows(IllegalArgumentException::class.java){CruiseStructuredShare.decode(wrong)}
    }

    @Test fun truncatedUnknownVersionsColumnsAndExtraBytesFailClosed() {
        val src="""{"rows":[${(1..30).joinToString(","){"""{"n":$it,"s":"a"}"""}}]}"""
        val good=round(src)
        assertThrows(IllegalArgumentException::class.java){CruiseStructuredShare.decode(good+0)}
        for(i in 0 until good.size)assertThrows(IllegalArgumentException::class.java){CruiseStructuredShare.decode(good.copyOf(i))}
        for(b in listOf(byteArrayOf(0x43,0x34,2,9,0),byteArrayOf(0x43,0x34,1,10),
            byteArrayOf(0x43,0x34,1,9,1,6,1,120,10,8,1,6,1,121,0,77))) {
            assertThrows(IllegalArgumentException::class.java){CruiseStructuredShare.decode(b)}
        }
        assertThrows(IllegalArgumentException::class.java){CruiseStructuredShare.encode(byteArrayOf(8,0))}
    }

    @Test fun rangeIsExplicitlyBoundedAndDoesNotRoundUnrepresentableIntegers() {
        // A legitimate constant range uses width zero. Widths above 24 are never
        // emitted; larger signed integers must remain original tagged values.
        val start=byteArrayOf(0x43,0x34,1,9,1,6,1,120,10,8,1,6,1,121,0,3,4,0)
        val expected=binary("""{"x":[${(1..8).joinToString(","){"""{"y":-1}"""}}]}""")
        assertArrayEquals(expected,CruiseStructuredShare.decode(start+0))
        for(width in listOf(25,31,63,64,127))assertThrows(IllegalArgumentException::class.java) {
            CruiseStructuredShare.decode(start+width.toByte())
        }
        val edges=listOf(-1073741825L,-1073741824L,0L,1073741823L,1073741824L,
            Int.MIN_VALUE.toLong(),Int.MAX_VALUE.toLong(),Long.MIN_VALUE,Long.MAX_VALUE)
        round("""{"x":[${(0..63).joinToString(","){"""{"y":${edges[it%edges.size]}}"""}}]}""")
    }

    @Test fun originalTokenSpellingAndLongColumnsSurvivePastTheDeflateHistoryWindow() {
        val rows=(0..255).joinToString(","){i->
            val longLabel="长字符串🙂".repeat(42)+(i%32).toString()
            """{"id":$i,"label":${JSONObject.quote(longLabel)},"n":${listOf("-0.0","2.000","2E+000","1.234567890123456789")[i%4]}}"""
        }
        val src="""{"rows":[$rows]}"""
        assertTrue(binary(src).size>32768)
        round(src)
    }

    @Test fun groupedPermutationAndPoolReferencesMustExistAndRowsMustMatchTheBitmap() {
        val root=byteArrayOf(0x43,0x34,1,9,1,6,1,120)
        val invalid=listOf(
            byteArrayOf(11,16,0), // no column groups
            byteArrayOf(11,16,2,0,0), // missing second group
            byteArrayOf(11,24,3,-1,-1,-1,-1,-1,-1), // invalid two-bit group index
            byteArrayOf(10,8,2,6,1,65,6,1,66,0,0), // duplicate physical column index
            byteArrayOf(10,8,1,6,1,65,0,2,0), // empty pool
            byteArrayOf(10,8,1,6,1,65,0,2,3,0,1,2,-1,-1), // index three in a 3-entry pool
            byteArrayOf(10,8,1,6,1,65,0,4,0), // dependency cannot refer forward
            byteArrayOf(10,1,1),byteArrayOf(10,0,1),byteArrayOf(10,8,0)
        )
        for(buf in invalid)assertThrows(IllegalArgumentException::class.java){CruiseStructuredShare.decode(root+buf)}
    }

    @Test fun rejectExpandedByteNodeAndDepthLimits() {
        fun make(rows:Int,cols:Int,nest:Int,large:Boolean):ByteArray{
            val out=ByteArrayOutputStream()
            fun nat(v0:Int){var v=v0;while(v>=128){out.write(128 or (v and 127));v=v ushr 7};out.write(v)}
            listOf(0x43,0x34,1,9,1,6,1,120).forEach(out::write)
            repeat(nest){out.write(8);out.write(1)}
            out.write(10);nat(rows);nat(cols)
            repeat(cols){out.write(6);out.write(1);out.write(65+it)}
            repeat(cols){nat(it)}
            repeat(cols){out.write(1);if(large){out.write(6);nat(1000);out.write(ByteArray(1000){97})}else out.write(0)}
            return out.toByteArray()
        }
        assertThrows(IllegalArgumentException::class.java){CruiseStructuredShare.decode(make(2048,1,0,true))}
        assertThrows(IllegalArgumentException::class.java){CruiseStructuredShare.decode(make(4096,5,0,false))}
        assertThrows(IllegalArgumentException::class.java){CruiseStructuredShare.decode(make(8,2,10,false))}
    }
}
