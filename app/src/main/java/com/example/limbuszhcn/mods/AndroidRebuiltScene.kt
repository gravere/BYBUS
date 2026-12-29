package com.example.limbuszhcn.mods

import com.example.limbuszhcn.mods.AndroidRetainedVisualGraph.InstalledDependency
import com.example.limbuszhcn.mods.UnityArchive.ObjectInfo
import com.example.limbuszhcn.mods.UnityArchive.Reader
import com.example.limbuszhcn.mods.UnityArchive.Source
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.MessageDigest

/**
 * Some Android installers expose the target's address from a different stock
 * scene. The target proves the address. The second, independently installed
 * CAB proves the controller, scripts and dependency graph. Never use a
 * rollback supplied by the archive as the witness for that second scene.
 */
internal object AndroidRebuiltScene {
    data class Binding(val cab:String, val targetDigest:String, val address:String)
    private val sd=Regex("""Assets/Resources_moved/Prefab/SD/(?:[^/]+/)*(1(?:0[1-9]|1[0-2])\d{2})_[^/]+Appearance\.prefab""",RegexOption.IGNORE_CASE)
    private val hash=Regex("[0-9a-fA-F]{32}")
    private val visual=setOf(1,4,20,21,23,28,33,43,48,49,74,91,95,96,114,137,142,198,199,210,212,213,222,224,320,331,687078895)
    private val inserted=setOf(1,4,21,28,48,198,199,213)
    private val previewGeometry=setOf("m_Rect","m_Offset","m_PixelsToUnits","m_RD","m_PhysicsShape")

    fun identify(base:Source,mod:Source,root:ObjectInfo):AndroidAppearance.Qualification {
        require(base.hasTextureStream && mod.singleCab && mod.objects.size in 1..32_768)
        require(mod.table.classes.all { it in visual })
        val origin=AndroidRetainedVisualGraph.rebuiltExports(base,root)
        val (address,_)=origin.distinct().single {
            sd.matches(it.first) && base.objects[it.second]?.classId==1
        }
        val unit=sd.matchEntire(address)!!.groupValues[1]
        val published=AndroidRetainedVisualGraph.rebuiltExports(mod,mod.objects.getValue(root.pathId))
        require(published.filter{ it.first==address && mod.objects[it.second]?.classId==1 }.distinct().size==1)
        require(published.all { (name,id) ->
            id in mod.objects && ".." !in name && '\\' !in name && name.startsWith("Assets/")
        })
        // Reject a PC graph or a new script-like asset even before installation.
        require(mod.table.scriptReferences().isNotEmpty() && mod.table.objects.all { it.size in 1..16*1024*1024+4096 })
        return AndroidAppearance.Qualification(unit,rebuilt=Binding(mod.cabName,signature(base,unit,origin),address))
    }

    /** The gallery preview may be re-exported at a different resolution under
     * the same cache key. Include every scene object, every texture stream,
     * and all preview links. Only its own crop and mesh may differ. */
    fun signature(path:Path,unit:String):String=RandomAccessFile(path.toFile(),"r").use { f ->
        val src=Source(f)
        val root=src.table.objects.single{it.classId==142}
        signature(src,unit,AndroidRetainedVisualGraph.rebuiltExports(src,root))
    }
    private fun signature(base:Source,unit:String,scope:List<Pair<String,Long>>):String {
        val previews=scope.filter { (k,id) ->
            k.startsWith("Assets/Sprites/SkinPreview/") && k.substringAfterLast('/')=="$unit.png" &&
                base.objects[id]?.classId==213
        }.map{it.second}.toSet()
        require(previews.size<=1)
        val digest=MessageDigest.getInstance("SHA-256")
        fun tag(value:String) { digest.update(value.toByteArray());digest.update(0.toByte()) }
        tag("android-visual-source-1");tag(base.cabName)
        base.table.updateTypeDigest(digest)
        base.table.scriptReferences().forEach{tag(it.toString())}
        digest.update(base.table.externalTable())
        val buffer=ByteArray(64*1024)
        val sink=object:OutputStream() {
            override fun write(b:Int)=digest.update(b.toByte())
            override fun write(b:ByteArray,off:Int,len:Int)=digest.update(b,off,len)
        }
        for(o in base.table.objects.sortedBy{it.start}) {
            tag("${o.pathId}:${o.type}")
            if(o.pathId in previews) {
                val bytes=base.bytes(o)
                val fields=requireNotNull(base.table.trees[o.type]).pointerFields(bytes,true){ kind,file,id ->
                    tag("$kind:$file:$id")
                }
                for((key,range) in fields)if(key !in previewGeometry) {
                    tag(key);tag(range.count().toString());digest.update(bytes,range.first,range.count())
                }
            } else {
                tag(o.size.toString())
                var start=0
                while(start<o.size) {
                    val count=minOf(buffer.size,o.size-start)
                    base.readObject(o,start,buffer,count)
                    digest.update(buffer,0,count)
                    start+=count
                }
            }
        }
        for(entry in base.entries().filterNot{it.name==base.cabName}) {
            tag(entry.name);tag(entry.length.toString());base.copyEntry(entry.name,sink,buffer)
        }
        return digest.digest().joinToString(""){"%02x".format(it)}
    }

