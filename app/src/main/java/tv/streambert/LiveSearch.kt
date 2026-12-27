package tv.streambert

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.tv.material3.*
import coil.compose.AsyncImage
import kotlinx.coroutines.*

import android.content.Intent
import android.speech.RecognizerIntent
import android.view.KeyEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.input.key.*

internal fun searchKey(text: String, key: KeyEvent): String? {
    if (key.action != KeyEvent.ACTION_DOWN || key.isCtrlPressed || key.isAltPressed || key.isMetaPressed) return null
    if (key.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || key.keyCode == KeyEvent.KEYCODE_ENTER ||
        key.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) return null
    if (key.keyCode == KeyEvent.KEYCODE_DEL) return text.dropLast(1)
    val symbol = key.unicodeChar
    if (symbol !in 32..65535 || symbol.toChar().isISOControl()) return null
    return (text + symbol.toChar()).take(128)
}

@Composable
internal fun SearchPad(nav: CatalogNav, queries: List<String>, clear: () -> Unit,
                       focus: FocusRequester, category: FocusRequester, genre: () -> Unit) {
    var system by remember { mutableStateOf(false) }
    var voiceError by remember { mutableStateOf(false) }
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { nav.type(it) }
    }
    Column(Modifier.width(262.dp).fillMaxHeight().tvPanel().verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(Modifier.focusProperties { up = category },horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            Chip("Keyboard",Modifier.weight(1.33f),size=13) { system = true }
            Chip("Voice",Modifier.weight(.95f),size=13) {
                try {
                    voiceError = false
                    speech.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
                } catch (_: android.content.ActivityNotFoundException) { voiceError = true }
                catch (_: SecurityException) { voiceError = true }
            }
            Chip("Genre",Modifier.weight(.99f),size=13,click=genre)
        }
        if (voiceError) Copy("Voice search unavailable on this TV.",12,Muted,2)
        "ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890".chunked(6).forEach { line ->
            Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                line.forEach { ch ->
                    Chip(ch.toString(),Modifier.weight(1f)
                        .then(if (ch == nav.searchKeyFocus) Modifier.focusRequester(focus) else Modifier)
                        .onFocusChanged { if (it.isFocused) nav.searchKeyFocus = ch },
                        size=15) { nav.type(nav.query + ch) }
                }
            }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            Chip("Space",Modifier.weight(1.2f)) { nav.type(nav.query + " ") }
            Chip("⌫",Modifier.weight(1f)) { nav.type(nav.query.dropLast(1)) }
            Chip("Clear",Modifier.weight(1f)) { nav.type("") }
        }
        if (queries.isNotEmpty()) {
            Spacer(Modifier.height(3.dp))
            Kicker("Recent searches")
            queries.forEach { term -> Chip(term,Modifier.fillMaxWidth()) { nav.type(term) } }
            Chip("Clear searches",Modifier.fillMaxWidth(),click=clear)
        }
    }
    if (system) InputDialog(false,{ system = false },initial = nav.query,liveSearch = nav::type) {
        nav.type(it)
        system = false
    }
}
