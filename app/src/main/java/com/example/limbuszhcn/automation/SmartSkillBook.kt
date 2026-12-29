package com.example.limbuszhcn.automation

import com.example.limbuszhcn.container.LiveTranslationStore
import com.example.limbuszhcn.update.toLowerHex
import org.json.JSONObject
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/** Read-only hints from the active, verified translation catalogue. They only
 * compare basic cards that the game has already offered, never grant an action.
 * A generation is built off the battle thread and published in one step. */
internal object SmartSkillBook {
    data class Trait(val label:String,val applies:Int,val checks:Int,val partner:Int,val unknown:Boolean,val assists:Set<Int> = emptySet(),
        val poise:Boolean=false,val surge:Boolean=false,val explosion:Boolean=false,
        val addsRuptureCount:Boolean=false,val addsSinkingCount:Boolean=false)
    data class Book(val skills:Map<Int,Trait>,val red:Set<Int>,val black:Set<Int>,val synced:Boolean=true,
                    val titles:Map<Int,String> = emptyMap(),
                    val statuses:Map<String,SmartStatusIndex.Entry> = SmartStatusIndex.common)
    private val empty=Book(emptyMap(),emptySet(),emptySet(),false)
    @Volatile var current=empty
        private set
    private val busy=AtomicBoolean()
    private val table=Regex("""(?:Skills|Skills_personality(?:-[a-zA-Z0-9_-]+)?|Personalities)\.json""",RegexOption.IGNORE_CASE)
    private val tag=Regex("""<[^<>]{1,120}>|\[TabExplain]""")
    private val space=Regex("""\s+""")
    private val combo=Regex("""\[ComboSkill][:：]与([^。，\[\]]{2,55}?)的技能共鸣时""")
    private val named=Regex("""\[ComboSkill][:：]([^:：。，\[\]]{2,55})""")
    private val marker=Regex("""\[([A-Za-z][A-Za-z0-9_]{0,80})]""")
    private val basic=setOf("WhenUse","BeforeUse","BeforeAttack","StartBattle","EndBattle","EndSkill",
        "EndCoin","OnSucceedAttack","OnSucceedAttackHead","OnSucceedAttackTail","OnSucceedAttackCritical",
        "CriticalOnSucceedAttack","WinDuel","DefeatDuel","ComboSkill","TabExplain","Charge","Breath",
        "VibrationExplosion","AttackUp","DefenseUp","AttackDown","DefenseDown","Agility","Protection")
    private val status=listOf("Vibration" to "震颤","Burst" to "破裂","Combustion" to "烧伤",
        "Laceration" to "流血","Sinking" to "沉沦")
    private val gainPoise=Regex("""(?:获得|增加)[0-9一二三四五六七八九十]*[级层]?(?:\[Breath]|呼吸法)""")
    private val feedBurst=Regex("""对目标施加\d+层破裂""")
    private val feedSinking=Regex("""对目标施加\d+层沉沦""")
    private val feeds=status.map{(_,name)->Regex("""\[OnSucceedAttack](?:对目标施加\d+层|使目标增加\d+级)$name""")}
    private val uses=status.map{(key,name)->
        Regex("""目标(?:的|每带有|带有|身上)(?:\d+[级层])?$name(?:强度|层数)"""+
            if(key=="Vibration")"""|使目标震颤引爆|使目标\[VibrationExplosion]""" else "")
    }
    private val known=intArrayOf(17,16,16,16,16,17,17,16,17,18,16,17)
    fun newer(id:Int):Boolean {
        val index=CruiseSinners.index(id)?:return false
        return id%100>known[index]
    }

    private fun clean(s:String)=s.take(4096).replace(tag,"").replace(space,"")
    private fun rows(data:JSONObject,key:String,max:Int):List<JSONObject>{
        val list=data.optJSONArray(key)?:return emptyList()
        require(list.length()<=max)
        return List(list.length()){list.getJSONObject(it)}
    }
    private fun trait(level:JSONObject,names:Map<String,Int>,recent:Boolean):Trait {
        val parts=mutableListOf(level.optString("desc"))
        for(coin in rows(level,"coinlist",24))for(line in rows(coin,"coindescs",36))
            parts.add(line.optString("desc"))
        var text=clean(parts.joinToString("\n")).take(4096)
        for((key,name)in status) text=text.replace("["+key+"]",name)
        var feedsMask=0;var usesMask=0
        for(i in status.indices) {
            if(feeds[i].containsMatchIn(text))feedsMask=feedsMask or (1 shl i)
            if(uses[i].containsMatchIn(text))usesMask=usesMask or (1 shl i)
        }
        val novel=recent&&marker.findAll(text).any{it.groupValues[1] !in basic}
        val peer=combo.findAll(text).map{names[it.groupValues[1]]?:0}.distinct().singleOrNull()?:0
        val assists=if("[ComboSkill]" in text)
            parts.asSequence().flatMap{it.lineSequence()}.mapNotNull{line->
                named.matchEntire(clean(line))?.let{names[it.groupValues[1]]}
            }.filter{it>0}.toSet() else emptySet()
        return Trait(level.optString("name").take(90).replace(tag,"").replace('\n',' ').take(32),
            feedsMask,usesMask,peer,novel||"[ComboSkill]" in text&&peer==0&&assists.isEmpty(),assists,
            poise=gainPoise.containsMatchIn(text),
            surge="[SinkingSurge]" in text || "沉沦泛滥" in text,
            explosion="[VibrationExplosion]" in text || "震颤引爆" in text,
            addsRuptureCount=feedBurst.containsMatchIn(text),
            addsSinkingCount=feedSinking.containsMatchIn(text))
    }

