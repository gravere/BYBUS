package com.example.limbuszhcn.container

import com.example.limbuszhcn.update.sha256
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class TranslationDigestMemoTest {
    @get:Rule val temp=TemporaryFolder()
    @Test fun repeatedLaunchDoesNotRereadUnchangedInput() {
        val root=temp.root.toPath()
        val file=Files.write(root.resolve("file"),"abc".toByteArray(Charsets.UTF_8))
        val db=root.resolve("cache")
        var stamp="1|3|123.211";var reads=0
        fun memo()=TranslationDigestMemo(db,{stamp}){reads++;it.sha256()}
        val first=memo();val hash=first.digest(file);first.commit()
        val second=memo();assertEquals(hash,second.digest(file));assertEquals(1,reads)
        val ts=Files.getLastModifiedTime(file)
        Files.write(file,"xyz".toByteArray(Charsets.UTF_8));Files.setLastModifiedTime(file,ts);stamp="1|3|123.212"
        assertNotEquals(hash,second.digest(file));assertEquals(2,reads)
        Files.write(db,"broken".toByteArray(Charsets.UTF_8))
        assertEquals(file.sha256(),memo().digest(file));assertEquals(3,reads)
        val unreliable=TranslationDigestMemo(db,{null}){reads++;it.sha256()}
        repeat(2){unreliable.digest(file)}
        assertEquals(5,reads)
    }
    @Test fun changedDuringReadIsNotMemorized() {
        var n=0
        val root=temp.root.toPath()
        val file=Files.write(root.resolve("sample"),"abc".toByteArray(Charsets.UTF_8))
        val memo=TranslationDigestMemo(root.resolve("memo"),{(++n).toString()})
        assertThrows(IllegalStateException::class.java){memo.digest(file)}
    }
    @Test fun sameFingerprintForEveryLanguageAndFallback() {
        val dir=temp.root.toPath()
        val source=Files.createDirectories(dir.resolve("source"))
        val fallback=Files.createDirectories(dir.resolve("alt"))
        val cn=Files.write(dir.resolve("cn"),"译文".toByteArray(Charsets.UTF_8))
        val files=listOf("jp","en","kr").map{lang->
            val rel="$lang/${lang.uppercase()}_name.json"
            val f=(if(lang=="kr")fallback else source).resolve(rel)
            Files.createDirectories(f.parent)
            Files.write(f,"{$lang}".toByteArray(Charsets.UTF_8))
            // Use the normalized game paths supplied by ContainerPatchInstaller on every OS.
            TranslationBuildCache.Input(cn,source.resolve(rel).toString().replace('\\','/'))
        }
        val storage=ContainerWorkspaceStorage(source,indexFallbackRoot=fallback)
        val paths=files.map{it.originalPath}
        val cache=TranslationBuildCache(dir.resolve("cache"))
        val first=cache.fingerprint("pkg",files,storage,readOriginal=storage.indexSourceReader(paths))
        fun current()=cache.fingerprint("pkg",files,storage,sourceHash=storage.indexSourceHashes(paths){it.sha256()})
        assertEquals(first,current())
        Files.write(fallback.resolve("kr/KR_name.json"),"{ko}".toByteArray(Charsets.UTF_8))
        assertNotEquals(first,current())
        Files.write(Files.createDirectories(source.resolve("kr")).resolve("KR_name.json"),"{kr}".toByteArray(Charsets.UTF_8))
        assertEquals(first,current())
    }
}
