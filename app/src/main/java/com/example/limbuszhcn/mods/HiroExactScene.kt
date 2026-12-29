package com.example.limbuszhcn.mods

import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/** Exact b511 Android mapping of the user's Hiro 2.0.1 data-only archive. No scripts
 * are loaded. A different package, cache, target digest or layout remains unqualified.
 * The compatible case preserves the authored Spine/atlas, clips and Sprite PPtrs instead
 * of flattening them into a partial crop. Android stock shaders and .resS are unchanged. */
internal object HiroExactScene {
    const val FORMAT = "Unity · 完整场景（希罗 2.0.1）"
    const val OUTER = "faa3b852bdd6b9bf309e992a308fb9ff56d611427cbd67ecb4c181aeac8790c6"
    const val AUTHOR = "6e04da543431d7eeed861970eb582066b9c3562f34d970519c8182b62fa3a1b3"
    const val OLD_PC = "117655498f37c8f8ad007cc6c6124cd310b0a7e7383c73d860165fb430ce070f"
    const val BASE = "68656dfff4c178eeabfe19c4c563949f8e68e689d57f47096d2ed8280aec6782"
    const val CACHE = "977b949a63c3203388cc1143c4c226ab"
    const val PC_KEY = "272def915b97e59677d3ae4de6a81b79"
    const val ANDROID_KEY = "8eef404a3858d6a904a4a58037b877fb"
    const val SUFFIX = "/UnityCache/Shared/$CACHE/$ANDROID_KEY/__data"
    // Only the exact registered Android Shared cache, not Assets or a lookalike tree.
    fun sharedRoot(stock:Path):Path? {
        if(!stock.isAbsolute || stock.normalize()!=stock || stock.fileName?.toString()!="__data") return null
        val version=stock.parent ?: return null; val cache=version.parent ?: return null; val shared=cache.parent ?: return null
        if(version.fileName?.toString()!=ANDROID_KEY || cache.fileName?.toString()!=CACHE || shared.fileName?.toString()!="Shared" ||
            shared.parent?.fileName?.toString()!="UnityCache" || shared.parent?.parent?.fileName?.toString()!="files" ||
            listOf(stock,version,cache,shared).any(Files::isSymbolicLink)) return null
        return shared
    }
    // Digest of the byte-exact, independently read back, b511 mobile result.
    const val OUTPUT = "d8d38b39371a0857e387c50bf10e25afe95e1ac52e69a6d45883ca5df6a41696"
    private const val DISK_NEED = 480L*1024*1024
    // The desktop stock atlas absent from Android is neither authored nor newly added.
    private const val PC_ONLY_STOCK = 2978985687117647178L
    private val existingChanges = setOf(-8439514355796776191L,-8257240689474608653L,-8192620055589621765L,-8080586321916468115L,
        -7996034829656042715L,-7713499990036759616L,-7313274336337845653L,-7288407788821284865L,
        -6697683976078380555L,-6590001519519193366L,-6227102177061616357L,-6055914757228583224L,
        -5553012763394589626L,-4772838237119393272L,-3930344318925955791L,-2533218764004535543L,
        -2329638803748179391L,-1229227593070587182L,-776626375297361813L,-283107350588982710L,
        -180893347714888609L,637063991467821051L,739444339827100739L,2044816628078469797L,
        2102410239480301157L,2610989679427113234L,3281427423511321600L,3401508015531068420L,
        3827553734643032948L,4978383583949337951L,5295557995783589273L,5625761102093340113L,
        5850746018949411405L,6583505166620873883L,8168101540836652622L)

    fun candidate(source:Path, raw:Path, entries:List<String>, layout:List<InstallerBundles.Entry>):Boolean {
        val item=layout.singleOrNull() ?: return false
        if(item.target!=PC_KEY || entries.size!=8 || item.reference==null ||
            Files.size(source)!=48553375L || ModStore.digest(source)!=OUTER) return false
        val author=raw.resolve(item.path); val stock=raw.resolve(item.reference)
        require(Files.isRegularFile(author,NOFOLLOW_LINKS) && Files.isRegularFile(stock,NOFOLLOW_LINKS) &&
            ModStore.digest(author)==AUTHOR && ModStore.digest(stock)==OLD_PC)
        return true
    }

    fun reserved(asset:ModStore.Asset) = asset.kind==ModStore.Kind.BUNDLE && asset.target==ANDROID_KEY && asset.sha256==AUTHOR

    fun matches(owner:ModStore.Package,asset:ModStore.Asset) = owner.id==OUTER && owner.format==FORMAT &&
        owner.dependencies.isEmpty() && owner.assets.singleOrNull()==asset && reserved(asset)

    fun exportNotice(owner:ModStore.Package):String? =
        if(owner.id==OUTER && owner.format==FORMAT) "请保留希罗作者的原始 RAR。转换后的 BYBUS ZIP 不能还原整包，不会创建导出文件。" else null

