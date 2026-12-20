package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Exact combinations on the active workbench. No client price, score table or
 * forecast is allowed to substitute for the final in-game result preview. */
internal object RabbitMaterials {
    data class Step(val slots:List<JSONObject>,val tier:Int)
    private data class Batch(val tiers:List<Int>,val score:Int,val result:Int)
    // The shop hides the workbench while selling. MD8 standard and upgraded
    // benches have different minimum bills of materials. Keep every IV batch
    // that can still be made under either, up to the missing targets. This
    // forecast can only veto a sale; plan() uses the actual live score table.
    private data class Stock(val i:Int=0,val ii:Int=0,val iii:Int=0,val iv:Int=0){
        operator fun plus(b:Stock)=Stock(i+b.i,ii+b.ii,iii+b.iii,iv+b.iv)
        fun fits(s:Stock)=i<=s.i&&ii<=s.ii&&iii<=s.iii&&iv<=s.iv
    }
    private fun bills(upgraded:Boolean):List<List<Stock>> {
        val direct=listOf(Stock(iv=2),Stock(iii=1,iv=1),Stock(ii=2,iv=1),
            Stock(iii=3),Stock(ii=1,iii=2))
        val options=direct+if(upgraded)listOf(Stock(i=1,ii=1,iv=1),Stock(i=1,iii=2),
            Stock(ii=2,iii=1),Stock(ii=5),Stock(i=1,ii=4))
        else listOf(Stock(ii=4,iii=1),Stock(ii=7))
        val layers=mutableListOf(listOf(Stock()))
        repeat(4){layers+=layers.last().flatMap{before->options.map{before+it}}.distinct()}
        return layers
    }
    private val forecasts by lazy {listOf(bills(false),bills(true))}
    // Find the smallest number of buys to complete the next normal batch.
    // A 2nd III rather than another II can be the only buy needed. If a
    // shop has only II left, the promotion path must still be considered.
    fun restock(tiers:List<Int>,needed:Int):List<Int>{
        if(needed<=0)return emptyList()
        val stock=Stock(tiers.count{it==1},tiers.count{it==2},tiers.count{it==3},tiers.count{it==4})
        val normal=forecasts.first()
        val batch=(1..needed.coerceAtMost(4)).firstOrNull{n->normal[n].none{it.fits(stock)}}?:return emptyList()
        val plans=normal[batch].filter{it.iv<=stock.iv}.map{
            maxOf(0,it.ii-stock.ii) to maxOf(0,it.iii-stock.iii)
        }
        val cheapest=plans.minOf{it.first+it.second}
        val immediate=plans.filter{it.first+it.second==1}
        return buildList{
            if(immediate.any{it.first==1})add(2)
            if(plans.any{it.second>0&&it.first+it.second==cheapest})add(3)
            if(2 !in this&&(stock.iii>0||stock.iv>0||stock.ii>=4)&&plans.any{it.first>0&&it.first+it.second<=cheapest+1})add(2)
            if(3 !in this&&plans.any{it.second>0})add(3)
        }
    }

    // Each pair describes a feasible total number of I and II sales together.
    fun saleLimits(tiers:List<Int>,missing:Int):List<Pair<Int,Int>> {
        if(missing !in 1..4)return emptyList()
        val now=Stock(tiers.count{it==1},tiers.count{it==2},tiers.count{it==3},tiers.count{it==4})
        val minimum=forecasts.map{layers->
            (missing downTo 0).firstNotNullOf{n->layers[n].filter{it.fits(now)}.takeIf{it.isNotEmpty()}}
        }
        val normal=minimum.first()
        val enhanced=minimum.last()
        // Keep one II as the finishing ingredient for the next 3+3+2 if
        // an entire batch is still missing, even if neither forecast fits yet.
        val keep=if(Stock() in normal&&now.ii>0)1 else 0
        return normal.flatMap{a->enhanced.map{b->
            now.i-maxOf(a.i,b.i) to now.ii-maxOf(keep,a.ii,b.ii)
        }}.distinct()
    }

