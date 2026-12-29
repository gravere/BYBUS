package com.example.limbuszhcn.mods

import com.example.limbuszhcn.mods.UnityArchive.ObjectInfo
import com.example.limbuszhcn.mods.UnityArchive.Reader
import com.example.limbuszhcn.mods.UnityArchive.Source
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.json.JSONObject

/** A narrowly qualified Android CAB is retained intact. A same-root Animator
 * redirect is not a still image: keep its full graph, including timeline,
 * particles, Spine data and all renderers. Stock files remain read only. */
internal object AndroidRetainedVisualGraph {
    private val cabId=Regex("CAB-[A-Fa-f0-9]{32}")
    private val hash=Regex("[a-fA-F0-9]{32}")
    private val unitKey=Regex("""(?:.*/)?(1(?:0[1-9]|1[0-2])\d{2})_[^/]+Appearance\.prefab""",RegexOption.IGNORE_CASE)
    private val classes=setOf(1,4,21,23,28,33,43,48,49,74,91,95,114,142,198,199,210,212,213,222,224,320,331,687078895)
    private val validExternalKinds=mapOf("Material" to 21,"Shader" to 48)
    data class External(val cab:String,val id:Long,val classes:Set<Int>)
    data class Proof(val unit:String,val external:List<External>)
    data class ShaderProof(val sources:List<String>,val hashes:Set<String>)
    data class InstalledDependency(val path:Path,val digest:String)
    private data class Reference(val file:Int,val id:Long)
    private data class Data(val raw:ByteArray,val fields:Map<String,IntRange>) {
        fun field(name:String)=raw.sliceArray(fields.getValue(name))
        fun reader(name:String)=Reader(field(name),true)
    }
    private data class Container(val scope:List<Pair<String,Long>>,val dependencies:List<String>)
    private data class Transform(val owner:Long,val parent:Long,val children:List<Long>)

    private fun Source.parse(o:ObjectInfo,visit:((String,Int,Long)->Unit)?=null):Data {
        require(o.size in 1..16*1024*1024) { "战斗外观包含过大的单个对象" }
        val bytes=bytes(o)
        val tree=requireNotNull(table.trees[o.type]) { "战斗外观缺少原生类型字段表" }
        val spans=if(visit==null)tree.fields(bytes,true) else tree.pointerFields(bytes,true,visit)
        return Data(bytes,spans)
    }
    private fun Reader.string(max:Int):String = take(count(max)).toString(Charsets.UTF_8).also {
        require(it.none { ch -> ch=='\uFFFD' || ch=='\u0000' })
        align()
    }
    private fun Reader.local():Long { require(int()==0);return long() }
    private fun Reader.locals():List<Long> = List(count(8192)) { local() }.also { require(pos==bytes.size) }
    private fun Reader.singleton():Long = local().also { require(pos==bytes.size) }

    private fun container(root:Data,maxPreload:Int=20000):Container {
        val preload=root.reader("m_PreloadTable")
        val count=preload.count(maxPreload)
        require(preload.bytes.size==4+12*count)
        val entries=root.reader("m_Container")
        // Same address can carry both a Sprite and its Texture2D, or a
        // GameObject and its associated typed subasset. Preserve row order.
        val scope=List(entries.count(16384)) {
            val name=entries.string(2048)
            val at=entries.count(count)
            entries.count(count-at)
            name to entries.local()
        }
        require(entries.pos==entries.bytes.size)
        val dep=root.reader("m_Dependencies")
        val deps=List(dep.count(64)){dep.string(64)}
        require(dep.pos==dep.bytes.size)
        return Container(scope,deps)
    }

    private fun dependencies(table:ByteArray):List<String> {
        val r=Reader(table,true)
        val result=List(r.count(64)) {
            r.cstr();r.skip(20)
            val path=r.cstr()
            val name=path.removePrefix("archive:/").substringBefore('/')
            require(cabId.matches(name) && path=="archive:/$name/$name") { "战斗外观包含无法确认的外部资源路径" }
            name.lowercase()
        }
        require(r.pos==table.size && result.distinct().size==result.size)
        return result
    }

