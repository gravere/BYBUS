package com.example.limbuszhcn.update

import com.example.limbuszhcn.container.ContainerStatus
import com.lody.virtual.helper.compat.PrivateGameSource

/** Preserve the previous version floor even when Android no longer exposes its desktop package. */
internal data class IndependentTarget(val source:String?, val installed:Long?, val creating:Boolean) {
    val current:Long get() = if(creating) 0L else requireNotNull(installed)
    fun accepts(offer:GameOffer) = offer.arm64 && offer.code>current && offer.code>=(installed?:0L) &&
        (!creating || !offer.incremental)

    companion object {
        fun resolve(status:ContainerStatus?,desktop:Long?):IndependentTarget? {
            if(status==null || !status.available)return null
            val source=status.importSource
            val code=status.importedVersionCode
            if(source==PrivateGameSource.SOURCE)
                return if(code!=null && code>0) IndependentTarget(source,code,!status.gameImported) else null
            if(desktop!=null || source!=null && source!="installed")return null
            return IndependentTarget(source,code,true)
        }
    }
}
