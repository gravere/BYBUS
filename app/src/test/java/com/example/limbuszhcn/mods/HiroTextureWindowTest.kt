package com.example.limbuszhcn.mods

import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Paths

class HiroTextureWindowTest {
    @Test fun exactAuthored2048TextureFitsPixelAndHeaderBudgetsOnRealBundleReader() {
        val provided=System.getenv("BYBUS_HIRO_VISUAL_FIXTURE")
        assumeNotNull(provided)
        val path=Paths.get(requireNotNull(provided))
        assertEquals("6e04da543431d7eeed861970eb582066b9c3562f34d970519c8182b62fa3a1b3",ModStore.digest(path))
        RandomAccessFile(path.toFile(),"r").use { file ->
            val source=UnityArchive.Source(file)
            val row=source.objects.getValue(2610989679427113234L)
            val payload=16*1024*1024
            assertEquals(28,row.classId)
            assertEquals("thumb_father_rodion",source.name(row))
            assertTrue(row.size in payload+1..payload+4096)
            val actual=source.bytes(row)
            assertEquals(row.size,actual.size)
            val fields=requireNotNull(source.table.trees[row.type]).fields(actual,source.table.little)
            val reader=ByteBuffer.wrap(actual).order(ByteOrder.LITTLE_ENDIAN)
            fun field(name:String)=reader.getInt(fields.getValue(name).first)
            assertEquals(2048,field("m_Width"))
            assertEquals(2048,field("m_Height"))
            assertEquals(4,field("m_TextureFormat"))
            assertEquals(payload,field("image data"))
            assertEquals(payload,field("m_CompleteImageSize"))
            val chunk=ByteArray(1024*1024)
            for(offset in actual.indices step chunk.size) {
                val count=minOf(chunk.size,actual.size-offset)
                source.readObject(row,offset,chunk,count)
                assertTrue(java.util.Arrays.equals(actual,offset,offset+count,chunk,0,count))
            }
            assertTrue(runCatching { source.bytes(row.copy(size=payload+4097)) }.isFailure)
            assertTrue(runCatching { source.bytes(row.copy(classId=49)) }.isFailure)
            assertTrue(runCatching { source.bytes(row.copy(pathId=row.pathId+1)) }.isFailure)
        }
    }
}