    fun plan(groups:Map<Int,List<JSONObject>>,scores:Map<Int,Int>,ranges:Map<Int,IntRange>,
             maximum:Int,recipes:Set<List<Int>>,remaining:Int,triplesOnly:Boolean=false):Step? {
        if(remaining<=0||maximum !in 2..5||4 !in ranges||groups.keys.any{it !in 1..5}||
            scores.values.any{it !in 0..10000}||ranges.any{it.value.first<=0||it.value.isEmpty()})return null
        val size=IntArray(6){groups[it]?.size?:0}
        val direct=mutableListOf<Batch>()
        val upgrades=mutableListOf<Batch>()
        fun visit(tiers:List<Int>,points:Int){
            if(tiers.size>=2 && (!triplesOnly || tiers.size==3)){
                val output=ranges.entries.singleOrNull{points in it.value}?.key
                if(output==4)direct+=Batch(tiers,points,4)
                else if(output!=null&&output in 2..3&&output>tiers.last()&&scores[output]!=null)
                    upgrades+=Batch(tiers,points,output)
            }
            if(tiers.size==maximum)return
            for(t in (tiers.lastOrNull()?:1)..5) {
                val value=scores[t]?:continue
                if(value>0)visit(tiers+t,points+value)
            }
        }
        visit(emptyList(),0)
        fun possible(b:Batch,stock:IntArray):Boolean {
            var last=0;var n=0
            for(t in b.tiers){n=if(last==t)n+1 else 1;last=t;if(n>stock[t])return false}
            return true
        }
        fun after(b:Batch,stock:IntArray)=stock.clone().also{left->
            b.tiers.forEach{left[it]--}
            if(b.result<4)left[b.result]++
        }
        // Fixed recipes can occupy the first group of equal-tier gifts. Try
        // another combination of the same tiers instead of dropping the goal.
        fun pick(b:Batch):Step? {
            val slots=mutableListOf<JSONObject>()
            var visited=0
            fun find(i:Int,from:Int):Boolean {
                if(++visited>384)return false
                if(i==b.tiers.size)return slots.map{it.optInt("gift")}.sorted() !in recipes
                val rows=groups[b.tiers[i]]?:return false
                for(j in from until rows.size) {
                    slots+=rows[j]
                    if(find(i+1,if(b.tiers.getOrNull(i+1)==b.tiers[i])j+1 else 0))return true
                    slots.removeAt(i)
                    if(visited>384)break
                }
                return false
            }
            return if(find(0,0))Step(slots,b.result)else null
        }
        val choices=direct.filter{possible(it,size)}.sortedWith(
            compareBy<Batch>{it.tiers.size!=3||it.tiers.first()>2}
                .thenByDescending{b->val left=after(b,size);remaining>1&&direct.any{possible(it,left)}}
                .thenBy{MirrorGuide.Rabbit.ingredients(it.tiers)}.thenBy{it.score}.thenBy{it.tiers.size})
        choices.firstNotNullOfOrNull(::pick)?.let{return it}
        // A bridge must end in a real IV within this visit. At most two
        // promotions (e.g. seven II -> three II to III twice, then III+III+II).
        // Recalculate with the actual result after every receipt.
        if(remaining<2)return null
        val steps=upgrades.filter{possible(it,size)}.sortedWith(compareBy<Batch>{it.tiers.size!=3}.thenBy{it.score})
        for(depth in 1..minOf(2,remaining-1))for(b in steps){
            val left=after(b,size)
            val feasible=if(depth==1)direct.any{possible(it,left)}
                else upgrades.any{next->
                    if(!possible(next,left))false else {
                        val stock=after(next,left);direct.any{possible(it,stock)}
                    }
                }
            if(feasible)pick(b)?.let{return it}
        }
        return null
    }
}
