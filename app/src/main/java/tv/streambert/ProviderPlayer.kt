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
import kotlinx.coroutines.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut

@Composable
fun SourcePicker(selected: MovieProvider?, autoBackups: Boolean, choose: (MovieProvider?) -> Unit,
                 direct: () -> Unit, cancel: () -> Unit) {
    val focus = remember { FocusRequester() }
    var showBackups by remember { mutableStateOf(false) }
    val backups = MovieProvider.backups
    val backupIndex = backups.indexOfFirst { it == selected }
    BackHandler(onBack = cancel)
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState())
        .padding(ScreenInset), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Label("Playback source", 26)
        Copy("Manual choices apply only to this movie or episode.", 15, Muted)
        if (autoBackups) {
            Action("Auto   ·   Vidrift first", if (selected == null) Icons.Default.Check else Icons.Default.PlayArrow,
                if (selected == null) Modifier.focusRequester(focus) else Modifier) { choose(null) }
        }
        val primary = selected == MovieProvider.VIDRIFT || (!autoBackups && selected == null)
        Action("Vidrift", if (primary) Icons.Default.Check else Icons.Default.PlayArrow,
            if (primary) Modifier.focusRequester(focus) else Modifier) { choose(MovieProvider.VIDRIFT) }
        Action(if (backupIndex >= 0) "Backup   ·   " + backups[backupIndex].label else "Backup sources",
            if (backupIndex >= 0) Icons.Default.Check else Icons.Default.Settings,
            if (backupIndex >= 0) Modifier.focusRequester(focus) else Modifier) { showBackups = true }
        Copy("Backups may show ads that cannot be closed with a TV remote.", 14, Muted)
        if (showBackups) {
            Choices("Backup sources", backups.map { it.label }, { showBackups = false },
                backupIndex.coerceAtLeast(0), "These players may show ads. Press Back during playback to leave.") {
                choose(backups[it])
            }
        }
        Action("Open direct link in Media3", Icons.Default.Add, click = direct)
        Action("Cancel", Icons.Default.Close, click = cancel)
    }
}

// Belongs to one title/episode, across automatic source changes and retries.
private class PlaybackSession {
    val speed = mutableDoubleStateOf(1.0)
    val file = mutableStateOf<SubtitleFile?>(null)
    val useFile = mutableStateOf(false)
    val offset = mutableIntStateOf(0)
}

@Composable
fun ProviderPlayer(movie: Film, preferred: MovieProvider?, autoBackups: Boolean, startAt: Int, history: WatchHistory,
                   previous: (() -> Unit)?, next: (() -> Unit)?, ended: () -> Unit, onSwitch: () -> Unit, onExit: () -> Unit) {
    var checkpoint by remember { mutableIntStateOf(startAt) }
    val order = remember(preferred, autoBackups) { MovieProvider.order(preferred, autoBackups) }
    var attempt by remember { mutableIntStateOf(0) }
    var failure by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    val provider = order[attempt]
    val reconnect = remember(attempt) { NetworkRecovery() }
    val session = remember(movie.key) { PlaybackSession() }
    if (failure != null) {
        BackHandler(onBack = onExit)
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        Column(Modifier.fillMaxSize().padding(40.dp), verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically)) {
            Label(if (order.size > 1) "No more sources available" else provider.label + " unavailable", 24)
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
        val tracker = remember { PlaybackTracker(checkpoint, current < order.lastIndex) }
        fun save() {
            if (tracker.checkpointChanged())
                history.save(movie, tracker.position, tracker.duration)
        }
        BackHandler { save(); onExit() }
        Embed(movie, provider, tracker, session, current > 0, reconnect, reload = {
            save()
            checkpoint = tracker.position
            retry++
        }, previous = previous?.let { back -> { save(); back() } },
            next = next?.let { advance -> { save(); advance() } }, save = ::save, completed = {
                history.record(movie, true)
                ended()
            }, switch = { save(); onSwitch() }) { reason ->
            if (attempt == current && retry == run && failure == null) {
                save()
                checkpoint = tracker.position
                if (current < order.lastIndex) attempt++ else failure = reason
            }
        }
    }
}

// Restore the embedded video's own gain once per video, never Android's volume.
internal const val RESTORE_AUDIO = """
 try {
   v.defaultMuted=false;
   v.muted=false;
   v.volume=1;
 } catch (_) {}
"""

