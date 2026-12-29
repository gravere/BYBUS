package com.example.limbuszhcn.mods

import com.example.limbuszhcn.mods.UnityArchive.ObjectInfo
import com.example.limbuszhcn.mods.UnityArchive.Source
import org.json.JSONObject
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/**
 * A UV sprite in a particle system is not a material texture. Keep the game's
 * animation, sprite ID, pixels-per-unit, renderer, mesh and dependency table.
 * Substitute pixels only when the complete ownership chain is proved locally.
 * No objects from the author are deserialized by Unity.
 */
internal object ParticleSpriteBundle {
    private const val MAX = 32L*1024*1024
    private val hash=Regex("[0-9a-f]{32}")
    private val hints by lazy {
        ParticleSpriteBundle::class.java.getResourceAsStream("/mods/particle-sheets.tsv")
            ?.bufferedReader(Charsets.US_ASCII)?.useLines { lines ->
                lines.take(10000).map { it.split('\t') }
                    .filter { it.size==2 && it[0].length==16 && hash.matches(it[1]) }
                    .groupBy({it[0]},{it[1]})
            }.orEmpty()
    }
    data class Icon(val file:Path,val digest:String,val units:Double?,val x:Double?,val y:Double?)
    data class Request(val unit:String,val prefab:String,val suffix:String,val icons:List<Icon>)
    data class Plan(val original:Path,val requests:List<Request>)
    data class Result(val sprites:Int,val nodes:Int)

    private fun icon(ref:JSONObject,lookup:(String)->Pair<Path,String>?):Icon? {
        val name=ref.opt("file") as? String ?: return null
        if(name.isBlank() || name.any { it in "\\/\u0000" } || name==".." || name==".")return null
        val (file,digest)=lookup(name)?:return null
        val units=if(ref.has("pixels_to_units"))ref.optDouble("pixels_to_units") else null
        if(units!=null && units !in .001..100000.0)return null
        val pivot=ref.optJSONArray("pivot")
        if(ref.has("pivot") && (pivot==null || pivot.length()!=2 || (0..1).any{pivot.optDouble(it) !in 0.0..1.0}))return null
        return Icon(file,digest,units,pivot?.optDouble(0),pivot?.optDouble(1))
    }

    fun requests(unit:String,style:JSONObject,lookup:(String)->Pair<Path,String>?):List<Request> = buildList {
        val patches=style.optJSONArray("shared_bundle_patches") ?: return@buildList
        for(i in 0 until minOf(16,patches.length())){
            val group=patches.optJSONObject(i) ?: continue
            val scope=group.optJSONArray("scope_prefabs") ?: continue
            val paths=(0 until minOf(scope.length(),128)).map { scope.optString(it) }.filter {
                it.startsWith("Assets/Prefab/Effect/PC/") && it.endsWith(".prefab") &&
                    it.length<=480 && it.split('/').none { bit->bit==""||bit=="."||bit==".." }
            }.groupBy { it.substringAfterLast('/').removeSuffix(".prefab") }
            val rows=group.optJSONArray("node_overrides") ?: continue
            for(j in 0 until minOf(512,rows.length())){
                val node=rows.optJSONObject(j) ?: continue
                val suffix=node.optString("path_suffix")
                if(suffix.length !in 3..440 || '/' !in suffix || suffix.any{it !in ' '..'~'||it in "\\|\""})continue
                val path=paths[suffix.substringBefore('/')]?.singleOrNull() ?: continue
                val single=node.optJSONObject("uv_sprite")
                val multiple=node.optJSONArray("uv_sprites")
                if((single==null)==(multiple==null))continue
                val count=multiple?.length()?:1
                if(count !in 1..8)continue
                val sprites=(0 until count).mapNotNull { k->
                    (single?:multiple?.optJSONObject(k))?.let{icon(it,lookup)}
                }
                if(sprites.size==count)add(Request(unit,path,suffix,sprites))
            }
        }
    }