    internal fun rebuiltExports(source:Source,root:ObjectInfo):List<Pair<String,Long>> {
        val table=container(source.parse(root),100_000)
        val names=dependencies(source.table.externalTable())
        require(names.all { it in table.dependencies } && table.dependencies.all { it in names })
        return table.scope
    }

    /** An Android packer may inline the stock material and shader CABs.
     * The dependency column becomes shorter, so byte equality of that column
     * would reject the complete asset. Prove the remaining external pointers
     * independently on the installed game before serving any file. */
    fun packed(base:Source,mod:Source,root:ObjectInfo):AndroidAppearance.Qualification {
        require(base.hasTextureStream && mod.singleCab && mod.objects.size in base.objects.size..32768)
        val a=base.table;val b=mod.table
        val before=container(base.parse(root),100_000)
        val current=container(mod.parse(mod.objects.getValue(root.pathId)),100_000)
        require(before==current && base.objects.all{ (id,o)->mod.objects[id]?.classId==o.classId })
        val shared=dependencies(a.externalTable())
        val retained=dependencies(b.externalTable())
        require(retained.size==1 && shared.size>retained.size && shared.first()==retained.first())
        val owner=before.scope.distinct().single{unitKey.matches(it.first) && base.objects[it.second]?.classId==1}
        val unit=unitKey.matchEntire(owner.first)!!.groupValues[1]
        val scripts=b.scriptReferences()
        require(scripts.isNotEmpty() && scripts.size<=256 && scripts.containsAll(a.scriptReferences()))
        val refs=scripts.toSet()
        val extra=linkedSetOf<Long>()
        var visited=0
        val packedShaders=linkedSetOf<String>()
        for(o in b.objects.sortedBy{it.start}) {
            require(o.classId in classes && o.size in 1..16*1024*1024+4096)
            val old=base.objects[o.pathId]
            if(o.classId==28) {
                AndroidVisualPair.validateTexture(base,mod,o)
                continue
            }
            val data=mod.parse(o) { kind,file,id ->
                require(++visited<=1_000_000)
                if(id!=0L) {
                    if(file==0)require(id in mod.objects){"整包出现失效的 $kind 引用"}
                    else {
                        require(file==1 && (kind=="Object" || kind=="MonoScript" && id in refs)){"整包依赖的 $kind 无法确认"}
                        require(extra.size<512 || id in extra)
                        extra+=id
                    }
                }
            }
            when(o.classId) {
                48 -> if(old!=null)require(base.bytes(old).contentEquals(data.raw))
                    else packedShaders.add(ModStore.sha256(data.raw))
                49 -> if(old==null || !base.bytes(old).contentEquals(data.raw))validateSpine(mod.name(o),data)
                114 -> {
                    val signature=script(data)
                    require(signature.id in refs)
                    if(old!=null)require(script(base.parse(old))==signature) { "已有组件的脚本类型改变" }
                }
            }
        }
        require(packedShaders.size in 1..64 && extra.isNotEmpty())
        val sources=shared.drop(1).filter{it in before.dependencies}
        return AndroidAppearance.Qualification(unit,extra.map{External(retained.single(),it,setOf(115))},
            shaders=ShaderProof(sources,packedShaders))
    }

    internal fun verifySpine(source:Source,item:ObjectInfo) =
        validateSpine(source.name(item),source.parse(item))

    private fun validateInlineTexture(data:Data) {
        val w=data.reader("m_Width").int()
        val h=data.reader("m_Height").int()
        val size=data.reader("m_CompleteImageSize").int()
        val format=data.reader("m_TextureFormat").int()
        require(w in 1..8192 && h in 1..8192 && w.toLong()*h<=16777216L &&
            (format in setOf(3,4,34,65) || format in 45..59)) { "整包内含无法验证的安卓纹理" }
        val inline=data.reader("image data")
        val n=inline.count(16*1024*1024)
        require(n==size && n>0 && n<=inline.bytes.size-4)
        val stream=data.reader("m_StreamData")
        require(stream.long()==0L && stream.int()==0 && stream.string(1024).isEmpty() && stream.pos==stream.bytes.size) {
            "整包缺失已引用的纹理流"
        }
    }

