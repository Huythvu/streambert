package tv.streambert

import android.content.ClipboardManager
import android.view.KeyEvent
import android.widget.EditText
import android.widget.Toast

// Read only after an explicit paste request. Never submit the result automatically.
internal fun EditText.pasteText(replaceAll: Boolean = false) {
    val value = try {
        context.getSystemService(ClipboardManager::class.java)?.primaryClip
            ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
    } catch (_: SecurityException) {
        null
    }
    if (value.isNullOrBlank()) {
        Toast.makeText(context, "No text available on the TV clipboard.", Toast.LENGTH_SHORT).show()
        return
    }
    val start = if (replaceAll) 0 else minOf(selectionStart, selectionEnd).takeIf { it >= 0 } ?: length()
    val end = if (replaceAll) length() else maxOf(selectionStart, selectionEnd).coerceAtLeast(start)
    val insert = if (replaceAll) value.trim() else value
    text.replace(start, end, insert)
    setSelection((start + insert.length).coerceAtMost(length()))
    error = null
    requestFocus()
}

internal fun EditText.enablePasteKeys(replaceAll: Boolean = false) {
    setOnKeyListener { _, code, event ->
        val paste = code == KeyEvent.KEYCODE_PASTE ||
            (code == KeyEvent.KEYCODE_V && event.isCtrlPressed && !event.isAltPressed) ||
            (code == KeyEvent.KEYCODE_INSERT && event.isShiftPressed)
        if (paste && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) pasteText(replaceAll)
        paste
    }
}
