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

    private fun Source.fields(o:ObjectInfo):Pair<ByteArray,Map<String,IntRange>> {
        require(o.size in 1..8*1024*1024)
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

    private fun validateTexture(base:Source,source:Source,o:ObjectInfo) {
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

    fun qualify(base:Source,mod:Source,root:ObjectInfo):String {
        require(mod.hasTextureStream && base.hasTextureStream)
        val a=base.table
        val b=mod.table
        require(a.platform==13 && b.platform==13 && a.version==22 && b.version==22)
        require(b.typesExtend(a))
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
        var textures=0
        // Iterate by physical offset. Unchanged objects are streamed and dropped.
        for(o in b.objects.sortedBy { it.start }) {
            val old=base.objects[o.pathId]
            if(old==null)require(o.classId in additions)
            else {
                require(old.type==o.type && old.classId==o.classId && old.size<=8*1024*1024)
                if(o.classId!=28 && o.size==old.size && base.bytes(old).contentEquals(mod.bytes(o)))continue
            }
            require(o.size in 1..8*1024*1024)
            when(o.classId) {
                28 -> { validateTexture(base,mod,o);textures++ }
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
        require(textures>0)
        return unit
    }
}
