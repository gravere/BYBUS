package com.example.limbuszhcn.mods

import com.example.limbuszhcn.mods.UnityArchive.ObjectInfo
import com.example.limbuszhcn.mods.UnityArchive.Reader
import com.example.limbuszhcn.mods.UnityArchive.Source

/**
 * Android to Android, same prefab and serialized layout. Compare against the
 * installed original again at activation. Keep the CAB and its own .resS
 * together instead of materializing and recompressing both texture streams.
 */
internal object AndroidVisualPair {
    private val art = setOf(21,28,213,687078895,198,199,142)
    private val additions = setOf(28,213,74,114)
    private val particleClasses = setOf(1,4,198,199)
    private val aabb = "AABB".toByteArray()

    /** Compare the v22 non-script type header, every field, and all dependencies.
     * Common strings are negative offsets. Common offset zero is AABB. */
    internal fun sameArtType(left:ByteArray,right:ByteArray):Boolean {
        val a=Reader(left,true)
        val b=Reader(right,true)
        if(!a.take(23).contentEquals(b.take(23)))return false
        val count=a.count(100000)
        if(count!=b.count(100000))return false
        val al=a.count(16*1024*1024)
        val bl=b.count(16*1024*1024)
        val start=a.pos+32*count
        if(start>left.size-al || start>right.size-bl)return false
        fun string(bytes:ByteArray,size:Int,at:Int):ByteArray {
            if(at==Int.MIN_VALUE)return aabb
            require(at in 0 until size)
            var end=at
            while(end<size && bytes[start+end]!=0.toByte()) {
                require(end-at<4096)
                end++
            }
            require(end<size)
            return bytes.copyOfRange(start+at,start+end)
        }
        repeat(count) {
            if(a.int()!=b.int())return false
            repeat(2) {
                val x=a.int()
                val y=b.int()
                if(x<0 && y<0) {
                    if(x!=y)return false
                } else if(!string(left,al,x).contentEquals(string(right,bl,y)))return false
            }
            // Byte size, node index, flags and reference type hash.
            if(!a.take(20).contentEquals(b.take(20)))return false
        }
        a.skip(al)
        b.skip(bl)
        return a.take(left.size-a.pos).contentEquals(b.take(right.size-b.pos))
    }

    private fun Source.fields(o:ObjectInfo):Pair<ByteArray,Map<String,IntRange>> {
        require(o.size in 1..objectLimit(o))
        val bytes=bytes(o)
        return bytes to requireNotNull(table.trees[o.type]).fields(bytes,true)
    }

    private fun Source.field(o:ObjectInfo,name:String):ByteArray {
        val (raw,fields)=fields(o)
        return raw.sliceArray(fields.getValue(name))
    }

    private fun Source.addresses(o:ObjectInfo):List<Pair<String,Long>> {
        val r=Reader(field(o,"m_Container"),true)
        return List(r.count(16384)) {
            val path=r.take(r.count(2048)).toString(Charsets.UTF_8)
            r.align()
            r.skip(8)
            require(r.int()==0)
            path to r.long()
        }.also { require(r.pos==r.bytes.size) }
    }

    // Inline RGBA atlases include a small serialized header. Keep the pixel
    // limit at 16 MiB and read only the current object, never the whole archive.
    private fun objectLimit(o:ObjectInfo) = if (o.classId==28) 16*1024*1024+4096 else 8*1024*1024

    internal fun validateTexture(base:Source,source:Source,o:ObjectInfo) {
        val r=Reader(source.prefix(o,1100),true)
        r.skip(r.count(1024));r.align();r.skip(4)
        val w=r.int();val h=r.int();val size=r.int()
        require(w in 1..8192 && h in 1..8192 && w.toLong()*h<=16777216L)
        require(size in 1..16*1024*1024)
        r.skip(4)
        val format=r.int()
        if(format==65) {
            val old=Reader(base.prefix(base.objects.getValue(o.pathId),1100),true)
            old.skip(old.count(1024));old.align();old.skip(4)
            require(old.int()==w && old.int()==h)
            old.skip(8)
            require(old.int()==format)
        } else require(format in setOf(3,4,34) || format in 45..59)
        val (raw,fields)=source.fields(o)
        val inline=Reader(raw,true).apply{skip(fields.getValue("image data").first)}.int()
        if(inline!=0) {
            require(inline==size && fields.getValue("image data").count()>=size+4)
        } else {
            val stream=Reader(raw,true).apply{skip(fields.getValue("m_StreamData").first)}
            val offset=stream.long()
            require(stream.int()==size)
            val file=stream.take(stream.count(1024)).toString(Charsets.UTF_8)
            source.validateTextureStream(file,offset,size)
        }
    }

