package com.example.limbuszhcn

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.example.limbuszhcn.container.ContainerStatus
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.security.KeyStore
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** App-only session. Neither game profiles nor exports contain website credentials. */
internal class PortalStorage(context:Context, private val alias:String="bybus.website.session.v1") {
    // The launcher and the team editor can own different Activity view models.
    // Invalidate their in-memory cache without copying any credentials into preferences.
    private companion object {
        val versions=java.util.concurrent.ConcurrentHashMap<String,java.util.concurrent.atomic.AtomicLong>()
    }
    private val version=versions.computeIfAbsent(alias){java.util.concurrent.atomic.AtomicLong()}
    val revision:Long get()=version.get()
    private val file=AtomicFile(File(context.noBackupFilesDir,alias))
    private fun key(create:Boolean):SecretKey {
        val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (store.getKey(alias,null) as? SecretKey)?.let{return it}
        require(create)
        val generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return generator.generateKey()
    }
    fun write(token:String) {
        require(token.matches(Regex("[0-9a-fA-F]{64}")))
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key(true))
        require(cipher.iv.size==12)
        val data=cipher.iv+cipher.doFinal(token.toByteArray(Charsets.US_ASCII))
        val output=file.startWrite()
        try {output.write(data);file.finishWrite(output);version.incrementAndGet()}catch(e:Exception){file.failWrite(output);throw e}
    }
    fun read():String? {
        val data=try{file.openRead().use{input->
            val bytes=ByteArray(92)
            java.io.DataInputStream(input).readFully(bytes)
            require(input.read()==-1)
            bytes
        }}catch(_:java.io.FileNotFoundException){return null}
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(false),GCMParameterSpec(128,data,0,12))
        return String(cipher.doFinal(data,12,data.size-12),Charsets.US_ASCII)
    }
    fun clear(){
        file.delete()
        version.incrementAndGet()
        if(file.baseFile.exists())KeyStore.getInstance("AndroidKeyStore").apply{load(null);deleteEntry(alias)}
    }
}

internal object PortalDiagnostics {
    const val LIMIT=2*1024*1024
    fun capture(context:Context,state:LauncherUiState):ByteArray {
        // The usual export path can point at a file that the user is still sharing.
        // Use a separate private scratch folder and never invoke the SAF export flow.
        val root=File(context.cacheDir,"feedback-diagnostic").apply{check(isDirectory||mkdirs())}
        root.listFiles().orEmpty().filter { it.name.startsWith("upload-") && it.isDirectory &&
            it.canonicalFile.parentFile==root.canonicalFile && System.currentTimeMillis()-it.lastModified()>86400000L
        }.forEach{it.deleteRecursively()}
        val work=Files.createTempDirectory(root.toPath(),"upload-").toFile()
        return try {
            val archive=DebugLogExporter(context).export(state.container?:ContainerStatus(false,false,"未读取游戏状态"),state.translation,work)
            fit(archive)
        }finally{work.deleteRecursively()}
    }

    /** Only runs on the export we just created. Keep structured files intact.
     * Reduce the oldest logs and omit opaque exit traces on the constrained upload path. */
    fun fit(file:File):ByteArray {
        if(file.length() in 1L..LIMIT.toLong())return file.readBytes()
        ZipFile(file).use{source->
            for(cap in listOf(192,64,16)) {
                val sink=ByteArrayOutputStream()
                val dropped=mutableListOf<String>()
                ZipOutputStream(sink).use { zip->
                    for(entry in source.entries().asSequence()) {
                        val name=entry.name
                        if(entry.isDirectory)continue
                        val text=name.endsWith(".log")||name.endsWith(".txt")
                        val limit=(if(text)cap else 512)*1024
                        if(name.endsWith(".pb") || entry.size !in 0..(8L*1024*1024) || !text && entry.size>limit) {
                            dropped+=name;continue
                        }
                        zip.putNextEntry(ZipEntry(name))
                        source.getInputStream(entry).use { input->
                            if(text && entry.size>limit){
                                dropped+=name
                                val skip=entry.size-limit
                                var offset=0L
                                while(offset<skip) {
                                    val count=input.skip(skip-offset)
                                    if(count<=0){if(input.read()<0)break;offset++}else offset+=count
                                }
                                zip.write("[recent log tail]\n".toByteArray())
                            }
                            input.copyTo(zip)
                        }
                        zip.closeEntry()
                    }
                    zip.putNextEntry(ZipEntry("upload-limits.txt"))
                    zip.write(("Partial upload. Shortened or omitted:\n"+dropped.joinToString("\n")).toByteArray())
                    zip.closeEntry()
                }
                if(sink.size()<=LIMIT)return sink.toByteArray()
            }
        }
        throw PortalError(413,"诊断包精简后仍超过 2 MB，未发送。")
    }
}