    // Intersect levels instead of lending an Uptie IV effect to an earlier unlock.
    internal fun decode(keys:List<String>,read:(String)->JSONObject):Book {
        val names=HashMap<String,Int>()
        val titles=HashMap<Int,String>()
        val red=mutableSetOf<Int>();val black=mutableSetOf<Int>()
        val records=HashMap<Int,Trait>()
        val ambiguous=HashSet<Int>()
        for(key in keys.filter{it.equals("Personalities.json",true)}) {
            for(entry in rows(read(key),"dataList",1200)) {
                val id=entry.optInt("id")
                if(CruiseSinners.index(id)==null||id%100==0)continue
                val title=clean(entry.optString("title"))
                val name=clean(entry.optString("name"))
                if(title.isEmpty()||name.isEmpty())continue
                titles[id]=title.take(64)
                val full=title+name
                names[full]=if(names.containsKey(full)&&names[full]!=id)0 else id
                if(title.startsWith("高级定制::黑派"))black.add(id)
                if(title.startsWith("高级定制::红派"))red.add(id)
            }
        }
        for(key in keys.filter{it.startsWith("Skills",true)&&table.matches(it)}) {
            for(entry in rows(read(key),"dataList",2400)){
                val skill=entry.optInt("id")
                if(CruiseSinners.index(skill/100)==null||skill/100%100==0)continue
                val levels=rows(entry,"levelList",12)
                if(levels.isEmpty())continue
                val t=levels.map{trait(it,names,newer(skill/100))}.reduce{prev,next->
                    next.copy(applies=prev.applies and next.applies,checks=prev.checks and next.checks,
                        partner=if(prev.partner==next.partner)next.partner else 0,
                        assists=prev.assists.intersect(next.assists),
                        poise=prev.poise&&next.poise,surge=prev.surge&&next.surge,
                        explosion=prev.explosion&&next.explosion,
                        addsRuptureCount=prev.addsRuptureCount&&next.addsRuptureCount,
                        addsSinkingCount=prev.addsSinkingCount&&next.addsSinkingCount,
                        unknown=prev.unknown||next.unknown||prev.partner!=next.partner||
                            (prev.assists.isNotEmpty()||next.assists.isNotEmpty())&&prev.assists.none{it in next.assists})
                }
                if(records.put(skill,t)?.let{it!=t}==true)ambiguous.add(skill)
            }
        }
        ambiguous.forEach{records.remove(it)}
        return Book(records,red,black,titles=titles)
    }

    @Volatile private var stamp:Pair<Long,Long>?=null
    @Synchronized fun load(cache:Path, force:Boolean=false):Book {
        val index=cache.resolve("translation-index/live-resources.json")
        return runCatching {
            fun modified()=Files.getLastModifiedTime(index).toMillis() to Files.size(index)
            val start=modified()
            if(!force && stamp==start)return current
            val snapshot=requireNotNull(LiveTranslationStore(cache).read())
            val selected=snapshot.entries.filter{table.matches(it.key.substringAfterLast('/').removePrefix("JP_"))}
            val entries=selected.associateBy{it.key.substringAfterLast('/').removePrefix("JP_")}
            require(entries.size==selected.size&&entries.size in 1..48&&entries.values.sumOf{it.size}<=16L*1024*1024)
            val root=cache.resolve("patch-cache").toRealPath()
            val book=decode(entries.keys.toList()){key->
                val info=entries.getValue(key)
                val file=cache.resolve(info.path).toRealPath()
                require(file.startsWith(root)&&Files.isRegularFile(file)&&info.size<=2L*1024*1024&&Files.size(file)==info.size)
                val bytes=Files.readAllBytes(file)
                require(MessageDigest.getInstance("SHA-256").digest(bytes).toLowerHex()==info.hash)
                JSONObject(bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF"))
            }
            require(book.skills.isNotEmpty()&&modified()==start)
            stamp=start
            book
        }.getOrElse{stamp=null; if(force && current.synced) return current else empty}.also{current=it}
    }

    fun refresh(cache:Path) {
        if(!busy.compareAndSet(false,true))return
        try {
            val previous=current
            val book=load(cache)
            if(previous!==book)runCatching{
                com.example.limbuszhcn.PersistentDiagnosticLog.info("BybusCruise",
                    "Helm catalogue skills="+book.skills.size+" partners="+book.skills.values.count{it.partner>0||it.assists.isNotEmpty()}+
                        " links="+book.skills.values.count{it.applies!=0||it.checks!=0})
            }
        }finally{busy.set(false)}
    }
}
