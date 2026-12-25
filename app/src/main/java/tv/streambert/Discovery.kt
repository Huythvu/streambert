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
import androidx.compose.material.icons.automirrored.filled.List
import coil.compose.AsyncImage
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
fun LiveCatalog(api: Tmdb, first: List<Film>?, settings: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("tmdb_watchlist", 0) }
    val saved = remember {
        mutableStateMapOf<String, Film>().apply {
            prefs.all.values.forEach { raw ->
                runCatching { Film.read(JSONObject(raw as String)) }.getOrNull()?.let { put(it.catalogKey, it) }
            }
        }
    }
    var shelf by remember { mutableStateOf(Shelf.WEEK) }
    var query by remember { mutableStateOf("") }
    var edit by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Film?>(null) }
    var stream by remember { mutableStateOf<String?>(null) }
    val playback = remember { context.getSharedPreferences("playback", 0) }
    val history = remember { WatchHistory(context.getSharedPreferences("movie_progress", 0)) }
    var recent by remember { mutableStateOf(history.read()) }
    var recentId by remember { mutableStateOf<String?>(null) }
    var startAt by remember { mutableIntStateOf(0) }
    var switching by remember { mutableStateOf(false) }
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
    val cards = remember(recent) { recent.distinctBy { it.film.catalogKey } }
    val continuing = cards.firstOrNull { it.film.catalogKey == recentId }
    val selected = continuing?.film ?: visible.getOrNull(selection) ?: visible.firstOrNull()
    val showRecent = shelf == Shelf.WEEK && recent.isNotEmpty()
    val recentRow = rememberLazyListState()
    val resumeCard = remember { FocusRequester() }

    fun change(next: Shelf) {
        shelf = next
        revision++
        selection = 0
        recentId = null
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
        val progress = recent.firstOrNull { it.film.key == movie.key }
        var next by remember(movie.key) { mutableStateOf<Episode?>(null) }
        var previous by remember(movie.key) { mutableStateOf<Episode?>(null) }
        val episode = movie.episode
        LaunchedEffect(movie.key) {
            if (episode != null) {
                try {
                    val neighbors = withContext(Dispatchers.IO) { api.neighbors(movie.id, episode) }
                    previous = neighbors.first
                    next = neighbors.second
                }
                catch (e: Exception) { if (e is CancellationException) throw e }
            }
        }
        val added = saved.containsKey(movie.catalogKey)
        fun toggleSaved() {
            val key = movie.catalogKey
            if (added) {
                saved.remove(key)
                prefs.edit().remove(key).apply()
            } else {
                val title = movie.copy(episode = null)
                saved[key] = title
                prefs.edit().putString(key, title.json()).apply()
            }
        }
        fun stop() {
            playing = false
            recent = history.read()
        }
        fun advance(play: Boolean, target: Episode? = next) {
            val following = target ?: return
            stop()
            val title = movie.copy(episode = following)
            detail = title
            startAt = recent.firstOrNull { it.film.key == title.key }?.position ?: 0
            playing = play
        }
        if (playing) {
            key(movie.key) { ProviderPlayer(movie, preferred, startAt, history,
                previous = if (previous != null) ({ advance(true, previous) }) else null,
                next = if (next != null) ({ advance(true) }) else null,
                ended = { if (next != null) advance(false) else stop() }, onSwitch = {
                stop()
                switching = true
                picking = true
            }, onExit = ::stop) }
            return
        }
        if (picking) {
            SourcePicker(preferred, choose = {
                preferred = it
                playback.edit().putString("provider", it?.name).apply()
                picking = false
                if (switching) {
                    startAt = progress?.position ?: 0
                    playing = true
                    switching = false
                }
            }, direct = {
                askForStream(context) { switching = false; picking = false; stream = it }
            }, cancel = { switching = false; picking = false })
            return
        }
        val back = remember { FocusRequester() }
        var selectedEpisode by remember(movie.catalogKey) { mutableStateOf<Episode?>(null) }
        fun close() {
            if (episode != null) {
                selectedEpisode = episode
                detail = movie.copy(episode = null)
                return
            }
            if (selection >= visible.size) selection = (visible.size - 1).coerceAtLeast(0)
            detail = null
        }
        BackHandler { close() }
        if (movie.series && episode == null) {
            val last = recent.firstOrNull { it.film.catalogKey == movie.catalogKey }?.film?.episode
            SeriesBrowser(api, movie, selectedEpisode ?: last, recent, added, ::toggleSaved, ::close) {
                selectedEpisode = it
                detail = movie.copy(episode = it)
            }
            return
        }
        LaunchedEffect(Unit) { back.requestFocus() }
        FilmArt(movie)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(44.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Action("Back", Icons.AutoMirrored.Filled.ArrowBack, compact = true) { close() }
            FilmInfo(movie, true)
            if (progress != null) {
                Column(Modifier.fillMaxWidth(.56f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Progress(progress.fraction)
                    Label(clock(progress.position) + " / " + clock(progress.duration) +
                        "    •    " + progress.remainingMinutes + " min left", 14, false)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Action(if (progress == null) "Play" else "Resume", Icons.Default.PlayArrow, Modifier.focusRequester(back)) {
                    startAt = progress?.position ?: 0
                    playing = true
                }
                if (progress != null) Action("Start over", Icons.Default.Refresh) {
                    startAt = 0
                    playing = true
                }
                Action("Playback source", Icons.Default.Settings, compact = true) { picking = true }
                Action(if (added) "Saved" else "Watchlist", if (added) Icons.Default.Check else Icons.Default.Add, click = ::toggleSaved)
            }
            if (next != null) Action("Next episode   " + next!!.code, Icons.Default.PlayArrow) { advance(true) }
            if (progress != null) Action("Remove from Continue Watching", Icons.Default.Close) {
                back.requestFocus()
                history.remove(movie)
                recent = history.read()
            }
        }
        return
    }
    BackHandler(enabled = shelf != Shelf.WEEK) { change(Shelf.WEEK) }
    LaunchedEffect(Unit) { if (continuing == null) nav.requestFocus() }
    LaunchedEffect(loading, revision) {
        if (showRecent && continuing != null) {
            recentRow.scrollToItem(cards.indexOf(continuing))
            withFrameNanos { }
            if (recentRow.layoutInfo.visibleItemsInfo.any { it.index == cards.indexOf(continuing) })
                resumeCard.requestFocus()
        } else if (!loading && visible.isNotEmpty()) {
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
                    Shelf.SERIES -> Icons.AutoMirrored.Filled.List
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
                loading -> Label("Loading…", 20)
                error.isNotEmpty() -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Label(error, 17)
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Action("Retry", Icons.Default.Refresh) { change(shelf) }
                        Action("TMDB settings", Icons.Default.Settings, click = settings)
                    }
                }
                selected != null -> FilmInfo(selected, false, showRecent)
                else -> Label(when (shelf) {
                    Shelf.SAVED -> "Save a movie or series to see it here."
                    Shelf.SEARCH -> "No matches. Try another title."
                    else -> "No titles available."
                }, 18)
            }
        }
        if (showRecent) {
            Label("Continue Watching", 18)
            LazyRow(state = recentRow, modifier = Modifier.fillMaxWidth().height(116.dp),
                contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                itemsIndexed(cards, key = { _, item -> item.film.catalogKey }) { _, item ->
                    val movie = item.film
                    Card(onClick = { recentId = movie.catalogKey; detail = movie },
                        modifier = Modifier.size(190.dp, 98.dp)
                            .then(if (recentId == movie.catalogKey) Modifier.focusRequester(resumeCard) else Modifier)
                            .onFocusChanged { if (it.isFocused) recentId = movie.catalogKey },
                        border = CardDefaults.border(focusedBorder = Border(
                            BorderStroke(3.dp, Color.White), shape = RoundedCornerShape(8.dp)))) {
                        Box(Modifier.fillMaxSize().background(Color(0xff24262e))) {
                            AsyncImage(movie.image(true), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Column(Modifier.fillMaxSize().background(Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(.94f)))).padding(9.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.Bottom)) {
                                Text(movie.displayName, color = Color.White, fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Label("${item.remainingMinutes} min left", 12, false)
                                Progress(item.fraction)
                            }
                        }
                    }
                }
            }
        }
        Label(if (shelf == Shelf.SEARCH) "Results for “" + query.take(45) + "”" else shelf.label, 18)
        LazyRow(state = row, modifier = Modifier.fillMaxWidth().height(if (showRecent) 152.dp else 192.dp),
            contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            itemsIndexed(visible, key = { _, movie -> movie.catalogKey }) { index, movie ->
                Card(onClick = { selection = index; detail = movie },
                    modifier = Modifier.width(if (showRecent) 90.dp else 116.dp).height(if (showRecent) 134.dp else 174.dp)
                        .then(if (index == selection) Modifier.focusRequester(card) else Modifier)
                        .onFocusChanged { if (it.isFocused) { recentId = null; selection = index } },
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
internal fun FilmArt(movie: Film) {
    var url by remember { mutableStateOf(movie.image(true)) }
    LaunchedEffect(movie.catalogKey) { delay(160); url = movie.image(true) }
    AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
        0f to Color.Black.copy(.95f), .45f to Color.Black.copy(.72f), 1f to Color.Transparent))
        .background(Brush.verticalGradient(0f to Color.Black.copy(.78f), .3f to Color.Transparent,
            .80f to Color.Black.copy(.9f), 1f to Color.Black)))
}

@Composable
private fun FilmInfo(movie: Film, details: Boolean, compact: Boolean = false) {
    Column(Modifier.fillMaxWidth(if (details) .68f else .62f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(movie.displayName, fontSize = if (details) 35.sp else 29.sp, lineHeight = 36.sp,
            fontWeight = FontWeight.Black, maxLines = if (details) 4 else if (compact) 1 else 2, overflow = TextOverflow.Ellipsis, color = Color.White)
        val meta = listOf(if (movie.series) "TV series" else "Movie", movie.year, if (movie.rating > 0) "★ %.1f".format(movie.rating) else "Unrated")
        Label(meta.filter(String::isNotBlank).joinToString("    •    "), 14)
        movie.episode?.let { Label(it.title, 19) }
        Text(movie.episode?.overview?.takeIf { it.isNotBlank() } ?: movie.summary.ifBlank { "No synopsis available." }, color = Color.White,
            fontSize = 15.sp, lineHeight = 20.sp, maxLines = if (details) 6 else if (compact) 2 else 3,
            overflow = TextOverflow.Ellipsis)
    }
}
