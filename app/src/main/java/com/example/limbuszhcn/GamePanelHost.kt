package com.example.limbuszhcn

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.example.limbuszhcn.ui.theme.LauncherColors as C

/** Only the control pane participates in this navigation. The TextureView
 * and its input transform stay attached when a nested editor opens. */
internal class GamePanelStack {
    var front by mutableStateOf(true)
    class Page(val body:@Composable ()->Unit)
    val pages=mutableStateListOf<Page>()
}
internal val LocalGamePanel=staticCompositionLocalOf<GamePanelStack?> { null }

@Composable internal fun GamePanelHost(modifier:Modifier,stack:GamePanelStack,content:@Composable ()->Unit) {
    CompositionLocalProvider(LocalGamePanel provides stack) {
        Box(modifier.clipToBounds().consumeWindowInsets(WindowInsets.safeDrawing)) {
            val front=stack.pages.lastOrNull()
            Box(Modifier.fillMaxSize().then(if(front==null)Modifier else Modifier.clearAndSetSemantics{})) {
                CompositionLocalProvider(LocalVisitVisible provides (LocalVisitVisible.current && front==null)){
                    content()
                }
            }
            // Keep covered pages in composition so a nested choice preserves
            // the editor, scroll position, unsaved fields and result callbacks.
            for(page in stack.pages)key(page) {
                Surface(
                    modifier=Modifier.fillMaxSize().then(if(front===page)Modifier else Modifier.clearAndSetSemantics{}),
                    color=C.Background,contentColor=C.Ink
                ) { CompositionLocalProvider(LocalVisitVisible provides (LocalVisitVisible.current && front===page)){page.body()} }
            }
        }
    }
}

@Composable internal fun GamePanelStack.Push(
    back:(()->Unit)?,content:@Composable ()->Unit
) {
    val locals=currentCompositionLocalContext
    val current by rememberUpdatedState<@Composable ()->Unit> {
        val isTop=LocalVisitVisible.current
        CompositionLocalProvider(locals) {
            CompositionLocalProvider(LocalVisitVisible provides isTop) {
                BackHandler(enabled=front && isTop) { back?.invoke() }
                content()
            }
        }
    }
    DisposableEffect(this) {
        val page=GamePanelStack.Page { current() }
        pages.add(page)
        onDispose { pages.remove(page) }
    }
}
