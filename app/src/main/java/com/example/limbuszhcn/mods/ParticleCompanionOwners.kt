package com.example.limbuszhcn.mods

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A conservative inventory for the native exact shared-effect path matcher.
 * It covers every serialized Transform in a paired resource, not just edited
 * records. A local-position rule may also reach an ancestor of a discovered
 * effect, so require every named Transform even if the player might not visit
 * it. No claim is made about a separately loaded, unaudited resource. */
internal object ParticleCompanionOwners {
    data class Rule(val path:String,val needsParticle:Boolean,val needsPosition:Boolean)
    data class Node(val transform:Long,val owner:Long,val parent:Long,val name:String,val particles:Set<Long>)

    internal fun normalized(name:String):String =
        if(name.endsWith("(Clone)"))name.dropLast(7).removeSuffix(" ") else name

    internal class Inventory(rows:List<Node>) {
        private val byTransform=rows.associateBy{it.transform}
        private val byLeaf=rows.groupBy{normalized(it.name)}

        init {
            require(byTransform.size==rows.size && rows.map{it.owner}.toSet().size==rows.size)
            require(rows.all{it.transform!=0L&&it.owner!=0L&&(it.parent==0L||it.parent in byTransform)})
            val visited=hashSetOf<Long>()
            for(row in rows) {
                val branch=hashSetOf<Long>()
                var id=row.transform
                while(id!=0L&&id !in visited) {
                    require(branch.add(id)){"Circular companion transform hierarchy"}
                    id=byTransform.getValue(id).parent
                }
                visited+=branch
            }
        }

        fun candidates(rule:Rule):List<Node> {
            val parts=rule.path.split('/')
            require(parts.size in 1..18 && rule.path.length in 1..440 &&
                parts.all{it.length in 1..95&&it.isNotBlank()})
            return byLeaf[parts.last()].orEmpty().filter { leaf ->
                if(rule.needsParticle && leaf.particles.isEmpty())return@filter false
                var node:Node?=leaf
                // Native compares a /-delimited suffix after removing Clone
                // from each name. Matching no more than 440 characters from
                // the leaf is inside its 512-character hierarchy budget.
                for(i in parts.indices.reversed()) {
                    val current=node?:return@filter false
                    val part=normalized(current.name)
                    if(part!=parts[i] || '/' in part)return@filter false
                    node=byTransform[current.parent]
                }
                true
            }
        }

        fun rootOwner(node:Node):Long {
            var current=node
            while(current.parent!=0L)current=byTransform.getValue(current.parent)
            return current.owner
        }

        fun requireExact(rule:Rule,expected:Map<Long,Set<Long>>) {
            val matching=candidates(rule)
            if(matching.map{it.owner}.toSet()!=expected.keys)
                throw PortableSkin.Incomplete("伴随粒子路径含未授权或无法定位的同名对象：${rule.path.take(200)}")
            for(node in matching) {
                val changed=expected.getValue(node.owner)
                if(rule.needsParticle && (node.particles.size!=1 || node.particles.single() !in changed) ||
                    rule.needsPosition && node.transform !in changed || !changed.all { it==node.transform || it in node.particles })
                    throw PortableSkin.Incomplete("伴随粒子同名对象的组件归属无法完整核对：${rule.path.take(200)}")
            }
        }
    }

    private data class Fields(val bytes:ByteBuffer,val top:Map<String,IntRange>) {
        fun ref(at:Int):Long {
            require(bytes.getInt(at)==0) // a foreign pointer is not proved by this inventory
            return bytes.getLong(at+4)
        }
        fun ref(name:String)=ref(top.getValue(name).first)
    }

    private fun read(source:UnityArchive.Source,row:UnityArchive.ObjectInfo,limit:Int):Fields {
        require(row.size in 1..limit)
        val bytes=source.bytes(row)
        return Fields(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN),
            requireNotNull(source.table.trees[row.type]).fields(bytes,true))
    }

    fun scan(source:UnityArchive.Source):Inventory {
        require(source.table.little && source.table.version==22)
        val transforms=source.objects.values.filter{it.classId==4||it.classId==224}
        require(transforms.size<=50000)
        val linkedParticles=hashSetOf<Long>()
        val seenGameObjects=hashSetOf<Long>()
        val rows=transforms.map { tr ->
            val t=read(source,tr,256*1024)
            val owner=source.objects.getValue(t.ref("m_GameObject"))
            require(owner.classId==1 && seenGameObjects.add(owner.pathId))
            val obj=read(source,owner,64*1024)
            val n=obj.top.getValue("m_Name")
            val length=obj.bytes.getInt(n.first)
            require(length in 0..minOf(4096,n.last-n.first-3))
            val name=String(obj.bytes.array(),n.first+4,length,Charsets.UTF_8)
            val span=obj.top.getValue("m_Component")
            val count=obj.bytes.getInt(span.first)
            require(count in 1..512 && span.last-span.first+1==4+12*count)
            val components=(0 until count).map{source.objects.getValue(obj.ref(span.first+4+12*it))}
            require(components.count { it.pathId==tr.pathId }==1 &&
                components.count { it.classId==4 || it.classId==224 }==1)
            val particles=components.filter{it.classId==198}.map { ps ->
                require(read(source,ps,8*1024*1024).ref("m_GameObject")==owner.pathId &&
                    linkedParticles.add(ps.pathId))
                ps.pathId
            }.toSet()
            Node(tr.pathId,owner.pathId,t.ref("m_Father"),name,particles)
        }
        // Never silently leave an unlinked transform/particle out of the set.
        require(source.objects.values.all { when(it.classId) {
            1 -> it.pathId in seenGameObjects
            198 -> it.pathId in linkedParticles
            else -> true
        } })
        return Inventory(rows)
    }
}