private const val VIDEO_STATUS = """
(function(){
 const v=document.querySelector('video');
 if(!v){
   if(location.hostname==='aether.ist' && document.body?.innerText.includes('Failed to fetch dynamically imported module'))
     return 'failed';
   return 'waiting';
 }
 if(v.error) return v.error.code===2 ? 'network' : 'failed';
 if(v.ended) return [0,0,0,true,true];
 const rect=v.getBoundingClientRect();
 const style=getComputedStyle(v);
 const width=Math.min(rect.right,innerWidth)-Math.max(rect.left,0);
 const height=Math.min(rect.bottom,innerHeight)-Math.max(rect.top,0);
 if(width<2 || height<2 || style.visibility!=='visible' || Number(style.opacity)===0) return 'waiting';
 if(v.videoWidth>0 && (v.readyState>=2 || v.paused)){
   if(document.__streambertAudio !== v && !v.paused){
     document.__streambertAudio=v;
     if(v.muted || v.volume<0.05){ $RESTORE_AUDIO }
   }
   $TV_VIDEO_CONTROLS
   const q=v.getVideoPlaybackQuality && v.getVideoPlaybackQuality();
   const frames=q ? q.totalVideoFrames-q.droppedVideoFrames : v.webkitDecodedFrameCount;
   return [v.currentTime,frames,
     Number.isFinite(v.duration)?Math.floor(v.duration):0,v.paused,false,v.videoWidth,v.videoHeight];
 }
 return 'ready';
})()
"""

