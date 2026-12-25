package tv.streambert

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.tv.material3.*

import android.graphics.Bitmap
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.activity.compose.BackHandler
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.*

fun qrImage(matrix: com.google.zxing.common.BitMatrix): ImageBitmap {
    val pixels = IntArray(420 * 420) { if (matrix[it % 420, it / 420]) -16777216 else -1 }
    return Bitmap.createBitmap(pixels, 420, 420, Bitmap.Config.ARGB_8888).asImageBitmap()
}

@Composable
fun InputDialog(secret: Boolean, dismiss: () -> Unit, busy: Boolean = false,
                message: String = "", profile: Boolean = false, initial: String = "",
                liveSearch: ((String) -> Unit)? = null, submit: (String) -> Unit) {
    val context = LocalContext.current
    val input = remember {
        EditText(context).apply {
            enablePasteKeys(replaceAll = secret)
            isSingleLine = true
            isSaveEnabled = false
            inputType = InputType.TYPE_CLASS_TEXT or if (secret) InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_TEXT_VARIATION_NORMAL
            importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_ACTION_DONE
            setTextColor(android.graphics.Color.WHITE)
            setHintTextColor(android.graphics.Color.LTGRAY)
            hint = if (secret) "API Read Access Token" else if (profile) "Profile name" else "Movie or show"
            if (liveSearch != null) {
                setText(initial)
                setSelection(length())
                addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun afterTextChanged(s: android.text.Editable?) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        liveSearch(s?.toString().orEmpty())
                    }
                })
            }
        }
    }
    fun accept() {
        if (busy) return
        val text = input.text.toString().trim()
        if (text.isEmpty()) { input.error = "Enter a value"; return }
        if (secret) try { cleanToken(text) } catch (e: DiscoveryError) { input.error = e.reason; return }
        submit(text)
    }
    Dialog(onDismissRequest = { if (!busy) dismiss() }, properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)) {
        Column(Modifier.background(Color(0xff17191f), RoundedCornerShape(16.dp)).padding(24.dp)
            .verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Label(if (secret) "Connect TMDB" else if (profile) "Profile name" else "Search movies and TV shows", 22)
            AndroidView(factory = {
                input.apply {
                    post {
                        requestFocus()
                        context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                            .showSoftInput(this, 0)
                    }
                }
            }, update = {
                it.isEnabled = !busy
                it.setOnEditorActionListener { _, action, _ ->
                    if (action == EditorInfo.IME_ACTION_DONE) { accept(); true } else false
                }
            }, modifier = Modifier.fillMaxWidth())
            if (message.isNotBlank()) Text(message, color = Color(0xffff9a99), fontSize = 14.sp)
            if (busy) Label("Checking token…", 16) else
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(message) { if (message.isNotBlank()) focus.requestFocus() }
                Action(if (secret) "Connect" else if (profile) "Save" else "Search", Icons.Default.Check, Modifier.focusRequester(focus)) { accept() }
                Action("Cancel", Icons.Default.Close, click = dismiss)
            }
        }
    }
}

@Composable
fun DiscoveryRoot(preview: @Composable () -> Unit) {
    val context = LocalContext.current
    val vault = remember { TokenStore(context) }
    val scope = rememberCoroutineScope()
    var client by remember { mutableStateOf<Tmdb?>(null) }
    var initial by remember { mutableStateOf<List<Film>?>(null) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var setup by remember { mutableStateOf(true) }
    var demo by remember { mutableStateOf(false) }
    var entering by remember { mutableStateOf(false) }
    var pairing by remember { mutableStateOf(false) }
    fun connect(raw: String) {
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            try {
                val token = cleanToken(raw)
                val next = Tmdb(token)
                val films = withContext(Dispatchers.IO) {
                    val result = next.movies(Shelf.WEEK)
                    vault.save(token)
                    result
                }
                initial = films
                client = next
                entering = false
                pairing = false
                setup = false
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                error = friendlyError(e)
            } finally { busy = false }
        }
    }
    val updates = remember { UpdateClient(context) }
    var showUpdates by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try {
            val value = withContext(Dispatchers.IO) { vault.load() }
            if (value != null) { client = Tmdb(value); setup = false }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            error = "Saved token unavailable. Please reconnect TMDB."
        } finally { busy = false }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            pairing -> PhonePairing(busy, error, client != null, ::connect) {
                pairing = false
                error = ""
            }
            demo -> {
                BackHandler { demo = false }
                preview()
            }
            !setup && client != null -> LiveCatalog(client!!, initial) {
                initial = null
                setup = true
            }
            else -> {
                val focus = remember { FocusRequester() }
                var showSettingsQr by remember { mutableStateOf(false) }
                LaunchedEffect(busy, entering) { if (!busy && !entering) focus.requestFocus() }
                BackHandler(enabled = busy || client != null) { if (!busy) { error = ""; setup = false } }
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xff151923), Color.Black))),
                    contentAlignment = Alignment.Center) {
                    Row(Modifier.fillMaxWidth(.90f).verticalScroll(rememberScrollState()).padding(vertical = 24.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(15.dp)) {
                            Label("Streambert", 20)
                            Label(if (client == null) "Connect TMDB" else "TMDB connected", 32)
                            Label("Select Pair with phone to show a temporary QR code. Use the same home Wi-Fi on both devices.", 16, false)
                            if (!entering && error.isNotEmpty()) Text(error, color = Color(0xffff9a99), fontSize = 15.sp)
                            if (busy) Label("Connecting…", 16) else {
                                Action("Pair with phone", Icons.Default.Phone, Modifier.focusRequester(focus)) {
                                    error = ""
                                    pairing = true
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Action(if (client == null) "Enter token" else "Replace token", Icons.Default.Edit) { error = ""; entering = true }
                                    Action(if (client == null) "Offline preview" else "Back to movies", Icons.Default.Home) {
                                        error = ""
                                        if (client == null) demo = true else setup = false
                                    }
                                }
                                Action("Updates  ·  " + updates.version, Icons.Default.Refresh) { showUpdates = true }
                                if (client != null) Action("Forget token", Icons.Default.Delete) {
                                    busy = true
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) { vault.forget() }
                                            client = null
                                            initial = null
                                            error = ""
                                        } catch (e: Exception) {
                                            if (e is CancellationException) throw e
                                            error = "Could not remove the saved token."
                                        } finally { busy = false }
                                    }
                                }
                            }
                            Label(CREDIT, 12, false)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (showSettingsQr) {
                                val qr = remember { qrImage(settingsMatrix()) }
                                Image(qr, "Open TMDB API settings", Modifier.size(202.dp), filterQuality = FilterQuality.None)
                                Label("Opens TMDB settings only", 14)
                                Spacer(Modifier.height(12.dp))
                            }
                            Action(if (showSettingsQr) "Hide TMDB QR" else "Get a TMDB token", Icons.Default.Info) {
                                showSettingsQr = !showSettingsQr
                            }
                        }
                    }
                }
                if (entering) InputDialog(true, { entering = false; error = "" }, busy, error, submit = ::connect)
            }
        }
        UpdatePanel(updates, showUpdates, !busy && !entering && !demo && !pairing) { showUpdates = false }
    }
}
