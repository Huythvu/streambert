package tv.streambert

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

private const val COLUMNS = 5

@Composable
internal fun LiveDiscover(api: Tmdb, state: DiscoverState, anchor: FocusRequester,
                          progress: Map<String,WatchProgress>, watched: Set<String>, entry: FocusRequester? = null,
                          open: (Film) -> Unit) {
    val rail = entry ?: remember { FocusRequester() }
    val panel = state.panel
    val f = state.selected
    val genres = state.genres[f.tv]
    var genreError by remember(f.tv) { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    var enter by remember { mutableStateOf(false) }
    LaunchedEffect(f.tv, panel, retry) {
        if (panel != Facet.GENRES || genres != null) return@LaunchedEffect
        genreError = ""
        try {
            val list = withContext(Dispatchers.IO) { api.genres(f.tv) }
            if (list.isEmpty()) genreError = "No genres available" else state.genres[f.tv] = list
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            genreError = "Could not load genres"
        }
    }
    val options = remember(f,panel,genres) { choices(f,panel,genres.orEmpty()) }
    val current = options.getOrNull(state.cursor)
    val preview = state.preview(current)
    val query = preview.effective()
    val result = state.results
    val ready = result?.filter == query
    val fetch = remember(api) { { filter: Filters, page: Int -> api.browse(Listing(Shelf.DISCOVER,filter),page) } }
    LaunchedEffect(query,retry) {
        state.show(query,preview == state.selected,fetch)
    }
    LaunchedEffect(ready,enter,state.error) {
        if (enter && (ready || state.error.isNotEmpty())) {
            enter = false
            if (ready && !result?.films.isNullOrEmpty()) state.browsing = true
        }
    }
    fun leaveGrid() {
        enter = false
        state.browsing = false
        rail.requestFocus()
    }
    BackHandler(state.browsing || enter || panel != Facet.ROOT) {
        if (state.browsing || enter) leaveGrid() else state.closePanel()
    }
    LaunchedEffect(Unit) { if (!state.browsing) rail.requestFocus() }
    Row(Modifier.fillMaxSize().padding(start=ScreenInset,end=28.dp,top=6.dp,bottom=12.dp),
        horizontalArrangement=Arrangement.spacedBy(24.dp)) {
        Column(Modifier.width(232.dp).fillMaxHeight()) {
            val isGenres = panel == Facet.GENRES
            FilterRail(panel,options,state.cursor,rail,Modifier.weight(1f)) { key ->
                fun move(to: Int) {
                    enter = false
                    state.cursor = to.coerceIn(0,options.lastIndex)
                }
                when (key.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> if (state.cursor == 0) {
                        enter = false
                        anchor.requestFocus()
                    } else move(state.cursor-1)
                    KeyEvent.KEYCODE_DPAD_DOWN -> move(state.cursor+1)
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        enter = false
                        if (panel != Facet.ROOT) state.closePanel()
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (state.error.isNotBlank() && !ready) retry++ else enter = true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                        if (key.repeatCount == 0 && current != null) {
                            enter = false
                            if (isGenres && genreError.isNotEmpty()) retry++ else state.choose(current)
                        }
                    else -> return@FilterRail false
                }
                true
            }
            val hint = when {
                isGenres && genreError.isNotBlank() -> "$genreError. OK to retry"
                isGenres && genres == null -> "Loading genres…"
                isGenres -> "OK  Toggle    ‹  Filters    ›  Titles"
                panel == Facet.ROOT -> "OK  Select      ›  Browse titles"
                else -> "OK  Select    ‹  Filters    ›  Titles"
            }
            Copy(hint,12,Muted,2,modifier=Modifier.padding(top=10.dp))
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(Modifier.fillMaxWidth().height(23.dp),verticalAlignment=Alignment.CenterVertically) {
                Kicker(if (preview == f) "Discover" else "Preview")
                Spacer(Modifier.weight(1f))
                val count = result?.total
                Copy(when {
                    state.error.isNotEmpty() -> if (state.browsing) "Could not load   ·   ↓ Retry" else "Could not load   ·   → Retry"
                    !ready -> "Updating…"
                    count == 20_001 -> "20,000+ titles"
                    count == 1 -> "1 title"
                    count != null -> "%,d titles".format(java.util.Locale.US,count)
                    else -> ""
                },13,Muted)
            }
            val focused = result?.films?.getOrNull(state.index)?.takeIf { state.browsing }
            Copy(focused?.let { it.name + if (it.year.isEmpty()) "" else "   ·   " + it.year }
                ?: query.label,18,weight=FontWeight.Bold,modifier=Modifier.padding(top=3.dp,bottom=8.dp))
            when {
                result == null && state.error.isEmpty() -> PosterSkeletons(COLUMNS)
                result == null -> Copy(state.error,15,Muted,2)
                result.films.isEmpty() -> Copy(if (!ready) "Looking for titles…" else
                    "No matches. Try fewer filters or match any genre.",16,Muted,2,modifier=Modifier.padding(top=18.dp))
                else -> key(result.filter) {
                    DiscoverGrid(state,result,ready,progress,watched,fetch,::leaveGrid,open)
                }
            }
        }
    }
}

@Composable
private fun FilterRail(panel: Facet, options: List<Pick>, cursor: Int, rail: FocusRequester,
                       modifier: Modifier, handle: (KeyEvent) -> Boolean) {
    var focused by remember { mutableStateOf(false) }
    val list = key(panel) { rememberLazyListState((cursor-3).coerceAtLeast(0)) }
    LaunchedEffect(panel,cursor) {
        val info = list.layoutInfo
        val row = info.visibleItemsInfo.firstOrNull { it.index == cursor }
        if (row == null || row.offset < 0 || row.offset + row.size > info.viewportEndOffset)
            list.scrollToItem((cursor-3).coerceAtLeast(0))
    }
    Column(modifier.fillMaxWidth().tvPanel()
        .padding(10.dp).focusRequester(rail).onFocusChanged { focused = it.isFocused }
        .onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown) handle(it.nativeKeyEvent) else false
        }.focusable()) {
        Row(Modifier.fillMaxWidth().height(38.dp).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically) {
            Kicker(if (panel == Facet.ROOT) "Filters" else "‹  " + panel.title)
            Spacer(Modifier.weight(1f))
            Copy("${cursor+1} / ${options.size}",11,Muted)
        }
        LazyColumn(state=list,verticalArrangement=Arrangement.spacedBy(4.dp)) {
            items(options.size) { i ->
                val option = options[i]
                val active = focused && cursor == i
                val ink = if (active) Ink else Color.White
                val bg = when {
                    active -> Color.White
                    option.checked -> SelectedTone
                    cursor == i -> Color(0xff303641)
                    else -> Color.Transparent
                }
                Row(Modifier.fillMaxWidth().height(41.dp).background(bg,TileShape)
                    .padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    if (option.checked) Copy("✓",15,if (active) Ink else Accent,weight=FontWeight.Bold)
                    Copy(option.name,14,ink,weight=if (active) FontWeight.Bold else FontWeight.Medium,
                        modifier=Modifier.weight(1f))
                    if (option.detail.isNotBlank()) {
                        Copy(option.detail,13,if (active) Ink else Muted,modifier=Modifier.widthIn(max=91.dp))
                    }
                    if (option.child != null) Copy("›",16,ink)
                }
            }
        }
    }
}

