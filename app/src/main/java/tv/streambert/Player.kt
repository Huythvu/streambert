package tv.streambert

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.*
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

import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.view.KeyEvent
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.key.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

fun askForStream(context: Context, onOpen: (String) -> Unit) {
    val input = EditText(context).apply {
        enablePasteKeys()
        hint = "https://…"
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        isSingleLine = true
        isSaveEnabled = false
    }
    val dialog = AlertDialog.Builder(context).setTitle("Open HTTPS video")
        .setMessage("Enter a direct MP4 or HLS playlist URL. The address is not saved.")
        .setView(input).setNeutralButton("Paste", null)
        .setNegativeButton("Cancel", null).setPositiveButton("Play", null).show()
    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { input.pasteText() }
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        val url = streamUrl(input.text.toString())
        if (url == null) input.error = "Enter a valid HTTPS address"
        else { dialog.dismiss(); onOpen(url) }
    }
}

@Composable
fun StreamPlayer(url: String, exit: () -> Unit) {
    val context = LocalContext.current
    var failed by remember { mutableStateOf(false) }
    val player = remember(url) {
        ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, true)
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) { failed = true }
            })
            setMediaItem(MediaItem.fromUri(url))
            prepare()
            play()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LifecycleResumeEffect(player) { onPauseOrDispose { player.pause() } }
    if (failed) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Label("Could not play this stream.", 22)
                Label("Check the network, video format and address.", 16, false)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Action("Retry", Icons.Default.Refresh, Modifier.focusRequester(focus)) {
                        failed = false
                        player.prepare()
                        player.play()
                    }
                    Action("Back", Icons.AutoMirrored.Filled.ArrowBack, click = exit)
                }
            }
        }
    } else AndroidView(factory = {
        PlayerView(it).apply {
            this.player = player
            keepScreenOn = true
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            post { requestFocus() }
        }
    }, modifier = Modifier.fillMaxSize())
}

private val PauseIcon = ImageVector.Builder("Pause", 24.dp, 24.dp, 24f, 24f).apply {
    path(fill = SolidColor(Color.Black)) {
        moveTo(6f, 4f); horizontalLineTo(10f); verticalLineTo(20f); horizontalLineTo(6f); close()
        moveTo(14f, 4f); horizontalLineTo(18f); verticalLineTo(20f); horizontalLineTo(14f); close()
    }
}.build()

@Composable
fun PreviewPlayer(movie: Movie, start: Int, save: (Int) -> Unit, exit: () -> Unit) {
    var seconds by rememberSaveable { mutableIntStateOf(start) }
    var running by remember { mutableStateOf(true) }
    val center = remember { FocusRequester() }
    fun seek(delta: Int) {
        seconds = (seconds + delta).coerceIn(0, movie.duration)
        if (seconds == movie.duration) running = false
    }
    fun toggle() {
        if (seconds == movie.duration) seconds = 0
        running = !running
    }
    LaunchedEffect(Unit) { center.requestFocus() }
    LifecycleResumeEffect(movie.id) {
        onPauseOrDispose { running = false; save(seconds) }
    }
    LaunchedEffect(running) {
        while (running) {
            delay(1000)
            seek(1)
            if (seconds % 10 == 0) save(seconds)
        }
    }
    Box(Modifier.fillMaxSize().onPreviewKeyEvent {
        if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (it.nativeKeyEvent.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> toggle()
            KeyEvent.KEYCODE_MEDIA_PLAY -> if (!running) toggle()
            KeyEvent.KEYCODE_MEDIA_PAUSE -> running = false
            KeyEvent.KEYCODE_MEDIA_REWIND -> seek(-10)
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> seek(10)
            else -> return@onPreviewKeyEvent false
        }
        true
    }) {
        Artwork(movie, full = true)
        Column(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(.7f), .22f to Color.Transparent, .6f to Color.Transparent, 1f to Color.Black))
            .padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Action("Back", Icons.AutoMirrored.Filled.ArrowBack, compact = true, click = exit)
                Spacer(Modifier.width(14.dp))
                Label(movie.title.uppercase(), 19)
                Spacer(Modifier.weight(1f))
                Label("Still preview", 15)
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Label(clock(seconds), 15)
                Box(Modifier.weight(1f)) { Progress(seconds.toFloat()/movie.duration) }
                Label(clock(movie.duration), 15)
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Action("10 s", Icons.AutoMirrored.Filled.KeyboardArrowLeft) { seek(-10) }
                Action(if (running) "Pause" else "Play", if (running) PauseIcon else Icons.Default.PlayArrow,
                    Modifier.focusRequester(center)) { toggle() }
                Action("10 s", Icons.AutoMirrored.Filled.KeyboardArrowRight) { seek(10) }
            }
        }
    }
}
