package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** One-based floors. Per-floor switches only narrow the configured shop actions. */
internal data class MirrorPicks(
    val shops:Map<Int,Int> = emptyMap(),
    val opening:List<MirrorSystem> = emptyList(),
    val gifts:List<MirrorSystem> = emptyList(),
    val hardships:List<Hardship> = emptyList(),
    val common:List<Int> = emptyList(),
    val packBudget:Int=0,
    val restartLimit:Int=0,
    val line2Only:Boolean=false, // legacy single-pack permission
    val packPerFloor:Int=0,
    val skipPackFloors:Set<Int> = emptySet(),
    val highTierAtFloorEnd:Boolean=false
) {
    init {
        require(shops.all{it.key in 1..15&&ShopAction.valid(it.value)})
        require(listOf(opening,gifts).all{it.distinct()==it&&MirrorSystem.Any !in it})
        require(hardships.distinct()==hardships)
        require(common.size<=200&&common.distinct()==common&&common.all{it in 1..1_000_000})
        require(packBudget in 0..100000&&restartLimit in 0..10)
        require(packPerFloor in 0..100000)
        require(skipPackFloors.all{it in 1..15})
        require(!line2Only||packBudget==20&&packPerFloor==0)
    }
    // The transaction accepts a cumulative ceiling. Constrain the live quote AND
    // the debit receipt to the remaining round budget and this floor's allowance.
    fun allowsObservation(floor:Int?) = packBudget>0 && floor!=null && floor in 1..15 &&
        floor !in skipPackFloors && (!line2Only || floor==5)
    fun packLimitFor(spent:Int, floor:Int?) = if(allowsObservation(floor))packLimit(spent) else 0

    fun packLimit(spent:Int):Int {
        if(spent !in 0 until packBudget)return 0
        return if(packPerFloor>0)minOf(packBudget,spent+packPerFloor) else packBudget
    }

    fun mask(floor:Int)=shops[floor]?:ALL
    val needsSplitShopFormat get()=shops.values.any{it>ALL}
    // An explicit choice of all actions remains editable and visible.
    fun set(floor:Int,mask:Int)=copy(shops=shops+(floor to mask))
    fun follow(floor:Int)=copy(shops=shops-floor)
    fun copyShop(source:Int,targets:Set<Int>):MirrorPicks {
        require(source in 1..15 && targets.all{it in 1..15})
        val rule=shops[source]
        return copy(shops=if(rule==null)shops-targets else shops+targets.associateWith{rule})
    }
    fun restrict(base:MirrorStrategy,index:Int,skip:Boolean):MirrorStrategy {
        val mask=when {
            skip->0
            index in 0..14->mask(index+1)
            shops.isEmpty()->ALL
            else->0
        }
        if(mask==ALL)return base
        val actions=ShopAction.decode(mask)
        val buy=ShopAction.Buy in actions
        val refresh=ShopAction.Refresh in actions
        val fuse=ShopAction.Fuse in actions
        val options=base.shop
        return base.copy(buy=base.buy&&buy,
            fusion=if(fuse)base.fusion else FusionPolicy.Off,
            fusionGoals=if(fuse)base.fusionGoals else emptyList(),
            shop=options.copy(
                enhance=options.enhance&&ShopAction.Enhance in actions,
                refreshLimit=if(refresh)options.refreshLimit else 0,
                keywordRefreshLimit=if(refresh)options.keywordRefreshLimit else 0,
                heal=options.heal&&ShopAction.Heal in actions,
                sellSpare=options.sellSpare&&ShopAction.Sell in actions,
                skillExchange=if(ShopAction.Exchange !in actions)SkillExchange.Off else options.skillExchange))
    }
    fun firstCategory(panel:JSONObject):MirrorSystem? {
        val list=panel.optJSONArray("categories")?:return opening.firstOrNull()
        val offers=(0 until list.length()).mapNotNull{list.optJSONObject(it)?.optString("keyword")}.toSet()
        return opening.firstOrNull{it.keyword in offers}?:opening.firstOrNull()
    }
    fun giftRank(item:JSONObject):Int {
        val rank=gifts.indexOfFirst{it.keyword==CruiseGiftCatalog.fusionKeyword(item.optString("keyword"))}
        return if(rank<0)Int.MAX_VALUE else rank
    }
    fun json()=JSONObject().apply {
        if(shops.isNotEmpty())put("shops",JSONObject().apply{shops.toSortedMap().forEach{(k,v)->put(k.toString(),v)}})
        if(opening.isNotEmpty())put("opening",JSONArray(opening.map{it.name}))
        if(gifts.isNotEmpty())put("gifts",JSONArray(gifts.map{it.name}))
        if(hardships.isNotEmpty())put("hardships",JSONArray(hardships.map{it.name}))
        if(highTierAtFloorEnd)put("highTierAtFloorEnd",true)
        if(common.isNotEmpty())put("common",JSONArray(common))
        if(packBudget>0)put("packBudget",packBudget)
        if(packPerFloor>0)put("packPerFloor",packPerFloor)
        if(skipPackFloors.isNotEmpty())put("skipPackFloors",JSONArray(skipPackFloors.sorted()))
        if(restartLimit>0)put("restartLimit",restartLimit)
        if(line2Only)put("line2Only",true)
    }
    companion object {
        const val BUY=1
        const val FUSE=2
        const val ENHANCE=4
        const val OTHER=8
        const val ALL=15
        fun parse(raw:JSONObject?):MirrorPicks {
            if(raw==null)return MirrorPicks()
            fun <T> list(key:String,max:Int,read:(JSONArray,Int)->T):List<T> {
                if(!raw.has(key))return emptyList()
                val rows=raw.getJSONArray(key)
                require(rows.length()<=max)
                return (0 until rows.length()).map{read(rows,it)}
            }
            val shop=raw.optJSONObject("shops")
            return MirrorPicks(shop?.let{obj->require(obj.length()<=15);obj.keys().asSequence().associate{
                require(it==it.toInt().toString())
                val mask=obj.getInt(it)
                require(obj.get(it).toString()==mask.toString() && ShopAction.valid(mask))
                it.toInt() to ShopAction.encode(ShopAction.decode(mask))
            }}.orEmpty(),list("opening",10){r,i->MirrorSystem.valueOf(r.getString(i))},
                list("gifts",10){r,i->MirrorSystem.valueOf(r.getString(i))},
                list("hardships",Hardship.entries.size){r,i->Hardship.valueOf(r.getString(i))},
                list("common",200){r,i->r.getInt(i)},raw.optInt("packBudget"),raw.optInt("restartLimit"),raw.opt("line2Only")==true,
                if(raw.has("packPerFloor"))raw.getInt("packPerFloor").also{require(it>0)} else 0,
                list("skipPackFloors",15){r,i->
                    val number=r.get(i)
                    require(number is Int || number is Long)
                    (number as Number).toLong().also{require(it in 1L..15L)}.toInt()
                }
                    .also{require(it.distinct()==it)}.toSet(),
                highTierAtFloorEnd=raw.opt("highTierAtFloorEnd")==true)
        }
    }
}

