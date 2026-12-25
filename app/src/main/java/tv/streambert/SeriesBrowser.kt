package tv.streambert

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.tv.material3.*
import coil.compose.AsyncImage
import kotlinx.coroutines.*

@Composable
fun SeriesBrowser(api: Tmdb, show: Film, initial: Episode?, history: List<WatchProgress>,
                  saved: Boolean, toggleSaved: () -> Unit, favorite: Boolean, toggleFavorite: () -> Unit,
                  related: () -> Unit, historyStore: WatchHistory, close: () -> Unit, openTitle: (Film) -> Unit, open: (Episode) -> Unit) {
    var seasons by remember { mutableStateOf(emptyList<Season>()) }
    var season by remember { mutableStateOf<Int?>(null) }
    var episodes by remember { mutableStateOf(emptyList<Episode>()) }
    var error by remember { mutableStateOf("") }
    var revision by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    val back = remember { FocusRequester() }
    val first = remember { FocusRequester() }
    val list = rememberLazyListState()
    val tabs = rememberLazyListState()
    val resume = remember(history, show.id) {
        history.filter { it.film.catalogKey == show.catalogKey }.associateBy { it.film.episode?.code }
    }
    LaunchedEffect(Unit) { back.requestFocus() }
    LaunchedEffect(revision) {
        loading = true
        error = ""
        episodes = emptyList()
        try {
            if (seasons.isEmpty()) seasons = withContext(Dispatchers.IO) { api.seasons(show.id) }
            val chosen = season ?: seasons.firstOrNull { it.number == initial?.season }?.number
                ?: seasons.firstOrNull()?.number ?: return@LaunchedEffect
            season = chosen
            if (revision == 0) tabs.scrollToItem(seasons.indexOfFirst { it.number == chosen })
            episodes = withContext(Dispatchers.IO) { api.episodes(show.id, chosen) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            error = friendlyError(e)
        } finally { if (isActive) loading = false }
    }
    val index = episodes.indexOfFirst { it.season == initial?.season && it.number == initial.number }.coerceAtLeast(0)
    LaunchedEffect(loading, revision) {
        if (!loading && episodes.isNotEmpty()) {
            list.scrollToItem(index)
            withFrameNanos { }
            if (list.layoutInfo.visibleItemsInfo.any { it.index == index }) first.requestFocus()
        }
    }
    FilmArt(show)
    Row(Modifier.fillMaxSize().background(Color.Black.copy(.42f)).padding(32.dp),
        horizontalArrangement = Arrangement.spacedBy(30.dp)) {
        Column(Modifier.weight(.39f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(15.dp)) {
            Action("Back", Icons.AutoMirrored.Filled.ArrowBack, Modifier.focusRequester(back), compact = true, click = close)
            Text(show.name, color = Color.White, fontWeight = FontWeight.Black, fontSize = 31.sp,
                lineHeight = 35.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Label(listOf("TV series", show.year, when (seasons.size) {
                0 -> ""
                1 -> "1 season"
                else -> "${seasons.size} seasons"
            })
                .filter { it.isNotBlank() }.joinToString("   •   "), 14)
            Text(show.summary, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 7,
                overflow = TextOverflow.Ellipsis, color = Color.White.copy(.84f))
            Action(if (saved) "Saved" else "Watchlist", if (saved) Icons.Default.Check else Icons.Default.Add, click = toggleSaved)
            Action(if (favorite) "Favorited" else "Favorite", Icons.Default.Favorite, click = toggleFavorite)
            InfoAction(api, show, openTitle)
            Action("More like this", Icons.Default.Star, click = related)
        }
        Column(Modifier.weight(.61f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LazyRow(state = tabs, horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(6.dp)) {
                items(seasons, key = { it.number }) { tab ->
                    Action(tab.name, if (season == tab.number) Icons.Default.Check else Icons.AutoMirrored.Filled.List,
                        active = season == tab.number) {
                        season = tab.number
                        loading = true
                        revision++
                    }
                }
            }
            when {
                loading -> Label("Loading episodes…", 17)
                error.isNotEmpty() -> {
                    Label(error, 16)
                    Action("Retry", Icons.Default.Refresh) { loading = true; revision++ }
                }
                episodes.isEmpty() -> Label("No episodes available yet.", 16)
                else -> LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(9.dp),
                    verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    itemsIndexed(episodes, key = { _, e -> e.code }) { i, e ->
                        val progress = resume[e.code]
                        val watched = remember(e.code) { historyStore.isWatched(show.copy(episode = e)) }
                        Card(onClick = { if (!e.upcoming) open(e) },
                            modifier = Modifier.fillMaxWidth().then(if (i == index) Modifier.focusRequester(first) else Modifier),
                            scale = CardDefaults.scale(focusedScale = 1.02f),
                            border = CardDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Color.White),
                                shape = RoundedCornerShape(8.dp)))) {
                            Row(Modifier.fillMaxWidth().background(Color(0xff17191f)).padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                                Box(Modifier.size(124.dp, 72.dp).background(Color.Black)) {
                                    AsyncImage(e.still?.let { "https://image.tmdb.org/t/p/w300$it" } ?: show.image(true),
                                        null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                    if (progress != null) Box(Modifier.align(Alignment.BottomCenter)) { Progress(progress.fraction) }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("${e.number}.  ${e.title}", fontWeight = FontWeight.Bold, color = Color.White,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 16.sp)
                                    Text(e.overview, maxLines = 2, overflow = TextOverflow.Ellipsis,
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
