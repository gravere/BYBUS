package com.example.limbuszhcn.container

import android.content.ClipData
import com.lody.virtual.helper.compat.ClipboardMethodCompat
import org.junit.Assert.*
import org.junit.Test

class GameClipboardTest {
    private val game="com.ProjectMoon.LimbusCompany"
    private val host="io.github.gravere.bybus"
    private interface Service {
        fun setPrimaryClip(data:ClipData,pkg:String)
        fun setPrimaryClip(data:ClipData,pkg:String,user:Int)
        fun setPrimaryClip(data:ClipData,pkg:String,tag:String?,user:Int)
        fun setPrimaryClip(data:ClipData,pkg:String,tag:String?,user:Int,device:Int)
        fun setPrimaryClip(data:ClipData,pkg:String,tag:String?,user:Int,device:Int,flag:Boolean)
        fun setPrimaryClip(data:ClipData,pkg:String,tag:String?,user:Int,device:Int,unknown:Int)
        fun setPrimaryClip(data:ClipData,unknown:Int,pkg:String)
        fun setPrimaryClip(data:ClipData,pkg:String,unknown:String)
        fun setPrimaryClipAsPackage(data:ClipData,pkg:String,source:String)
        fun clearPrimaryClip(pkg:String)
        fun getPrimaryClip(pkg:String):ClipData
    }

    @Test fun acceptsOnlyKnownWriteSignaturesAndPlayerOrHostCaller() {
        val methods=Service::class.java.declaredMethods
        assertEquals(11,methods.size)
        var accepted=0
        for(method in methods) {
            val args=arrayOfNulls<Any>(method.parameterCount)
            if(args.size>=2)args[1]=game
            fun allowed(guest:String=game)=ClipboardMethodCompat.acceptsGameCopy(method,args,guest,host)
            val valid=method.name=="setPrimaryClip"&&method.parameterTypes[1]==String::class.java&&
                (args.size!=3||method.parameterTypes[2]==Int::class.javaPrimitiveType)&&
                (args.size!=6||method.parameterTypes[5]==Boolean::class.javaPrimitiveType)
            assertEquals(method.toString(),valid,allowed())
            if(valid)accepted++
            if(args.size>=2)args[1]=host
            assertEquals(valid,allowed())
            assertFalse(allowed("other.guest"))
            if(args.size>=2)args[1]="other.app"
            assertFalse(allowed())
            assertFalse(ClipboardMethodCompat.acceptsGameCopy(method,emptyArray(),game,host))
        }
        assertEquals(5,accepted)
    }
}
