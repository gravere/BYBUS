package com.example.limbuszhcn.mods

import java.io.RandomAccessFile
import java.nio.file.Path

/**
 * Retain an author-supplied Android SD prefab with its controller, transforms
 * and dependent effects as a single asset. Never adapt a desktop graph here.
 * The bundled reference is a hint at import. The installed base must pass the
 * same checks independently before the private copy can become active.
 */
internal object AndroidAppearance {
    private val targetPattern=Regex("""1(?:0[1-9]|1[0-2])\d{2}/[a-f0-9]{32}/[a-f0-9]{32}/[a-f0-9]{64}""")
    private val visualClasses=setOf(1,4,21,23,28,33,43,48,49,74,91,95,114,142,198,199,210,212,213,222,224,320,331,687078895)
    private val rewritable=setOf(21,28,142,213,687078895)
    private val cacheKey=Regex("[a-f0-9]{32}")
    internal data class Qualification(val unit:String,val dependencies:List<AndroidRetainedVisualGraph.External> = emptyList(),
                                      val portraitCompanion:Boolean=false)
    internal data class Detected(val target:String,val proof:Qualification)
    fun parse(target:String):List<String> {
        require(targetPattern.matches(target)){"战斗外观的原始资源标识不完整"}
        return target.split('/')
    }
    fun detect(root:Path,entry:InstallerBundles.Entry):Detected? {
        val reference=entry.reference?:return null
        val original=root.resolve(reference)
        fun cache(p:String)=p.substringBeforeLast('/').substringBeforeLast('/').substringAfterLast('/')
            .lowercase().takeIf(cacheKey::matches)
        val installCache=cache(entry.path);val rollbackCache=cache(reference)
        if(installCache!=null && rollbackCache!=null && installCache!=rollbackCache)return null
        val cache=installCache?:rollbackCache?:return null
        return runCatching {
            val proof=inspect(original,root.resolve(entry.path),cache)
            Detected("${proof.unit}/$cache/${entry.target}/${UnityArchive.entryContentDigest(original)}",proof)
        }.getOrNull()
    }
    fun qualify(original:Path,patched:Path,cache:String):String = inspect(original,patched,cache).also {
        require(it.dependencies.isEmpty()) { "战斗外观需要通过安装缓存验证其完整依赖" }
    }.unit
    fun inspect(original:Path,patched:Path,cache:String):Qualification =
        RandomAccessFile(original.toFile(),"r").use { old ->
            RandomAccessFile(patched.toFile(),"r").use { next ->
                val mod=UnityArchive.Source(next)
                val b=mod.table
                require(b.platform==13 && b.version==22 && b.little && (mod.singleCab || mod.hasTextureStream))
                val base=UnityArchive.Source(old)
                val a=base.table
                require(a.platform==b.platform && a.version==b.version && a.little && a.engine==b.engine)
                require(base.cabName==mod.cabName && base.cabName.matches(Regex("CAB-[a-fA-F0-9]{32}")))
                require(a.externalTable().contentEquals(b.externalTable()))
                val root=a.objects.single{it.classId==142}
                require(b.objects.single{it.classId==142}.pathId==root.pathId)
                require(base.name(root)=="$cache.bundle" && mod.name(mod.objects.getValue(root.pathId))==base.name(root))
                if(mod.hasTextureStream) {
                    val companion=AndroidVisualPair.qualifyPortraitCompanion(base,mod,root)
                    return if(companion!=null)Qualification(companion,portraitCompanion=true)
                    else Qualification(AndroidVisualPair.qualify(base,mod,root))
                }
                // Existing isolated prefab redirects keep their narrow checks.
                // A same-root controller replacement has a separate closed
                // graph proof; it cannot pass on a failed portable preview.
                val unit=try { PortableSkin.redirectedUnit(base,mod) }
                    catch (_:IllegalArgumentException) { null } catch (_:NoSuchElementException) { null }
                if(unit==null) {
                    val proof=AndroidRetainedVisualGraph.qualify(base,mod,root)
                    return Qualification(proof.unit,proof.external)
                }
                require(b.classes.all{it in visualClasses && it in a.classes})
                // Compare existing non-art objects byte for byte in storage order.
                // In particular never permit an additional/replaced shader.
                for(obj in a.objects.sortedBy{it.start}) {
                    val replacement=mod.objects.getValue(obj.pathId)
                    require(replacement.classId==obj.classId)
                    if(obj.classId !in rewritable) {
                        require(obj.size==replacement.size && obj.size<=8*1024*1024)
                        require(base.bytes(obj).contentEquals(mod.bytes(replacement)))
                    }
                }
                for(obj in b.objects.sortedBy{it.start}) {
                    when(obj.classId) {
                        48 -> require(obj.pathId in base.objects)
                        28 -> {
                            // The Unity 22 Android texture prefix is small even for
                            // a 16 MiB atlas. Do not allocate all texels to inspect it.
                            val r=UnityArchive.Reader(mod.prefix(obj,1100),true)
                            r.skip(r.count(1024));r.align();r.skip(4)
                            val w=r.int();val h=r.int();val size=r.int()
                            require(w in 1..8192 && h in 1..8192 && w.toLong()*h<=16777216L)
                            require(size in 1..obj.size-r.pos)
                            r.skip(4)
                            require(r.int() in setOf(3,4,34,50,54))
                        }
                    }
                }
                Qualification(unit)
            }
        }
}
