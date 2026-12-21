package com.example.limbuszhcn.mods

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Uses the bundle's field tree, never guessed byte offsets from another Unity version. */
internal class UnityTypeTree(private val nodes: List<Node>, private val strings: ByteArray) {
    data class Node(val level:Int,val flags:Int,val type:Int,val name:Int,val bytes:Int,val meta:Int)
    private val ends = IntArray(nodes.size).also { result ->
        val stack=java.util.ArrayDeque<Int>()
        nodes.forEachIndexed { i,n ->
            require(n.level in 0..64) { "资源字段树嵌套过深" }
            while(stack.isNotEmpty()&&nodes[stack.peekLast()].level>=n.level)result[stack.removeLast()]=i
            stack.addLast(i)
        }
        while(stack.isNotEmpty())result[stack.removeLast()]=nodes.size
    }
    private fun name(offset:Int):String? {
        if(offset==Int.MIN_VALUE+374)return "m_GameObject"
        if(offset==Int.MIN_VALUE+427)return "m_Name" // Unity common type-tree string
        if(offset==Int.MIN_VALUE+490)return "m_Script"
        if(offset<0||offset>=strings.size)return null
        var end=offset;while(end<strings.size&&strings[end]!=0.toByte())end++
        require(end<strings.size);return strings.copyOfRange(offset,end).toString(Charsets.UTF_8)
    }
    // Shared v22 type-tree string offsets. Local strings are read from the
    // serialized type, not inferred by looking for pointer-like byte patterns.
    private val pointerTypes:List<String?> by lazy {
        val common=mapOf(548 to "Component",564 to "GameObject",581 to "Material",
            596 to "MonoBehaviour",616 to "MonoScript",633 to "Object",646 to "Prefab",
            659 to "Sprite",672 to "TextAsset",688 to "Texture",702 to "Texture2D",718 to "Transform")
        nodes.map { node ->
            if(node.type<0)common[node.type-Int.MIN_VALUE] else name(node.type)
                ?.takeIf { it.startsWith("PPtr<") && it.endsWith('>') }?.let{it.substring(5,it.length-1)}
        }
    }
    fun hasRootField(field:String):Boolean = nodes.any { it.level==1 && name(it.name)==field }
    fun pointerFields(data:ByteArray,little:Boolean,visit:(String,Int,Long)->Unit):Map<String,IntRange> =
        fieldsAndPointers(data,little,null,visit)
    fun fields(data:ByteArray,little:Boolean,nested:((String,IntRange)->Unit)?=null):Map<String,IntRange> =
        fieldsAndPointers(data,little,nested,null)
    private fun fieldsAndPointers(data:ByteArray,little:Boolean,nested:((String,IntRange)->Unit)?,
                                  pointer:((String,Int,Long)->Unit)?):Map<String,IntRange> {
        val r=UnityArchive.Reader(data,little);val result=linkedMapOf<String,IntRange>()
        val refs=if(pointer!=null)pointerTypes else null
        val values=if(pointer!=null)ByteBuffer.wrap(data).order(r.order()) else null
        var work=0
        fun walk(i:Int,depth:Int) {
            require(depth<=64&&++work<=1000000);val n=nodes[i];val end=ends[i]
            val start=r.pos
            if(n.flags and 1!=0) {
                require(end>=i+3);val count=r.count(UnityArchive.MAX_BYTES);val item=nodes[i+2]
                if(ends[i+2]==i+3&&item.bytes>0&&item.meta and 0x4000==0)r.skip(Math.multiplyExact(count,item.bytes))
                else { require(count<=1000000);repeat(count){walk(i+2,depth+1)} }
            } else if(end>i+1) {
                var j=i+1;while(j<end){walk(j,depth+1);j=ends[j]}
            } else {require(n.bytes>=0);r.skip(n.bytes)}
            if(n.meta and 0x4000!=0)r.align()
            if (refs!=null) {
                val kind=refs[i]
                val pointerShape=end==i+3 && nodes[i+1].bytes==4 && nodes[i+2].bytes==8 &&
                    ends[i+1]==i+2 && name(nodes[i+1].name)=="m_FileID" && name(nodes[i+2].name)=="m_PathID"
                if(kind!=null || pointerShape) {
                    require(kind!=null && pointerShape && r.pos==start+12) { "无法证明资源引用字段的序列化类型" }
                    pointer!!(kind,values!!.getInt(start),values.getLong(start+4))
                }
            }
            if (nested != null) name(n.name)?.let { nested(it,start until r.pos) }
        }
        require(nodes.isNotEmpty());var i=1
        while(i<nodes.size) {val start=r.pos;walk(i,0);name(nodes[i].name)?.let{result[it]=start until r.pos};i=ends[i]}
        require(r.pos==data.size) {"纹理字段布局与游戏资源不一致"};return result
    }
    companion object {
        fun read(r:UnityArchive.Reader,version:Int):UnityTypeTree {
            val count=r.count(100000);val stringSize=r.count(16*1024*1024)
            val nodes=List(count){r.short();val level=r.u8();val flags=r.u8();val type=r.int();val name=r.int();val bytes=r.int();r.int();val meta=r.int();if(version>=19)r.long();Node(level,flags,type,name,bytes,meta)}
            return UnityTypeTree(nodes,r.take(stringSize))
        }
    }
}