    private fun Reader.local():Long {
        require(int()==0)
        return long()
    }

    private fun Reader.links()=List(count(4096)) { local() }.also { require(pos==bytes.size) }

    // An effect may append leaf transforms. Existing child order, local scale,
    // parent and all other fields must remain identical.
    internal fun appendedChildren(before:ByteArray,old:IntRange,after:ByteArray,next:IntRange):List<Long> {
        require(old.first==next.first && before.copyOfRange(0,old.first).contentEquals(after.copyOfRange(0,next.first)))
        require(before.copyOfRange(old.last+1,before.size).contentEquals(after.copyOfRange(next.last+1,after.size)))
        val a=Reader(before.sliceArray(old),true).links()
        val b=Reader(after.sliceArray(next),true).links()
        require(b.size>a.size && b.take(a.size)==a && b.distinct().size==b.size)
        return b.drop(a.size)
    }

    /** New objects must be leaf particle effects, never arbitrary prefab trees.
     * Verify each reciprocal reference and account for every new component. */
    internal fun particleLeaves(base:Source,mod:Source,roots:Set<Long>):Map<Long,Long> {
        val added=mod.table.objects.filter { it.classId in particleClasses && it.pathId !in base.objects }
        if(added.isEmpty())return emptyMap()
        require(added.size<=1024)
        val owned=mutableSetOf<Long>()
        val parents=mutableMapOf<Long,Long>()
        val verified=mutableSetOf<Long>()
        fun attached(id:Long) {
            var cursor=id
            val path=mutableSetOf<Long>()
            while(cursor !in verified) {
                require(path.add(cursor) && path.size<=64)
                val t=base.objects.getValue(cursor)
                require(t.classId==4)
                val owner=Reader(base.prefix(t,12),true).local()
                if(owner in roots)break
                cursor=Reader(base.field(t,"m_Father"),true).local()
            }
            verified.addAll(path)
        }
        for(go in added.filter { it.classId==1 }) {
            val ids=Reader(mod.field(go,"m_Component"),true).links()
            require(ids.size==3)
            val parts=ids.map { id ->
                require(id !in base.objects && owned.add(id))
                mod.objects.getValue(id).also { require(Reader(mod.prefix(it,12),true).local()==go.pathId) }
            }
            require(parts.map { it.classId }.toSet()==setOf(4,198,199))
            val transform=parts.single { it.classId==4 }
            require(Reader(mod.field(transform,"m_Children"),true).links().isEmpty())
            val parent=Reader(mod.field(transform,"m_Father"),true).local()
            attached(parent)
            parents[transform.pathId]=parent
        }
        require(added.all { it.classId==1 || it.pathId in owned })
        return parents
    }

