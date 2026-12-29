package com.example.limbuszhcn

import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ImeBoundaryDeviceTest {
    @get:Rule val ui=createComposeRule()

    @Test fun emptyBackspaceAndSameBatchUnicodeEditsReachTheRealComposeConnection() {
        var value by mutableStateOf("")
        lateinit var host:View
        ui.setContent {
            LimbusZhCNTheme {
                host=LocalView.current
                OutlinedTextField(value,{value=it},Modifier.testTag("editor"),singleLine=true)
            }
        }
        ui.onNodeWithTag("editor").performClick().assertIsFocused()
        ui.runOnIdle {
            val connection=checkNotNull(host.onCreateInputConnection(EditorInfo()))
            // Empty buffer and caret at zero, as seen on the affected IME.
            repeat(8){assertTrue(connection.deleteSurroundingTextInCodePoints(1,0))}
            assertEquals("",value)
            connection.beginBatchEdit()
            connection.commitText("森🌿",1)
            connection.deleteSurroundingTextInCodePoints(1,0)
            connection.endBatchEdit()
            assertEquals("森",value)
            connection.beginBatchEdit()
            connection.commitText("林🌿",1)
            connection.setSelection(1,2)
            connection.deleteSurroundingTextInCodePoints(3,1)
            connection.endBatchEdit()
            assertEquals("林",value)
            connection.setSelection(0,0)
            connection.deleteSurroundingTextInCodePoints(1,2)
            assertEquals("",value)
            connection.beginBatchEdit()
            connection.setComposingText("测试",1)
            connection.finishComposingText()
            connection.deleteSurroundingTextInCodePoints(10,10)
            connection.endBatchEdit()
            assertEquals("",value)
        }
    }
}