// Controls operate on the provider's own video element. No JS-to-Android bridge.
private fun WebView.control(command: String) {
    evaluateJavascript("(function(){const v=document.querySelector('video');if(v){$TV_VIDEO_CONTROLS\n$command}})()", null)
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun Embed(movie: Film, provider: MovieProvider, tracker: PlaybackTracker,
                  session: PlaybackSession, recovering: Boolean, reconnect: NetworkRecovery, reload: () -> Unit,
                  previous: (() -> Unit)?, next: (() -> Unit)?,
                  save: () -> Unit, completed: () -> Unit,
                  switch: () -> Unit, fail: (String) -> Unit) {
    val context = LocalContext.current
    var live by remember { mutableStateOf(true) }
    var active by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Connecting") }
    var started by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(false) }
    val finish by rememberUpdatedState(completed)
    var selected by remember { mutableStateOf<Tool?>(null) }
    var menu by remember { mutableStateOf<Tool?>(null) }
    var cursor by remember { mutableIntStateOf(0) }
    val scrubber = remember { LiveScrubber() }
    var videoReady by remember { mutableStateOf(false) }
    var resolution by remember { mutableStateOf("") }
    var position by remember { mutableIntStateOf(tracker.target) }
    var duration by remember { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    var speed by session.speed
    var touch by remember { mutableIntStateOf(0) }
    val speeds = remember { listOf(0.75, 1.0, 1.25, 1.5, 2.0) }
    var tracks by remember { mutableStateOf(emptyList<CaptionTrack>()) }
    var pendingTrack by remember { mutableStateOf<Job?>(null) }
    var streamChoices by remember { mutableStateOf(emptyList<StreamOption>()) }
    var streamRevision by remember { mutableIntStateOf(0) }
    var file by session.file
    var useFile by session.useFile
    val preferences = remember { context.personal("player_settings") }
    var preference by remember { mutableStateOf(preferences.getString("captions", null)) }
    var vidfastTitle by remember(provider) {
        mutableStateOf(if (provider == MovieProvider.VIDFAST) preferences.getString("vidfastTrack", null) else null)
    }
    var audioPreference by remember { mutableStateOf(preferences.getString("audio", null)) }
    var streamChange by remember { mutableIntStateOf(0) }
    var phone by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }
    var offset by session.offset
    var style by remember { mutableStateOf(CaptionStyle.read(preferences)) }
    var line by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun closePanel() { selected = null; menu = null }
    BackHandler(enabled = selected != null) {
        if (menu != null) { menu = null; touch++ } else closePanel()
    }
    LaunchedEffect(selected, menu, paused, touch) {
        if (selected != null && menu == null && !paused) { delay(4000); closePanel() }
    }
    val failure by rememberUpdatedState(fail)
    val browser = remember {
        runCatching { WebView(context) }.getOrNull()
    }
    if (browser == null) {
        LaunchedEffect(Unit) { failure("Android System WebView is unavailable.") }
        return
    }
    LaunchedEffect(started, style, streamRevision) {
        if (started) browser.control(style.cueScript())
    }
    LaunchedEffect(started, speed, streamRevision) {
        if (started) browser.control("v.playbackRate=$speed")
    }
    // A provider can populate its audio menu after the first frames. Stop as soon
    // as a matching track is active, or if the viewer takes over the menu.
    LaunchedEffect(started, active, streamChange, audioPreference, menu == Tool.AUDIO || menu == Tool.STREAM) {
        val wanted = audioPreference ?: return@LaunchedEffect
        if (!started || !active || provider != MovieProvider.VIDRIFT ||
            menu == Tool.AUDIO || menu == Tool.STREAM) return@LaunchedEffect
        repeat(4) {
            delay(if (it == 0) 400L else 1500L)
            val raw = withTimeoutOrNull(1200L) {
                suspendCancellableCoroutine<String?> { cont ->
                    browser.evaluateJavascript(streamMenuScript(true)) { cont.resumeWith(Result.success(it)) }
                }
            }
            val options = streamOptions(raw)
            if (options.any { it.selected && languageKey(it.label) == languageKey(wanted) }) return@LaunchedEffect
            val choice = preferredAudio(options, wanted) ?: return@repeat
            if (!live || menu == Tool.AUDIO || menu == Tool.STREAM) return@LaunchedEffect
            browser.evaluateJavascript(streamMenuScript(true,choice), null)
            delay(1600)
            streamRevision++
            return@LaunchedEffect
        }
    }
    LaunchedEffect(started, preference, useFile, menu == Tool.CC, streamRevision) {
        if (!started || menu == Tool.CC) return@LaunchedEffect
        repeat(6) {
            if (menu == Tool.CC) return@LaunchedEffect
            val raw = withTimeoutOrNull(1200L) {
                suspendCancellableCoroutine<String?> { cont ->
                    browser.evaluateJavascript(captionScript()) { cont.resumeWith(Result.success(it)) }
                }
            }
            val found = parseTracks(raw)
            if (!live || menu == Tool.CC) return@LaunchedEffect
            if (found.isNotEmpty()) {
                tracks = found
                val choice = captionChoice(found, if (useFile) "off" else preference, vidfastTitle)
                if (choice != null && found.firstOrNull { it.active }?.index != choice) {
                    browser.evaluateJavascript(captionScript(choice)) {
                        if (live && menu != Tool.CC) tracks = parseTracks(it)
                    }
                }
                if (preference == null && !useFile || choice == -1 && found.none { it.active } ||
                    found.any { it.active && it.index == choice }) return@LaunchedEffect
            }
            delay(1800)
        }
    }
    fun importFile(load: () -> SubtitleFile) {
        if (reading) return
        reading = true
        scope.launch {
            try {
                file = withContext(Dispatchers.IO) { load() }
                if (live) {
                    browser.evaluateJavascript(captionScript(-1), null)
                    offset = 0
                    useFile = true
                    tracks = tracks.map { it.copy(active = false) }
                    closePanel()
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                notice = "Choose a UTF-8 SRT or WebVTT file under 2 MB."
            } finally { reading = false; phone = false }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importFile { SubtitleFile.read(context.contentResolver, uri) }
    }
    if (phone) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { if (!reading) phone = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            PhonePairing(reading, "", false, { data ->
                importFile { SubtitleFile.parse(data) }
            }, subtitles = true) { phone = false }
        }
    }
    LaunchedEffect(file, useFile, active) {
        line = ""
        val subtitles = file ?: return@LaunchedEffect
        if (!useFile || !active) return@LaunchedEffect
        while (true) {
            browser.evaluateJavascript("Math.floor(document.querySelector('video').currentTime*1000)") {
                if (live && useFile && file === subtitles) line = it?.toLongOrNull()?.let { ms -> subtitles.at(ms-offset) }.orEmpty()
            }
            delay(180)
        }
    }
    fun openMenu(item: Tool) {
        notice = ""
        menu = item
        cursor = if (item == Tool.SPEED) speeds.indexOf(speed).coerceAtLeast(0) else 0
        if (item == Tool.LANGUAGE) {
            cursor = subtitleLanguages.keys.indexOf(preference).coerceAtLeast(0)
            notice = "Restarts at your position. Available languages depend on this source."
        }
        if (item == Tool.AUDIO || item == Tool.STREAM) {
            streamChoices = emptyList()
            browser.evaluateJavascript(streamMenuScript(item == Tool.AUDIO)) { raw ->
                if (live && menu == item) {
                    streamChoices = streamOptions(raw)
                    cursor = streamChoices.indexOfFirst { it.selected }.coerceAtLeast(0)
                    notice = when {
                        streamChoices.isEmpty() -> "No options available on this stream."
                        item == Tool.AUDIO -> "Audio languages depend on the stream."
                        else -> "Wrong video or dub? Try a different stream for this title."
                    }
                }
            }
        }
        if (item == Tool.CC) {
            browser.evaluateJavascript(captionScript()) {
                if (live && menu == Tool.CC) {
                    tracks = parseTracks(it)
                    cursor = if (useFile) tracks.size + (if (provider.supportsCaptionRequest) 2 else 1)
                        else tracks.indexOfFirst { it.active } + 1
                    if (tracks.isEmpty()) notice = "No selectable tracks. Captions embedded in the picture cannot be turned off."
                }
            }
        }
    }
    val options = when (menu) {
        Tool.SPEED -> speeds.map { "${it}×" }
        Tool.SETTINGS -> listOf("Subtitles", "Playback speed", "Source   ·   " + provider.label,
            "Subtitle size   ${style.size}", "Color   ${style.ink.label}", "Background   ${style.box.label}",
            "Restore player sound") +
            (if (provider == MovieProvider.VIDRIFT) listOf("Audio track", "Vidrift streams") else emptyList()) +
            if (useFile) listOf("Earlier   −0.5 s", "Later   +0.5 s", "Reset timing") else emptyList()
        Tool.AUDIO, Tool.STREAM -> streamChoices.map { it.label } + "Back"
        Tool.LANGUAGE -> subtitleLanguages.values.toList()
        Tool.CC -> listOf("Off") + tracks.map { it.title } +
            listOfNotNull("Request language…".takeIf { provider.supportsCaptionRequest }) +
            listOfNotNull("Local subtitles".takeIf { file != null }, "Send from phone", "Open file on TV")
        else -> emptyList()
    }
    fun chooseOption() {
        when (menu) {
            Tool.SETTINGS -> when (cursor) {
                0 -> openMenu(Tool.CC)
                1 -> openMenu(Tool.SPEED)
                2 -> switch()
                3, 4, 5 -> {
                    style = when (cursor) {
                        3 -> style.nextSize()
                        4 -> style.nextColor()
                        else -> style.nextBox()
                    }
                    style.save(preferences)
                }
                6 -> browser.evaluateJavascript("""(function(){
                    const v=document.querySelector('video'); if(!v) return false;
                    $RESTORE_AUDIO
                    return !v.muted && v.volume>0;
                })()""") {
                    if (live && menu == Tool.SETTINGS) notice = if (it == "true")
                        "Player unmuted. Check TV sound or try another source if still silent."
                        else "No audio control available. Try another source."
                }
                else -> when {
                    provider == MovieProvider.VIDRIFT && cursor == 7 -> openMenu(Tool.AUDIO)
                    provider == MovieProvider.VIDRIFT && cursor == 8 -> openMenu(Tool.STREAM)
                    useFile && cursor == options.lastIndex-2 -> offset = (offset - 500).coerceAtLeast(-30000)
                    useFile && cursor == options.lastIndex-1 -> offset = (offset + 500).coerceAtMost(30000)
                    useFile && cursor == options.lastIndex -> offset = 0
                }
            }
            Tool.AUDIO, Tool.STREAM -> {
                if (cursor == options.lastIndex) {
                    openMenu(Tool.SETTINGS)
                    return
                }
                val item = menu
                val choice = cursor
                val label = streamChoices.getOrNull(choice)?.label ?: return
                save()
                browser.evaluateJavascript(streamMenuScript(item == Tool.AUDIO, choice)) { raw ->
                    if (live && menu == item) {
                        if (streamOptions(raw).isEmpty()) {
                            notice = "This menu changed. Reopen it and try again."
                        } else {
                            if (item == Tool.AUDIO) {
                                audioPreference = languageKey(label)
                                preferences.edit().putString("audio", audioPreference).apply()
                            }
                            closePanel()
                            tracker.userSeek()
                            scope.launch {
                                delay(1600)
                                if (item == Tool.STREAM) streamChange++
                                streamRevision++
                            }
                        }
                    }
                }
            }
            Tool.LANGUAGE -> {
                preference = subtitleLanguages.keys.elementAt(cursor)
                preferences.edit().putString("captions", preference).remove("vidfastTrack").apply()
                useFile = false
                reload()
            }
            Tool.SPEED -> {
                speed = speeds[cursor]
                closePanel()
            }
            Tool.CC -> if (provider.supportsCaptionRequest && cursor == tracks.size + 1) {
                openMenu(Tool.LANGUAGE)
            } else if (cursor == options.lastIndex) {
                try { picker.launch(arrayOf("*/*")) }
                catch (_: android.content.ActivityNotFoundException) {
                    notice = "This TV has no system file picker."
                }
            } else if (cursor == options.lastIndex - 1) {
                browser.control("v.pause()")
                phone = true
            } else {
                val local = cursor > tracks.size
                val choice = tracks.getOrNull(cursor - 1)?.index ?: -1
                pendingTrack?.cancel()
                pendingTrack = scope.launch {
                    browser.evaluateJavascript(captionScript(choice),null)
                    // Provider panels can rerender asynchronously after the click.
                    delay(if (provider == MovieProvider.VIDFAST) 850L else 350L)
                    val result = withTimeoutOrNull(1500L) {
                        suspendCancellableCoroutine<String?> { cont ->
                            browser.evaluateJavascript(captionScript()) { cont.resumeWith(Result.success(it)) }
                        }
                    }
                    if (live && menu == Tool.CC) {
                        tracks = parseTracks(result)
                        if (choice >= 0 && tracks.none { track -> track.index == choice && track.active } ||
                            choice < 0 && tracks.any { track -> track.active }) {
                            notice = "Could not activate this track. Try another language."
                            cursor = cursor.coerceIn(0, tracks.size)
                        } else {
                            useFile = local
                            if (!local) {
                                val track = tracks.firstOrNull { it.index == choice }
                                preference = track?.preference ?: "off"
                                val edit = preferences.edit().putString("captions", preference)
                                if (provider == MovieProvider.VIDFAST) {
                                    vidfastTitle = track?.title
                                    edit.putString("vidfastTrack", vidfastTitle)
                                }
                                edit.apply()
                            }
                            closePanel()
                        }
                    }
                }
            }
            else -> Unit
        }
    }
    DisposableEffect(browser) {
        onDispose {
            save()
            live = false
            pendingTrack?.cancel()
        }
    }
    LifecycleResumeEffect(browser) {
        active = true
        browser.onResume()
        onPauseOrDispose {
            save()
            active = false
            if (live) {
                browser.control("v.pause()")
                browser.onPause()
            }
        }
    }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        var saved = -1
        var waitingForFrame = false
        while (true) {
            delay(1000)
            val requestedAt = android.os.SystemClock.uptimeMillis()
            val result = kotlinx.coroutines.withTimeoutOrNull(1200L) {
                kotlinx.coroutines.suspendCancellableCoroutine<String?> { continuation ->
                    browser.evaluateJavascript(VIDEO_STATUS) { continuation.resumeWith(Result.success(it)) }
                }
            }
            if (!live || !active) return@LaunchedEffect
            if (result == "\"network\"" && started && !paused && !reconnect.used) {
                buffering = true
                status = "Reconnecting"
                delay(1800)
                if (live && active && reconnect.tryOnce()) reload()
                return@LaunchedEffect
            }
            if (result == "\"failed\"" || result == "\"network\"") {
                failure("Video unavailable or unsupported.")
                return@LaunchedEffect
            }
            val sample = FrameSample.parse(result)
            val event = tracker.tick(sample)
            if (sample != null && !sample.ended) {
                // VIDEO_STATUS has removed the page controls. Wait for that DOM change
                // to reach the renderer before exposing the new episode's WebView.
                if (!videoReady && !waitingForFrame && tracker.started) {
                    waitingForFrame = true
                    browser.postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
                        override fun onComplete(requestId: Long) {
                            if (live) videoReady = true
                        }
                    })
                }
                if (scrubber.acceptSample(requestedAt)) position = sample.seconds.toInt()
                if (sample.duration > 0) duration = sample.duration
                resolution = sample.resolution
                paused = sample.paused
            }
            when (event) {
                PlaybackTracker.Event.SEEK -> browser.control("v.currentTime=" + tracker.target)
                PlaybackTracker.Event.SAVE -> {
                    if (tracker.position >= 5 && (saved < 0 || kotlin.math.abs(tracker.position - saved) >= 5)) {
                        save()
                        saved = tracker.position
                    }
                }
                PlaybackTracker.Event.END -> { finish(); return@LaunchedEffect }
                PlaybackTracker.Event.TIMEOUT -> {
                    failure(when {
                        started -> "Playback stalled at " + clock(tracker.position) + "."
                        tracker.target > 0 -> "Could not resume at " + clock(tracker.target) + "."
                        else -> "No video detected within 25 seconds."
                    })
                    return@LaunchedEffect
                }
                PlaybackTracker.Event.WAIT -> Unit
            }
            started = tracker.started
            if (!started && tracker.idleSeconds % 3 == 1 && (sample?.paused == true || result == "\"ready\""))
                browser.control("v.play().catch(()=>{})")
            status = when {
                started -> "Buffering"
                recovering -> "Trying another source"
                tracker.target > 0 -> "Resuming at " + clock(tracker.target)
                else -> "Waiting for player"
            }
            buffering = started && tracker.idleSeconds >= 4
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent {
        val key = it.nativeKeyEvent
        val code = key.keyCode
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_VOLUME_UP ||
            code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_MUTE) return@onPreviewKeyEvent false
        if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent true
        val repeat = key.repeatCount
        if (repeat > 0 && !(selected == Tool.TIME &&
            code in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)) &&
            !(menu != null && code in listOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN)))
            return@onPreviewKeyEvent true
        touch++
        if (menu != null) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> cursor = (cursor - 1).coerceAtLeast(0)
                KeyEvent.KEYCODE_DPAD_DOWN -> cursor = (cursor + 1).coerceAtMost(options.lastIndex)
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> chooseOption()
                KeyEvent.KEYCODE_DPAD_LEFT -> menu = null
            }
            return@onPreviewKeyEvent true
        }
        fun toggle() {
            browser.control("v.paused?v.play():v.pause()")
            paused = !paused
            if (paused) selected = Tool.PLAY else closePanel()
        }
        fun skip(delta: Int) {
            if (duration > 0) tracker.userSeek()
            browser.control("v.currentTime=Math.max(0,Math.min(v.currentTime+($delta),v.duration||Infinity))")
            position = (position + delta).coerceIn(0, duration.coerceAtLeast(0))
        }
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                selected = selected?.vertical(true) ?: Tool.TIME
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                selected = selected?.vertical(false) ?: Tool.PLAY
            }
            KeyEvent.KEYCODE_MENU -> { selected = Tool.SETTINGS; openMenu(Tool.SETTINGS) }
            KeyEvent.KEYCODE_CAPTIONS -> { selected = Tool.CC; openMenu(Tool.CC) }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                val forward = code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
                when (val item = selected) {
                    null -> skip(if (forward) 10 else -10)
                    Tool.TIME -> scrubber.step(position, duration, forward, repeat, key.eventTime)?.let { time ->
                        tracker.userSeek()
                        position = time
                        browser.control("v.currentTime=$time")
                    }
                    else -> selected = item.horizontal(forward, previous != null, next != null)
                }
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> toggle()
            KeyEvent.KEYCODE_MEDIA_PLAY -> { browser.control("v.play()"); paused = false; closePanel() }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { browser.control("v.pause()"); paused = true; selected = Tool.PLAY }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> when (val item = selected) {
                null, Tool.PLAY -> toggle()
                Tool.TIME -> closePanel()
                Tool.PREVIOUS -> previous?.invoke()
                Tool.NEXT -> next?.invoke()
                Tool.SPEED, Tool.SETTINGS, Tool.CC, Tool.LANGUAGE, Tool.AUDIO, Tool.STREAM -> openMenu(item)
            }
            else -> return@onPreviewKeyEvent false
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
                    if (provider == MovieProvider.AETHER) cacheMode = WebSettings.LOAD_NO_CACHE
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
                    override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean {
                        result.cancel()
                        return true
                    }
                    override fun onJsPrompt(view: WebView, url: String, message: String, defaultValue: String?,
                                            result: JsPromptResult): Boolean {
                        result.cancel()
                        return true
                    }
                    override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
                        result.cancel()
                        return true
                    }
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                        val uri = request.url
                        val host = uri.host
                        val blocked = PlayerBlocklist.blocks(host, if (host == "yt3.ggpht.com") uri.path else null) ||
                            (provider == MovieProvider.VIDFAST && !request.isForMainFrame &&
                                PlayerBlocklist.blocksFrame(provider, host, request.requestHeaders["Accept"]))
                        if (!blocked) return null
                        return WebResourceResponse("text/plain", "utf-8", 204, "No Content",
                            emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))
                    }
                    override fun onPageCommitVisible(view: WebView, url: String) {
                        if (live) {
                            view.evaluateJavascript(PLAYER_AD_STYLE, null)
                            view.control("void 0")
                        }
                    }
                    override fun onPageFinished(view: WebView, url: String) {
                        if (live) view.evaluateJavascript(PLAYER_AD_STYLE, null)
                    }
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                        request.url.scheme != "https" || PlayerBlocklist.blocks(request.url.host, request.url.path) ||
                            (request.isForMainFrame &&
                            !provider.allowsNavigation(request.url.toString(), movie.id, movie.episode))

                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (live && request.isForMainFrame) failure("Could not reach the provider.")
                    }
                    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                        if (live && request.isForMainFrame) failure("Provider returned HTTP " + response.statusCode)
                    }
                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                        if (live) {
                            live = false
                            failure("The web player stopped.")
                        }
                        return true
                    }
                }
                loadUrl(provider.playerUrl(movie.id, movie.episode, preference?.let(::languageKey)))
                post { if (live) requestFocus() }
            }
        }, onReset = null, onRelease = { view ->
            // Destroy only after AndroidView has detached. Do not call a dead renderer.
            live = false
            view.keepScreenOn = false
            view.destroy()
        })
        if (!videoReady) {
            Box(Modifier.fillMaxSize().background(Ink)) {
                ArtBackdrop(movie,Modifier.fillMaxSize())
                Column(Modifier.align(Alignment.BottomStart).padding(48.dp).fillMaxWidth(.65f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Kicker(if (movie.series) "TV series" else "Movie")
                    Copy(movie.displayName,30,lines=2,weight=FontWeight.Black)
                    LoadingStatus(status)
                }
            }
        }
        if (videoReady && useFile && line.isNotBlank() && selected == null) {
            SubtitleLine(line, style, Modifier.align(Alignment.BottomCenter).padding(bottom = 42.dp))
        }
        AnimatedVisibility(visible = selected != null && menu == null, enter = fadeIn(), exit = fadeOut()) {
            Transport(movie, position, duration, paused, speed, selected ?: Tool.TIME,
                previous != null, next != null, useFile || tracks.any { it.active })
        }
        if (menu != null) {
            val checked = when (menu) {
                Tool.CC -> if (useFile) options.lastIndex - 2 else tracks.indexOfFirst { it.active } + 1
                Tool.LANGUAGE -> subtitleLanguages.keys.indexOf(preference)
                Tool.AUDIO, Tool.STREAM -> streamChoices.indexOfFirst { it.selected }
                Tool.SPEED -> speeds.indexOf(speed)
                else -> -1
            }
            val title = when (menu) {
                Tool.CC -> "Subtitles"
                Tool.LANGUAGE -> "Request language"
                Tool.AUDIO -> "Audio track"
                Tool.STREAM -> "Vidrift streams"
                Tool.SPEED -> "Playback speed"
                else -> "Settings"
            }
            val message = if (menu == Tool.SETTINGS && useFile && cursor >= options.lastIndex-2)
                "Subtitle delay   ${offset / 1000.0} s" else notice
            val info = if (menu == Tool.SETTINGS && resolution.isNotEmpty()) {
                val statusText = if (buffering) "   ·   Buffering" else ""
                "Resolution   $resolution$statusText" + if (message.isEmpty()) "" else "\n$message"
            } else message
            key(title) { Options(title, options, cursor, checked, info) }
            if (menu == Tool.SETTINGS && (cursor in 3..5 || useFile && cursor >= options.lastIndex-2)) {
                Box(Modifier.fillMaxWidth(.58f).align(Alignment.CenterStart).padding(24.dp),
                    contentAlignment=Alignment.Center) {
                    SubtitleLine(if (cursor >= 6) line.ifBlank { "Subtitle preview" } else "Subtitle preview",style)
                }
            }
        } else if (selected == null && videoReady && buffering) {
            Box(Modifier.align(Alignment.BottomStart).padding(32.dp)
                .background(Color.Black.copy(.7f), RoundedCornerShape(8.dp))
                .padding(horizontal = 16.dp, vertical = 10.dp)) { LoadingStatus(status) }
        }
    }
}
