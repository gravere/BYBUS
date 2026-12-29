package com.example.limbuszhcn.mods

import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/** The exact author LeiHeng 0.9 scene, rebuilt against verified Android b511, not
 * a renaming of its PC cache. Unrelated Android objects, shaders and streams stay
 * byte-identical. No bundled executable/script is used for conversion or loading. */
internal object LeiHengExactScene {
    const val FORMAT="Unity · 完整场景（环鸿 0.9）"
    const val OUTER="1c670e64a583cb47ef8cf7dff1d2a07db0efb041c22bb748692bd2c53319251a"
    const val AUTHOR="0816139206f62697077eb4c5921f20245520ce0c1043afcf7cbef41ee78ef78d"
    const val ROLLBACK="ae6aaf8076c7aa6d498ca62615d6a2b430f2f410dca9eadc2408c40b0dd7971f"
    const val BASE="f1ec1c4e24fb29ee9c1a4d9aae9ef7372cce25c828a146c5704180471f7f63ab"
    const val CACHE="7c27469e3044a45077a55c54bf396212"
    const val PC_KEY="c6be430e9fc57b3d0904219cc00ff845"
    const val ANDROID_KEY="64d4bf0c58eea59f0b4cb2c97d27e289"
    const val SUFFIX="/UnityCache/Shared/$CACHE/$ANDROID_KEY/__data"
    // Whole output digest established by an independent array-normalized writer and re-read.
    const val OUTPUT="618ee5ddbd8a0a641ca0aed88243f775e040222f1fc1c16210226580f5e1ec6f"
    private const val OUTPUT_BYTES=58272601L
    private val untouchedDesktopOnly=setOf(-4470422703442554636L,-3950440311457040452L,7648126210172663740L)
    private val authoredClips=setOf(-9067858583013724947L,-8852418550567818765L,-5718763327644453424L,-4341914483199807967L,-3998757445007198340L,-485702476961270968L,-26780175196255809L,874795044571622017L,1128157786408049451L,2825466558326476471L,3756553510014069556L,3987092298855906508L,4508265788713776417L,5385186215792120194L,5438657862906782737L,6058394713196502846L,7583142340304445236L,7669000492387050615L)

    fun sharedRoot(path:Path):Path? {
        if(!path.isAbsolute || path.normalize()!=path || path.fileName?.toString()!="__data") return null
        val version=path.parent ?: return null
        val cache=version.parent ?: return null
        val shared=cache.parent ?: return null
        if(version.fileName?.toString()!=ANDROID_KEY || cache.fileName?.toString()!=CACHE ||
            shared.fileName?.toString()!="Shared" || shared.parent?.fileName?.toString()!="UnityCache" ||
            shared.parent?.parent?.fileName?.toString()!="files" ||
            listOf(path,version,cache,shared).any(Files::isSymbolicLink)) return null
        return shared
    }

    fun candidate(source:Path,raw:Path,entries:List<String>,layout:List<InstallerBundles.Entry>):Boolean {
        val item=layout.singleOrNull() ?: return false
        if(item.target!=PC_KEY)return false
        val author=raw.resolve(item.path)
        if(!Files.isRegularFile(author,NOFOLLOW_LINKS)||Files.size(author)!=104121712L||ModStore.digest(author)!=AUTHOR)return false
        // The identified author bytes cannot fall through to partial installation
        // just because a repacked input removed the original proof and rollback.
        require(entries.size==8 && Files.size(source)==23149812L && ModStore.digest(source)==OUTER) {
            "环鸿需要完整作者原 7z，重新打包或缺少组成文件时不会启用"
        }
        val reference=raw.resolve(requireNotNull(item.reference){"环鸿原包缺少作者配对回滚件"})
        require(Files.isRegularFile(reference,NOFOLLOW_LINKS)&&ModStore.digest(reference)==ROLLBACK) {
            "环鸿作者配对回滚件不同，未导入任何部分"
        }
        return true
    }

    fun reserved(asset:ModStore.Asset)=
        asset.kind==ModStore.Kind.BUNDLE && asset.target==ANDROID_KEY && asset.sha256==AUTHOR

    fun matches(owner:ModStore.Package,asset:ModStore.Asset)=
        owner.id==OUTER && owner.format==FORMAT && owner.dependencies.isEmpty() &&
            owner.assets.singleOrNull()==asset && reserved(asset)