    private fun caches(root:Path):List<Path> {
        fun Path.ends(s:String)=toString().replace('\\','/').endsWith(s)
        return when {
            root.ends("/files/UnityCache/Shared") -> listOf(root)
            root.ends("/files/UnityCache") -> listOf(root.resolve("Shared"))
            root.fileName?.toString()=="files" -> listOf(root.resolve("UnityCache/Shared"))
            else -> listOf(root.resolve("files/UnityCache/Shared"))
        }
    }
    fun locate(requests:List<Request>,roots:List<Path>):List<Plan> {
        if(requests.isEmpty() || roots.isEmpty())return emptyList()
        val grouped=requests.groupBy{hints[ModStore.sha256(it.prefab.toByteArray()).take(16)]?.distinct()?.singleOrNull()}
        return grouped.mapNotNull { (key,rows)->
            if(key==null || rows.size>128 || rows.distinctBy{it.suffix}.size!=rows.size)return@mapNotNull null
            // Hints narrow IO only. Never select a different installation by
            // path priority or use an old version while an update is in flight.
            val candidates=linkedSetOf<Path>()
            for(dir in roots.flatMap(::caches).distinct()) {
                val owner=dir.resolve(key)
                if(!Files.isDirectory(owner,NOFOLLOW_LINKS) || !Files.isDirectory(dir,NOFOLLOW_LINKS))continue
                Files.newDirectoryStream(owner).use { versions ->
                    for(version in versions) {
                        if(!hash.matches(version.fileName.toString())||!Files.isDirectory(version,NOFOLLOW_LINKS))continue
                        val file=version.resolve("__data")
                        if(Files.isRegularFile(file,NOFOLLOW_LINKS))candidates.add(file)
                        if(candidates.size>1)break
                    }
                }
            }
            candidates.singleOrNull()?.let{Plan(it,rows)}
        }
    }

    private class Fields(src:Source,row:ObjectInfo,names:Set<String>) {
        val nested=mutableMapOf<String,MutableList<IntRange>>()
        val bytes=src.bytes(row)
        val buf=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val root=requireNotNull(src.table.trees[row.type]).fields(bytes,true) { name,range ->
            if(name in names)nested.getOrPut(name){mutableListOf()}.add(range)
        }
        fun inside(parent:String,key:String):IntRange {
            val field=root.getValue(parent)
            return nested.getValue(key).single{ it.first>=field.first && it.last<=field.last }
        }
        fun int(key:String)=buf.getInt(root.getValue(key).first)
        fun ref(at:Int):Long {
            require(buf.getInt(at)==0)
            return buf.getLong(at+4).also { require(it!=0L) }
        }
        fun rect(field:IntRange,w:Int,h:Int) {
            require(field.last-field.first+1==16)
            require(buf.getFloat(field.first)==0f && buf.getFloat(field.first+4)==0f &&
                buf.getFloat(field.first+8)==w.toFloat() && buf.getFloat(field.first+12)==h.toFloat())
        }
    }
    private fun image(src:Source,id:Long,icon:Icon,w:Int,h:Int):Long {
        val row=src.objects.getValue(id)
        require(row.classId==213)
        val sprite=Fields(src,row,setOf("texture","textureRect","settingsRaw","alphaTexture"))
        require(w*h<=4*1024*1024)
        sprite.rect(sprite.root.getValue("m_Rect"),w,h)
        sprite.rect(sprite.inside("m_RD","textureRect"),w,h)
        require(sprite.buf.getInt(sprite.inside("m_RD","settingsRaw").first) and 1==0)
        val alpha=sprite.inside("m_RD","alphaTexture").first
        require(sprite.buf.getInt(alpha)==0 && sprite.buf.getLong(alpha+4)==0L)
        val anchor=sprite.root.getValue("m_Pivot").first
        icon.units?.let { require(sprite.buf.getFloat(sprite.root.getValue("m_PixelsToUnits").first)==it.toFloat()) }
        icon.x?.let { require(sprite.buf.getFloat(anchor)==it.toFloat()) }
        icon.y?.let { require(sprite.buf.getFloat(anchor+4)==it.toFloat()) }
        return sprite.ref(sprite.inside("m_RD","texture").first)
    }

    private fun sprites(src:Source,id:Long,count:Int):List<Long> {
        val row=src.objects.getValue(id)
        require(row.classId==198)
        val fields=Fields(src,row,setOf("enabled","mode","sprites"))
        require(fields.bytes[fields.inside("UVModule","enabled").first].toInt()==1)
        require(fields.buf.getInt(fields.inside("UVModule","mode").first)==1)
        val span=fields.inside("UVModule","sprites")
        require(span.last-span.first+1==4+count*12 && fields.buf.getInt(span.first)==count)
        return List(count){ i-> fields.ref(span.first+4+i*12) }
    }