    fun verify(target:Path,payload:Path,claim:Binding,inventory:List<Path>):List<InstalledDependency> {
        val shared=target.parent.parent.parent
        val candidates=inventory.asSequence().filter {
            it!=target && it.fileName.toString()=="__data" && it.parent?.parent?.parent==shared &&
                hash.matches(it.parent.fileName.toString()) && hash.matches(it.parent.parent.fileName.toString()) &&
                !Files.isSymbolicLink(it.parent) && !Files.isSymbolicLink(it.parent.parent) &&
                Files.isRegularFile(it,NOFOLLOW_LINKS)
        }.distinct().take(6145).toList()
        require(candidates.size<=6144)
        val donors=candidates.filter {
            try { claim.cab in UnityArchive.cabHeaders(it) }
            catch (_:java.io.IOException){false}
            catch (_:IllegalArgumentException){false}
        }
        require(donors.size==1) { if(donors.isEmpty()) "未下载整包所需的原版战斗场景，请补全游戏资源"
            else "发现多份不同的原版战斗场景，无法确认来源" }
        val donor=donors.single()
        val digest=ModStore.digest(donor)
        val shaders=RandomAccessFile(target.toFile(),"r").use { t ->
            RandomAccessFile(donor.toFile(),"r").use { d ->
                RandomAccessFile(payload.toFile(),"r").use { m ->
                    verifyGraph(Source(t),Source(d),Source(m),claim)
                }
            }
        }
        val dependencies=mutableListOf(InstalledDependency(donor,digest))
        // A rebuilt graph can include stock shaders from other Android
        // scenes. Compare full compiled bytes, not the name or platform.
        // Only run the search at compilation, never from a render callback.
        if(shaders.isNotEmpty())for(file in candidates.sortedBy{it.parent.parent.fileName.toString()}) {
            if(file==donor || file==target)continue
            val found=try {
                RandomAccessFile(file.toFile(),"r").use { f ->
                    val src=Source(f)
                    if(src.table.platform!=13 || src.table.version!=22 || !src.table.little)emptySet()
                    else src.table.objects.filter { it.classId==48 && it.size in 1..16*1024*1024 }
                        .mapNotNullTo(mutableSetOf()) { ModStore.sha256(src.bytes(it)).takeIf(shaders::contains) }
                }
            } catch (_:java.io.IOException) {continue}
              catch (_:IllegalArgumentException) {continue}
              catch (_:NoSuchElementException) {continue}
              catch (_:IndexOutOfBoundsException) {continue}
            if(found.isNotEmpty()) {
                require(dependencies.size<16)
                dependencies+=InstalledDependency(file,ModStore.digest(file))
                shaders.removeAll(found)
                if(shaders.isEmpty())break
            }
        }
        require(shaders.isEmpty()){"缺少可核对的安卓原版特效材质，请先补全游戏资源"}
        return dependencies
    }