    fun adapt(version:String,stock:Path,incoming:Path,destination:Path) {
        require(ExactSceneProfile.supportsBuild(version) && sharedRoot(stock)!=null){"当前版本或缓存位置不符合此完整场景的要求，未修改游戏资源"}
        val target=destination.toAbsolutePath().normalize()
        require(Files.notExists(target,NOFOLLOW_LINKS) && Files.isDirectory(target.parent,NOFOLLOW_LINKS) &&
            Files.isRegularFile(stock,NOFOLLOW_LINKS) && Files.isRegularFile(incoming,NOFOLLOW_LINKS) &&
            ModStore.digest(stock)==BASE && ModStore.digest(incoming)==AUTHOR) {
            "环鸿作者资源或 Android 原版摘要不符，未启用"
        }
        require(Files.getFileStore(target.parent).usableSpace>=128L*1024*1024) {
            "环鸿的整场景重建需要至少 128 MiB 临时空间，未启用"
        }
        val buffer=ByteArray(128*1024)
        val maxBlock=minOf(16L*1024*1024,Runtime.getRuntime().maxMemory()/16).toInt()
        val textureBudget=minOf(64L*1024*1024,Runtime.getRuntime().maxMemory()/5)
        val spool=Files.createTempFile(target.parent,"leiheng-body-",".tmp")
        var pending:Path?=null
        try {
            RandomAccessFile(stock.toFile(),"r").use { sf -> RandomAccessFile(incoming.toFile(),"r").use { mf ->
                val mobile=UnityArchive.Source(sf,maxBlock)
                val authored=UnityArchive.Source(mf,maxBlock)
                val m=mobile.table
                val a=authored.table
                require(m.platform==13 && a.platform==19 && m.version==22 && a.version==22 && m.little && a.little &&
                    m.engine==a.engine && mobile.fileEngine==authored.fileEngine && mobile.cabName==authored.cabName &&
                    m.externalTable().contentEquals(a.externalTable()) && m.scriptReferences()==a.scriptReferences() &&
                    mobile.hasTextureStream && authored.hasTextureStream && mobile.objects.size==5012 && authored.objects.size==5085) {
                    "环鸿整场景类型或基础布局不匹配"
                }
                require(a.objects.filter{it.pathId !in mobile.objects && it.pathId in untouchedDesktopOnly}.let {
                    it.map{row->row.pathId}.toSet()==untouchedDesktopOnly && it.all{row->row.classId==28}
                })
                val extra=a.objects.filter{it.pathId !in mobile.objects && it.pathId !in untouchedDesktopOnly}
                require(extra.size==70 && extra.groupingBy{it.classId}.eachCount()==mapOf(28 to 35,213 to 35))
                require(authoredClips.size==18 && authoredClips.all { id ->
                    val before=mobile.objects[id];val change=authored.objects[id]
                    before!=null && change!=null && before.classId==74 && change.classId==74 && before.type==change.type
                })
                val additions=extra.mapTo(hashSetOf()){it.pathId}
                val selected=authoredClips+additions
                // Every changed raw clip and sprite's typed references must close
                // on the Android originals plus the complete set of new objects.
                var references=0
                for (id in selected) {
                    val o=authored.objects.getValue(id)
                    require(o.type in m.classes.indices && m.classes[o.type]==o.classId && m.sameTypeAt(a,o.type))
                    if(o.classId!=28)requireNotNull(m.trees[o.type]).pointerFields(authored.bytes(o),true){_,slot,path->
                        if(path!=0L) {
                            require(slot==0 && (path in mobile.objects || path in additions))
                            references++
                        }
                    }
                }
                require(references==134){"环鸿动画和精灵的对象引用没有完整闭合"}

                val rows=ArrayList<UnityArchive.ObjectInfo>(5082)
                val pad=ByteArray(8)
                var written=0L
                Files.newOutputStream(spool).buffered(buffer.size).use { sink ->
                    for(seed in m.objects+extra) {
                        val changed=seed.pathId in selected
                        val source=if(changed)authored else mobile
                        val obj=source.objects.getValue(seed.pathId)
                        val start=written
                        val len=if(changed && obj.classId==28) {
                            require(obj.size in 1..(16*1024*1024+4096))
                            UnityTexture.writeNormalizedBounded(source.bytes(obj),m.trees[obj.type],true,
                                source::resolveStream,textureBudget,{n-> require(n in 1..(16*1024*1024+4096) && start+n<=96L*1024*1024) },sink)
                        } else {
                            var at=0
                            while(at<obj.size) {
                                val n=minOf(buffer.size,obj.size-at)
                                source.readObject(obj,at,buffer,n)
                                sink.write(buffer,0,n)
                                at+=n
                            }
                            obj.size
                        }
                        val aligned=(start+len+7) and -8L
                        require(len>0 && aligned in 1..96L*1024*1024)
                        sink.write(pad,0,(aligned-start-len).toInt())
                        rows+=obj.copy(start=start.toInt(),size=len)
                        written=aligned
                    }
                }
                require(rows.size==5082 && written==Files.size(spool))
                val cab=m.filePatchPrefix(rows,written)
                val entries=mobile.entries().map { if(it.name==mobile.cabName)it.copy(length=cab.size+written) else it }
                val prefix=UnityArchive.fileBundlePrefix(mobile.fileVersion,mobile.filePlayer,mobile.fileEngine,entries)
                val wrote=Files.createTempFile(target.parent,"leiheng-scene-",".tmp").also{pending=it}
                Files.newOutputStream(wrote).buffered(buffer.size).use{out->
                    out.write(prefix)
                    for(entry in entries) if(entry.name==mobile.cabName) {
                        out.write(cab)
                        Files.newInputStream(spool).use{it.copyTo(out,buffer.size)}
                    } else mobile.copyEntry(entry.name,out,buffer)
                }
                require(Files.size(wrote)==OUTPUT_BYTES && Files.size(wrote)==prefix.size+entries.sumOf{it.length} &&
                    ModStore.digest(stock)==BASE && ModStore.digest(incoming)==AUTHOR && ModStore.digest(wrote)==OUTPUT) {
                    "环鸿整场景读回不匹配，未提交任何资源"
                }
                Files.move(wrote,target)
            }}
        } finally {
            pending?.let{Files.deleteIfExists(it)}
            Files.deleteIfExists(spool)
        }
    }
}
