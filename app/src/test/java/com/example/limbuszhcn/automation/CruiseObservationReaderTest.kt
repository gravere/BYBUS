package com.example.limbuszhcn.automation

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes

class CruiseObservationReaderTest {
    @Test fun reuseSameFileButDetectEqualLengthAtomicReplacement() {
        val directory=Files.createTempDirectory("observation-reader");val path=directory.resolve("snapshot.json")
        Files.write(path,"{\"schema\":1,\"generation\":1}".toByteArray())
        // Windows may not expose fileKey. Supply the inode identity explicitly,
        // while keeping real file contents, sizes, timestamps and atomic replacement.
        var inode=1
        val reader=CruiseObservationReader(path) { file->
            val actual=Files.readAttributes(file,BasicFileAttributes::class.java)
            object:BasicFileAttributes by actual {override fun fileKey():Any=inode}
        }
        val first=reader.read()
        assertSame(first,reader.read())
        val next=directory.resolve("next.json");Files.write(next,"{\"schema\":1,\"generation\":2}".toByteArray())
        Files.setLastModifiedTime(next,Files.getLastModifiedTime(path))
        Files.move(next,path,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE)
        inode=2
        assertEquals(2,reader.read()!!.getInt("generation"));assertNotSame(first,reader.read())
        Files.delete(path);assertNull(reader.read())
    }
    @Test fun unknownFileIdentityNeverReusesCachedContent() {
        val directory=Files.createTempDirectory("observation-no-identity");val path=directory.resolve("snapshot.json")
        Files.write(path,"{\"schema\":1,\"generation\":1}".toByteArray())
        val reader=CruiseObservationReader(path) { file->
            val actual=Files.readAttributes(file,BasicFileAttributes::class.java)
            object:BasicFileAttributes by actual {override fun fileKey():Any?=null}
        }
        val first=reader.read()
        assertEquals(first.toString(),reader.read().toString())
        assertNotSame(first,reader.read())
    }
    @Test fun cacheDoesNotRenewFrameAge() {
        val directory=Files.createTempDirectory("observation-age");val path=directory.resolve("snapshot.json")
        Files.write(path,"{\"schema\":1,\"status\":\"observing\",\"receivedElapsed\":1000,\"pid\":5,\"generation\":1}".toByteArray())
        val reader=CruiseObservationReader(path)
        assertTrue(CruiseFrame.current(reader.read(),3500))
        assertFalse(CruiseFrame.current(reader.read(),3501))
        assertFalse(CruiseFrame.current(reader.read(),999))
    }
}
