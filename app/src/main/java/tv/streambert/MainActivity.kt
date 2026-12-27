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

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.text.style.TextOverflow

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { DiscoveryRoot { Streambert() } } }
    }
}

private enum class Page { HOME, SAVED, DETAILS, PREVIEW, STREAM }

@Composable
private fun Streambert() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("catalog", 0) }
    var page by rememberSaveable { mutableStateOf(Page.HOME) }
    var library by rememberSaveable { mutableStateOf(false) }
    var movieId by rememberSaveable { mutableStateOf("ice") }
    var returnTo by rememberSaveable { mutableStateOf("play") }
    var source by remember { mutableStateOf<String?>(null) }
    val saved = remember { mutableStateMapOf<String, Boolean>().apply {
        movies.forEach { put(it.id, prefs.getBoolean("saved." + it.id, false)) }
    } }
    val positions = remember { mutableStateMapOf<String, Int>().apply {
        movies.forEach { put(it.id, prefs.getInt(it.id, it.initialSeconds)) }
    } }
    val movie = movies.first { it.id == movieId }
    val position = resumeAt(positions.getValue(movieId), movie.duration)
    val list = movies.filter { !library || saved[it.id] == true }
    fun browse(showSaved: Boolean, focus: String) {
        library = showSaved
        page = if (library) Page.SAVED else Page.HOME
        returnTo = focus
    }
    fun back() {
        when (page) {
            Page.STREAM -> { source = null; browse(library, "stream") }
            Page.PREVIEW -> page = if (returnTo == "play") Page.HOME else Page.DETAILS
            Page.DETAILS -> browse(library, returnTo)
            Page.SAVED -> browse(false, "saved")
            else -> Unit
        }
    }
    BackHandler(enabled = page != Page.HOME) { back() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (page) {
            Page.STREAM -> {
                val url = source
                if (url != null) StreamPlayer(url) { back() }
                else LaunchedEffect(Unit) { back() }
            }
            Page.PREVIEW -> PreviewPlayer(movie, position, { seconds ->
                positions[movie.id] = seconds
                prefs.edit().putInt(movie.id, seconds).apply()
            }) { back() }
            Page.DETAILS -> Details(movie, position, saved[movie.id] == true,
                onPlay = { restart ->
                    if (restart) {
                        positions[movie.id] = 0
                        prefs.edit().putInt(movie.id, 0).apply()
                    }
                    page = Page.PREVIEW
                },
                onSave = {
                    val value = saved[movie.id] != true
                    saved[movie.id] = value
                    prefs.edit().putBoolean("saved." + movie.id, value).apply()
                }, onBack = { back() })
            else -> {
                val initial = remember { FocusRequester() }
                val target = if (returnTo in movies.map { it.id } && list.none { it.id == returnTo }) "saved" else returnTo
                fun focus(id: String) = if (target == id) Modifier.focusRequester(initial) else Modifier
                fun select(item: Movie, origin: String, destination: Page) {
                    movieId = item.id
                    returnTo = origin
                    page = destination
                }
                LaunchedEffect(page, target) { initial.requestFocus() }
                if (!library) Artwork(movie, hero = true)
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxHeight().width(68.dp).background(Color.Black.copy(.84f)),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        Spacer(Modifier.height(6.dp))
                        Image(painterResource(R.drawable.icon), "Streambert", Modifier.size(36.dp))
                        Action("Home", Icons.Default.Home, focus("home"), compact = true, active = !library) {
                            browse(false, "play")
                        }
                        Action("Watchlist", Icons.Default.Favorite, focus("saved"), compact = true, active = library) {
                            browse(true, "saved")
                        }
                        Action("Open stream", Icons.Default.PlayArrow, focus("stream"), compact = true) {
                            askForStream(context) { source = it; page = Page.STREAM }
                        }
                    }
                    Column(Modifier.padding(horizontal = 24.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        Spacer(Modifier.height(20.dp))
                        Label("Streambert", 23)
                        Spacer(Modifier.height(26.dp))
                        if (!library) {
                            Heading(movie)
                            Spacer(Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Action(if (position > 0) "Resume" else "Play", Icons.Default.PlayArrow, focus("play")) {
                                    select(movie, "play", Page.PREVIEW)
                                }
                                Action("More info", Icons.Default.Info, focus("info")) {
                                    select(movie, "info", Page.DETAILS)
                                }
                                Action("Open stream", Icons.Default.Add) {
                                    askForStream(context) { source = it; page = Page.STREAM }
                                }
                            }
                            Spacer(Modifier.height(24.dp))
                        }
                        Label(if (library) "Watchlist" else "Continue Watching", 20)
                        Spacer(Modifier.height(10.dp))
                        if (list.isEmpty()) Label("Open a movie and choose Watchlist to save it here.", 15, false)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            list.forEach { item ->
                                key(item.id) {
                                    Card(onClick = { select(item, item.id, Page.DETAILS) },
                                        modifier = Modifier.fillMaxWidth().weight(1f).aspectRatio(16f/9)
                                            .then(focus(item.id)).onFocusChanged { if (it.isFocused) movieId = item.id },
                                        border = CardDefaults.border(focusedBorder = Border(
                                            BorderStroke(2.dp, Color.White), shape = RoundedCornerShape(8.dp)))) {
                                        Box {
                                            Artwork(item)
                                            Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
                                                Label(item.title, 14)
                                                Spacer(Modifier.height(6.dp))
                                                Progress(positions.getValue(item.id).toFloat() / item.duration)
                                            }
                                        }
                                    }
                                }
                            }
                            if (library && list.isNotEmpty() && list.size < 4) Spacer(Modifier.weight((4-list.size).toFloat()))
                        }
                        Spacer(Modifier.height(20.dp))
                        Label("Preview catalog   •   Open stream to play your own HTTPS video", 13, false)
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun Details(movie: Movie, position: Int, saved: Boolean, onPlay: (Boolean) -> Unit,
                    onSave: () -> Unit, onBack: () -> Unit) {
    val initial = remember { FocusRequester() }
    LaunchedEffect(Unit) { initial.requestFocus() }
    Artwork(movie, hero = true)
    Column(Modifier.padding(horizontal = 52.dp, vertical = 24.dp).verticalScroll(rememberScrollState())) {
        Action("Back", Icons.AutoMirrored.Filled.ArrowBack, compact = true, click = onBack)
        Spacer(Modifier.height(42.dp))
        Heading(movie)
        Spacer(Modifier.height(22.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(250.dp)) { Progress(position.toFloat()/movie.duration) }
            Spacer(Modifier.width(14.dp))
            Label(clock(movie.duration - position) + " left", 14)
        }
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Action(if (position > 0) "Resume" else "Play", Icons.Default.PlayArrow,
                Modifier.focusRequester(initial)) { onPlay(false) }
            if (position > 0) Action("Restart", Icons.Default.Refresh) { onPlay(true) }
            Action(if (saved) "Saved" else "Watchlist", if (saved) Icons.Default.Check else Icons.Default.Add, click = onSave)
        }
        Spacer(Modifier.height(26.dp))
        Label("Source   •   Offline still preview", 15, false)
    }
}

@Composable
private fun Heading(movie: Movie) {
    Text(movie.title.uppercase(), color = Color.White, fontWeight = FontWeight.Black,
        fontSize = 42.sp, letterSpacing = 5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Spacer(Modifier.height(8.dp))
    Label("2026    •    " + movie.minutes/60 + "h " + movie.minutes%60 + "m    •    " + movie.genre, 14)
    Spacer(Modifier.height(10.dp))
    Text(movie.synopsis, Modifier.width(394.dp), color = Color.White, fontSize = 16.sp, lineHeight = 20.sp,
        minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
fun Artwork(movie: Movie, hero: Boolean = false, full: Boolean = false) {
    val painter = if (hero && movie.tile == 0) painterResource(R.drawable.whiteout) else {
        val image = ImageBitmap.imageResource(R.drawable.stills)
        val w = image.width/2
        val h = image.height/2
        remember(image, movie.tile) {
            BitmapPainter(image, IntOffset(movie.tile%2*w, movie.tile/2*h), IntSize(w,h))
        }
    }
    Box(Modifier.fillMaxSize()) {
        Image(painter, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (hero) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
            0f to Color.Black, .35f to Color.Black.copy(.66f), .78f to Color.Transparent)))
        if (!full) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            (if (hero) .25f else .38f) to Color.Transparent, (if (hero) .76f else 1f) to Color.Black.copy(.95f))))
    }
}

@Composable
fun Progress(fraction: Float) {
    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp)).background(Color.Gray)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f,1f)).background(Accent))
    }
}

@Composable
fun Label(text: String, size: Int, bold: Boolean = true) {
    Text(text, color = Color.White, fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
}

@Composable
fun Action(label: String, icon: ImageVector, modifier: Modifier = Modifier,
           compact: Boolean = false, active: Boolean = false, click: () -> Unit) {
    val colors = ButtonDefaults.colors(containerColor = if (active) SelectedTone else SurfaceTone,
        contentColor = Color.White, focusedContainerColor = Color.White, focusedContentColor = Ink)
    Button(onClick = click, modifier = modifier.then(if (compact) Modifier.size(40.dp) else Modifier.height(40.dp)),
        colors = colors, scale = ButtonDefaults.scale(focusedScale = 1f),
        shape = ButtonDefaults.shape(if (compact) RoundedCornerShape(20.dp) else TileShape),
        contentPadding = PaddingValues(horizontal = if (compact) 0.dp else 18.dp)) {
        Icon(icon, if (compact) label else null, Modifier.size(20.dp))
        if (!compact) {
            Spacer(Modifier.width(7.dp))
            Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
