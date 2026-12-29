package com.example.limbuszhcn.mods

import com.example.limbuszhcn.mods.ModStore.Kind
import com.example.limbuszhcn.storage.AtomicFiles
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

/**
 * Optional extraction for archives which cannot activate on the current game cache.
 * Never change the original package or reuse a desktop path id on a mobile object.
 */
internal object ModCompatibleCopy {
    fun option(p: ModStore.Package): String? = when {
        p.dependencies.isNotEmpty() || p.enabled -> null
        p.kinds == setOf(Kind.OBJECT) -> "尝试提取画面"
        Kind.BANK in p.kinds && p.kinds.all { it in setOf(Kind.BANK, Kind.LOCALE, Kind.TEXT) } &&
            p.kinds.size > 1 -> "单独保存文本"
        else -> null
    }

    /** Unity 2021 and newer inline Texture2D layouts seen in Carra object exports.
     * Only complete top-level portraits with an empty stream descriptor are eligible. */
    internal fun portrait(data: ByteArray): Pair<String,ByteArray>? = texture(data,null)
    private data class Frame(val width:Int,val height:Int,val pivot:JSONObject,val texture:Long)

    private fun texture(data:ByteArray, frame:Frame?): Pair<String,ByteArray>? {
        if (data.size < 128 || data.size > 9 * 1024 * 1024) return null
        val b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val n = b.getInt(0)
        if (n !in 1..64 || 4 + n + 108 > data.size) return null
        val name = String(data,4,n,Charsets.US_ASCII)
        if (frame == null) {
            if (!ModPortraitImage.validName.matches(name)) return null
        } // A loose Sprite references its texture by local PPtr, not by name.
        val start = (n + 7) and -4
        if (start + 108 > data.size) return null
        fun field(i: Int) = b.getInt(start + 4 * i)
        val modern = field(0) == 4 && field(1) in setOf(0,256)
        val at = if (modern) 2 else 1
        if (!modern && field(0) !in 0..1) return null
        val width = field(at)
        val height = field(at + 1)
        if (width !in 32..2048 || height !in 32..2048 || width*height > ModPortraitImage.MAX_PIXELS) return null
        if (frame != null && (frame.width != width || frame.height != height)) return null
        val format = field(at + 4)
        val size = when (format) {
            3 -> width * height * 3
            4 -> width * height * 4
            10,12 -> ((width+3)/4) * ((height+3)/4) * if (format == 10) 8 else 16
            else -> return null
        }
        val length = if (modern) 21 else 22
        val offset = start + 4 * (length + 1)
        if (field(at+2) != size || field(at+3) != 0 || field(at+5) != 1 ||
            field(length-11) != 1 || field(length-10) != 2 || field(length-1) != 0 ||
            field(length) != size || data.size != offset + ((size + 3) and -4) + 16 ||
            (data.size-16 until data.size).any { data[it].toInt() != 0 }) return null
        val pixels = data.copyOfRange(offset,offset+size)
        val rgba = when (format) {
            3 -> ByteArray(width*height*4).also {
                for (i in 0 until width*height) {
                    pixels.copyInto(it,i*4,i*3,i*3+3)
                    it[i*4+3] = (-1).toByte()
                }
            }
            4 -> pixels
            else -> UnityTexture.decodeBlocks(pixels,width,height,1,format)
        }
        return name to ModPortraitImage.png(rgba,0,width,height)
    }

    private fun parseFrame(b:ByteBuffer,start:Int): Frame? {
        if (b.limit() < start+112 || b.getLong(start) != 0L || b.getInt(start+84) != 0 ||
            b.getInt(start+88) != 0 || b.getLong(start+92) != 0L || b.getInt(start+100) != 0) return null
        val w = b.getFloat(start+8)
        val h = b.getFloat(start+12)
        val ppu = b.getFloat(start+40)
        val x = b.getFloat(start+44)
        val y = b.getFloat(start+48)
        if (w !in 32f..2048f || h !in 32f..2048f || w.toInt().toFloat()!=w || h.toInt().toFloat()!=h ||
            ppu !in 1f..10000f || x !in -1f..2f || y !in -1f..2f || w/ppu !in 0.01f..96f || h/ppu !in 0.01f..96f) return null
        val id = b.getLong(start+104)
        if (id == 0L) return null
        val placement = JSONObject().put("width",w/ppu).put("height",h/ppu).put("x",x).put("y",y)
        return Frame(w.toInt(),h.toInt(),placement,id)
    }

    private class Delta {
        val files = linkedMapOf<Long,Path>()
        val names = mutableMapOf<Long,String>()
        val sprites = mutableMapOf<Long,Frame>()
    }

    // A reference to a missing .resS file is not an empty texture. Never
    // mix a few default frames into an otherwise replaced action.
    internal fun externalImage(header:ByteArray):Boolean {
        if(header.size !in 128..4096)return false
        val b=ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val n=b.getInt(0)
        if(n !in 1..160)return false
        val start=(n+7) and -4
        val stream=start+88
        if(stream+16>header.size || b.getInt(start)!=4 || b.getInt(stream-4)!=0 ||
            b.getLong(stream)<0 || b.getInt(stream+8)<=0)return false
        val len=b.getInt(stream+12)
        return len in 1..2048 && stream+16+len<=header.size &&
            String(header,stream+16,len,Charsets.UTF_8).let { it.startsWith("archive:/") && it.endsWith(".resS") }
    }