    private fun Source.exports()=AndroidRetainedVisualGraph.rebuiltExports(this,table.objects.single{it.classId==142})
    private fun verifyGraph(base:Source,donor:Source,mod:Source,claim:Binding):MutableSet<String> {
        val shaders=linkedSetOf<String>()
        require(donor.cabName==claim.cab && mod.cabName==claim.cab && donor.table.platform==13 &&
            donor.table.version==22 && donor.table.little && donor.table.engine==mod.table.engine &&
            mod.table.sameVisualSchema(donor.table) && mod.table.externalTable().contentEquals(donor.table.externalTable()) &&
            mod.table.scriptReferences()==donor.table.scriptReferences()) { "安卓场景的脚本、材质依赖或类型不一致" }
        require(donor.objects.keys.all { id -> donor.objects.getValue(id).type==mod.objects[id]?.type })
        val originals=donor.exports().toSet()
        val bound=base.exports().mapTo(mutableSetOf()){ (name,id)-> name to base.objects.getValue(id).classId }
        val result=mod.exports()
        require(result.all { row -> row in originals || (row.first to mod.objects.getValue(row.second).classId) in bound }) {
            "整包包含与目标无关的资源地址"
        }
        val roots=result.filter { it.first==claim.address && mod.objects.getValue(it.second).classId==1 }.map{it.second}.toSet()
        require(roots.size==1 && originals.any { it.second in roots && it.first.endsWith("Appearance.prefab",true) })
        val leaves=AndroidVisualPair.particleLeaves(donor,mod,roots).toMutableMap()
        val links=hashSetOf<Pair<Int,Long>>()
        var visits=0
        for(o in donor.table.objects.sortedBy{it.start}) {
            val raw=donor.bytes(o)
            requireNotNull(donor.table.trees[o.type]).pointerFields(raw,true){_,file,id->
                require(++visits<=1_000_000)
                if(file>0 && id!=0L)links+=file to id
            }
        }
        for(o in mod.table.objects.sortedBy{it.start}) {
            val old=donor.objects[o.pathId]
            require(old!=null || o.classId in inserted) { "整包新增了不支持的组件" }
            if(o.classId==28) {
                AndroidVisualPair.validateTexture(donor,mod,o)
                continue
            }
            val raw=mod.bytes(o)
            val fields=requireNotNull(mod.table.trees[o.type]).pointerFields(raw,true){_,file,id->
                require(++visits<=1_000_000)
                require(id==0L || if(file==0)id in mod.objects else file to id in links) { "场景资源缺失或引用了其他依赖" }
            }
            if(old==null) {
                if(o.classId==48) {
                    verifyAndroidShader(raw,fields)
                    shaders+=ModStore.sha256(raw)
                    require(shaders.size<=64)
                }
                continue
            }
            val before=donor.bytes(old)
            if(before.contentEquals(raw))continue
            val was=requireNotNull(donor.table.trees[o.type]).fields(before,true)
            val changed=fields.keys.filterTo(mutableSetOf()) { key ->
                !before.sliceArray(was.getValue(key)).contentEquals(raw.sliceArray(fields.getValue(key)))
            }
            when(o.classId) {
                142 -> require(changed.all{it in setOf("m_Name","m_PreloadTable","m_Container","m_AssetBundleName")})
                1 -> require(changed==setOf("m_IsActive"))
                4 -> for(id in AndroidVisualPair.appendedChildren(before,was.getValue("m_Children"),raw,fields.getValue("m_Children"))) {
                    require(leaves.remove(id)==o.pathId)
                }
                21 -> require(changed==setOf("m_SavedProperties"))
                49 -> AndroidRetainedVisualGraph.verifySpine(mod,o)
                114 -> require(changed.isNotEmpty() && changed.all{it=="scale" || it=="motionList"})
                198 -> require(changed.all { it.endsWith("Module") || it=="UVModule" })
                199 -> require(changed==setOf("m_Materials"))
                213 -> Unit
                else -> error("安卓整包修改了原场景的非外观组件 ${o.classId}")
            }
        }
        require(leaves.isEmpty()) { "新增粒子未正确挂接到战斗模型" }
        return shaders
    }

    private fun verifyAndroidShader(raw:ByteArray,fields:Map<String,IntRange>) {
        val platforms=Reader(raw.sliceArray(fields.getValue("platforms")),true)
        val ids=List(platforms.count(8)){platforms.int()}
        require(ids.isNotEmpty() && ids.all{it==9 || it==18} && platforms.pos==platforms.bytes.size) {
            "整包特效着色器不支持 Android"
        }
    }
}