    fun adapt(version:String, stock:Path, incoming:Path, destination:Path) {
        require(ExactSceneProfile.supportsBuild(version) && sharedRoot(stock)!=null) {
            "当前版本或缓存位置不符合此完整场景的要求，未修改游戏资源"
        }
        val target=destination.toAbsolutePath().normalize()
        require(Files.notExists(target,NOFOLLOW_LINKS) && Files.isDirectory(target.parent,NOFOLLOW_LINKS) &&
            Files.isRegularFile(stock,NOFOLLOW_LINKS) && Files.isRegularFile(incoming,NOFOLLOW_LINKS) &&
            ModStore.digest(stock)==BASE && ModStore.digest(incoming)==AUTHOR) { "希罗作者资源或 Android 原版的摘要不符，未启用" }
        require(Files.getFileStore(target.parent).usableSpace>=DISK_NEED) { "完整重建需要至少 480 MiB 暂存空间，未启用" }
        val buffer=ByteArray(128*1024)
        val maxBlock=minOf(16L*1024*1024,Runtime.getRuntime().maxMemory()/16).toInt()
        val textureBudget=minOf(64L*1024*1024,Runtime.getRuntime().maxMemory()/5)
        val body=Files.createTempFile(target.parent,"hiro-body-",".tmp")
        var tmp:Path?=null
        try {
            RandomAccessFile(stock.toFile(),"r").use { sf -> RandomAccessFile(incoming.toFile(),"r").use { mf ->
                val mobile=UnityArchive.Source(sf,maxBlock); val authored=UnityArchive.Source(mf,maxBlock)
                val m=mobile.table;val a=authored.table
                require(m.platform==13 && a.platform!=13 && m.version==22 && a.version==22 && m.little && a.little &&
                    m.engine==a.engine && mobile.fileEngine==authored.fileEngine && mobile.cabName==authored.cabName &&
                    m.classes==a.classes && m.classes.indices.all { m.sameTypeAt(a,it) } &&
                    m.externalTable().contentEquals(a.externalTable()) && m.scriptReferences()==a.scriptReferences() &&
                    mobile.hasTextureStream && authored.hasTextureStream && mobile.objects.size==2620 && authored.objects.size==2699)
                val extra=a.objects.filter{it.pathId !in mobile.objects && it.pathId!=PC_ONLY_STOCK}
                require(extra.size==78 && extra.groupingBy { it.classId }.eachCount()==mapOf(28 to 39,213 to 39))
                require(existingChanges.size==35 && existingChanges.all { id->
                    val old=mobile.objects[id];val next=authored.objects[id]
                    old!=null && next!=null && old.type==next.type && old.classId==next.classId })
                require(existingChanges.map{mobile.objects.getValue(it).classId}.groupingBy{it}.eachCount()==mapOf(28 to 22,49 to 2,74 to 11))
                val selected=existingChanges+extra.map{it.pathId}
                val rows=ArrayList<UnityArchive.ObjectInfo>(2698)
                val zeros=ByteArray(8)
                var bodyLen=0L
                Files.newOutputStream(body).buffered(buffer.size).use { out ->
                    for(original in m.objects+extra) {
                        val patched=original.pathId in selected
                        val src=if(patched)authored else mobile
                        val obj=src.objects.getValue(original.pathId)
                        val start=bodyLen
                        val len=if(patched && obj.classId==28) {
                            require(obj.size in 1..(16*1024*1024+4096))
                            UnityTexture.writeNormalizedBounded(src.bytes(obj),m.trees[obj.type],true,
                                src::resolveStream,textureBudget,{n->require(n in 1..(16*1024*1024+4096) && start+n<=320L*1024*1024)},out)
                        } else {
                            var at=0
                            while(at<obj.size) {val count=minOf(buffer.size,obj.size-at)
                                src.readObject(obj,at,buffer,count);out.write(buffer,0,count);at+=count}
                            obj.size
                        }
                        val aligned=(start+len+7) and -8L
                        require(len>0 && aligned in 1..320L*1024*1024)
                        out.write(zeros,0,(aligned-start-len).toInt())
                        rows+=obj.copy(start=start.toInt(),size=len)
                        bodyLen=aligned
                    }
                }
                require(rows.size==2698 && bodyLen==Files.size(body))
                val hdr=m.filePatchPrefix(rows,bodyLen)
                val entries=mobile.entries().map{if(it.name==mobile.cabName)it.copy(length=hdr.size+bodyLen) else it}
                val bundle=UnityArchive.fileBundlePrefix(mobile.fileVersion,mobile.filePlayer,mobile.fileEngine,entries)
                val outFile=Files.createTempFile(target.parent,"hiro-scene-",".tmp").also{tmp=it}
                Files.newOutputStream(outFile).buffered(buffer.size).use{out->
                    out.write(bundle)
                    for(e in entries) if(e.name==mobile.cabName) {
                        out.write(hdr); Files.newInputStream(body).use{it.copyTo(out,buffer.size)}
                    }else mobile.copyEntry(e.name,out,buffer)
                }
                require(Files.size(outFile)==bundle.size+entries.sumOf{it.length} &&
                    ModStore.digest(stock)==BASE && ModStore.digest(incoming)==AUTHOR) { "希罗场景重建期间资源已更改" }
                require(ModStore.digest(outFile)==OUTPUT) { "希罗场景整包读回不一致，未启用" }
                Files.move(outFile,target)
            }}
        } finally {tmp?.let{Files.deleteIfExists(it)};Files.deleteIfExists(body)}
    }
}