    private fun frameCopy(pack:ModStore.Package,roots:Collection<Path>,stage:Path,missing:MutableSet<String>,
                          assetPath:(ModStore.Asset)->Path,automatic:Boolean,
                          add:(Kind,String,Path)->Unit):Boolean {
        // A path id is local to one serialized file, even in a multi-bundle mod.
        val groups=pack.assets.groupBy { it.target.substringBeforeLast('/') }
        require(groups.size<=128)
        val deltas=groups.values.map { entries ->
            val delta=Delta()
            for(entry in entries) {
                val id=entry.target.substringAfterLast('/').substringBefore('.').toLongOrNull() ?: continue
                val path=assetPath(entry)
                require(delta.files.put(id,path)==null) { "同一个资源中存在重复的对象编号" }
                if(entry.bytes !in 12..2_097_152L)continue
                val bytes=ByteArray(minOf(entry.bytes,224L).toInt())
                DataInputStream(Files.newInputStream(path)).use { it.readFully(bytes) }
                val buf=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                val n=buf.getInt(0)
                if(n !in 1..160 || n+4>bytes.size)continue
                val name=String(bytes,4,n,Charsets.UTF_8)
                if(SpriteMotion.clipName.matches(name))delta.names[id]=name
                parseFrame(buf,(n+7) and -4)?.let { delta.sprites[id]=it }
            }
            delta
        }.filter { it.names.size>=3 }
        if(deltas.isEmpty() || automatic && deltas.size!=groups.size)return false
        val matched=linkedMapOf<Delta,PortableSkin.MotionOwner>()
        val visited=hashSetOf<Path>()
        for(root in roots.distinct().filter { Files.isDirectory(it) }) {
            Files.walk(root,16).use { stream ->
                for(file in stream.iterator()) {
                    if(file.fileName.toString()!="__data" || !Files.isRegularFile(file) ||
                        Files.isSymbolicLink(file) || !visited.add(file.toRealPath()))continue
                    require(visited.size<=4096) { "资源缓存过多，请先整理游戏资源。" }
                    for(delta in deltas) {
                        val found=try { PortableSkin.motionOwner(file,delta.names) } catch (_:Exception) { null } ?: continue
                        require(matched.put(delta,found)==null) { "有多个原版资源匹配这组动画，未生成兼容版。" }
                    }
                }
            }
        }
        if(automatic && matched.size!=deltas.size)return false
        var total=0L
        for((delta,owner) in matched) {
            val mapped=PortableSkin.motionUses(owner,delta.files)
            val external=mapped.map { it.span.target }.distinct().filter { id ->
                val file=delta.sprites[id]?.texture?.let(delta.files::get) ?: return@filter false
                Files.size(file)<=4096 && externalImage(Files.readAllBytes(file))
            }.toSet()
            val omitted=mapped.filter { it.span.target in external }.map { it.span.clip }.toSet()
            missing.addAll(omitted)
            val uses=mapped.filterNot { it.span.clip in omitted }
            require(uses.isNotEmpty()) { "没有可匹配的战斗关键帧" }
            val keys=uses.map { it.span.target }.distinct().sorted().mapIndexed { i,id -> id to "motion_$i" }.toMap()
            require(keys.size<=512)
            val style=JSONObject()
            val unit=owner.unit
            fun save(id:Long,cut:PortableSkin.Cut) {
                val key=keys.getValue(id)
                require(!style.has(key))
                total+=cut.png.size
                require(total<=128L*1024*1024) { "战斗帧总量超过限制" }
                style.put(key,JSONObject().put("scale",1).put("offset_x",0).put("offset_y",0).put("placement",cut.pivot))
                add(Kind.FRAME,"$unit/$key.png",Files.write(Files.createTempFile(stage,"frame-",".png"),cut.png))
            }
            val packed=mutableSetOf<Long>()
            for(id in keys.keys) {
                val frame=delta.sprites[id]
                if(frame==null) { packed+=id; continue }
                val target=delta.files.getValue(frame.texture)
                require(Files.size(target) in 128L..9L*1024*1024)
                val png=requireNotNull(texture(Files.readAllBytes(target),frame)) { "动作图片与精灵尺寸不符" }.second
                save(id,PortableSkin.Cut(png,frame.pivot))
            }
            PortableSkin.packedFrames(owner,delta.files,packed,::save)
            val tracks=JSONArray()
            for((pose,span) in uses.distinct()) tracks.put(JSONArray().put(pose).put(span.clip)
                .put(span.from.toDouble()).put(span.until.toDouble()).put(keys.getValue(span.target)))
            PortableSkin.requireCompleteFrames(keys.values.toSet(),style,tracks)
            val spec=JSONObject().put("frame",style).put("portableVisuals",true).put("motionTracks",tracks)
            if(omitted.isNotEmpty())spec.put("missingExternalActions",JSONArray(omitted.sorted()))
            SpriteMotion.verifyIntervals(tracks)
            val resolver=SpriteMotion.Resolver(spec)
            for((pose,span) in uses) {
                val time=(span.from.toDouble()+span.until)/2
                require(resolver.resolve(pose,span.clip,time)==keys[span.target]) { "同一动作存在冲突的关键帧" }
            }
            val path=Files.createTempFile(stage,"style-",".json")
            ModStore.writeJson(path,spec)
            add(Kind.STYLE,"$unit/style.json",path)
        }
        return matched.isNotEmpty()
    }

