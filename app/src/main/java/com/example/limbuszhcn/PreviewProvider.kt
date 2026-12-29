package com.example.limbuszhcn

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.ResultReceiver
import com.lody.virtual.client.automation.LimbusEmbedded

/** Private hand-off to the real host. Do not launch a BYBUS activity through the virtual package. */
class PreviewProvider : ContentProvider() {
    override fun onCreate() = true
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (Binder.getCallingUid() != Process.myUid() || (method != "attach" && method != "system") || extras==null) return null
        val app=context?.applicationContext ?: return null
        @Suppress("DEPRECATION")
        val endpoint=extras.getParcelable<ResultReceiver>(LimbusEmbedded.EXTRA) ?: return null
        val w=extras.getInt("width")
        val h=extras.getInt("height")
        if (w !in 1..1280 || h !in 1..1280) return null
        @Suppress("DEPRECATION")
        val still=if(method=="attach" && extras.getBoolean(HomeDisplay.SPLIT))
            extras.getParcelable<android.graphics.Bitmap>(LimbusEmbedded.STILL) else null
        val pid=Binder.getCallingPid()
        Handler(Looper.getMainLooper()).post {
            try {
                val data=Bundle().apply {
                    putParcelable(LimbusEmbedded.EXTRA,endpoint)
                    putInt("width",w)
                    putInt("height",h)
                    putBoolean(HomeDisplay.SPLIT,extras.getBoolean(HomeDisplay.SPLIT))
                }
                when {
                    method=="system" -> SystemGameActivity.open(app,data)
                    data.getBoolean(HomeDisplay.SPLIT) -> SplitArrival.start(app,data,still)
                    else -> app.startActivity(HomeDisplay.intent(app.packageName,data))
                }
                android.util.Log.i("BybusPreview","host launch pid=$pid size=$w x $h")
            } catch (e:RuntimeException) {
                android.util.Log.w("BybusPreview","host launch failed "+e.javaClass.simpleName)
                endpoint.send(LimbusEmbedded.FINISH,Bundle())
            }
        }
        return Bundle().apply { putBoolean("accepted",true) }
    }
    override fun getType(uri: Uri): String? = null
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
