package com.example.limbuszhcn.automation

import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

/** Optional lossless layout for BYBUS4-family shares. Ordinary V3 binary remains the fallback.
 * C4/1 adds two array tokens: rows with identical ordered keys (10), and up to eight such
 * sets of rows interleaved in their original order (11). Cells are scalar. No game tables, defaults, language or network state participate in decoding.
 * Keys and all scalar tokens are retained byte-for-byte, including unknown keys and decimal spelling. */
internal object CruiseStructuredShare {
    private const val NODES=20000
    private const val DEPTH=12
    private const val MAX=AalcImport.MAX_BYTES
    private const val TABLE=10
    private const val GROUPED=11
    private const val GROUPS=8
    private const val RAW=0
    private const val SAME=1
    private const val POOL=2
    private const val RANGE=3
    private const val DEPENDS=4
    private const val ROWS=4096
    private const val COLS=64
    private const val MIN_ROWS=8
    private val header=byteArrayOf(0x43,0x34,0x01)

    fun isEncoded(bytes:ByteArray)=bytes.size>=header.size && header.indices.all{bytes[it]==header[it]}
    fun encode(binary:ByteArray):ByteArray {
        val source=Reader(binary,0,false).root()
        val output=Sink()
        output.bytes(header)
        val scorer=Deflater(3,true)
        return try { write(source,output,scorer);output.result() } finally {scorer.end()}
    }
    fun decode(encoded:ByteArray):ByteArray {
        require(isEncoded(encoded)){"不支持的分享码结构版本"}
        val source=Reader(encoded,header.size,true).root()
        val output=Sink()
        write(source,output,null)
        return output.result()
    }

