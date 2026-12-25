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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import coil.compose.AsyncImage
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
fun LiveCatalog(api: Tmdb, first: List<Film>?, settings: () -> Unit) {
    val context = LocalContext.current
    val profiles = remember { context.getSharedPreferences("profiles", 0) }
    var profile by remember { mutableStateOf(profiles.getString("active", "main") ?: "main") }
    var choosing by rememberSaveable { mutableStateOf(profiles.getBoolean("chooser", false)) }
    key(profile) {
        BrowseCatalog(api, first, settings, { choosing = true })
    }
    if (choosing) ProfileMenu({ choosing = false }) {
        profile = it
        choosing = false
    }
}

@Composable
private fun BrowseCatalog(api: Tmdb, first: List<Film>?, settings: () -> Unit, profiles: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.personal("tmdb_watchlist") }
    val favorites = remember { context.personal("favorites") }
    val searches = remember { context.personal("searches") }
    var queries by remember { mutableStateOf((0 until 8).mapNotNull { searches.getString(it.toString(),null) }) }
    var dialog by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(Filters()) }
    var page by remember { mutableIntStateOf(1) }
    var related by remember { mutableStateOf<Film?>(null) }
    var libraryVersion by remember { mutableIntStateOf(0) }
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
    val playback = remember { context.personal("playback") }
    val history = remember { WatchHistory(context.personal("movie_progress"), context.personal("viewing_history")) }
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
    val liked = remember(libraryVersion) {
            favorites.all.values.mapNotNull { raw -> runCatching { Film.read(JSONObject(raw as String)) }.getOrNull() }
                .sortedBy { it.name }
    }
    val visible = when (shelf) {
        Shelf.SAVED -> saved.values.sortedBy { it.name }
        Shelf.FAVORITES -> liked
        Shelf.HISTORY, Shelf.WATCHED -> remember(shelf,libraryVersion) { history.entries(shelf == Shelf.WATCHED) }
        else -> films
    }
    val cards = remember(recent) { recent.distinctBy { it.film.catalogKey } }
    val continuing = cards.firstOrNull { it.film.catalogKey == recentId }
    var homeShows by remember { mutableStateOf(emptyList<Film>()) }
    var homeTop by remember { mutableStateOf(emptyList<Film>()) }
    var extra by remember { mutableStateOf<Pair<Shelf, Film>?>(null) }
    val extraRows = remember(homeShows, homeTop, saved.values.toList(), liked) {
        listOf(Shelf.SERIES to homeShows, Shelf.SAVED to saved.values.sortedBy { it.name },
            Shelf.TOP to homeTop, Shelf.FAVORITES to liked).filter { it.second.isNotEmpty() }
    }
    val extraFilm = extra?.let { (source, film) ->
        extraRows.firstOrNull { it.first == source }?.second?.find { it.key == film.key }
    }
    val homeScroll = rememberScrollState()
    val homeRowStates = listOf(Shelf.SERIES, Shelf.SAVED, Shelf.TOP, Shelf.FAVORITES)
        .associateWith { rememberLazyListState() }
    val selected = extraFilm ?: continuing?.film ?: visible.getOrNull(selection) ?: visible.firstOrNull()
    val showRecent = shelf == Shelf.WEEK && recent.isNotEmpty()
    val recentRow = rememberLazyListState()
    val resumeCard = remember { FocusRequester() }

    fun change(next: Shelf) {
        dialog = ""
        extra = null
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
            homeScroll.scrollTo(0)
            row.scrollToItem(0)
            films = when {
                shelf.local -> emptyList()
                shelf == Shelf.DISCOVER -> withContext(Dispatchers.IO) { api.discover(filter, page) }
                shelf == Shelf.RELATED -> withContext(Dispatchers.IO) { api.related(requireNotNull(related)) }
                shelf == Shelf.FOR_YOU -> {
                    val seeds = liked + history.entries() + recent.map { it.film } + saved.values
                    withContext(Dispatchers.IO) { api.recommendations(seeds) }
                }
                shelf == Shelf.WEEK && seed != null -> seed.orEmpty()
                else -> withContext(Dispatchers.IO) { api.movies(shelf, query) }
            }
            seed = null
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            error = friendlyError(e)
        } finally { if (isActive) loading = false }
    }
    LaunchedEffect(shelf, loading, revision) {
        if (shelf != Shelf.WEEK || loading || error.isNotEmpty()) return@LaunchedEffect
        // Additional rows are optional. A failed request must not displace Trending.
        suspend fun load(source: Shelf): List<Film> = try {
            withContext(Dispatchers.IO) { api.movies(source) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList()
        }
        if (homeShows.isEmpty()) homeShows = load(Shelf.SERIES)
        if (homeTop.isEmpty()) homeTop = load(Shelf.TOP)
    }
    fun search(text: String) {
        query = text.take(128)
        queries = recentSearches(queries, query)
        val editor = searches.edit().clear()
        queries.forEachIndexed { i, value -> editor.putString(i.toString(),value) }
        editor.apply()
        edit = false
        change(Shelf.SEARCH)
    }
    fun closeDialog() { dialog = "" }
    fun recommendations(title: Film) {
        related = title.copy(episode = null)
        detail = null
        change(Shelf.RELATED)
    }
    var autoplay by remember { mutableStateOf(playback.getBoolean("autoplay", false)) }
    fun toggleAutoplay() {
        autoplay = !autoplay
        playback.edit().putBoolean("autoplay", autoplay).apply()
    }
    when (dialog) {
        "settings" -> TvSettings(autoplay, ::toggleAutoplay, settings) {
            preferred = MovieProvider.fromId(playback.getString("provider", null))
            closeDialog()
        }
        "discover" -> DiscoverMenu(api, filter, ::closeDialog) {
            filter = it
            page = 1
            change(Shelf.DISCOVER)
        }
        "library" -> Choices("Your library", listOf("Watchlist","Favorites","History","Watched",
            "Play next episode   " + if (autoplay) "On" else "Off", "Clear viewing history"), ::closeDialog) {
            when (it) {
                0 -> change(Shelf.SAVED)
                1 -> change(Shelf.FAVORITES)
                2 -> change(Shelf.HISTORY)
                3 -> change(Shelf.WATCHED)
                4 -> toggleAutoplay()
                5 -> dialog = "clear"
            }
        }
        "clear" -> Choices("Clear this profile’s history?", listOf("Cancel", "Clear history"), ::closeDialog,
            note = "This clears watched status, episode progress and Continue Watching. Your watchlist and favorites stay.") {
            if (it == 1) {
                history.clear()
                context.personal("sources").edit().clear().apply()
                libraryVersion++
                recent = emptyList()
                change(Shelf.WEEK)
            } else closeDialog()
        }
        "search" -> Choices("Search", listOf("New search") + queries + "Clear searches", ::closeDialog) {
            closeDialog()
            when (it) {
                0 -> edit = true
                queries.size + 1 -> { searches.edit().clear().apply(); queries = emptyList() }
                else -> search(queries[it-1])
            }
        }
        "browse" -> Choices("Browse", listOf("Filter movies and TV", "Popular movies", "Top rated movies",
            "Popular TV shows", "Top rated TV shows", "For you"), ::closeDialog) {
            when (it) {
                0 -> dialog = "discover"
                1 -> change(Shelf.POPULAR)
                2 -> change(Shelf.TOP)
                5 -> change(Shelf.FOR_YOU)
                else -> {
                    filter = Filters(tv = true, sort = if (it == 4) SortBy.RATING else SortBy.POPULAR)
                    page = 1
                    change(Shelf.DISCOVER)
                }
            }
        }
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
        var confirmNext by remember(movie.key) { mutableStateOf(false) }
        val watched = remember(movie.key,libraryVersion) { history.isWatched(movie) }
        val favorite = remember(movie.catalogKey,libraryVersion) { favorites.contains(movie.catalogKey) }
        fun toggleFavorite() {
            if (favorite) favorites.edit().remove(movie.catalogKey).apply()
            else favorites.edit().putString(movie.catalogKey, movie.copy(episode = null).json()).apply()
            libraryVersion++
        }
        fun stop() {
            libraryVersion++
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
        if (confirmNext && next != null) {
            val following = next!!
            UpNext(movie.name, following, { advance(true) }, { confirmNext = false; advance(false) })
            return
        }
        if (playing) {
            key(movie.key) { ProviderPlayer(movie, preferred, startAt, history,
                previous = if (previous != null) ({ advance(true, previous) }) else null,
                next = if (next != null) ({ advance(true) }) else null,
                ended = { if (next != null && autoplay) { stop(); confirmNext = true } else if (next != null) advance(false) else stop() }, onSwitch = {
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
        fun openTitle(title: Film) {
            recentId = null
            detail = title
        }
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
            SeriesBrowser(api, movie, selectedEpisode ?: last, recent, added, ::toggleSaved, favorite, ::toggleFavorite, { recommendations(movie) }, history, ::close, ::openTitle) {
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
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Action(if (favorite) "Favorited" else "Favorite", Icons.Default.Favorite, click = ::toggleFavorite)
                Action(if (watched) "Mark unwatched" else "Mark watched", Icons.Default.Check) {
                    history.record(movie, !watched)
                    libraryVersion++
                    recent = history.read()
                }
                InfoAction(api, movie, ::openTitle)
                Action("More like this", Icons.Default.Star) { recommendations(movie) }
            }
            if (shelf == Shelf.HISTORY) Action("Remove from history", Icons.Default.Delete) {
                history.forget(movie)
                libraryVersion++
                recent = history.read()
                detail = null
                selection = 0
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
    LaunchedEffect(Unit) { if (continuing == null && extraFilm == null) nav.requestFocus() }
    LaunchedEffect(loading, revision) {
        if (extraFilm != null) {
            val source = extra!!.first
            val state = homeRowStates.getValue(source)
            val index = extraRows.first { it.first == source }.second.indexOf(extraFilm)
            state.scrollToItem(index)
            withFrameNanos { }
            if (state.layoutInfo.visibleItemsInfo.any { it.index == index }) card.requestFocus()
        } else if (showRecent && continuing != null) {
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
    val home = shelf == Shelf.WEEK
    if (selected != null) FilmArt(selected)
    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 18.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
            Label("Streambert", 20)
            Spacer(Modifier.weight(1f))
            Action("Home", Icons.Default.Home, Modifier.focusRequester(nav), active = shelf == Shelf.WEEK) { change(Shelf.WEEK) }
            Action("TV shows", Icons.AutoMirrored.Filled.List, active = shelf == Shelf.SERIES) { change(Shelf.SERIES) }
            Action("Browse", Icons.Default.Star, active = shelf in listOf(Shelf.DISCOVER,Shelf.POPULAR,Shelf.TOP,Shelf.FOR_YOU,Shelf.RELATED)) { dialog = "browse" }
            Action("Library", Icons.Default.Favorite, active = shelf.local) { dialog = "library" }
            Action("Search", Icons.Default.Search, compact = true, active = shelf == Shelf.SEARCH) {
                if (queries.isEmpty()) edit = true else dialog = "search"
            }
            Action("Profiles", Icons.Default.Person, compact = true, click = profiles)
            Action("Settings", Icons.Default.Settings, compact = true) { dialog = "settings" }
        }
        Box(Modifier.then(if (home) Modifier.height(138.dp) else Modifier.weight(1f)).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            when {
                loading -> Label("Loading…", 20)
                error.isNotEmpty() -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Label(error, 17)
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Action("Retry", Icons.Default.Refresh) { change(shelf) }
                        Action("TMDB settings", Icons.Default.Settings, click = settings)
                    }
                }
                selected != null -> FilmInfo(selected, false, home)
                else -> Label(when (shelf) {
                    Shelf.SAVED -> "Save a movie or series to see it here."
                    Shelf.FAVORITES -> "Choose Favorite on a movie or series to add it here."
                    Shelf.HISTORY -> "Your recently played movies and episodes will appear here."
                    Shelf.WATCHED -> "Finish a title or choose Mark watched on its details screen."
                    Shelf.FOR_YOU -> "Watch or save a few titles to get recommendations."
                    Shelf.RELATED -> "No related titles available for this one."
                    Shelf.SEARCH -> "No matches. Try another title."
                    Shelf.DISCOVER -> "No results on this page. Try another page or change filters."
                    else -> "No titles available."
                }, 18)
            }
        }
        @Composable
        fun Posters(source: Shelf, titles: List<Film>, state: androidx.compose.foundation.lazy.LazyListState) {
            fun select(index: Int, movie: Film) {
                recentId = null
                if (source == shelf) {
                    extra = null
                    selection = index
                } else extra = source to movie
            }
            LazyRow(state = state, modifier = Modifier.fillMaxWidth().height(if (home) 146.dp else 192.dp),
                contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                itemsIndexed(titles, key = { _, movie -> movie.key }) { index, movie ->
                    val restore = if (source == shelf) extraFilm == null && index == selection
                        else extra?.first == source && movie == extraFilm
                    Card(onClick = { select(index, movie); detail = movie },
                        modifier = Modifier.width(if (home) 87.dp else 116.dp).height(if (home) 130.dp else 174.dp)
                            .then(if (restore) Modifier.focusRequester(card) else Modifier)
                            .onFocusChanged { if (it.isFocused) { select(index, movie) } },
                        border = CardDefaults.border(focusedBorder = Border(
                            BorderStroke(3.dp, Color.White), shape = RoundedCornerShape(8.dp)))) {
                        Box(Modifier.fillMaxSize().background(Color(0xff24262e)), contentAlignment = Alignment.Center) {
                            Text(movie.name, Modifier.padding(8.dp), color = Color.White, fontSize = 14.sp)
                            AsyncImage(movie.image(false), movie.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            val badge = movie.episode?.code ?: when {
                                movie.series && source != Shelf.SERIES -> "TV"
                                !movie.series && history.isWatched(movie) -> "Watched"
                                else -> null
                            }
                            if (badge != null) Box(Modifier.align(Alignment.TopStart).padding(5.dp)
                                .background(Color.Black.copy(.82f), RoundedCornerShape(4.dp)).padding(5.dp)) {
                                Label(badge, 11)
                            }
                            recent.firstOrNull { it.film.key == movie.key }?.let { progress ->
                                Box(Modifier.align(Alignment.BottomCenter)) { Progress(progress.fraction) }
                            }
                        }
                    }
                }
            }
        }
        Column(if (home) Modifier.weight(1f).verticalScroll(homeScroll) else Modifier) {
            if (showRecent) {
                Label("Continue Watching", 18)
                LazyRow(state = recentRow, modifier = Modifier.fillMaxWidth().height(116.dp),
                    contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                    itemsIndexed(cards, key = { _, item -> item.film.catalogKey }) { _, item ->
                        val movie = item.film
                        Card(onClick = { recentId = movie.catalogKey; detail = movie },
                            modifier = Modifier.size(190.dp, 98.dp)
                                .then(if (recentId == movie.catalogKey) Modifier.focusRequester(resumeCard) else Modifier)
                                .onFocusChanged { if (it.isFocused) { extra = null; recentId = movie.catalogKey } },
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Label(when (shelf) {
                    Shelf.SEARCH -> "Results for “" + query.take(35) + "”"
                    Shelf.RELATED -> "More like " + related?.name.orEmpty().take(40)
                    Shelf.DISCOVER -> filter.label.take(50) + "   ·   Page " + page
                    Shelf.WEEK -> "Trending movies"
                    else -> shelf.label
                }, 17)
                if (shelf == Shelf.DISCOVER && !loading) {
                    Action("Filters", Icons.Default.Settings) { dialog = "discover" }
                    if (page > 1) Action("Previous", Icons.AutoMirrored.Filled.KeyboardArrowLeft, compact = true) {
                        page--
                        change(Shelf.DISCOVER)
                    }
                    if (visible.isNotEmpty() && page < 500) Action("Next", Icons.AutoMirrored.Filled.KeyboardArrowRight, compact = true) {
                        page++
                        change(Shelf.DISCOVER)
                    }
                }
            }
            Posters(shelf, visible, row)
            if (home) extraRows.forEach { (source, titles) ->
                key(source) {
                    Label(if (source == Shelf.SERIES) "Trending TV shows" else source.label, 17)
                    Posters(source, titles, homeRowStates.getValue(source))
                }
            }
        }
    }
    if (edit) InputDialog(false, { edit = false }) {
        search(it)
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
