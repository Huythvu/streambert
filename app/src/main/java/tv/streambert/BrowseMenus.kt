package tv.streambert

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.*
import java.time.LocalDate
import androidx.activity.compose.BackHandler
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight

data class Genre(val id: Int, val title: String)
enum class SortBy(val title: String) { POPULAR("Popular"), RATING("Top rated"), NEW("Newest") }
data class Filters(val tv: Boolean = false, val genre: Genre? = null, val year: Int? = null,
                   val score: Int = 0, val sort: SortBy = SortBy.POPULAR) {
    val label get() = listOfNotNull(if (tv) "TV shows" else "Movies", genre?.title, year?.toString(),
        if (score > 0) "★ $score+" else null, sort.title).joinToString("   ·   ")
    fun path(page: Int): String {
        require(page in 1..500 && score in 0..10)
        val type = if (tv) "tv" else "movie"
        val date = if (tv) "first_air_date" else "primary_release_date"
        val order = when (sort) {
            SortBy.POPULAR -> "popularity"
            SortBy.RATING -> "vote_average"
            SortBy.NEW -> date
        }
        return buildString {
            append("discover/$type?language=en-US&include_adult=false&sort_by=$order.desc&page=$page")
            append("&$date.lte=${LocalDate.now()}")
            if (genre != null) append("&with_genres=${genre.id}")
            if (year != null) append(if (tv) "&first_air_date_year=$year" else "&primary_release_year=$year")
            if (score > 0) append("&vote_average.gte=$score")
            if (sort == SortBy.RATING || score > 0) append("&vote_count.gte=50")
        }
    }
}

@Composable
internal fun Choices(title: String, labels: List<String>, close: () -> Unit,
                     initial: Int = 0, note: String = "", select: (Int) -> Unit) {
    val focus = remember { FocusRequester() }
    val start = initial.coerceIn(0, labels.lastIndex)
    val list = rememberLazyListState(start)
    Dialog(onDismissRequest = close) {
        Column(Modifier.fillMaxWidth().background(Color(0xff17191f), RoundedCornerShape(16.dp))
            .padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Label(title, 23)
            if (note.isNotBlank()) Label(note, 14, false)
            LazyColumn(Modifier.weight(1f, fill = false), state = list,
                verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(8.dp)) {
                itemsIndexed(labels) { i, label ->
                    Action(label.take(38), Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        Modifier.fillMaxWidth().then(if (i == start) Modifier.focusRequester(focus) else Modifier)) { select(i) }
                }
            }
        }
        LaunchedEffect(title) {
            list.scrollToItem(start)
            withFrameNanos { }
            focus.requestFocus()
        }
    }
}

@Composable
internal fun DiscoverMenu(api: Tmdb, current: Filters, close: () -> Unit, apply: (Filters) -> Unit) {
    var f by remember { mutableStateOf(current) }
    var field by remember { mutableIntStateOf(0) }
    var genres by remember(f.tv) { mutableStateOf(emptyList<Genre>()) }
    var message by remember(f.tv) { mutableStateOf("") }
    val years = remember { (LocalDate.now().year downTo 1900).toList() }
    val scores = listOf(0,5,6,7,8,9)
    LaunchedEffect(f.tv, field) {
        if (field == 2 && genres.isEmpty()) {
            message = "Loading genres…"
            try {
                genres = withContext(Dispatchers.IO) { api.genres(f.tv) }
                message = if (genres.isEmpty()) "No genres available." else ""
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                message = friendlyError(e)
            }
        }
    }
    fun reset() { field = 0 }
    key(field, genres.size) {
        when (field) {
            1 -> Choices("Type", listOf("Movies","TV shows"), ::reset, if (f.tv) 1 else 0) {
                if (f.tv != (it == 1)) f = f.copy(tv = it == 1, genre = null)
                reset()
            }
            2 -> Choices("Genre", listOf("Any genre") + genres.map { it.title }, ::reset,
                genres.indexOf(f.genre) + 1, message) { f = f.copy(genre = genres.getOrNull(it-1)); reset() }
            3 -> Choices("Release year", listOf("Any year") + years.map { it.toString() }, ::reset,
                years.indexOf(f.year)+1) { f = f.copy(year = years.getOrNull(it-1)); reset() }
            4 -> Choices("Minimum rating", scores.map { if (it == 0) "Any rating" else "★ $it or higher" },
                ::reset, scores.indexOf(f.score)) { f = f.copy(score = scores[it]); reset() }
            5 -> Choices("Sort by", SortBy.entries.map { it.title }, ::reset, f.sort.ordinal) {
                f = f.copy(sort = SortBy.entries[it]); reset()
            }
            else -> Choices("Discover", listOf("Show results", if (f.tv) "TV shows" else "Movies",
                f.genre?.title ?: "Any genre", f.year?.toString() ?: "Any year",
                if (f.score == 0) "Any rating" else "★ ${f.score}+", "Sort by  ·  ${f.sort.title}",
                "Reset filters"), close) {
                when (it) {
                    0 -> apply(f)
                    6 -> f = Filters()
                    else -> field = it
                }
            }
        }
    }
}

@Composable
internal fun UpNext(show: String, episode: Episode, start: () -> Unit, cancel: () -> Unit) {
    val focus = remember { FocusRequester() }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var remaining by remember { mutableIntStateOf(10) }
    val play by rememberUpdatedState(start)
    BackHandler(onBack = cancel)
    LaunchedEffect(Unit) {
        focus.requestFocus()
        while (remaining > 0) {
            delay(1000)
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) remaining--
        }
        play()
    }
    Box(Modifier.fillMaxSize().background(Color(0xff101218)).padding(52.dp), contentAlignment = Alignment.BottomStart) {
        Column(Modifier.fillMaxWidth(.7f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Label("Up next   ·   $show", 18)
            Label(episode.code + "   " + episode.title, 30)
            Progress(remaining / 10f)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Action("Play in ${remaining}s", Icons.Default.PlayArrow, Modifier.focusRequester(focus), click = start)
                Action("Cancel", Icons.Default.Close, click = cancel)
            }
        }
    }
}