    private sealed interface Value
    private class Atom(val bytes:ByteArray):Value {
        private val hash=bytes.contentHashCode()
        override fun hashCode()=hash
        override fun equals(other:Any?)=this===other || other is Atom && hash==other.hash && bytes.contentEquals(other.bytes)
        fun small():Int? {
            val tag=bytes[0].toInt()
            if(tag!=3 && tag!=4 || bytes.size>6)return null
            var n=0L
            for(i in 1 until bytes.size)n=n or ((bytes[i].toInt() and 127).toLong() shl (7*(i-1)))
            if(n>0x3fffffff)return null
            return if(tag==3)n.toInt() else -1-n.toInt()
        }
    }
    private data class Seq(val rows:List<Value>):Value
    private data class Obj(val keys:List<Atom>,val cells:List<Value>):Value
    private class Sink {
        private val os=ByteArrayOutputStream()
        fun one(n:Int){require(os.size()<MAX);os.write(n)}
        fun bytes(b:ByteArray){require(b.size<=MAX-os.size());os.write(b)}
        fun nat(value:Int) {
            require(value>=0)
            var n=value
            while(n>=128){one((n and 127) or 128);n=n ushr 7}
            one(n)
        }
        fun result():ByteArray=os.toByteArray()
    }
    private fun small(n:Int):Atom {
        val w=Sink();w.one(if(n<0)4 else 3);w.nat(if(n<0)-1-n else n);return Atom(w.result())
    }
    private fun bits(max:Int)=32-Integer.numberOfLeadingZeros(max)
    private fun packed(values:IntArray,width:Int):ByteArray {
        require(width in 0..24)
        val out=ByteArray((values.size*width+7)/8)
        var j=0;var pending=0;var acc=0L
        for(v in values) {
            require(v>=0 && v<(1 shl width))
            acc=acc or (v.toLong() shl pending);pending+=width
            while(pending>=8){out[j++]=acc.toByte();acc=acc ushr 8;pending-=8}
        }
        if(pending>0)out[j]=acc.toByte()
        return out
    }
    private fun write(v:Value,w:Sink,score:Deflater?) {
        when(v) {
            is Atom->w.bytes(v.bytes)
            is Obj->{w.one(9);w.nat(v.keys.size);for(i in v.keys.indices){w.bytes(v.keys[i].bytes);write(v.cells[i],w,score)}}
            is Seq->{
                if(score!=null && v.rows.size in MIN_ROWS..ROWS && v.rows.first() is Obj) {
                    if(v.rows.all{it is Obj && it.keys.size in 1..COLS && it.cells.all{c->c is Atom}}) {
                        val groups=LinkedHashMap<List<Atom>,Int>()
                        val sub=ArrayList<MutableList<Obj>>()
                        val ids=IntArray(v.rows.size)
                        for(i in v.rows.indices) {
                            val row=v.rows[i] as Obj
                            val g=groups.getOrPut(row.keys){sub.add(ArrayList());sub.lastIndex}
                            if(groups.size>GROUPS)break
                            ids[i]=g;sub[g].add(row)
                        }
                        if(groups.size<=GROUPS && sub.all{it.size>=MIN_ROWS}) {
                            if(groups.size==1)w.one(TABLE)
                            else {w.one(GROUPED);w.nat(ids.size);w.nat(groups.size);w.bytes(packed(ids,bits(groups.size-1)))}
                            for(rows in sub)writeTable(rows,w,score)
                            return
                        }
                    }
                }
                w.one(8);w.nat(v.rows.size);v.rows.forEach{write(it,w,score)}
            }
        }
    }
    private fun writeTable(rows:List<Obj>,w:Sink,score:Deflater) {
        val keys=rows.first().keys
        val columns=keys.indices.map{i->rows.map{it.cells[i] as Atom}}
        // Integers, e.g. event IDs, are useful predictors for later strings.
        // Store the permutation explicitly so input insertion order is never lost.
        val order=columns.indices.sortedWith(compareBy<Int>{if(columns[it].all{a->a.small()!=null})0 else 1}.thenBy{it})
        w.nat(rows.size);w.nat(keys.size);keys.forEach{w.bytes(it.bytes)};order.forEach{w.nat(it)}
        val previous=ArrayList<List<Atom>>(columns.size)
        for(i in order){w.bytes(column(columns[i],previous,score));previous.add(columns[i])}
    }
    private fun candidate(mode:Int,make:(Sink)->Unit):ByteArray { val w=Sink();w.one(mode);make(w);return w.result() }
    private fun column(col:List<Atom>,previous:List<List<Atom>>,scorer:Deflater):ByteArray {
        if(col.all{it==col.first()})return candidate(SAME){it.bytes(col.first().bytes)}
        val choices=ArrayList<ByteArray>()
        choices+=candidate(RAW){w->col.forEach{w.bytes(it.bytes)}}
        val pool=LinkedHashMap<Atom,Int>()
        val indices=IntArray(col.size){i->pool.getOrPut(col[i]){pool.size}}
        if(pool.size<=col.size/2) choices+=candidate(POOL){w->
            w.nat(pool.size);pool.keys.forEach{w.bytes(it.bytes)};w.bytes(packed(indices,bits(pool.size-1)))
        }
        val ints=col.map{it.small()}
        if(ints.all{it!=null}) {
            val lo=ints.minOf{it!!};val hi=ints.maxOf{it!!}
            val width=bits(hi-lo)
            if(width<=24)choices+=candidate(RANGE){w->
                w.bytes(small(lo).bytes);w.nat(width);w.bytes(packed(IntArray(col.size){ints[it]!!-lo},width))
            }
        }
        // Cap predictor work. Compare repeats only for useful nonconstant columns;
        // one predictor is transmitted, along with every exception and its exact token.
        var best:ByteArray?=null
        previous.indices.reversed().asSequence().filter{i->previous[i].any{it!=previous[i].first()}}.take(8).forEach{p->
            val last=HashMap<Atom,Atom>()
            val flags=IntArray(col.size)
            val extra=Sink()
            var flagCount=0;var matches=0
            for(i in col.indices) {
                val prior=last.put(previous[p][i],col[i])
                if(prior!=null) {
                    flags[flagCount++]=if(prior==col[i])1 else 0
                    if(prior==col[i]){matches++;continue}
                }
                extra.bytes(col[i].bytes)
            }
            if(matches>1) {
                val flagBits=packed(flags.copyOf(flagCount),1)
                val bytes=candidate(DEPENDS){w->w.nat(p);w.bytes(flagBits);w.bytes(extra.result())}
                if(bytes.size<(best?.size?:Int.MAX_VALUE))best=bytes
            }
        }
        best?.let(choices::add)
        if(choices.size==1)return choices.first()
        // Minimum uncompressed size alone penalises highly repetitive Chinese labels.
        // Use reusable fixed-size estimation, then the outer codec compares actual wire lengths.
        val scratch=ByteArray(2048)
        fun compressedSize(b:ByteArray):Int {
            scorer.reset();scorer.setInput(b);scorer.finish()
            var size=0
            while(!scorer.finished()){val n=scorer.deflate(scratch);check(n>0||scorer.finished());size+=n}
            return size
        }
        return choices.minBy{compressedSize(it)}
    }

