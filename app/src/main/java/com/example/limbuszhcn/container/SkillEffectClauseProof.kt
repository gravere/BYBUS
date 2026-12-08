package com.example.limbuszhcn.container

/** Proves complete, counted self-effects against the same description leaf. */
internal object SkillEffectClauseProof {
    private const val LIMIT=1024
    private const val CALENDAR_CORROSION="@skill:2100221/"
    private val calendarLeaf=Regex("@skill:2100221/level:(?:1|3|4)/coin:0/text:0")
    private val clause=Regex("""^\[(WhenUse|EnemyKill|EnemyKillFail)] 下回合使自身获得([1-9][0-9]?)层(强壮|忍耐|伤害强化)(?: 与([1-9][0-9]?)层(伤害强化))? *$""")
    private val bleed=Regex("""^\[EnemyKillFail] 下回合使自身增加10级流血 强度$""")
    private val selfBarrier=Regex("""^\[EnemyKill] 使自身获得([1-9][0-9]?)层充能力场 +$""")
    private val sharedBarrier=Regex("""^\[EnemyKill] 若使用本技能时消耗了([1-9][0-9]?)层充能 ，则使自身与除自身以外随机([1-9][0-9]?)名友方单位获得([1-9][0-9]?)层充能力场 +$""")
    private const val BARRIER="[ChargeForceField]"
    private data class Effect(val id:String,val en:String,val jp:String,val kr:String)
    private val effects=mapOf(
        "强壮" to Effect("Enhancement","Attack Power Up","攻撃威力増加","공격 위력 증가"),
        "忍耐" to Effect("Endurance","Defense Power Up","守備威力増加","수비 위력 증가"),
        "伤害强化" to Effect("AttackDmgUp","Damage Up","ダメージ量増加","피해량 증가")
    )
    private fun alternatives(e:Effect,plain:String)=listOf(plain,"[${e.id}]")
    private fun matches(trigger:String,n:String,e:Effect,second:Effect?,actual:String):Boolean {
        if(!actual.startsWith("[$trigger] "))return false
        val line=actual.removePrefix("[$trigger] ").trimEnd()
        val ent=alternatives(e,e.en)
        val jpt=alternatives(e,e.jp)
        val krt=alternatives(e,e.kr)
        if(second==null) {
            return ent.any{line=="Gain $n $it next turn"} ||
                jpt.any{line=="次のターンに$it ${n}を得る"||line=="次のターンに$it${n}を得る"} ||
                krt.any{line=="다음 턴에 $it $n 얻음"}
        }
        // The official EN/JP/KR sheets can express a single shared quantity.
        return ent.any{a->alternatives(second,second.en).any{b->line=="Gain $n $a and $b next turn"||line=="Gain $n $a and $n $b next turn"}} ||
            jpt.any{a->alternatives(second,second.jp).any{b->line=="次のターンに$a、$b ${n}を得る"}} ||
            krt.any{a->alternatives(second,second.kr).any{b->line=="다음 턴에 $a, $b $n 얻음"}}
    }
    private fun restoreBarrier(line:String, source:String?):String? {
        val original=source?.let(SkillRichKeywordEvidence::normalize)?.trimEnd()
        selfBarrier.matchEntire(line)?.let { match ->
            val (amount)=match.destructured
            if(original!=null&&original !in setOf(
                    "[EnemyKill] Gain $amount $BARRIER",
                    "[EnemyKill] 充電力場 ${amount}を得る",
                    "[EnemyKill] 충전 역장 $amount 얻음")) return null
            return line.replace("充能力场",BARRIER)
        }
        val match=sharedBarrier.matchEntire(line)?:return null
        val (spent, recipients, amount)=match.destructured
        if(original!=null&&original !in setOf(
                "[EnemyKill] If the skill consumed $spent Charge Count upon use, apply $amount $BARRIER to self and $recipients other ally",
                "[EnemyKill] スキル使用時に充電 回数を${spent}消耗したなら、自分と自分を除くランダムな味方${recipients}名へ${BARRIER}を${amount}付与",
                "[EnemyKill] 스킬 사용시 충전 횟수를 ${spent} 소모했다면, 자신과 자신을 제외한 무작위 아군 ${recipients}명에게 $BARRIER $amount 부여")) return null
        return line.replace("充能力场",BARRIER).replace("层充能 ","层[Charge] ")
    }
    fun prove(scope:String, source:String?, target:String):String? {
        if(target.toByteArray(Charsets.UTF_8).size !in 1..LIMIT || source==target ||
            source!=null && source.toByteArray(Charsets.UTF_8).size !in 1..LIMIT) return null
        val original=source?.split("\n")
        val lines=target.split("\n")
        if(original!=null&&lines.size!=original.size)return null
        var changed=false
        val out=lines.mapIndexed {i,raw->
            val line=raw.removeSuffix("\r")
            val eol=if(raw.endsWith('\r'))"\r" else ""
            val src=original?.get(i)?.removeSuffix("\r")
            val m=clause.matchEntire(line)
            if(m!=null) {
                val (trigger,n,name,n2,name2)=m.destructured
                if(n2.isNotEmpty()&&(n2!=n||name!="强壮"))return null
                val first=effects.getValue(name)
                val second=effects[name2]
                if(src!=null&&!matches(trigger,n,first,second,src))return null
                var rich=line.replace(name,"[${first.id}]")
                if(second!=null)rich=rich.replace(name2,"[${second.id}]")
                changed=true
                rich+eol
            } else if(scope.startsWith(CALENDAR_CORROSION)&&calendarLeaf.matches(scope)&&bleed.matches(line)) {
                // The EN b506 leaf explicitly names Laceration. Only these exact
                // same-effect JP/KR corrosion leaves may use the unmarked alias.
                if(src!=null&&src !in setOf("[EnemyKillFail] Gain 10 [Laceration] next turn",
                    "[EnemyKillFail] 次のターンに出血 10を得る","[EnemyKillFail] 다음 턴에 출혈 10 얻음"))return null
                changed=true
                line.replace("流血","[Laceration]")+eol
            } else {
                val barrierLeaf = selfBarrier.matches(line) || sharedBarrier.matches(line)
                if(!barrierLeaf) raw else {
                    val rich=restoreBarrier(line,src)?:return null
                    changed=true
                    rich+eol
                }
            }
        }
        return if(changed)out.joinToString("\n").takeIf{it.toByteArray(Charsets.UTF_8).size<=LIMIT}else null
    }
}
