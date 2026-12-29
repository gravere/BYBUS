package com.example.limbuszhcn

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.platform.LocalTextInputService
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.input.*

/** Keep Compose's own IME, focus, autofill and selection sessions. Only adapt
 * the code-point deletion command affected in the pinned text library. */
private class EditorBridge(private val system:TextInputService):PlatformTextInputService {
    private var session:TextInputSession?=null

    override fun startInput(value:TextFieldValue,imeOptions:ImeOptions,
        onEditCommand:(List<EditCommand>)->Unit,onImeActionPerformed:(ImeAction)->Unit) {
        session=system.startInput(value,imeOptions,{commands->
            onEditCommand(if(commands.none{it is DeleteSurroundingTextInCodePointsCommand})commands else
                commands.map{if(it is DeleteSurroundingTextInCodePointsCommand)BoundedCodePointDelete(it) else it})
        },onImeActionPerformed)
    }
    override fun stopInput() { session?.dispose();session=null }
    override fun showSoftwareKeyboard() { session?.showSoftwareKeyboard() }
    override fun hideSoftwareKeyboard() { session?.hideSoftwareKeyboard() }
    override fun updateState(oldValue:TextFieldValue?,newValue:TextFieldValue) { session?.updateState(oldValue,newValue) }
    override fun notifyFocusedRect(rect:Rect) { session?.notifyFocusedRect(rect) }
    override fun updateTextLayoutResult(textFieldValue:TextFieldValue,offsetMapping:OffsetMapping,
        textLayoutResult:TextLayoutResult,textFieldToRootTransform:(Matrix)->Unit,innerTextFieldBounds:Rect,decorationBoxBounds:Rect) {
        session?.updateTextLayoutResult(textFieldValue,offsetMapping,textLayoutResult,textFieldToRootTransform,
            innerTextFieldBounds,decorationBoxBounds)
    }
}

@Composable internal fun SafeTextInput(content:@Composable ()->Unit) {
    val platform=LocalTextInputService.current
    if(platform==null) {content();return}
    val adapted=remember(platform){TextInputService(EditorBridge(platform))}
    CompositionLocalProvider(LocalTextInputService provides adapted,content=content)
}