    private fun script(data:Data):Reference {
        val r=data.reader("m_Script")
        return Reference(r.int(),r.long()).also { require(r.pos==r.bytes.size && it.file==1 && it.id!=0L) }
    }

    private fun validateSpine(name:String,data:Data) {
        val s=data.reader("m_Script").string(400_000)
        if(name.endsWith(".atlas")) {
            val lines=s.lineSequence().map{it.trim()}.filter{it.isNotEmpty()}
            require(lines.firstOrNull()?.matches(Regex("[A-Za-z0-9_.-]{1,100}\\.png"))==true)
            require(s.none{it=='/' || it=='\\' || it=='\uFFFD'} && !s.contains(".."))
        } else {
            require(name.matches(Regex("[A-Za-z0-9_-]{1,100}")))
            var depth=0;var quoted=false;var escaped=false
            for(c in s) {
                if(quoted) {
                    if(escaped)escaped=false else if(c=='\\')escaped=true else if(c=='"')quoted=false
                } else when(c) {
                    '"' -> quoted=true
                    '[','{' -> require(++depth<=64)
                    ']', '}' -> require(--depth>=0)
                }
            }
            require(!quoted && depth==0)
            val j=JSONObject(s)
            require(j.getJSONObject("skeleton").getString("spine").matches(Regex("4\\.[0-9]+\\.[0-9]+")) &&
                j.getJSONArray("bones").length() in 1..8192 && j.getJSONObject("animations").length()<=4096)
        }
    }

    private fun Source.controllerStates(id:Long):Set<String> {
        val controller=objects.getValue(id)
        require(controller.classId==91)
        val actions=parse(controller).reader("m_AnimationClips").locals().distinct().map {
            val clip=objects.getValue(it);require(clip.classId==74)
            name(clip).substringAfterLast('_').lowercase()
        }
        require(actions.size in 7..128 && actions.distinct().size==actions.size &&
            listOf("default","move","guard","damaged","s1","s2","s3").all { it in actions })
        return actions.toSet()
    }

