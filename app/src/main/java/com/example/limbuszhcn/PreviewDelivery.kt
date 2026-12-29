package com.example.limbuszhcn

/** One output renewal per stall. Reattach the existing texture, never
 * create a second game or repeat a tap when the producer stops mid-scene. */
internal object PreviewDelivery {
    enum class Action { NONE, RENEW, TIMEOUT }

    fun action(now:Long, started:Long, lastFrame:Long, visible:Boolean, retried:Boolean, timedOut:Boolean):Action {
        if(!visible || timedOut || started<=0 || started>now || lastFrame>now)return Action.NONE
        if(lastFrame>0)return when {
            now-lastFrame<=6500 -> Action.NONE
            retried -> Action.TIMEOUT
            else -> Action.RENEW
        }
        val age=now-started
        return when {
            age>12000 -> Action.TIMEOUT
            !retried && age>=1600 -> Action.RENEW
            else -> Action.NONE
        }
    }
}
