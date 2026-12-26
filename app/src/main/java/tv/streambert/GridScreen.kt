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

import androidx.compose.foundation.lazy.grid.*
import androidx.compose.ui.input.key.*
import androidx.activity.compose.BackHandler

@Composable
internal fun ExtraInfo(api: Tmdb, film: Film, compact: Boolean = false) {
    var data by remember(film.catalogKey) { mutableStateOf<TitleDetails?>(null) }
    LaunchedEffect(film.catalogKey) {
        delay(if (compact) 400 else 120)
        try { data = withContext(Dispatchers.IO) { api.details(film) } }
        catch (e: Exception) { if (e is CancellationException) throw e }
    }
    val info = data ?: return
    if (info.info.isNotBlank()) Copy(info.info,13,Muted,if (compact) 2 else 1)
    val cast = info.links.filterNot { it.collection }.take(3).joinToString("   ·   ") { it.name }
    if (cast.isNotBlank()) Copy(cast,13,Color(0xffe6e8ed),if (compact) 2 else 1)
}

@Composable
private fun SidePreview(api: Tmdb, item: CatalogItem) {
    val film = (item as? CatalogItem.Title)?.film
    Column(Modifier.width(253.dp).fillMaxHeight().clip(RoundedCornerShape(13.dp)).background(SurfaceTone)) {
        Box(Modifier.fillMaxWidth().height(152.dp)) {
            AsyncImage(film?.image(true) ?: item.image,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.4f to Color.Transparent,1f to SurfaceTone)))
        }
        Column(Modifier.padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Copy(item.name,21,lines=2,weight=FontWeight.Bold)
            if (film != null) {
                Metadata(film)
                Copy(film.episode?.overview?.ifBlank { film.summary } ?: film.summary,13,Muted,4)
                ExtraInfo(api,film,true)
            } else Copy("View filmography",14,Muted)
        }
    }
}

@Composable
private fun FilterBar(api: Tmdb, nav: CatalogNav, focus: FocusRequester) {
    var field by remember { mutableIntStateOf(0) }
    val f = nav.filters
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip(if (f.tv) "TV shows  ▾" else "Movies  ▾",Modifier.focusRequester(focus),true) { field = 1 }
        Chip(f.sort.title + "  ▾") { field = 5 }
        Chip((f.genre?.title ?: "All genres") + "  ▾") { field = 2 }
        Chip((f.year?.toString() ?: "Any year") + "  ▾") { field = 3 }
        Chip((if (f.score == 0) "Any rating" else "TMDB ${f.score}+") + "  ▾") { field = 4 }
        if (f != Filters()) Chip("Reset",flat=true) { nav.filters = Filters() }
    }
    if (field > 0) DiscoverMenu(api,f,field,{ field = 0 }) {
        nav.filters = it
        field = 0
    }
}

