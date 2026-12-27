package tv.streambert

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
fun LiveCatalog(api: Tmdb, first: List<Film>?, settings: () -> Unit) {
    val context = LocalContext.current
    val profiles = remember { context.getSharedPreferences("profiles", 0) }
    var profile by remember { mutableStateOf(profiles.getString("active", "main") ?: "main") }
    var choosing by rememberSaveable { mutableStateOf(profiles.getBoolean("chooser", false)) }
    key(profile) {
        val scope = rememberCoroutineScope()
        val ratings = remember(api) { Ratings(RatingLookup(api), scope, RatingCache.shared(context)) }
        CompositionLocalProvider(LocalRatings provides ratings) {
            BrowseCatalog(api, first, settings, { choosing = true })
        }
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
    var libraryVersion by remember { mutableIntStateOf(0) }
    val saved = remember {
        mutableStateMapOf<String, Film>().apply {
            prefs.all.values.forEach { raw ->
                runCatching { Film.read(JSONObject(raw as String)) }.getOrNull()?.let { put(it.catalogKey, it) }
            }
        }
    }
    var detail by remember { mutableStateOf<Film?>(null) }
    var stream by remember { mutableStateOf<String?>(null) }
    val playback = remember { context.personal("playback") }
    val history = remember { WatchHistory(context.personal("movie_progress"), context.personal("viewing_history")) }
    var recent by remember { mutableStateOf(history.read()) }
    var startAt by remember { mutableIntStateOf(0) }
    var switching by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val nav = remember { CatalogNav() }
    val home = remember { HomeData(first) }
    val layout = remember { context.personal("home") }
    var enabled by remember {
        mutableStateOf(homeShelves.filter { layout.getBoolean(it.name,true) || it==Shelf.WEEK }.toSet())
    }
    val liked = remember(libraryVersion) {
        favorites.all.values.mapNotNull { raw -> runCatching { Film.read(JSONObject(raw as String)) }.getOrNull() }
            .sortedBy { it.name }
    }
    val library by produceState(LibraryHistory(),history,libraryVersion) {
        value = withContext(Dispatchers.Default) { history.snapshot() }
    }
    val journal = library.recent
    val watchlist by remember { derivedStateOf { saved.values.sortedBy { it.name } } }
    val watchedTitles = library.watched
    val watchedKeys = library.watchedKeys
    val continuing = remember(recent,libraryVersion) { history.continuing(recent) }
    val local = mapOf(Shelf.SAVED to watchlist, Shelf.FAVORITES to liked,
        Shelf.CONTINUE to continuing,
        Shelf.HISTORY to journal, Shelf.WATCHED to watchedTitles)
    LoadHome(api,home,journal,liked,watchlist,enabled)
    val rows = homeShelves.filter { it in enabled }.associateWith {
        local[it] ?: home.rows[it].orEmpty()
    }.filterValues { it.isNotEmpty() }
    val progressByKey = remember(recent) { recent.associateBy { it.film.key } }

    val pages = remember { mutableStateListOf<ExplorePage>() }
    var restored by remember { mutableStateOf<Film?>(null) }
    var autoplay by remember { mutableStateOf(playback.getBoolean("autoplay", false)) }
    fun closeDialog() { dialog = "" }
    when (dialog) {
        "settings" -> TvSettings(autoplay, {
            autoplay = !autoplay
            playback.edit().putBoolean("autoplay", autoplay).apply()
        }, settings, { dialog = "rows" }, ::closeDialog)
        "rows" -> {
            val options = homeShelves - Shelf.WEEK
            Choices("Home rows", options.map { it.heading + if (it in enabled) "   ✓" else "" },
                ::closeDialog, note="Trending movies always appears. Empty rows appear once there are titles.") {
                val row = options[it]
                enabled = if (row in enabled) enabled - row else enabled + row
                layout.edit().putBoolean(row.name,row in enabled).apply()
            }
        }
        "clear" -> Choices("Clear this profile’s history?", listOf("Cancel", "Clear history"), ::closeDialog,
            note = "This clears watched status, episode progress and Continue Watching. Your watchlist and favorites stay.") {
            if (it == 1) {
                history.clear()
                context.personal("sources").edit().clear().apply()
                libraryVersion++
                recent = emptyList()
            }
            closeDialog()
        }
    }
    val browsingHome = nav.tab == Destination.HOME && nav.expanded == null
    val source = nav.source
    val request = when {
        browsingHome || source.local || source.path.isEmpty() && source in homeShelves -> null
        source == Shelf.DISCOVER -> null
        source == Shelf.SEARCH -> Listing(source,query=nav.query.trim(),kind=nav.kind)
        else -> Listing(source)
    }
    val person = nav.person
    val related = nav.related
    // Keep the active result set and selection alive when opening details or a filmography.
    val searchFeed = remember(nav.query.trim(),nav.kind) { CatalogFeed() }
    val moreFeed = remember(nav.expanded,person,related) { CatalogFeed() }
    val feed = when {
        request == null -> null
        nav.expanded != null -> moreFeed
        else -> searchFeed
    }
    suspend fun load() {
        if (request == null || feed == null) return
        feed.load { page ->
            when {
                person != null -> CatalogPage(api.works(person).map { CatalogItem.Title(it) },false)
                related != null -> CatalogPage(api.related(related).map { CatalogItem.Title(it) },false)
                else -> api.browse(request,page)
            }
        }
    }
    LaunchedEffect(feed,request) {
        if (feed == null || feed.next != 1) return@LaunchedEffect
        if (source == Shelf.SEARCH && request?.query?.isNotEmpty() == true) delay(320)
        load()
    }

    if (stream != null) {
        BackHandler { stream = null }
        StreamPlayer(stream!!) { stream = null }
        return
    }
    if (detail != null) {
        val movie = detail!!
        // A manual backup is scoped to these details, including retries. Never
        // carry it into autoplay, another episode, or a later visit to the title.
        var preferred by remember(movie.key) { mutableStateOf<MovieProvider?>(null) }
        val autoBackups = remember { playback.getBoolean(MovieProvider.AUTO_BACKUPS, false) }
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
            val resume = progressByKey[movie.copy(episode = following).key]?.position ?: 0
            UpNext(movie, following, autoplay, resume, { advance(true) }, { confirmNext = false; advance(false) })
            return
        }
        if (playing) {
            key(movie.key) { ProviderPlayer(movie, preferred, autoBackups, startAt, history,
                previous = if (previous != null) ({ advance(true, previous) }) else null,
                next = if (next != null) ({ advance(true) }) else null,
                ended = {
                    if (episode != null) history.queueNext(movie, next)
                    stop()
                    confirmNext = next != null
                }, onSwitch = {
                stop()
                switching = true
                picking = true
            }, onExit = ::stop) }
            return
        }
        if (picking) {
            SourcePicker(preferred, autoBackups, choose = {
                preferred = it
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
        var selectedEpisode by remember(movie.catalogKey) {
            mutableStateOf(restored?.takeIf { it.catalogKey == movie.catalogKey }?.episode)
        }
        fun explore(target: ExploreTarget) {
            if (pages.size == 4) pages.removeAt(0)
            pages.add(ExplorePage(movie, target, selectedEpisode))
            detail = null
        }
        fun close() {
            if (episode != null) {
                selectedEpisode = episode
                detail = movie.copy(episode = null)
                return
            }
            restored = null
            detail = null
        }
        BackHandler { close() }
        if (movie.series && episode == null) {
            val last = continuing.firstOrNull { it.catalogKey == movie.catalogKey }?.episode
            SeriesBrowser(api, movie, selectedEpisode ?: last, recent, added, ::toggleSaved, favorite, ::toggleFavorite, { explore(ExploreTarget()) }, watchedKeys, ::close, ::explore, { selectedEpisode = it }) {
                selectedEpisode = it
                detail = movie.copy(episode = it)
            }
            return
        }
        LaunchedEffect(Unit) { back.requestFocus() }
        ArtBackdrop(movie,Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=ScreenInset,vertical=32.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Action("Back", Icons.AutoMirrored.Filled.ArrowBack, Modifier.focusProperties {
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
            }, compact = true) { close() }
            Column(Modifier.fillMaxWidth(.62f),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                if (episode == null) Kicker("Feature film")
                TitleMark(api,movie,if (episode == null) 76 else 64,if (movie.name.length > 30) 26 else 34)
                Metadata(movie)
                episode?.let { Copy(it.title,19) }
                Copy(episode?.overview?.ifBlank { movie.summary } ?: movie.summary,15,Reading,3)
                InteractiveInfo(api,movie,::explore)
            }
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
                next?.let { following ->
                    Action("Next episode   " + following.code, Icons.Default.PlayArrow) { advance(true, following) }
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
                InfoAction(api, movie, ::explore)
                Action("More like this", Icons.Default.Star) { explore(ExploreTarget()) }
            }
            if (pages.isEmpty() && nav.source == Shelf.HISTORY) Action(if (episode == null) "Remove from history"
                else "Remove this episode from history", Icons.Default.Delete) {
                history.forget(movie)
                libraryVersion++
                recent = history.read()
                detail = null
            }
            if (progress != null || continuing.any { it.key == movie.key }) Action("Remove from Continue Watching", Icons.Default.Close) {
                back.requestFocus()
                history.remove(movie)
                libraryVersion++
                recent = history.read()
            }
        }
        return
    }
    val page = pages.lastOrNull()
    if (page != null) {
        key(page) {
            ExploreBrowser(api, page, watchedKeys, progressByKey, back = {
                pages.removeAt(pages.lastIndex)
                restored = page.origin.copy(episode = page.cursor)
                detail = page.origin
            }) { restored = null; detail = it }
        }
        return
    }
    val anchor = remember { FocusRequester() }
    val entry = remember { FocusRequester() }
    BackHandler(enabled = !browsingHome) {
        if (nav.expanded != null) nav.collapse() else nav.navigate(Destination.HOME)
    }
    LaunchedEffect(nav.tab,nav.expanded) {
        if (browsingHome && rows.isEmpty()) anchor.requestFocus()
    }
    Box(Modifier.fillMaxSize().background(Ink)) {
        if (browsingHome) HomeBackdrop(nav, rows)
        Column(Modifier.fillMaxSize()) {
            Masthead(nav,anchor,if (browsingHome && (rows.isEmpty() || home.failure.isNotEmpty())) null else entry,profiles) { dialog = "settings" }
            if (browsingHome) {
                HomeScreen(api,nav,home,rows,progressByKey,watchedKeys,anchor,entry) { detail = it }
            } else if (source == Shelf.DISCOVER) {
                LiveDiscover(api,nav.discover,anchor,progressByKey,watchedKeys,entry) { detail = it }
            } else {
                val items = if (feed != null) feed.items else {
                    val titles = local[source] ?: rows[source].orEmpty()
                    when (if (nav.expanded == null) nav.sorting else 0) {
                        1 -> titles.sortedBy { it.name.lowercase() }
                        2 -> titles.sortedByDescending { it.year }
                        else -> titles
                    }.map { CatalogItem.Title(it) }
                }
                GridScreen(api,nav,items,feed,::load,watchedKeys,progressByKey,queries,{
                    searches.edit().clear().apply()
                    queries = emptyList()
                },{ dialog = "clear" }, masthead=anchor, entry=entry) { item ->
                    if (source == Shelf.SEARCH && nav.query.isNotBlank()) {
                        queries = recentSearches(queries,nav.query)
                        val editor = searches.edit().clear()
                        queries.forEachIndexed { i,value -> editor.putString(i.toString(),value) }
                        editor.apply()
                    }
                    nav.returnTo = item.key
                    when (item) {
                        is CatalogItem.Title -> detail = item.film
                        is CatalogItem.Person -> {
                            nav.person = item.person
                            nav.expanded = Shelf.RELATED
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeBackdrop(nav: CatalogNav, rows: Map<Shelf,List<Film>>) {
    val row = nav.homeSource?.takeIf { it in rows } ?: rows.keys.firstOrNull()
    val titles = rows[row] ?: return
    val hero = titles.getOrNull(nav.homeIndex(row,titles)) ?: return
    // Reuse the composed artwork and gradients while the foreground scrolls.
    val context = LocalContext.current
    val cacheLayer = remember(context) {
        val display = context.resources.displayMetrics
        display.widthPixels.toLong() * display.heightPixels <= 1920L * 1080 &&
            !context.getSystemService(android.app.ActivityManager::class.java).isLowRamDevice
    }
    val area = Modifier.fillMaxWidth().fillMaxHeight(.69f)
    ArtBackdrop(hero,if (cacheLayer) area.graphicsLayer {
        compositingStrategy = CompositingStrategy.Offscreen
    } else area, home = true)
}
