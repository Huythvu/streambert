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

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.ui.input.key.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay

@Composable
fun SourcePicker(selected: MovieProvider?, choose: (MovieProvider?) -> Unit,
                 direct: () -> Unit, cancel: () -> Unit) {
    val focus = remember { FocusRequester() }
    BackHandler(onBack = cancel)
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxSize().background(Color(0xff101218)).verticalScroll(rememberScrollState())
        .padding(32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Label("Movie source", 26)
        Label("Auto tries each web player in order. A manual selection stays selected for other movies.", 15, false)
        (listOf(null) + MovieProvider.entries).forEach { source ->
            val current = selected == source
            Action(source?.label ?: "Auto", if (current) Icons.Default.Check else Icons.Default.PlayArrow,
                if (current) Modifier.focusRequester(focus) else Modifier) { choose(source) }
        }
        Action("Open direct link in Media3", Icons.Default.Add, click = direct)
        Action("Cancel", Icons.Default.Close, click = cancel)
    }
}

@Composable
fun ProviderPlayer(movie: Film, preferred: MovieProvider?, onSwitch: () -> Unit, onExit: () -> Unit) {
    val order = MovieProvider.order(preferred)
    var attempt by remember { mutableIntStateOf(0) }
    var failure by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    val provider = order[attempt]
    BackHandler(onBack = onExit)
    if (failure != null) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        Column(Modifier.fillMaxSize().padding(40.dp), verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically)) {
            Label(if (preferred == null) "No player started" else provider.label + " unavailable", 24)
            Label(provider.label + "  •  " + failure, 16, false)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Action("Choose source", Icons.Default.Settings, Modifier.focusRequester(focus), click = onSwitch)
                Action("Retry", Icons.Default.Refresh) { attempt = 0; retry++; failure = null }
                Action("Back", Icons.Default.Close, click = onExit)
            }
        }
    } else key(attempt, retry) {
        val current = attempt
        val run = retry
        var started by remember { mutableStateOf(false) }
        Embed(movie.id, provider, started, { started = true }, onSwitch) { reason ->
            if (attempt == current && retry == run && failure == null) {
                if (!started && current < order.lastIndex) attempt++ else failure = reason
            }
        }
    }
}

private const val VIDEO_STATUS = """
(function(){
 const v=document.querySelector('video');
 if(!v) return 'waiting';
 if(v.error) return 'failed';
 const rect=v.getBoundingClientRect();
 const style=getComputedStyle(v);
 const width=Math.min(rect.right,innerWidth)-Math.max(rect.left,0);
 const height=Math.min(rect.bottom,innerHeight)-Math.max(rect.top,0);
 if(width<2 || height<2 || style.visibility!=='visible' || Number(style.opacity)===0) return 'waiting';
 if(v.videoWidth>0 && v.readyState>=2 && !v.paused){
   const q=v.getVideoPlaybackQuality();
   return [v.currentTime,q.totalVideoFrames-q.droppedVideoFrames];
 }
 return 'ready';
})()
"""

