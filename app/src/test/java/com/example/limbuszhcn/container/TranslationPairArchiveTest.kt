package com.example.limbuszhcn.container

import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TranslationPairArchiveTest {
    @get:Rule val tmp=TemporaryFolder()

    @Test fun boundedArchiveIsContentAddressedAndSurvivesInterruptedWrites() {
        val dir=tmp.newFolder().toPath()
        val table=List(40){ TranslationIndexRecord("jp/JP_A.json", it.toString(),"desc","原文","测试文本") }
        var rebuilt=0
        fun read(key:String, body:String="abc")=TranslationPairCache(dir).use { cache->
            cache.records(key,body.toByteArray(),"def".toByteArray()){ rebuilt++;table }
        }
        assertEquals(table,read("a"));assertEquals(table,read("b"))
        val file=dir.resolve("pairs-v4.bin")
        assertEquals(1L,Files.list(dir).use{it.count()})
        val bytes=Files.readAllBytes(file)
        Files.write(file,bytes.copyOf(bytes.size-5))
        assertEquals(table,read("a"));assertEquals(2,rebuilt)
        assertEquals(table,read("b"));assertEquals(3,rebuilt)
        assertEquals(table,read("b","abd"));assertEquals(4,rebuilt)
        val changed=Files.readAllBytes(file)
        changed[70]=(changed[70].toInt() xor 11).toByte()
        Files.write(file,changed)
        assertEquals(table,read("a"));assertEquals(5,rebuilt)
        assertEquals(table,read("a"));assertEquals(5,rebuilt)
    }
}