    fun qualify(base:Source,mod:Source,root:ObjectInfo):Proof {
        val a=base.table;val b=mod.table
        require(base.hasTextureStream && mod.singleCab && b.classes==a.classes &&
            (b.typesExtend(a)||b.sameVisualSchema(a))) { "整包与安卓原版的类型字段不一致" }
        val scripts=a.scriptReferences()
        require(b.scriptReferences()==scripts && a.externalTable().contentEquals(b.externalTable())) { "整包改变了脚本或外部依赖表" }
        val cabs=dependencies(a.externalTable())
        val originalRoot=base.parse(root)
        val replacementRoot=mod.parse(mod.objects.getValue(root.pathId))
        val before=container(originalRoot);val after=container(replacementRoot)
        require(after==before && cabs.all{it in before.dependencies}) { "整包改变了导出的外观地址或依赖列表" }
        require(originalRoot.fields.keys==replacementRoot.fields.keys && originalRoot.fields.keys
            .filterNot{it in setOf("m_PreloadTable","m_Container")}.all{
                originalRoot.field(it).contentEquals(replacementRoot.field(it))
            })
        val (address,rootId)=before.scope.distinct().single{unitKey.matches(it.first) && base.objects[it.second]?.classId==1}
        val unit=unitKey.matchEntire(address)!!.groupValues[1]
        require(base.objects.size in 1..24000 && mod.objects.size in base.objects.size..24000 &&
            base.objects.keys.all{it in mod.objects})

        val reusedScripts=mutableSetOf<Pair<Int,Reference>>()
        val shaderWitnesses=mutableSetOf<Pair<Int,String>>()
        val extOld=mutableSetOf<Reference>()
        val extNew=linkedMapOf<Reference,MutableSet<String>>()
        var visited=0
        fun visitor(out:MutableSet<Reference>,owner:Source):(String,Int,Long)->Unit = { _,file,id ->
            require(++visited<=500_000) { "战斗外观引用过多" }
            if(id!=0L) {
                if(file==0) require(id in owner.objects) { "战斗外观包含失效的本地资源引用" }
                else { require(file in 1..cabs.size);out+=Reference(file,id) }
            }
        }
        for (old in a.objects.sortedBy{it.start}) {
            require(old.classId in classes)
            val replacement=mod.objects.getValue(old.pathId)
            require(old.type==replacement.type && old.classId==replacement.classId)
            if(old.classId==28)continue // stock streamed textures are bound by the base digest
            val data=base.parse(old,visitor(extOld,base))
            if(old.classId==114)reusedScripts+=old.type to script(data)
            if(old.classId==48)shaderWitnesses+=old.type to ModStore.sha256(data.raw)
        }

        val transforms=mutableMapOf<Long,Transform>()
        val components=mutableMapOf<Long,List<Long>>()
        val textNames=mutableSetOf<String>()
        var switched=0
        for (o in b.objects.sortedBy{it.start}) {
            require(o.classId in classes) { "整包含未支持的 Unity 对象类别 ${o.classId}" }
            val old=base.objects[o.pathId]
            val data=mod.parse(o){ kind,file,id ->
                require(++visited<=500_000)
                if(id!=0L) {
                    if(file==0) require(id in mod.objects) { "战斗外观包含失效的本地资源引用" }
                    else if(Reference(file,id) !in extOld) {
                        require(file in 1..cabs.size)
                        require(extNew.size<256 || Reference(file,id) in extNew)
                        extNew.getOrPut(Reference(file,id)){linkedSetOf()}.add(kind)
                    }
                }
            }
            when (o.classId) {
                1 -> components[o.pathId]=data.reader("m_Component").locals().filter{it!=0L}
                4,224 -> transforms[o.pathId]=Transform(data.reader("m_GameObject").singleton(),
                    data.reader("m_Father").singleton(),data.reader("m_Children").locals())
                28 -> validateInlineTexture(data)
                48 -> {
                    require(o.type to ModStore.sha256(data.raw) in shaderWitnesses) { "整包着色器不是原安卓同类型字节" }
                    if(old!=null)require(base.bytes(old).contentEquals(data.raw))
                }
                49 -> if(old==null) {
                    val name=mod.name(o);require(textNames.add(name));validateSpine(name,data)
                } else require(base.bytes(old).contentEquals(data.raw))
                74 -> {
                    val events=data.reader("m_Events")
                    // This branch moves renderer data and animation. Do not
                    // create callbacks or change the game's existing events.
                    val same=old!=null && data.field("m_Events").contentEquals(base.parse(old).field("m_Events"))
                    require(same || old==null && events.int()==0 && events.pos==events.bytes.size)
                }
                95 -> {
                    val was=base.parse(requireNotNull(old))
                    if(!was.raw.contentEquals(data.raw)) {
                        require(++switched==1 && data.reader("m_GameObject").singleton()==rootId &&
                            was.fields==data.fields && was.fields.keys.filterNot{it=="m_Controller"}.all{
                                was.field(it).contentEquals(data.field(it))
                            })
                        val from=was.reader("m_Controller").singleton();val to=data.reader("m_Controller").singleton()
                        require(from!=to && to !in base.objects && base.controllerStates(from)==mod.controllerStates(to))
                    }
                }
                114 -> {
                    require((o.type to script(data)) in reusedScripts) { "整包新增未经原资源证明的脚本" }
                    if(old!=null) {
                        val was=base.parse(old)
                        require(was.field("m_GameObject").contentEquals(data.field("m_GameObject")) && script(was)==script(data))
                    }
                }
            }
        }
        require(switched==1 && textNames.filterNot{it.endsWith(".atlas")}.all{"$it.atlas" in textNames} &&
            textNames.filter{it.endsWith(".atlas")}.all{it.removeSuffix(".atlas") in textNames})
        for ((id,t) in transforms) {
            require(id in components[t.owner].orEmpty() && t.children.distinct().size==t.children.size)
            require(t.parent==0L || id in transforms.getValue(t.parent).children)
            require(t.children.all{transforms.getValue(it).parent==id})
        }
        val external=extNew.map{ (ref,kinds) ->
            val concrete=kinds.filterNot{it=="Object"}.map{validExternalKinds[it] ?: error("整包引用未支持的外部资源类型：$it")}.toSet()
            require(concrete.size<=1)
            External(cabs[ref.file-1],ref.id,concrete.ifEmpty { validExternalKinds.values.toSet() })
        }
        return Proof(unit,external)
    }