    fun create(store: ModStore, p: ModStore.Package, roots:Collection<Path>): ModStore.Imported = synchronized(ModStore.lock) {
        val current = store.list().single { it.id == p.id }
        require(option(current) != null)
        val stage = Files.createTempDirectory(store.root, "compatible-")
        try {
            val archive=write(current,roots,stage,automatic=false) {store.assetPath(current,it)}
            Files.newInputStream(archive).use { store.import(it,"copy.zip") }
        } finally {
            AtomicFiles.deleteOwnedTree(store.root,stage)
        }
    }

    /** File picker only. Use the original route when its exact version is
     * installed. Never auto-select a partial clip set or mix dependencies. */
    internal fun forPicker(pack:ModStore.Package,output:Path,stage:Path,
                           gameRoots:()->Collection<Path>):Path? {
        if(pack.dependencies.isNotEmpty() || pack.kinds!=setOf(Kind.OBJECT) || pack.assets.size<3)return null
        val roots=gameRoots().distinct().filter { Files.isDirectory(it) }
        if(roots.isEmpty())return null
        val versions=pack.assets.mapTo(hashSetOf()){it.target.substringBeforeLast('/').substringAfterLast('/')}
        // If one of several exact resources is available, do not silently
        // mix the original graph and a cross-version visual projection.
        if(roots.any { root -> Files.walk(root,16).use { paths ->
            paths.anyMatch { path -> path.fileName.toString()=="__data" &&
                path.parent.fileName.toString() in versions && Files.isRegularFile(path) }
        } })return null
        return write(pack,roots,stage,automatic=true) { asset -> output.resolve(asset.file) }
    }

    private fun write(current:ModStore.Package,roots:Collection<Path>,stage:Path,automatic:Boolean,
                      assetPath:(ModStore.Asset)->Path):Path {
        val images = current.kinds == setOf(Kind.OBJECT)
        val archive = stage.resolve("copy.zip")
        val rows = JSONArray()
        val suffix = if (images) " · 画面兼容" else " · 仅文本"
        val missing=linkedSetOf<String>()
        ZipOutputStream(Files.newOutputStream(archive)).use { out ->
            fun add(kind: Kind, target: String, from: Path) {
                val path = "data/" + rows.length()
                rows.put(JSONObject().put("kind",kind.name).put("target",target).put("file",path))
                out.putNextEntry(ZipEntry(path))
                Files.copy(from,out)
                out.closeEntry()
            }
            if (images) {
                val saved = linkedMapOf<String,Path>()
                val ambiguous = mutableSetOf<String>()
                var total = 0L
                for (a in current.assets) {
                    if (a.bytes !in 128L..9L*1024*1024) continue
                    val (target, bytes) = portrait(Files.readAllBytes(assetPath(a))) ?: continue
                    if (target in ambiguous) continue
                    val prev = saved[target]
                    if (prev != null) {
                        if (!Files.readAllBytes(prev).contentEquals(bytes)) {
                            saved.remove(target)
                            ambiguous.add(target)
                        }
                        continue
                    }
                    total += bytes.size
                    require(total <= 96L*1024*1024 && saved.size < 128) { "可提取的立绘过多，请分批处理" }
                    saved[target] = Files.write(stage.resolve("$target.png"),bytes)
                }
                val motion=frameCopy(current,roots,stage,missing,assetPath,automatic,::add)
                if(automatic)require(motion && missing.isEmpty() && ambiguous.isEmpty()) {
                    "旧版动作或立绘无法完整对应，请检查兼容范围"
                }
                require(motion || saved.isNotEmpty()) { "原包缺少独立的动作索引，无法定位图集中每帧的位置。已保留原包。" }
                saved.forEach { (target, file) -> add(Kind.PORTRAIT,target,file) }
            } else {
                for (a in current.assets) if (a.kind == Kind.LOCALE || a.kind == Kind.TEXT)
                    add(a.kind,a.target,assetPath(a))
            }
            val label=if(missing.isEmpty())suffix else " · 缺 ${missing.size} 段动作"
            val name=ModName.withNote(current.name,label)
            val manifest = JSONObject().put("schema",1).put("name",name)
                .put("assets",rows).put("artworkOnly",images)
            out.putNextEntry(ZipEntry("bybus-mod.json"))
            out.write(manifest.toString().toByteArray())
            out.closeEntry()
        }
        return archive
    }
}
