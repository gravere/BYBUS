package com.example.limbuszhcn

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import android.view.ViewTreeObserver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle

/** One 1.5 welcome per installation, independent of the old one-bit 1.4 welcome.
 * A patch update, a change of game account or a rotation must not reset it. */
internal class FirstVisits(context:Context) {
    private val prefs=context.applicationContext.getSharedPreferences(FILE,Context.MODE_PRIVATE)
    private var owner:Any? by mutableStateOf(null)
    fun seen(key:String)=prefs.getBoolean(key,false)
    fun mark(key:String) {
        if(!seen(key))prefs.edit().putBoolean(key,true).apply()
    }
    fun available(token:Any)=owner==null || owner===token
    fun take(token:Any,key:String):Boolean {
        if(!available(token)||seen(key))return false
        owner=token
        return true
    }
    fun release(token:Any) { if(owner===token)owner=null }
    companion object {
        const val FILE="first_visits_1_5"
        const val HOME="home"
    }
}

internal val LocalFirstVisits=staticCompositionLocalOf<FirstVisits?>{null}
internal val LocalVisitScope=compositionLocalOf{"page"}
internal val LocalVisitVisible=compositionLocalOf{true}

@Composable internal fun FirstVisitHost(enabled:Boolean,content:@Composable ()->Unit) {
    if(!enabled){content();return}
    val context=LocalContext.current
    val book=remember(context){FirstVisits(context)}
    CompositionLocalProvider(LocalFirstVisits provides book,content=content)
}

/**
 * Ownership is decided by the settled route, never by a pager neighbour's
 * layout callback. A premeasured page may receive no new placement at all
 * when it becomes visible. Wait for the hosting window to actually take focus.
 */
@Composable internal fun firstVisitAnchor(
    page:String, eligible:Boolean, shown:Boolean, open:()->Unit
):Modifier {
    val visits=LocalFirstVisits.current?:return Modifier
    if(LocalGuideReview.current!=null || !eligible || !LocalVisitVisible.current)return Modifier
    // A nested editor or dialog can replace the active page without disposing
    // its toolbar. Give the host back when the tour closes, not on page exit.
    if(!shown && visits.seen(page))return Modifier
    val token=remember(page){Any()}
    DisposableEffect(token,visits){onDispose{visits.release(token)}}
    if(shown) {
        SideEffect {visits.mark(page)}
        return Modifier
    }
    val view=LocalView.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val resumed by rememberLifecycleAtLeast(lifecycle,Lifecycle.State.RESUMED)
    val callback by rememberUpdatedState(open)
    if(!resumed || !visits.available(token))return Modifier
    DisposableEffect(page,view,token,visits,lifecycle) {
        var pending=true
        val tree=view.viewTreeObserver
        val deliver=Runnable {
            if(pending && view.isAttachedToWindow && view.isShown && view.hasWindowFocus() &&
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && visits.take(token,page)) {
                pending=false
                callback()
            }
        }
        val focus=ViewTreeObserver.OnWindowFocusChangeListener { active->
            if(active && pending)view.postOnAnimation(deliver)
        }
        tree.addOnWindowFocusChangeListener(focus)
        view.postOnAnimation(deliver)
        onDispose {
            pending=false
            view.removeCallbacks(deliver)
            if(tree.isAlive)tree.removeOnWindowFocusChangeListener(focus)
        }
    }
    return Modifier
}
