package tv.streambert

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.tv.material3.*
import coil.compose.AsyncImage
import kotlinx.coroutines.*
import androidx.compose.ui.input.key.*

@OptIn(ExperimentalCoroutinesApi::class)
private val seasonIo = Dispatchers.IO.limitedParallelism(2)

internal suspend fun previewEpisodes(season: Int, immediate: Boolean, fetch: (Int) -> List<Episode>): List<Episode> {
    if (!immediate) delay(260)
    return runInterruptible(seasonIo) { fetch(season) }
}

@Composable
internal fun SeriesBrowser(api: Tmdb, show: Film, initial: Episode?, history: List<WatchProgress>,
                  saved: Boolean, toggleSaved: () -> Unit, favorite: Boolean, toggleFavorite: () -> Unit,
                  related: () -> Unit, watchedKeys: Set<String>, close: () -> Unit, explore: (ExploreTarget) -> Unit,
                  highlight: (Episode) -> Unit, open: (Episode) -> Unit) {
    var seasons by remember { mutableStateOf(emptyList<Season>()) }
    var season by remember { mutableStateOf<Int?>(null) }
    var episodes by remember { mutableStateOf(emptyList<Episode>()) }
    var error by remember { mutableStateOf("") }
    var revision by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    val back = remember { FocusRequester() }
    val activeTab = remember { FocusRequester() }
    val cursors = remember { mutableMapOf<Int,Int>().apply { initial?.let { put(it.season,it.number) } } }
    var enter by remember { mutableStateOf(true) }
    var onBack by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf<Int?>(null) }
    val list = rememberLazyListState()
    val tabs = rememberLazyListState()
    val resume = remember(history, show.id) {
        history.filter { it.film.catalogKey == show.catalogKey }.associateBy { it.film.episode?.code }
    }
    LaunchedEffect(Unit) { back.requestFocus() }
    LaunchedEffect(revision) {
        if (seasons.isNotEmpty()) return@LaunchedEffect
        loading = true
        error = ""
        try {
            seasons = withContext(Dispatchers.IO) { api.seasons(show.id) }
            val index = seasons.indexOfFirst { it.number == initial?.season }.coerceAtLeast(0)
            if (seasons.isEmpty()) loading = false
            else {
                season = seasons[index].number
                tabs.scrollToItem(index)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            loading = false
            error = friendlyError(e)
        }
    }
    LaunchedEffect(season,revision) {
        val requested = season ?: return@LaunchedEffect
        error = ""
        if (shown == requested) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        try {
            val result = previewEpisodes(requested,enter) { api.episodes(show.id,it) }
            ensureActive()
            if (season != requested) return@LaunchedEffect
            episodes = result
            shown = requested
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            ensureActive()
            error = friendlyError(e)
        } finally { if (isActive && season == requested) loading = false }
    }
    val ready = !loading && season == shown && episodes.isNotEmpty()
    val index = remember(shown,episodes,enter) {
        episodes.indexOfFirst { it.number == cursors[shown] }.coerceAtLeast(0)
    }
    LaunchedEffect(ready,shown,enter) {
        if (ready) list.scrollToItem(index)
        else if (!loading) enter = false
    }
    Box(Modifier.fillMaxSize().background(Ink)) {
        AsyncImage(show.image(true),null,Modifier.fillMaxWidth(.7f).height(315.dp),
            contentScale=ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
            0f to Ink.copy(.52f),.36f to Color.Transparent,.67f to Ink))
            .background(Brush.verticalGradient(0f to Ink.copy(.15f),.17f to Ink.copy(.22f),.53f to Ink,.95f to Ink)))
    }
    Row(Modifier.fillMaxSize().padding(28.dp),
        horizontalArrangement = Arrangement.spacedBy(30.dp)) {
        Column(Modifier.weight(.49f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Action("Back", Icons.AutoMirrored.Filled.ArrowBack, Modifier.focusRequester(back).onFocusChanged {
                if (onBack && !it.isFocused) enter = false
                onBack = it.isFocused
            }, compact = true, click = close)
            Spacer(Modifier.height(47.dp))
            TitleMark(api,show,64,28)
            val count = seasons.count { it.number > 0 }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ScoreLabel(show)
                Label(listOf("TV series", show.year, when (count) {
                0 -> ""
                1 -> "1 season"
                else -> "$count seasons"
            })
                .filter { it.isNotBlank() }.joinToString("   •   "), 14)
            }
            Text(show.summary, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 3,
                overflow = TextOverflow.Ellipsis, color = Color.White.copy(.84f))
            InteractiveInfo(api,show,explore)
            Row(horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                Action(if (saved) "Saved" else "Watchlist", if (saved) Icons.Default.Check else Icons.Default.Add, click = toggleSaved)
                Action(if (favorite) "Favorited" else "Favorite", Icons.Default.Favorite, click = toggleFavorite)
            }
            Row(horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                InfoAction(api,show,explore)
                Action("More like this",Icons.Default.Star,click=related)
            }
        }
        Column(Modifier.weight(.51f).fillMaxHeight().background(Color(0xe611151d),RoundedCornerShape(18.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LazyRow(state = tabs, horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(6.dp)) {
                items(seasons, key = { it.number }) { tab ->
                    fun enterSeason() {
                        enter = true
                        if (error.isNotEmpty()) { loading = true; revision++ }
                    }
                    val selected = season == tab.number
                    Chip(tab.name,Modifier.then(if (selected) Modifier.focusRequester(activeTab) else Modifier)
                        .onFocusChanged {
                            if (it.isFocused && season != tab.number) {
                                enter = false
                                loading = true
                                season = tab.number
                            }
                        }.onPreviewKeyEvent {
                            if (it.key != Key.DirectionDown) false
                            else {
                                if (it.type == KeyEventType.KeyDown) enterSeason()
                                true
                            }
                        },active = selected) { enterSeason() }
                }
            }
            when {
                loading -> Label("Loading episodes…", 17)
                error.isNotEmpty() -> {
                    Label(error, 16)
                    Action("Retry", Icons.Default.Refresh) { back.requestFocus(); enter = true; loading = true; revision++ }
                }
                episodes.isEmpty() -> Label("No episodes available yet.", 16)
                ready -> LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(9.dp),
                    verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    itemsIndexed(episodes, key = { _, e -> e.code }) { i, e ->
                        val progress = resume[e.code]
                        val watched = remember(show.id,e.code) { show.copy(episode = e).key } in watchedKeys
                        val focus = remember { FocusRequester() }
                        if (enter && i == index) LaunchedEffect(e.code) {
                            if (enter && shown == season) {
                                focus.requestFocus()
                                enter = false
                            }
                        }
                        Card(onClick = { if (!e.upcoming) open(e) },
                            modifier = Modifier.fillMaxWidth().focusRequester(focus)
                                .onFocusChanged {
                                    if (it.isFocused) {
                                        cursors[e.season] = e.number
                                        highlight(e)
                                    }
                                }.focusProperties { if (i == 0) up = activeTab },
                            scale = CardDefaults.scale(focusedScale = 1.02f),
                            border = CardDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Color.White),
                                shape = RoundedCornerShape(8.dp)))) {
                            Row(Modifier.fillMaxWidth().background(Color(0xff1a1e27)).padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                                Box(Modifier.size(101.dp, 62.dp).background(Color.Black)) {
                                    AsyncImage(e.still?.let { "https://image.tmdb.org/t/p/w300$it" } ?: show.image(true),
                                        null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                    if (progress != null) Box(Modifier.align(Alignment.BottomCenter)) { Progress(progress.fraction) }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("${e.number}.  ${e.title}", fontWeight = FontWeight.Bold, color = Color.White,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 16.sp)
                                    Text(e.overview, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        fontSize = 13.sp, lineHeight = 16.sp, color = Color.LightGray)
                                    val info = when {
                                        e.upcoming -> "Airs " + e.airDate
                                        progress != null -> "${progress.remainingMinutes} min left"
                                        watched -> "Watched"
                                        e.runtime > 0 -> "${e.runtime} min"
                                        else -> e.airDate
                                    }
                                    if (info.isNotBlank()) Label(info, 12, false)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