internal object UnityTexture {
    private val androidFormats=setOf(1,2,3,4,5,7,9,13,16,17,18,19,20,21,22,34,45,46,47)
    private fun androidFormat(format:Int)=format in androidFormats || format in 48..59
    fun normalize(data:ByteArray,tree:UnityTypeTree?,little:Boolean,external:(String,Long,Int)->ByteArray = {_,_,_->error("外部纹理资源未随包导入")},crunch:(ByteArray,Int,Int,Int,Boolean)->ByteArray = ::nativeCrunch):ByteArray =
        checked(data,tree,little,external,crunch,Long.MAX_VALUE)

    internal fun normalizeBounded(data:ByteArray,tree:UnityTypeTree?,little:Boolean,
        external:(String,Long,Int)->ByteArray, workBudget:Long):ByteArray =
        checked(data,tree,little,external,::nativeCrunch,workBudget)

    /**
     * Serialize one already-qualified texture without retaining its full expanded
     * BC1/BC3 image. The caller must reserve the final disk bytes before writing.
     * Unity format, decoded-size and archive trust checks remain separate.
     */
    internal fun writeNormalizedBounded(data:ByteArray,tree:UnityTypeTree?,little:Boolean,
        external:(String,Long,Int)->ByteArray,workBudget:Long,
        beforeWrite:(Int)->Unit,sink:OutputStream):Int {
        if(data.size>workBudget)throw UnityArchive.RewriteMemoryExceeded("单张纹理超过转换内存预算")
        val fields=requireNotNull(tree){"纹理没有字段表，不能安全转换"}.fields(data,little)
        val b=ByteBuffer.wrap(data).order(if(little)ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        fun at(name:String)=requireNotNull(fields[name]){"纹理缺少 $name 字段"}.first
        val formatAt=at("m_TextureFormat")
        val format=b.getInt(formatAt)
        if(format!=10 && format!=12) {
            val ready=if(androidFormat(format)) data else normalizeBounded(data,tree,little,external,workBudget)
            beforeWrite(ready.size)
            sink.write(ready)
            return ready.size
        }

        val width=b.getInt(at("m_Width"));val height=b.getInt(at("m_Height"));val mips=b.getInt(at("m_MipCount"))
        val layout=dxtLayout(width,height,mips,format==12)
        val image=requireNotNull(fields["image data"])
        val completeAt=at("m_CompleteImageSize")
        require(formatAt+4<=image.first && completeAt+4<=image.first)
        val count=b.getInt(image.first)
        require(count>=0 && count<=image.last-image.first-3)
        val stream=fields["m_StreamData"]
        val tailBytes=data.size-image.last-1
        val headerBytes=image.first+4
        val padding=(-(headerBytes+layout.rgbaBytes)) and 3
        val finalBytes=Math.addExact(Math.addExact(headerBytes+padding,layout.rgbaBytes),tailBytes)
        require(finalBytes<=UnityArchive.MAX_BYTES){"转换后的纹理对象超过尺寸上限"}
        val externalLength=if(count>0) 0 else {
            val r=requireNotNull(stream){"纹理缺少流数据"}
            require(r.first>image.last && r.last-r.first>=15)
            b.getInt(r.first+8)
        }
        require((if(count>0) count else externalLength)==layout.blockBytes){"DXT mip 数据长度不匹配"}
        // ByteBuffer/field parsing is already bounded by data.size. Charge the
        // simultaneously live source, header/tail, external read and row work.
        // Final decoded bytes live on disk, not in a heap-sized image array.
        if(data.size*2L+externalLength*2L+layout.rowBytes+4096L>workBudget)
            throw UnityArchive.RewriteMemoryExceeded("纹理扫描行超过转换内存预算")
        beforeWrite(finalBytes)
        val encoded=if(count>0) data else {
            val r=requireNotNull(stream);val offset=b.getLong(r.first);val nameSize=b.getInt(r.first+12)
            require(offset>=0 && nameSize in 1..4096 && nameSize<=r.last-r.first-15)
            external(String(data,r.first+16,nameSize,Charsets.UTF_8),offset,externalLength)
                .also{ require(it.size==externalLength) }
        }
        val start=if(count>0) headerBytes else 0
        val head=data.copyOf(headerBytes)
        ByteBuffer.wrap(head).order(b.order()).putInt(formatAt,4).putInt(completeAt,layout.rgbaBytes)
            .putInt(image.first,layout.rgbaBytes)
        val tail=data.copyOfRange(image.last+1,data.size)
        if(stream!=null && stream.first>image.last) {
            val i=stream.first-image.last-1
            require(stream.last-stream.first>=11)
            ByteBuffer.wrap(tail).order(b.order()).putLong(i,0).putInt(i+8,0)
        }
        sink.write(head)
        writeDxtRows(encoded,start,layout,width,height,mips,format==12) { row,n -> sink.write(row,0,n) }
        if(padding>0)sink.write(ByteArray(padding))
        sink.write(tail)
        return finalBytes
    }

    private fun checked(data:ByteArray,tree:UnityTypeTree?,little:Boolean,
        external:(String,Long,Int)->ByteArray,crunch:(ByteArray,Int,Int,Int,Boolean)->ByteArray,
        workBudget:Long):ByteArray {
        if(data.size>workBudget)throw UnityArchive.RewriteMemoryExceeded("单个纹理超出转换内存预算")
        val fields=requireNotNull(tree){"纹理没有字段表，不能安全转换"}.fields(data,little)
        val b=ByteBuffer.wrap(data).order(if(little)ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        fun at(name:String)=requireNotNull(fields[name]){"纹理缺少 $name 字段"}.first
        val format=b.getInt(at("m_TextureFormat"))
        if(androidFormat(format))return data
        require(format in setOf(10,12,28,29)){"暂未适配纹理格式 $format"}
        val width=b.getInt(at("m_Width"));val height=b.getInt(at("m_Height"));val mips=b.getInt(at("m_MipCount"))
        require(width in 1..8192&&height in 1..8192&&mips in 1..14)
        val imageRange=requireNotNull(fields["image data"]);val count=b.getInt(imageRange.first)
        require(count>=0&&count<=imageRange.last-imageRange.first-3)
        val stream=fields["m_StreamData"]
        // Charge all simultaneously live texture work before fetching an external
        // chunk or allocating decoder/output arrays. Streaming the bundle is not a
        // license to expand one oversized texture on the heap.
        if(workBudget!=Long.MAX_VALUE) {
            var w=width;var h=height;var rgba=0L
            repeat(mips){rgba+=w.toLong()*h*4;w=maxOf(1,w/2);h=maxOf(1,h/2)}
            val encoded=if(count>0)count else {
                val position=requireNotNull(stream).first
                require(stream.last-position>=15)
                b.getInt(position+8).also { require(it in 1..UnityArchive.MAX_BYTES) }
            }
            if(data.size*2L+encoded*2L+rgba*5L>workBudget)
                throw UnityArchive.RewriteMemoryExceeded("纹理展开超出单项转换内存预算")
        }
        val encoded=if(count>0)data.copyOfRange(imageRange.first+4,imageRange.first+4+count) else {
            val position=requireNotNull(stream){"纹理缺少数据"}.first
            require(stream.last-position>=15)
            val offset=b.getLong(position);val length=b.getInt(position+8);val nameSize=b.getInt(position+12)
            require(offset>=0&&length in 1..UnityArchive.MAX_BYTES&&nameSize in 1..4096&&nameSize<=stream.last-position-15)
            external(String(data,position+16,nameSize,Charsets.UTF_8),offset,length)
        }
        val rgba=decodeBlocks(encoded,width,height,mips,format,crunch)
        val head=data.copyOfRange(0,imageRange.first)
        ByteBuffer.wrap(head).order(b.order()).putInt(at("m_TextureFormat"),4).putInt(at("m_CompleteImageSize"),rgba.size)
        val out=ByteArrayOutputStream();out.write(head);out.write(ByteBuffer.allocate(4).order(b.order()).putInt(rgba.size).array());out.write(rgba)
        while(out.size()%4!=0)out.write(0)
        val tail=data.copyOfRange(imageRange.last+1,data.size)
        if(stream!=null&&stream.first>imageRange.last) {
            val p=stream.first-imageRange.last-1;ByteBuffer.wrap(tail).order(b.order()).putLong(p,0).putInt(p+8,0)
        }
        out.write(tail)
        return out.toByteArray()
    }
    // Whole-bundle conversion and portable atlas extraction must decode the
    // same block formats. A crunched atlas is not a stream of raw DXT blocks.
    fun decodeBlocks(encoded:ByteArray,w:Int,h:Int,mips:Int,format:Int,
                     unpack:(ByteArray,Int,Int,Int,Boolean)->ByteArray = ::nativeCrunch):ByteArray {
        require(format==10 || format==12 || format==28 || format==29)
        val dxt5=format==12 || format==29
        val data=if(format==28 || format==29) unpack(encoded,w,h,mips,dxt5) else encoded
        return decodeDxt(data,w,h,mips,dxt5)
    }
    private fun nativeCrunch(bytes:ByteArray,w:Int,h:Int,mips:Int,dxt5:Boolean):ByteArray =
        requireNotNull(com.lody.virtual.client.NativeEngine.unpackLimbusCrunch(bytes,w,h,mips,dxt5)){"Crunch 纹理解码失败"}

    private data class DxtLayout(val rgbaBytes:Int,val blockBytes:Int,val rowBytes:Int)

    private fun dxtLayout(width:Int,height:Int,mips:Int,dxt5:Boolean):DxtLayout {
        require(width in 1..8192&&height in 1..8192&&mips in 1..14)
        var w=width;var h=height;var rgba=0L;var blocks=0L
        repeat(mips){
            rgba+=w.toLong()*h*4
            blocks+=((w+3)/4).toLong()*((h+3)/4)*(if(dxt5)16 else 8)
            w=maxOf(1,w/2);h=maxOf(1,h/2)
        }
        require(rgba<=UnityArchive.MAX_BYTES && blocks<=UnityArchive.MAX_BYTES)
        return DxtLayout(rgba.toInt(),blocks.toInt(),width*minOf(height,4)*4)
    }

    /** BC1/BC3 blocks, including all mip levels and partial blocks at texture edges. */
    fun decodeDxt(input:ByteArray,width:Int,height:Int,mips:Int,dxt5:Boolean):ByteArray {
        val layout=dxtLayout(width,height,mips,dxt5)
        require(input.size==layout.blockBytes){"DXT mip 数据长度不匹配"}
        val output=ByteArray(layout.rgbaBytes)
        var base=0
        writeDxtRows(input,0,layout,width,height,mips,dxt5) { row,n ->
            row.copyInto(output,base,0,n);base+=n
        }
        check(base==output.size)
        return output
    }

    private fun writeDxtRows(input:ByteArray,start:Int,layout:DxtLayout,width:Int,height:Int,mips:Int,
        dxt5:Boolean,emit:(ByteArray,Int)->Unit) {
        require(start>=0 && start<=input.size && layout.blockBytes<=input.size-start)
        val output=ByteArray(layout.rowBytes)
        var offset=start;var w=width;var h=height
        fun word(at:Int)=(input[at].toInt() and 255) or ((input[at+1].toInt() and 255) shl 8)
        // Expand RGB565 by bit replication before interpolation, as BC1/BC3
        // decoders do. Multiplication followed by floor division biases some
        // endpoints down by one; that error propagates into interpolated texels.
        val colors=Array(4){IntArray(4)}
        val alpha=IntArray(8)
        fun color(c:Int,to:IntArray){
            val r=(c ushr 11)and 31;val g=(c ushr 5)and 63;val b=c and 31
            to[0]=(r shl 3)or(r ushr 2);to[1]=(g shl 2)or(g ushr 4)
            to[2]=(b shl 3)or(b ushr 2);to[3]=255
        }
        repeat(mips){
            for(by in 0 until (h+3)/4){
                for(bx in 0 until (w+3)/4){
                    val size=if(dxt5)16 else 8;require(offset<=input.size-size){"DXT 纹理数据不完整"}
                    val colorAt=offset+if(dxt5)8 else 0;val c0=word(colorAt);val c1=word(colorAt+2)
                    color(c0,colors[0]);color(c1,colors[1])
                    for(c in 0..2){
                        colors[2][c]=if(c0>c1||dxt5)(2*colors[0][c]+colors[1][c])/3 else (colors[0][c]+colors[1][c])/2
                        colors[3][c]=if(c0>c1||dxt5)(colors[0][c]+2*colors[1][c])/3 else 0
                    };colors[2][3]=255;colors[3][3]=if(c0>c1||dxt5)255 else 0
                    var alphaBits=0L
                    if(dxt5){alpha[0]=input[offset].toInt()and 255;alpha[1]=input[offset+1].toInt()and 255
                        if(alpha[0]>alpha[1])for(i in 2..7)alpha[i]=((8-i)*alpha[0]+(i-1)*alpha[1])/7
                        else{for(i in 2..5)alpha[i]=((6-i)*alpha[0]+(i-1)*alpha[1])/5;alpha[6]=0;alpha[7]=255}
                        for(i in 0..5)alphaBits=alphaBits or ((input[offset+2+i].toLong()and 255)shl(8*i))
                }
                    for(y in 0..3)for(x in 0..3){val px=bx*4+x;val py=by*4+y;if(px<w&&py<h){
                        val index=(input[colorAt+4+y].toInt() ushr(x*2))and 3;val to=(y*w+px)*4
                        for(c in 0..2)output[to+c]=colors[index][c].toByte()
                        output[to+3]=(if(dxt5)alpha[((alphaBits ushr(3*(y*4+x)))and 7).toInt()] else colors[index][3]).toByte()
                    }};offset+=size
                }
                emit(output,w*minOf(4,h-by*4)*4)
            }
            w=maxOf(1,w/2);h=maxOf(1,h/2)
        }
        check(offset==start+layout.blockBytes)
    }
}