    private fun texture(src:Source,id:Long,icon:Icon):UnityArchive.Patch {
        val obj=src.objects.getValue(id)
        require(obj.classId==28 && obj.size<=16*1024*1024)
        val tex=Fields(src,obj,emptySet())
        val (w,h)=SkinPixels.size(icon.file,false)
        require(tex.int("m_Width")==w && tex.int("m_Height")==h && tex.int("m_MipCount")==1 &&
            tex.int("m_ImageCount")==1 && tex.int("m_TextureDimension")==2)
        val pixels=tex.root.getValue("image data")
        val storage=tex.root.getValue("m_StreamData")
        require(pixels.last<storage.first && storage.last==tex.bytes.lastIndex && storage.last-storage.first>=15)
        val bytes=SkinPixels.rgba(icon.file,false)
        require(bytes.size==4*w*h && ModStore.digest(icon.file)==icon.digest)
        // Preserve all flags and the complete original texture geometry. Store
        // the PNG pixels inline; the original .resS remains byte-identical.
        val head=tex.bytes.copyOfRange(0,pixels.first)
        val newBytes=ByteBuffer.allocate(head.size+4+bytes.size+16).order(ByteOrder.LITTLE_ENDIAN)
        newBytes.put(head).putInt(bytes.size).put(bytes).putLong(0).putInt(0).putInt(0)
        newBytes.putInt(tex.root.getValue("m_TextureFormat").first,4)
        newBytes.putInt(tex.root.getValue("m_CompleteImageSize").first,bytes.size)
        val patch=newBytes.array()
        requireNotNull(src.table.trees[obj.type]).fields(patch,true)
        return UnityArchive.Patch(id,obj.type,patch)
    }

    // Use typed fields to select each sprite. This second, rejection-only pass
    // catches undocumented or script-held local references to the same object.
    // Pointers not selected above must never be affected by a shared change.
    private fun checkConsumers(src:Source,expected:Map<Long,List<Long>>) {
        val remaining=expected.mapValues { it.value.toMutableList() }
        for(row in src.objects.values.sortedBy { it.start }) {
            if(row.classId==142 || row.size<12)continue
            val bytes=src.bytes(row)
            val buf=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            var i=0
            while(i<=bytes.size-12) {
                if(buf.getInt(i)==0) {
                    val id=buf.getLong(i+4)
                    if(id!=0L)remaining[id]?.let{ require(it.remove(row.pathId)) { "特效贴图另有引用，保留原图" } }
                }
                i+=4
            }
        }
        require(remaining.values.all{it.isEmpty()})
    }

    fun prepare(plan:Plan,output:Path):Result {
        val file=plan.original
        val version=file.parent.fileName.toString()
        val group=file.parent.parent.fileName.toString()
        require(hash.matches(group) && hash.matches(version) && file.fileName.toString()=="__data")
        require(plan.requests.isNotEmpty() && plan.requests.size<=128 && !Files.exists(output,NOFOLLOW_LINKS))
        val budget=minOf(MAX,Runtime.getRuntime().maxMemory()/16)
        require(Files.size(file) in 1..budget && UnityArchive.expandedSize(file)<=budget)
        val images=linkedMapOf<Long,Icon>()
        val used=linkedMapOf<Long,MutableList<Long>>()
        val owners=hashSetOf<Long>()
        val patches=RandomAccessFile(file.toFile(),"r").use { raw->
            val src=Source(raw)
            require(src.table.version==22 && src.table.platform==13 && src.table.little)
            val root=src.objects.values.single { it.classId==142 }
            require(src.name(root)=="$group.bundle")
            val exports=AndroidRetainedVisualGraph.rebuiltExports(src,root)
            val inventory=ParticleCompanionOwners.scan(src)
            var total=0L
            val seen=hashSetOf<Long>()
            for(request in plan.requests) {
                val asset=exports.single{ it.first==request.prefab }.second
                val node=inventory.candidates(ParticleCompanionOwners.Rule(request.suffix,true,false)).single()
                require(inventory.rootOwner(node)==asset)
                val particle=node.particles.single()
                require(owners.add(particle) && request.icons.size in 1..8)
                for((i,sprite) in sprites(src,particle,request.icons.size).withIndex()) {
                    val icon=request.icons[i]
                    val (w,h)=SkinPixels.size(icon.file,false)
                    val texture=image(src,sprite,icon,w,h)
                    used.getOrPut(sprite){mutableListOf()}.add(particle)
                    if(seen.add(sprite))used.getOrPut(texture){mutableListOf()}.add(sprite)
                    val previous=images[texture]
                    if(previous!=null)require(previous.digest==icon.digest) else {
                        total+=w.toLong()*h*4
                        require(total<=minOf(budget,16L*1024*1024))
                        images[texture]=icon
                    }
                }
            }
            checkConsumers(src,used)
            images.map { (id,art)->texture(src,id,art) }
        }
        require(patches.isNotEmpty())
        check(!UnityArchive.patchFile(file,output,patches))
        RandomAccessFile(output.toFile(),"r").use { raw->
            val patched=Source(raw)
            require(patches.all { p->patched.bytes(patched.objects.getValue(p.pathId)).contentEquals(p.bytes) })
        }
        return Result(images.size,owners.size)
    }
}