    /** A new material/shader reference must resolve in exactly one genuine
     * dependency in the same game cache. Don't read or execute anything from
     * the mod archive to satisfy the dependency. */
    fun installedDependencies(original:Path,refs:List<External>,inventory:List<Path>,
                              shaders:ShaderProof?=null):List<InstalledDependency> {
        if(refs.isEmpty() && shaders==null)return emptyList()
        val missing=shaders?.hashes?.toMutableSet() ?: mutableSetOf()
        val sources=shaders?.sources.orEmpty()
        val shared=requireNotNull(original.parent?.parent?.parent)
        val wanted=refs.groupBy{it.cab}
        require(wanted.size+sources.size<=16)
        val candidates=inventory.filter { path ->
            path.parent?.parent?.parent==shared && path.fileName.toString()=="__data" &&
                hash.matches(path.parent.fileName.toString()) && Files.isRegularFile(path,NOFOLLOW_LINKS) &&
                !Files.isSymbolicLink(path.parent) && !Files.isSymbolicLink(path.parent.parent)
        }.distinct()
        require(candidates.size<=6144) { "同一缓存中待检查的依赖过多" }
        val matched=linkedMapOf<String,InstalledDependency>()
        for(path in candidates) {
            val cabs=try { UnityArchive.cabHeaders(path) } catch (_:IOException) { continue }
                catch (_:IllegalArgumentException) { continue }
            val found=cabs.map{it.lowercase()}.filter{it in wanted || it in sources}
            if(found.isEmpty())continue
            require(found.size==1)
            val cab=found.single()
            require(cab !in matched) { "战斗外观的官方依赖存在多份候选" }
            val size=Files.size(path)
            val modified=Files.getLastModifiedTime(path,NOFOLLOW_LINKS)
            val digest=ModStore.digest(path)
            RandomAccessFile(path.toFile(),"r").use { f ->
                val source=Source(f)
                require(source.cabName.equals(cab,true) && source.table.platform==13 && source.table.version==22)
                if(cab in sources) {
                    for(o in source.table.objects.filter{it.classId==48}.sortedBy{it.start}) {
                        if(missing.isEmpty())break
                        if(o.size in 1..16*1024*1024)missing.remove(ModStore.sha256(source.bytes(o)))
                    }
                }
                require(wanted[cab].orEmpty().all { e -> source.objects[e.id]?.classId in e.classes }) {
                    "战斗外观引用的材质或着色器未出现在对应的安卓原版资源中"
                }
            }
            require(Files.size(path)==size && Files.getLastModifiedTime(path,NOFOLLOW_LINKS)==modified &&
                ModStore.digest(path)==digest) { "核对过程中安卓资源已更新" }
            matched[cab]=InstalledDependency(path,digest)
        }
        require(matched.keys.containsAll(wanted.keys) && missing.isEmpty()) { "战斗外观缺少已验证的安卓原版依赖，请先下载游戏资源" }
        return matched.values.toList()
    }
}