// MD8, b509 MirrorDungeonEnemyBuffDesc. One choice can raise several attributes.
// Keep actual HP separate from damage reduction and avoid counting negative defense.
internal enum class Hardship(val title:String, private val ids:Set<Int>) {
    Hp("生命上限",setOf(
        992016,992033,992035,992036,992037,992038,992039,992040,992041,992042,992045,992046,
        992047,992048,992050,992104,992112,992121,992123,992124,992125,992131,992132,992133,
        992134,992135,992153,992154,992161,992162,992163,992165,992172,992175,992176,992177,
        992181,992182,992183,992184,992185,992187,992203,992204,992212,992213,992214,992215,
        992216,992221,992222,992223,992224,992225,992226,992227,992228,992231,992232,992233,
        992234,992235,992236,992237,992241,992242,992243,992244,992245,992246,992247,992251,
        992252,992253,992254,992255,992256,992257,992261,992262,992263,992264,992265,992266,
        992267,992271,992272,992273,992274,992275,992276,992277,992281,992282,992283,992284,
        992285,992286,992287)),
    Power("技能威力",setOf(
        992023,992024,992032,992036,992037,992039,992040,992041,992042,992045,992046,992048,
        992102,992113,992114,992115,992124,992125,992126,992127,992133,992134,992137,992152,
        992163,992164,992173,992174,992175,992177,992183,992184,992187,992205,992226,992227,
        992228,992235,992236,992237,992245,992246,992247,992255,992256,992257,992265,992266,
        992267,992275,992276,992277,992285,992286,992287)),
    Coin("硬币威力",setOf(
        992043,992047,992136,992137,992186,992238,992248,992258,992268,992278,992288)),
    Attack("攻击等级",setOf(
        992022,992035,992044,992049,992103,992111,992112,992121,992122,992131,992132,992151,
        992161,992162,992171,992172,992181,992182,992201,992211,992212,992213,992221,992222,
        992231,992232,992233,992241,992242,992243,992244,992245,992246,992247,992251,992252,
        992253,992254,992255,992256,992257,992261,992262,992263,992264,992265,992266,992267,
        992271,992272,992273,992274,992275,992276,992277,992281,992282,992283,992284,992285,
        992286,992287)),
    Defense("防御等级",setOf(
        992031,992045,992048,992050,992101,992121,992122,992131,992133,992135,992136,992151,
        992152,992153,992161,992164,992165,992171,992173,992174,992181,992182,992185,992202,
        992203,992212,992214,992215,992223,992224,992232,992233,992242,992243,992252,992253,
        992262,992263,992272,992273,992282,992283)),
    Damage("造成伤害",setOf(
        992006,992007,992008,992038,992051,992116,992138,992166,992188,992217,992239,992241,
        992242,992243,992244,992245,992246,992247,992248,992251,992252,992253,992254,992255,
        992256,992257,992258,992261,992262,992263,992264,992265,992266,992267,992268,992271,
        992272,992273,992274,992275,992276,992277,992278,992281,992282,992283,992284,992285,
        992286,992287,992288)),
    Speed("速度",setOf(
        992019));
    fun matches(id:Int)=id in ids
}