    /** Some author pairs put the unit's illustration, skill icons and linked
     * renderer art in a second CAB with no SD Appearance prefab. Keep the
     * entire native Android CAB only when its public scope is a single unit,
     * every preexisting object stays present, and only pixel or material data
     * changes. In particular a material cannot change its shader or PPtrs. */
    fun qualifyPortraitCompanion(base:Source,mod:Source,root:ObjectInfo):String? {
        val exports=base.addresses(root)
        if(exports.any{(name,_) -> name.contains("/SD/",true) && name.endsWith("Appearance.prefab",true)})return null
        val portraits=exports.mapNotNull{(name,id)->
            val stem=name.substringAfterLast('/').substringBeforeLast('.')
            stem.substringBefore('_').takeIf{base.objects[id]?.classId==28 &&
                name.startsWith("Assets/Resources_moved/Sprite/Unit/CG/") && ModPortraitImage.validName.matches(stem)}
        }.distinct()
        val unit=portraits.singleOrNull()?:return null
        require(unit.matches(Regex("""1(?:0[1-9]|1[0-2])\d{2}""")))
        val portrait=Regex("""${unit}_(normal|gacksung)(_(info|profile|profile_support_personality))?""")
        val skill=Regex("""${unit}\d{2}(_[1-4])?""")
        val prefix="Assets/Resources_moved/"
        require(exports.size in 1..256 && exports.all { (name,id) ->
            val row=base.objects.getValue(id)
            val stem=name.substringAfterLast('/').substringBeforeLast('.')
            when(row.classId) {
                1 -> name=="${prefix}Prefab/SpineIllustPrefab/${unit}_normal.prefab" ||
                    name=="${prefix}Prefab/SpineIllustPrefab/${unit}_gacksung.prefab"
                28,213 -> name.endsWith(".png") && base.name(row)==stem &&
                    ((portrait.matches(stem) && (name.startsWith("${prefix}Sprite/Unit/") ||
                        name.startsWith("${prefix}Sprite/UserInfoSuppotPortrait/"))) ||
                    (skill.matches(stem) && name.startsWith("${prefix}Sprite/SkillIcon/")))
                else -> false
            }
        }) { "附属外观资源未限定于一个人格的公开画面地址" }
        val a=base.table;val b=mod.table
        require(a.platform==13 && b.platform==13 && a.version==22 && b.version==22 && a.little && b.little &&
            a.engine==b.engine && base.fileVersion==mod.fileVersion && base.fileEngine==mod.fileEngine &&
            base.hasTextureStream && mod.hasTextureStream && base.cabName==mod.cabName && b.sameVisualSchema(a) &&
            a.scriptReferences()==b.scriptReferences() && a.externalTable().contentEquals(b.externalTable()) &&
            base.objects.size in 1..2048 && base.objects.keys==mod.objects.keys && base.sameStreams(mod)) {
            "附属外观修改了资源依赖、脚本、类型、对象集合或流式资源"
        }
        val pixels=setOf("m_Width","m_Height","m_CompleteImageSize","m_TextureFormat","image data","m_StreamData")
        var pictureCount=0
        var objectBytes=0L
        for(o in a.objects.sortedBy{it.start}) {
            val next=mod.objects.getValue(o.pathId)
            require(o.classId==next.classId && o.type==next.type && o.size in 1..objectLimit(o) && next.size in 1..objectLimit(next))
            objectBytes+=o.size.toLong()+next.size
            require(objectBytes<=96L*1024*1024)
            val before=base.bytes(o);val after=mod.bytes(next)
            if(before.contentEquals(after))continue
            val saved=when(o.classId) {
                28 -> pixels
                21 -> setOf("m_SavedProperties")
                else -> error("附属外观包含非贴图/材质修改：${o.classId}")
            }
            val ta=requireNotNull(a.trees[o.type]);val tb=requireNotNull(b.trees[next.type])
            data class Link(val kind:String,val file:Int,val id:Long)
            val oldLinks=mutableListOf<Link>();val newLinks=mutableListOf<Link>()
            val was=ta.pointerFields(before,true){kind,file,id->oldLinks+=Link(kind,file,id)}
            val now=tb.pointerFields(after,true){kind,file,id->newLinks+=Link(kind,file,id)}
            require(oldLinks==newLinks && was.keys==now.keys &&
                was.keys.filterNot{it in saved}.all{before.sliceArray(was.getValue(it)).contentEquals(after.sliceArray(now.getValue(it)))}) {
                "附属外观修改了着色器、资源引用或未支持的纹理参数"
            }
            if(o.classId==28) {
                validateTexture(base,mod,next)
                val reader=Reader(after,true)
                fun int(name:String)=Reader(after,true).apply{skip(now.getValue(name).first)}.int()
                val width=int("m_Width");val height=int("m_Height");val count=int("image data")
                require(int("m_TextureFormat")==4 && int("m_MipCount")==1 && count.toLong()==width.toLong()*height*4 &&
                    int("m_CompleteImageSize")==count) { "附属外观只保留已校验的完整 RGBA 贴图" }
                reader.skip(now.getValue("m_StreamData").first)
                require(reader.long()==0L && reader.int()==0 && reader.count(1024)==0)
                pictureCount++
            }
        }
        require(pictureCount>0)
        return unit
    }

