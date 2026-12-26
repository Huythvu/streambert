package tv.streambert

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.tv.material3.*
import coil.compose.AsyncImage
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withPermit

internal class HomeData(first: List<Film>?) {
    val rows = mutableStateMapOf<Shelf,List<Film>>().apply {
        if (!first.isNullOrEmpty()) put(Shelf.WEEK,first)
    }
    var failure by mutableStateOf("")
    var refresh by mutableIntStateOf(0)
    val catalogs = mutableStateMapOf<Cinemeta,List<CatalogScore>>()
    var reason by mutableStateOf("")
}

// Network connectivity can come up a few seconds after the TV launches the app.
internal suspend fun loadShelf(source: Shelf, fetch: () -> List<Film>): List<Film> {
    for (attempt in 0..2) {
        try {
            return withContext(Dispatchers.IO) { fetch() }
        } catch (e: java.io.IOException) {
            if (source != Shelf.WEEK || e is DiscoveryError || attempt == 2) throw e
            delay(1200L * (attempt + 1))
        }
    }
    return emptyList()
}

@Composable
internal fun LoadHome(api: Tmdb, home: HomeData, history: List<Film>, liked: List<Film>,
                      saved: List<Film>, enabled: Set<Shelf>) {
    val ratings = LocalRatings.current
    val slots = remember { kotlinx.coroutines.sync.Semaphore(2) }
    for (catalog in Cinemeta.entries) {
        LaunchedEffect(catalog,home.refresh,catalog.shelf in enabled) {
            if (catalog.shelf !in enabled || catalog in home.catalogs) return@LaunchedEffect
            try {
                val batch = slots.withPermit { withContext(Dispatchers.IO) { catalog.fetch() } }
                ratings.prime(batch)
                home.catalogs[catalog] = batch
                home.rows[catalog.shelf] = catalog.row(batch)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // Optional catalogs must never hold up the TMDB rows.
            }
        }
    }
    LaunchedEffect(home.refresh, enabled) {
        home.failure = ""
        for (source in listOf(Shelf.WEEK,Shelf.SERIES,Shelf.NEW,Shelf.TOP)) {
            if ((source != Shelf.WEEK && source !in enabled) || !home.rows[source].isNullOrEmpty()) continue
            try {
                home.rows[source] = loadShelf(source) { api.movies(source) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (source == Shelf.WEEK) home.failure = friendlyError(e)
            }
        }
    }
    val seeds = listOfNotNull(history.firstOrNull(), liked.firstOrNull(), saved.firstOrNull()) +
        history + liked + saved
    val distinct = seeds.distinctBy { it.catalogKey }
    val last = history.firstOrNull()
    val keys = distinct.map { it.catalogKey }
    var lists by remember(keys,last?.catalogKey,enabled) { mutableStateOf(emptyList<List<Film>>()) }
    LaunchedEffect(keys,last?.catalogKey,enabled) {
        home.reason = last?.name.orEmpty()
        if (distinct.isEmpty() || (Shelf.FOR_YOU !in enabled && Shelf.BECAUSE !in enabled)) return@LaunchedEffect
        delay(700)
        lists = distinct.take(if (Shelf.FOR_YOU in enabled) 3 else 1).map { seed ->
            async(Dispatchers.IO) {
                try { api.related(seed) }
                catch (e: Exception) { if (e is CancellationException) throw e else emptyList() }
            }
        }.awaitAll()
    }
    LaunchedEffect(lists, keys, last?.catalogKey, enabled, home.catalogs.size) {
        val scores = home.catalogs.values.flatten().filterNot { it.film.anime }.mapNotNull { entry ->
            entry.score?.let { entry.film.catalogKey to it.value }
        }.toMap()
        val mixed = (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }
        val picks = if (Shelf.FOR_YOU in enabled) rankPicks(mixed,keys.toSet(),scores).take(20) else emptyList()
        home.rows[Shelf.FOR_YOU] = picks
        val shown = picks.take(8).map { it.catalogKey }
        home.rows[Shelf.BECAUSE] = if (last == null || Shelf.BECAUSE !in enabled) emptyList()
            else rankPicks(lists.firstOrNull().orEmpty(),(keys+shown).toSet(),scores)
    }
}

@Composable
internal fun HomeScreen(api: Tmdb, nav: CatalogNav, home: HomeData, rows: Map<Shelf,List<Film>>,
                       recent: Map<String,WatchProgress>, watched: Set<String>, open: (Film) -> Unit) {
    val source = nav.homeSource?.takeIf { it in rows } ?: rows.keys.firstOrNull()
    val titles = rows[source].orEmpty()
    val index = nav.homeIndex(source,titles)
    val film = titles.getOrNull(index)
    val focus = remember { FocusRequester() }
    val rowIndex = rows.keys.indexOf(source).coerceAtLeast(0)
    val scroll = rememberLazyListState(rowIndex)
    val scope = rememberCoroutineScope()
    var restore by remember { mutableStateOf(true) }
    // A faster optional feed can arrive before Trending. Keep the focused row
    // visible if other rows are inserted above it during startup.
    LaunchedEffect(rowIndex) {
        if (source != null && (restore || scroll.layoutInfo.visibleItemsInfo.none { it.index == rowIndex }))
            scroll.scrollToItem(rowIndex)
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth(.56f).height(198.dp).padding(start=37.dp,bottom=12.dp),
            verticalArrangement=Arrangement.spacedBy(7.dp,Alignment.CenterVertically)) {
            if (film != null) {
                Kicker(if (source == Shelf.CONTINUE) "Continue watching" else source!!.heading)
                TitleMark(api,film,57,if (film.name.length > 27) 22 else 33)
                Metadata(film)
                Copy(film.episode?.overview?.ifBlank { film.summary } ?: film.summary,14,Color(0xffe0e1e6),if (film.name.length > 27) 2 else 3)
                if (home.failure.isNotEmpty()) Chip("Retry trending movies") { home.refresh++ }
            } else if (home.failure.isNotEmpty()) {
                Copy(home.failure,15,lines=2)
                Chip("Try again") { home.refresh++ }
            } else {
                Skeleton(.36f,12)
                Skeleton(.83f,43)
                Skeleton(.55f,15)
                Skeleton(.95f,14)
            }
        }
        if (rows.isEmpty() && home.failure.isEmpty()) {
            Box(Modifier.padding(horizontal=30.dp)) { PosterSkeletons(7) }
        }
        LazyColumn(Modifier.weight(1f),state=scroll,verticalArrangement=Arrangement.spacedBy(14.dp)) {
            items(rows.keys.toList(), key = { it.name }) { row ->
                val items = rows.getValue(row)
                Column {
                    val wide = row == Shelf.CONTINUE
                    val position = nav.homeIndex(row,items)
                    val state = rememberLazyListState(if (row == source) (position-2).coerceAtLeast(0) else 0)
                    Row(Modifier.fillMaxWidth().padding(horizontal=37.dp),verticalAlignment=Alignment.CenterVertically) {
                        Copy(if (row == Shelf.BECAUSE) "Because you watched " + home.reason else row.heading,
                            18,weight=FontWeight.Bold,modifier=Modifier.widthIn(max=700.dp))
                        Spacer(Modifier.weight(1f))
                        Copy(if (row == source) "${index+1}   /   ${items.size}" else "",12,Muted,modifier=Modifier.padding(5.dp))
                    }
                    val width = if (wide) 218 else 120
                    val height = if (wide) 122 else 180
                    LazyRow(Modifier.fillMaxWidth().height((height+16).dp),state=state,
                        contentPadding=PaddingValues(horizontal=37.dp,vertical=8.dp),
                        horizontalArrangement=Arrangement.spacedBy(13.dp)) {
                        itemsIndexed(items,key={ _, item -> item.key }) { i, item ->
                            // Lazy rows may mount several frames after the catalog arrives.
                            // Request focus only while the matching card is attached.
                            if (restore && row == source && i == index) LaunchedEffect(item.key,rowIndex) {
                                if (source != Shelf.CONTINUE && Shelf.WEEK !in rows && home.failure.isEmpty())
                                    delay(600)
                                withFrameNanos { }
                                focus.requestFocus()
                                restore = false
                            }
                            Poster(CatalogItem.Title(item),Modifier.size(width.dp,height.dp)
                                .then(if (row == source && i == index) Modifier.focusRequester(focus) else Modifier),
                                recent[item.key], !item.series && item.catalogKey in watched, wide, focus={
                                    nav.homeSource = row
                                    nav.positions[row] = i
                                    nav.homeKeys[row] = item.catalogKey
                                    if (row == rows.keys.first() && scroll.canScrollBackward) scope.launch { scroll.scrollToItem(0) }
                                }) { open(item) }
                        }
                        item { Chip("See all  ›", Modifier.size(width.dp,height.dp)) { nav.expanded = row } }
                    }
                }
            }
        }
    }
}
