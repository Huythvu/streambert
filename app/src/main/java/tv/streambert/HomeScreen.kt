package tv.streambert

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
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
    val distinct = remember(history,liked,saved) {
        (listOfNotNull(history.firstOrNull(), liked.firstOrNull(), saved.firstOrNull()) +
            history + liked + saved).distinctBy { it.catalogKey }
    }
    val last = history.firstOrNull()
    val keys = remember(distinct) { distinct.map { it.catalogKey } }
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

// The vertical list follows category changes only. A poster gaining focus
// still needs the platform's normal horizontal scrolling inside its row.
@OptIn(ExperimentalFoundationApi::class)
private object HomeVerticalScroll : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeRows(modifier: Modifier, scroll: LazyListState, shelves: List<Shelf>,
                     content: @Composable (Shelf) -> Unit) {
    val horizontal = LocalBringIntoViewSpec.current
    CompositionLocalProvider(LocalBringIntoViewSpec provides HomeVerticalScroll) {
        LazyColumn(modifier, state = scroll, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items(shelves, key = { it.name }) { shelf ->
                CompositionLocalProvider(LocalBringIntoViewSpec provides horizontal) {
                    // Reserve space below the last shelf so it can align like every other row.
                    Column(if (shelf == shelves.last()) Modifier.fillParentMaxHeight() else Modifier) {
                        content(shelf)
                    }
                }
            }
        }
    }
}

// Recalculate the remaining distance as offscreen rows are measured. Continue
// Watching has shorter cards than the poster rows, especially noticeable on Up.
private suspend fun LazyListState.glideToShelf(index: Int) = scroll {
    val layout = LazyLayoutScrollScope(this@glideToShelf, this)
    var previous = 0f
    animate(0f, 1f, animationSpec = tween(220, easing = FastOutSlowInEasing)) { progress, _ ->
        if (progress > previous) {
            val fraction = (progress - previous) / (1f - previous)
            scrollBy(layout.calculateDistanceTo(index) * fraction)
            previous = progress
        }
    }
}

@Composable
internal fun HomeScreen(api: Tmdb, nav: CatalogNav, home: HomeData, rows: Map<Shelf,List<Film>>,
                       recent: Map<String,WatchProgress>, watched: Set<String>,
                       anchor: FocusRequester, entry: FocusRequester, open: (Film) -> Unit) {
    val source = nav.homeSource?.takeIf { it in rows } ?: rows.keys.firstOrNull()
    val focus = remember { FocusRequester() }
    val rowIndex = rows.keys.indexOf(source).coerceAtLeast(0)
    val scroll = rememberLazyListState(rowIndex)
    var restore by remember { mutableStateOf(true) }
    var lastShelf by remember { mutableStateOf(source) }
    // A new focus target cancels an unfinished glide. Horizontal movement
    // keeps the same keys, so it never restarts vertical scrolling.
    LaunchedEffect(source,rowIndex) {
        val previous = lastShelf
        lastShelf = source
        if (source == null) return@LaunchedEffect
        if (restore || previous == null || previous == source || previous !in rows) {
            scroll.scrollToItem(rowIndex)
        } else {
            scroll.glideToShelf(rowIndex)
        }
    }
    Column(Modifier.fillMaxSize()) {
        HomeHeader(api,nav,home,source,rows[source].orEmpty())
        if (rows.isEmpty() && home.failure.isEmpty()) {
            Box(Modifier.padding(horizontal=30.dp)) { PosterSkeletons(7) }
        }
        HomeRows(Modifier.weight(1f),scroll,rows.keys.toList()) { row ->
            val items = rows.getValue(row)
            val wide = row == Shelf.CONTINUE
            val top = row == rows.keys.first()
            // Only observe each poster's own selection, not every horizontal move.
            var seeAll by remember { mutableStateOf(false) }
            val topEdge = if (top && home.failure.isEmpty()) Modifier.focusProperties { up = anchor } else Modifier
            val initial = remember { if (row == source) (nav.homeIndex(row,items)-2).coerceAtLeast(0) else 0 }
            val state = rememberLazyListState(initial)
            Row(Modifier.fillMaxWidth().padding(horizontal=ScreenInset),verticalAlignment=Alignment.CenterVertically) {
                Copy(if (row == Shelf.BECAUSE) "Because you watched " + home.reason else row.heading,
                    18,weight=FontWeight.Bold,modifier=Modifier.widthIn(max=700.dp))
                Spacer(Modifier.weight(1f))
                if (row == source) HomeCounter(nav,row,items)
            }
            val width = if (wide) 230 else 136
            val height = if (wide) 129 else 204
            LazyRow(Modifier.fillMaxWidth().height((height+16).dp),state=state,
                contentPadding=PaddingValues(horizontal=ScreenInset,vertical=8.dp),
                horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                itemsIndexed(items,key={ _, item -> item.key }) { i, item ->
                    val target = restore && row == source && i == nav.homeIndex(row,items)
                    if (target) LaunchedEffect(item.key,rowIndex) {
                        if (source != Shelf.CONTINUE && Shelf.WEEK !in rows && home.failure.isEmpty())
                            delay(600)
                        withFrameNanos { }
                        focus.requestFocus()
                        restore = false
                    }
                    val current = top && remember(row, i, items) {
                        derivedStateOf { !seeAll && nav.homeIndex(row,items) == i }
                    }.value
                    Poster(remember(item) { CatalogItem.Title(item) },Modifier.size(width.dp,height.dp)
                        .then(topEdge)
                        .then(if (current) Modifier.focusRequester(entry) else Modifier)
                        .then(if (target) Modifier.focusRequester(focus) else Modifier),
                        recent[item.key], !item.series && item.catalogKey in watched, wide, focus={
                            seeAll = false
                            nav.homeSource = row
                            nav.positions[row] = i
                            nav.homeKeys[row] = item.catalogKey
                        }) { open(item) }
                }
                item { Chip("See all  ›", Modifier.size(width.dp,height.dp).then(topEdge)
                    .then(if (top && seeAll) Modifier.focusRequester(entry) else Modifier).onFocusChanged {
                    if (it.isFocused) { seeAll = true; nav.homeSource = row }
                }) { nav.expanded = row } }
            }
        }
    }
}

// Only these labels and the backdrop need to read horizontal navigation state.
@Composable
private fun HomeCounter(nav: CatalogNav, row: Shelf, titles: List<Film>) {
    Copy("${nav.homeIndex(row,titles)+1}   /   ${titles.size}",12,Muted,modifier=Modifier.padding(5.dp))
}

@Composable
private fun HomeHeader(api: Tmdb, nav: CatalogNav, home: HomeData, source: Shelf?, titles: List<Film>) {
    val film = titles.getOrNull(nav.homeIndex(source,titles))
    Column(Modifier.fillMaxWidth(.53f).height(192.dp).padding(start=ScreenInset,bottom=8.dp),
        verticalArrangement=Arrangement.spacedBy(7.dp,Alignment.CenterVertically)) {
        if (film != null) {
            if (source == Shelf.CONTINUE) Kicker("Continue watching")
            TitleMark(api,film,if (source == Shelf.CONTINUE) 60 else 77,if (film.name.length > 27) 22 else 33)
            Metadata(film)
            Copy(film.episode?.overview?.ifBlank { film.summary } ?: film.summary,14,Reading,2)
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
}