    private class Reader(val b:ByteArray,var at:Int,val structured:Boolean) {
        private var nodes=0
        init {require(b.size in 1..MAX)}
        private fun one():Int {require(at<b.size);return b[at++].toInt() and 255}
        private fun unsigned():Long {
            var n=0L
            for(i in 0..8){
                val x=one();n=n or ((x and 127).toLong() shl (7*i))
                if(x<128){require(i==0||x!=0);return n}
            }
            throw IllegalArgumentException("非规范分享码数字")
        }
        private fun num(max:Int)=unsigned().also{require(it<=max)}.toInt()
        private fun budget(n:Int){require(n>=0 && n<=NODES-nodes);nodes+=n}
        private fun atom(tag:Int,begin:Int):Atom {
            when(tag) {
                0,1,2->{}
                3,4->unsigned()
                5,6->{val len=num(8192*4);require(len<=b.size-at);at+=len}
                7->num(CruiseBinaryDictionary.words.lastIndex)
                else->throw IllegalArgumentException("不支持的标量类型")
            }
            return Atom(b.copyOfRange(begin,at))
        }
        private fun cell():Atom {val p=at;return atom(one(),p)}
        private fun key():Atom {val p=at;val t=one();require(t==6||t==7);return atom(t,p)}
        fun root():Value { require(at<b.size && b[at].toInt()==9);val v=value(0);require(at==b.size);return v }
        private fun value(depth:Int):Value {
            require(depth<=DEPTH);budget(1)
            val p=at
            return when(val t=one()) {
                8->{val count=num(NODES-nodes);Seq(List(count){value(depth+1)})}
                9->{val count=num(NODES-nodes);val keys=ArrayList<Atom>(count);val cells=ArrayList<Value>(count)
                    repeat(count){keys.add(key());cells.add(value(depth+1))}
                    require(keys.distinct().size==count);Obj(keys,cells)}
                TABLE->{require(structured);table(depth)}
                GROUPED->{require(structured);grouped(depth)}
                else->atom(t,p)
            }
        }
        private fun unpack(count:Int,width:Int):IntArray {
            require(width in 0..24)
            val byteCount=(count.toLong()*width+7)/8
            require(byteCount<=b.size-at)
            var pending=0;var acc=0L;val mask=(1L shl width)-1
            val out=IntArray(count) {
                while(pending<width){acc=acc or (one().toLong() shl pending);pending+=8}
                (acc and mask).toInt().also{acc=acc ushr width;pending-=width}
            }
            require(acc==0L) // nonzero padding or an out-of-range reference is not equivalent
            return out
        }
        private fun grouped(depth:Int):Seq {
            val size=num(ROWS);val groups=num(GROUPS)
            require(groups in 2..GROUPS && size in MIN_ROWS*groups..ROWS && depth+2<=DEPTH)
            val ids=unpack(size,bits(groups-1));val counts=IntArray(groups)
            ids.forEach{require(it in 0 until groups);counts[it]++}
            val sections=List(groups){g->require(counts[g]>=MIN_ROWS);table(depth,counts[g]).rows}
            val used=IntArray(groups)
            return Seq(ids.map{g->sections[g][used[g]++]})
        }
        private fun table(depth:Int,expected:Int=-1):Seq {
            val rows=num(ROWS);val cols=num(COLS)
            require(rows in MIN_ROWS..ROWS && (expected<0||rows==expected) && cols in 1..COLS && depth+2<=DEPTH)
            // Bound expanded tree nodes before allocating lists or expanding constants.
            budget(rows*(cols+1))
            val keys=List(cols){key()};require(keys.distinct().size==cols)
            val order=List(cols){num(cols-1)};require(order.distinct().size==cols)
            val columns=ArrayList<List<Atom>>(cols)
            repeat(cols) {
                val cells=when(one()) {
                    RAW->List(rows){cell()}
                    SAME->{val a=cell();List(rows){a}}
                    POOL->{val count=num(rows);require(count in 2..rows)
                        val pool=List(count){cell()};require(pool.distinct().size==count)
                        unpack(rows,bits(count-1)).map{i->require(i<count);pool[i]}}
                    RANGE->{val lo=cell().small()?:throw IllegalArgumentException("整数列基数无效")
                        val width=num(24);unpack(rows,width).map{i->
                            val n=lo.toLong()+i;require(n in -0x40000000L..0x3fffffffL);small(n.toInt())}}
                    DEPENDS->{require(columns.isNotEmpty());val ref=columns[num(columns.lastIndex)]
                        val count=rows-ref.distinct().size;val flags=unpack(count,1);var next=0
                        val prior=HashMap<Atom,Atom>()
                        List(rows){i->val old=prior[ref[i]]
                            if(old!=null && flags[next++]==1)old else cell().also{prior[ref[i]]=it}}
                    }
                    else->throw IllegalArgumentException("不支持的分享码列版本")
                }
                columns.add(cells)
            }
            val inverse=IntArray(cols);order.forEachIndexed{i,k->inverse[k]=i}
            return Seq(List(rows){r->Obj(keys,List(cols){k->columns[inverse[k]][r]})})
        }
    }
}