// Controls operate on the provider's own video element. No JS-to-Android bridge.
private fun WebView.control(command: String) {
    evaluateJavascript("(function(){const v=document.querySelector('video');if(v){$command}})()", null)
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun Embed(id: Int, provider: MovieProvider, started: Boolean, onStarted: () -> Unit,
                  switch: () -> Unit, fail: (String) -> Unit) {
    val context = LocalContext.current
    var live by remember { mutableStateOf(true) }
    var active by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Connecting") }
    var seconds by remember { mutableIntStateOf(0) }
    var feedback by remember { mutableStateOf("") }
    var feedbackKey by remember { mutableIntStateOf(0) }
    LaunchedEffect(feedbackKey) { delay(2200); feedback = "" }
    val failure by rememberUpdatedState(fail)
    val browser = remember {
        runCatching { WebView(context) }.getOrNull()
    }
    if (browser == null) {
        LaunchedEffect(Unit) { failure("Android System WebView is unavailable.") }
        return
    }
    DisposableEffect(browser) {
        onDispose {
            live = false
            browser.stopLoading()
            browser.destroy()
        }
    }
    LifecycleResumeEffect(browser) {
        active = true
        browser.onResume()
        onPauseOrDispose {
            active = false
            if (live) {
                browser.control("v.pause()")
                browser.onPause()
            }
        }
    }
    LaunchedEffect(active, started) {
        if (!active) return@LaunchedEffect
        var firstFrame: FrameSample? = null
        while (started || seconds < 25) {
            delay(if (started) 4000 else 1000)
            if (!started) seconds++
            browser.evaluateJavascript(VIDEO_STATUS) { result ->
                val sample = FrameSample.parse(result)
                if (live && active) when {
                    result == "\"failed\"" -> failure("Video unavailable or unsupported.")
                    started -> Unit
                    sample != null -> {
                        val first = firstFrame
                        if (first == null || sample.seconds < first.seconds) firstFrame = sample
                        else if (sample.advancedFrom(first)) {
                            android.util.Log.i("StreambertTV", provider.label + " playback confirmed, frames advanced by " + (sample.frames - first.frames))
                            onStarted()
                        }
                    }
                    result == "\"ready\"" -> {
                        status = "Starting video"
                        if (seconds % 3 == 1) browser.control("v.play().catch(()=>{})")
                    }
                    else -> status = "Waiting for player"
                }
            }
        }
        delay(1000)
        failure("No video detected within 25 seconds.")
    }
    Box(Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent {
        val code = it.nativeKeyEvent.keyCode
        val command = when (code) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ->
                "v.paused?v.play():v.pause()"
            KeyEvent.KEYCODE_MEDIA_PLAY -> "v.play()"
            KeyEvent.KEYCODE_MEDIA_PAUSE -> "v.pause()"
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> "v.currentTime=Math.max(0,v.currentTime-10)"
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "v.currentTime+=10"
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_MENU -> ""
            else -> return@onPreviewKeyEvent false
        }
        if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0) {
            if (command.isEmpty()) switch() else {
                browser.evaluateJavascript("""
                    (function(){
                        const v=document.querySelector('video');
                        if(!v) return null;
                        $command;
                        return [v.paused,Math.floor(v.currentTime),Math.floor(v.duration)];
                    })()
                """.trimIndent()) { result ->
                    if (live && result?.startsWith("[") == true) {
                        val values = org.json.JSONArray(result)
                        val action = if (values.optBoolean(0)) "Paused" else "Playing"
                        val duration = values.optInt(2)
                        feedback = action + "   " + clock(values.optInt(1)) +
                            if (duration > 0) " / " + clock(duration) else ""
                        feedbackKey++
                    }
                }
            }
        }
        true
    }) {
        AndroidView(modifier = Modifier.fillMaxSize(), factory = {
            browser.apply {
                // WRAP_CONTENT lets WebView resolve viewport-relative player heights to zero.
                layoutParams = android.view.ViewGroup.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                setBackgroundColor(android.graphics.Color.BLACK)
                keepScreenOn = true
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    mediaPlaybackRequiresUserGesture = false
                    setSupportMultipleWindows(true)
                    javaScriptCanOpenWindowsAutomatically = false
                }
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                setDownloadListener { _, _, _, _, _ -> }
                webChromeClient = object : WebChromeClient() {
                    override fun onPermissionRequest(request: PermissionRequest) = request.deny()
                    override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
                        result.cancel()
                        return true
                    }
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                        request.url.scheme != "https" || (request.isForMainFrame &&
                            !provider.allowsNavigation(request.url.toString(), id))

                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (live && request.isForMainFrame) failure("Could not reach the provider.")
                    }
                    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                        if (live && request.isForMainFrame) failure("Provider returned HTTP " + response.statusCode)
                    }
                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                        if (live) failure("The web player stopped.")
                        return true
                    }
                }
                loadUrl(provider.movieUrl(id))
                post { if (live) requestFocus() }
            }
        })
        if (!started || feedback.isNotEmpty()) {
            Column(Modifier.align(Alignment.BottomStart).padding(24.dp)
                .background(Color.Black.copy(.88f), RoundedCornerShape(10.dp)).padding(16.dp)) {
                Label(provider.label + "   •   " + (if (started) feedback else status), 16)
                Label("OK  Play or pause     ← →  Seek     ↑  Change source     Back  Exit", 13, false)
            }
        }
    }
}
