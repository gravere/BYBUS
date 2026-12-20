package com.example.limbuszhcn.mods

/** Stage/import success and renderer acceptance are different evidence. */
internal object ModEffectsReceipt {
    fun valid(wire:String):Boolean {
        if(wire.length !in 11..96 || !wire.matches(Regex("""[0-9]{1,8}(,[0-9]{1,8}){5}((,[0-9]{1,8}){4})?""")))return false
        val n=wire.split(',').map{it.toInt()}
        return n.size==6 || (n[7]<=n[6] && n[8]<=n[6])
    }
    fun currentPayload(wire:String,token:String):String? {
        if(wire.length>200)return null
        if('|' !in wire)return wire.takeIf { valid(it) && it.count { c->c==',' }==5 }
        if(wire.substringBefore('|')!=token)return null
        return wire.substringAfter('|').takeIf(::valid)
    }
    fun exactStatus(wire:String):String? {
        if(!valid(wire))return null
        val n=wire.split(',').map{it.toInt()}
        if(n.size!=10)return null
        val expected=n[6];val observed=n[7];val rejected=n[8];val restore=n[9]
        if(restore>0)return "粒子还原尚未完成：$restore 项正在重试，不能确认已关闭"
        if(expected==0)return null
        if(rejected>0)return "粒子适配不完整：$rejected 个节点被拒绝，已回读 $observed/$expected，不代表整包生效"
        if(observed<expected)return "粒子参数已回读 $observed/$expected，等待其余场景，不代表整包生效"
        return "粒子参数已回读 $observed/$expected，画面效果仍需场景核对"
    }
}
