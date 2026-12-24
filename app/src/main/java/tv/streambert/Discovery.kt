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

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import coil.compose.AsyncImage
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
fun LiveCatalog(api: Tmdb, first: List<Film>?, settings: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("tmdb_watchlist", 0) }
    val saved = remember {
        mutableStateMapOf<Int, Film>().apply {
            prefs.all.values.forEach { raw ->
                runCatching { Film.read(JSONObject(raw as String)) }.getOrNull()?.let { put(it.id, it) }
            }
        }
    }
    var shelf by remember { mutableStateOf(Shelf.WEEK) }
    var query by remember { mutableStateOf("") }
    var edit by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Film?>(null) }
    var stream by remember { mutableStateOf<String?>(null) }
    val playback = remember { context.getSharedPreferences("playback", 0) }
    var preferred by remember { mutableStateOf(MovieProvider.fromId(playback.getString("provider", null))) }
    var playing by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var selection by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var films by remember { mutableStateOf(emptyList<Film>()) }
    var seed by remember { mutableStateOf(first) }
    val row = rememberLazyListState()
    val nav = remember { FocusRequester() }
    val card = remember { FocusRequester() }
    val visible = if (shelf == Shelf.SAVED) saved.values.sortedBy { it.name } else films
    val selected = visible.getOrNull(selection) ?: visible.firstOrNull()

    fun change(next: Shelf) {
        shelf = next
        revision++
        selection = 0
        films = emptyList()
        error = ""
        loading = true
    }

    LaunchedEffect(revision) {
        try {
            row.scrollToItem(0)
            films = when {
                shelf == Shelf.SAVED -> emptyList()
                shelf == Shelf.WEEK && seed != null -> seed.orEmpty()
                else -> withContext(Dispatchers.IO) { api.movies(shelf, query) }
            }
            seed = null
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            error = friendlyError(e)
        } finally { if (isActive) loading = false }
    }
    if (stream != null) {
        BackHandler { stream = null }
        StreamPlayer(stream!!) { stream = null }
        return
    }
    if (detail != null) {
        val movie = detail!!
        if (playing) {
            ProviderPlayer(movie, preferred, onSwitch = { playing = false; picking = true },
                onExit = { playing = false })
            return
        }
        if (picking) {
            SourcePicker(preferred, choose = {
                preferred = it
                playback.edit().putString("provider", it?.name).apply()
                picking = false
            }, direct = {
                askForStream(context) { picking = false; stream = it }
            }, cancel = { picking = false })
            return
        }
        val back = remember { FocusRequester() }
        fun close() {
            if (selection >= visible.size) selection = (visible.size - 1).coerceAtLeast(0)
            detail = null
        }
        BackHandler { close() }
        LaunchedEffect(Unit) { back.requestFocus() }
        FilmArt(movie)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(44.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Action("Back", Icons.AutoMirrored.Filled.ArrowBack, compact = true) { close() }
            FilmInfo(movie, true)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Action("Play", Icons.Default.PlayArrow, Modifier.focusRequester(back)) { playing = true }
                Action("Source: " + (preferred?.label ?: "Auto"), Icons.Default.ArrowDropDown) { picking = true }
                val added = saved.containsKey(movie.id)
                Action(if (added) "Saved" else "Watchlist", if (added) Icons.Default.Check else Icons.Default.Add) {
                    val key = movie.id.toString()
                    if (added) {
                        saved.remove(movie.id)
                        prefs.edit().remove(key).apply()
                    } else {
                        saved[movie.id] = movie
                        prefs.edit().putString(key, movie.json()).apply()
                    }
                }
            }
            Label("Play opens a third-party player with this movie’s TMDB ID. Choose Source for a direct link.", 14, false)
        }
        return
    }
    BackHandler(enabled = shelf != Shelf.WEEK) { change(Shelf.WEEK) }
    LaunchedEffect(Unit) { nav.requestFocus() }
    LaunchedEffect(loading, revision) {
        if (!loading && visible.isNotEmpty()) {
            row.scrollToItem(selection)
            withFrameNanos { }
            if (row.layoutInfo.visibleItemsInfo.any { it.index == selection }) card.requestFocus()
        }
    }
    if (selected != null) FilmArt(selected)
    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 18.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
            Label("Streambert", 20)
            Spacer(Modifier.weight(1f))
            Shelf.entries.forEach { tab ->
                val icon = when (tab) {
                    Shelf.WEEK -> Icons.Default.Home
                    Shelf.POPULAR -> Icons.Default.Star
                    Shelf.TOP -> Icons.Default.ThumbUp
                    Shelf.SEARCH -> Icons.Default.Search
                    Shelf.SAVED -> Icons.Default.Favorite
                }
                Action(tab.label, icon, if (tab == Shelf.WEEK) Modifier.focusRequester(nav) else Modifier,
                    compact = tab == Shelf.SAVED || tab == Shelf.SEARCH, active = shelf == tab) {
                    if (tab == Shelf.SEARCH) edit = true else change(tab)
                }
            }
            Action("TMDB settings", Icons.Default.Settings, compact = true, click = settings)
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            when {
                loading -> Label("Loading movies…", 20)
                error.isNotEmpty() -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Label(error, 17)
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Action("Retry", Icons.Default.Refresh) { change(shelf) }
                        Action("TMDB settings", Icons.Default.Settings, click = settings)
                    }
                }
                selected != null -> FilmInfo(selected, false)
                else -> Label(when (shelf) {
                    Shelf.SAVED -> "Save a movie from its details page to see it here."
                    Shelf.SEARCH -> "No matches. Try another movie title."
                    else -> "No titles available."
                }, 18)
            }
        }
        Label(if (shelf == Shelf.SEARCH) "Results for “" + query.take(45) + "”" else shelf.label, 18)
        LazyRow(state = row, modifier = Modifier.fillMaxWidth().height(192.dp),
            contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            itemsIndexed(visible, key = { _, movie -> movie.id }) { index, movie ->
                Card(onClick = { selection = index; detail = movie },
                    modifier = Modifier.width(116.dp).height(174.dp)
                        .then(if (index == selection) Modifier.focusRequester(card) else Modifier)
                        .onFocusChanged { if (it.isFocused) selection = index },
                    border = CardDefaults.border(focusedBorder = Border(
                        BorderStroke(3.dp, Color.White), shape = RoundedCornerShape(8.dp)))) {
                    Box(Modifier.fillMaxSize().background(Color(0xff24262e)), contentAlignment = Alignment.Center) {
                        Text(movie.name, Modifier.padding(8.dp), color = Color.White, fontSize = 14.sp)
                        AsyncImage(movie.image(false), movie.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                }
            }
        }
    }
    if (edit) InputDialog(false, { edit = false }) {
        query = it.take(128)
        edit = false
        change(Shelf.SEARCH)
    }
}