@Composable
private fun DiscoverGrid(state: DiscoverState, result: DiscoverResults, ready: Boolean,
                         progress: Map<String,WatchProgress>, watched: Set<String>,
                         fetch: (Filters,Int) -> CatalogPage, leave: () -> Unit, open: (Film) -> Unit) {
    val initialRow = remember { state.index / COLUMNS }
    val grid = rememberLazyGridState(initialRow * COLUMNS)
    val target = remember { FocusRequester() }
    var request by remember { mutableStateOf(false) }
    val browsing = state.browsing && ready
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(browsing) {
        if (browsing) {
            if (grid.layoutInfo.visibleItemsInfo.none { it.index == state.index })
                grid.scrollToItem(state.index)
            request = true
        } else request = false
    }
    LaunchedEffect(browsing,result.page,retry) {
        if (!browsing || !result.more) return@LaunchedEffect
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .first { last -> last >= 0 && last >= result.films.size - COLUMNS }
        if (state.results === result) state.more(fetch)
    }
    LazyVerticalGrid(GridCells.Fixed(COLUMNS),state=grid,
        modifier=Modifier.fillMaxSize().onPreviewKeyEvent {
            if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val code = it.nativeKeyEvent.keyCode
            when {
                code == KeyEvent.KEYCODE_DPAD_LEFT && state.index % COLUMNS == 0 -> { leave(); true }
                code == KeyEvent.KEYCODE_DPAD_UP && state.index < COLUMNS -> { leave(); true }
                code == KeyEvent.KEYCODE_DPAD_DOWN && state.error.isNotBlank() &&
                    state.index >= result.films.size-COLUMNS -> { retry++; true }
                else -> false
            }
        },contentPadding=PaddingValues(7.dp), horizontalArrangement=Arrangement.spacedBy(12.dp),
        verticalArrangement=Arrangement.spacedBy(14.dp)) {
        itemsIndexed(result.films,key={ _,film -> film.catalogKey }) { i,film ->
            val restore = request && browsing && state.index == i
            if (restore) LaunchedEffect(film.catalogKey) {
                withFrameNanos { }
                target.requestFocus()
                request = false
            }
            Poster(remember(film) { CatalogItem.Title(film) },Modifier.fillMaxWidth().aspectRatio(.68f)
                .then(if (restore) Modifier.focusRequester(target) else Modifier)
                .focusProperties {
                    canFocus = browsing
                    if (i % COLUMNS == COLUMNS - 1 || i == result.films.lastIndex) right = FocusRequester.Cancel
                    if (i / COLUMNS == result.films.lastIndex / COLUMNS) down = FocusRequester.Cancel
                },
                progress[film.key], !film.series && film.catalogKey in watched, focus={ state.index = i }) {
                if (ready) open(film)
            }
        }
    }
}