    fun qualify(base:Source,mod:Source,root:ObjectInfo):String {
        require(mod.hasTextureStream && base.hasTextureStream)
        val a=base.table
        val b=mod.table
        require(a.platform==13 && b.platform==13 && a.version==22 && b.version==22)
        require(b.typesExtend(a) || b.sameVisualSchema(a))
        val refs=a.scriptReferences()
        val next=b.scriptReferences()
        require(next.take(refs.size)==refs && next.size in refs.size..refs.size+1)
        val original=base.addresses(root)
        require(original==mod.addresses(mod.objects.getValue(root.pathId)))
        val appearances=original.filter { (name,id)->
            name.contains("/SD/",true) && name.endsWith("Appearance.prefab",true) && base.objects[id]?.classId==1
        }
        val unit=appearances.map { it.first.substringAfterLast('/').substringBefore('_') }.distinct().single()
        require(unit.matches(Regex("""1(?:0[1-9]|1[0-2])\d{2}""")))
        val roots=appearances.map { it.second }.toSet()
        require(base.objects.keys.all { it in mod.objects })
        val leaves=particleLeaves(base,mod,roots).toMutableMap()
        val hasEffects=leaves.isNotEmpty()
        var textures=0
        // Iterate by physical offset. Unchanged objects are streamed and dropped.
        for(o in b.objects.sortedBy { it.start }) {
            val old=base.objects[o.pathId]
            if(old==null) {
                if(hasEffects && o.classId in particleClasses)continue // verified above
                require(o.classId in additions || hasEffects && o.classId==21)
            }
            else {
                require(old.type==o.type && old.classId==o.classId && old.size<=objectLimit(old))
                if(o.classId!=28 && o.size==old.size && base.bytes(old).contentEquals(mod.bytes(o)))continue
            }
            require(o.size in 1..objectLimit(o))
            when(o.classId) {
                28 -> { validateTexture(base,mod,o);textures++ }
                4 -> {
                    require(old!=null && hasEffects)
                    val (before,was)=base.fields(old)
                    val (after,now)=mod.fields(o)
                    val ids=appendedChildren(before,was.getValue("m_Children"),after,now.getValue("m_Children"))
                    for (id in ids)require(leaves.remove(id)==o.pathId)
                }
                1 -> {
                    require(o.pathId in roots && old!=null)
                    val (before,fields)=base.fields(old)
                    val (after,replaced)=mod.fields(o)
                    // Only an appended component is allowed on the original root.
                    val n=fields.getValue("m_Component")
                    val m=replaced.getValue("m_Component")
                    require(n.first==0 && m.first==0 && m.last==n.last+12)
                    require(before.copyOfRange(4,n.last+1)
                        .contentEquals(after.copyOfRange(4,n.last+1)))
                    require(before.copyOfRange(n.last+1,before.size).contentEquals(after.copyOfRange(m.last+1,after.size)))
                    val r=Reader(after,true).apply{skip(n.last+1)}
                    require(r.int()==0)
                    val component=mod.objects.getValue(r.long())
                    require(component.classId==114 && component.pathId !in base.objects)
                }
                114 -> {
                    val bytes=mod.bytes(o)
                    val r=Reader(bytes,true)
                    require(r.int()==0)
                    val owner=r.long()
                    r.skip(4)
                    require(r.int()==1)
                    val script=r.long()
                    if(old!=null) {
                        val was=base.prefix(old,28)
                        require(was.copyOfRange(0,12).contentEquals(bytes.copyOfRange(0,12)) &&
                            was.copyOfRange(16,28).contentEquals(bytes.copyOfRange(16,28)))
                    } else {
                        // Permit only the Unity FMOD StudioEventEmitter layout.
                        // No additional code, script file, or user-provided callback.
                        require(owner in roots && next.drop(refs.size)==listOf(script) &&
                            b.isAudioEmitter(o.type,script) && mod.fields(o).second.keys.containsAll(
                                setOf("EventReference","EventPlayTrigger","EventStopTrigger","Params","OverrideAttenuation")))
                    }
                }
                74 -> {
                    val events=mod.field(o,"m_Events")
                    if(old!=null)require(events.contentEquals(base.field(old,"m_Events")))
                    else {
                        val r=Reader(events,true)
                        repeat(r.count(1)) {
                            require(r.int()==0 && r.take(r.count(32)).toString(Charsets.UTF_8)=="Stop")
                            r.align()
                            require(r.int()==0 && r.int()==0 && r.long()==0L && r.int()==0 && r.int()==0 && r.int() in 0..1)
                        }
                        require(r.pos==events.size)
                    }
                }
                49,91 -> require(old!=null && base.name(old)==mod.name(o))
                else -> require(o.classId in art)
            }
        }
        require(textures>0 && leaves.isEmpty())
        return unit
    }
}