@Composable
private fun FilmArt(movie: Film) {
    var url by remember { mutableStateOf(movie.image(true)) }
    LaunchedEffect(movie.id) { delay(160); url = movie.image(true) }
    AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
        0f to Color.Black.copy(.95f), .45f to Color.Black.copy(.72f), 1f to Color.Transparent))
        .background(Brush.verticalGradient(0f to Color.Black.copy(.78f), .3f to Color.Transparent,
            .80f to Color.Black.copy(.9f), 1f to Color.Black)))
}

@Composable
private fun FilmInfo(movie: Film, details: Boolean) {
    Column(Modifier.fillMaxWidth(if (details) .68f else .62f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(movie.name, fontSize = if (details) 35.sp else 29.sp, lineHeight = 36.sp,
            fontWeight = FontWeight.Black, maxLines = if (details) 4 else 2, overflow = TextOverflow.Ellipsis, color = Color.White)
        val meta = listOf(movie.year, if (movie.rating > 0) "★ %.1f".format(movie.rating) else "Unrated")
        Label(meta.filter(String::isNotBlank).joinToString("    •    "), 14)
        Text(movie.summary.ifBlank { "No synopsis available." }, color = Color.White,
            fontSize = 15.sp, lineHeight = 20.sp, maxLines = if (details) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis)
    }
}