@Composable
internal fun GridScreen(api: Tmdb, nav: CatalogNav, items: List<CatalogItem>, feed: CatalogFeed?,
                        load: suspend () -> Unit, history: WatchHistory, progress: Map<String,WatchProgress>,
                        queries: List<String>, clearSearch: () -> Unit, clearHistory: () -> Unit,
                        open: (CatalogItem) -> Unit) {
    val search = nav.tab == Destination.SEARCH && nav.expanded == null
    val library = nav.tab == Destination.LIBRARY && nav.expanded == null
    val first = remember { FocusRequester() }
    val target = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val cols = 5
    val pageId = nav.expanded?.name ?: nav.tab.name
    var inGrid by remember { mutableStateOf(false) }
    val selectedId = nav.selected[pageId]
    fun focusKey(item: CatalogItem) = (item as? CatalogItem.Title)?.film?.catalogKey ?: item.key
    val index = items.indexOfFirst { focusKey(it) == selectedId }.coerceAtLeast(0)
    val selected = items.getOrNull(index)
    var genre by remember { mutableStateOf(false) }
    var restore by remember(pageId) { mutableStateOf(nav.returnTo != null || nav.expanded != null) }
    val grid = key(feed,nav.source,nav.sorting) {
        rememberLazyGridState(if (restore) (index/cols)*cols else 0)
    }
    BackHandler(enabled = inGrid && grid.firstVisibleItemIndex > 0) {
        scope.launch {
            grid.scrollToItem(0)
            first.requestFocus()
        }
    }
    LaunchedEffect(pageId) {
        if (nav.expanded == null && !restore) first.requestFocus()
    }
    LaunchedEffect(pageId,items.isNotEmpty(),feed?.error,feed?.more) {
        if (restore && items.isNotEmpty()) {
            grid.scrollToItem(index)
            withFrameNanos { }
            if (grid.layoutInfo.visibleItemsInfo.any { it.index == index }) target.requestFocus()
            restore = false
            nav.returnTo = null
        } else if (restore && (feed == null || !feed.more || feed.error.isNotEmpty())) {
            first.requestFocus()
            restore = false
            nav.returnTo = null
        }
    }
    LaunchedEffect(feed,feed?.next,grid) {
        if (feed == null || !feed.more || feed.next == 1 || feed.error.isNotEmpty()) return@LaunchedEffect
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }.collect { last ->
            if (last >= feed.items.size - cols && !feed.loading && feed.more && feed.error.isEmpty()) load()
        }
    }
    if (genre) DiscoverMenu(api,nav.filters,2,{ genre=false }) {
        genre=false
        nav.filters = it
        nav.navigate(Destination.DISCOVER)
    }
    Column(Modifier.fillMaxSize().padding(horizontal=34.dp).padding(top=7.dp,bottom=15.dp)
        .onPreviewKeyEvent {
            if (!search) return@onPreviewKeyEvent false
            val query = searchKey(nav.query,it.nativeKeyEvent) ?: return@onPreviewKeyEvent false
            if (inGrid) first.requestFocus()
            nav.type(query)
            true
        },verticalArrangement=Arrangement.spacedBy(12.dp)) {
        when {
            nav.expanded != null -> Row(verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                Chip("‹  Back",Modifier.focusRequester(first)) { nav.collapse() }
                Copy(nav.person?.name ?: nav.related?.let { "More like " + it.name } ?: nav.source.heading,22,weight=FontWeight.Bold)
            }
            search -> Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Row(Modifier.width(262.dp),verticalAlignment=Alignment.CenterVertically) {
                    Icon(Icons.Default.Search,"Search",tint=Accent)
                    Spacer(Modifier.width(9.dp))
                    Copy(nav.query.takeLast(20).ifEmpty { "Search" },21,weight=FontWeight.Bold)
                }
                SearchKind.entries.forEach { kind ->
                    Chip(kind.label, active=nav.kind==kind) { nav.kind=kind }
                }
            }
            library -> Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                libraryTabs.forEach { tab ->
                    Chip(tab.label,if (nav.library==tab) Modifier.focusRequester(first) else Modifier,nav.library==tab,size=13) {
                        nav.library=tab
                    }
                }
                Chip(listOf("Default","A–Z","Newest")[nav.sorting],size=13) { nav.sorting=(nav.sorting+1)%3 }
                if (nav.library in listOf(Shelf.HISTORY,Shelf.CONTINUE,Shelf.WATCHED))
                    Chip("Clear history",size=13,click=clearHistory)
            }
            else -> FilterBar(api,nav,first)
        }
        Row(Modifier.weight(1f), horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            if (search) SearchPad(nav, queries, clearSearch, first) { genre=true }
            Column(Modifier.weight(1f), verticalArrangement=Arrangement.spacedBy(6.dp)) {
                if (search) {
                    val heading = when {
                        inGrid && selected is CatalogItem.Title -> listOf(selected.name,selected.film.year,
                            if (selected.film.series) "TV series" else "Movie").filter { it.isNotBlank() }.joinToString("   ·   ")
                        inGrid && selected != null -> selected.name
                        nav.query.isBlank() -> "Trending now"
                        feed?.loading==true -> "Searching…"
                        else -> "Results for “${nav.query.trim()}”"
                    }
                    Copy(heading,15,if (inGrid) Color.White else Muted)
                }
                if (feed != null && feed.error.isNotEmpty()) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Chip("Retry") { scope.launch { load() } }
                        Copy(feed.error,13,Muted,2,modifier=Modifier.padding(start=10.dp))
                    }
                }
                if (items.isEmpty()) {
                    if (feed != null && feed.error.isEmpty() && (feed.loading || feed.next==1)) {
                        PosterSkeletons(cols)
                    } else if (feed?.error.isNullOrEmpty()) Copy(when {
                        library -> when(nav.library) {
                            Shelf.SAVED -> "Add titles to your watchlist from their details page."
                            Shelf.FAVORITES -> "Your favorite movies and shows will appear here."
                            Shelf.CONTINUE -> "Unfinished movies and episodes appear here."
                            else -> "Your viewing history will appear here."
                        }
                        search -> "No matches. Try a different name or category."
                        else -> "No titles found."
                    },16,Muted,3,modifier=Modifier.padding(top=30.dp))
                }
                LazyVerticalGrid(GridCells.Fixed(cols),state=grid,modifier=Modifier.weight(1f).onFocusChanged { inGrid=it.hasFocus },
                    horizontalArrangement=Arrangement.spacedBy(11.dp),verticalArrangement=Arrangement.spacedBy(13.dp),
                    contentPadding=PaddingValues(7.dp)) {
                    itemsIndexed(items,key={ _, item -> item.key }) { i,item ->
                        val film = (item as? CatalogItem.Title)?.film
                        Poster(item,Modifier.fillMaxWidth().aspectRatio(.68f)
                            .then(if (i==index) Modifier.focusRequester(target) else Modifier),
                            progress[item.key],film != null && history.isWatched(film),focus={
                                nav.selected[pageId]=focusKey(item)
                            }) { nav.selected[pageId]=focusKey(item); open(item) }
                    }
                }
            }
            if (!search && selected != null) SidePreview(api,selected)
        }
    }
}
