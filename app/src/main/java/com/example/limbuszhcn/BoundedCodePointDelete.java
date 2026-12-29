package com.example.limbuszhcn;

import androidx.compose.ui.text.input.DeleteSurroundingTextCommand;
import androidx.compose.ui.text.input.DeleteSurroundingTextInCodePointsCommand;
import androidx.compose.ui.text.input.EditCommand;
import androidx.compose.ui.text.input.EditingBuffer;

/**
 * Compose UI 1.6.6 increments the deletion span before checking the cursor edge.
 * Resolve spans on the actual edit buffer, after the earlier commands of this
 * same IME batch. Never duplicate the field contents or retain the editor.
 */
public final class BoundedCodePointDelete implements EditCommand {
    private final int before;
    private final int after;

    public BoundedCodePointDelete(DeleteSurroundingTextInCodePointsCommand command) {
        before = command.getLengthBeforeCursor();
        after = command.getLengthAfterCursor();
    }

    @Override public void applyTo(EditingBuffer buffer) {
        // The version-pinned EditingBuffer accessors are module-mangled on JVM.
        int left = buffer.getSelectionStart$ui_text_release();
        int right = buffer.getSelectionEnd$ui_text_release();
        int limit = buffer.getLength$ui_text_release();
        if (before < 0 || after < 0 || left < 0 || left > right || right > limit) return;
        int start = left;
        int end = right;
        for (int n = 0; n < before && start > 0; n++) {
            char c = buffer.get$ui_text_release(--start);
            if (Character.isLowSurrogate(c)) {
                if (start == 0 || !Character.isHighSurrogate(buffer.get$ui_text_release(--start))) return;
            } else if (Character.isHighSurrogate(c)) return;
        }
        for (int n = 0; n < after && end < limit; n++) {
            char c = buffer.get$ui_text_release(end++);
            if (Character.isHighSurrogate(c)) {
                if (end == limit || !Character.isLowSurrogate(buffer.get$ui_text_release(end++))) return;
            } else if (Character.isLowSurrogate(c)) return;
        }
        if (start != left || end != right)
            new DeleteSurroundingTextCommand(left - start, end - right).applyTo(buffer);
    }

    @Override public String toString() { return "BoundedCodePointDelete"; }
}
