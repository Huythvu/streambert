package tv.streambert

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.*
import java.time.LocalDate
import androidx.activity.compose.BackHandler
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight

data class Genre(val id: Int, val title: String)
enum class SortBy(val title: String) { POPULAR("Popular"), RATING("TMDB top rated"), NEW("Newest") }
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
internal fun DiscoverMenu(api: Tmdb, current: Filters, field: Int, close: () -> Unit, apply: (Filters) -> Unit) {
    val f = current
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

    key(field, genres.size) {
        when (field) {
            1 -> Choices("Type", listOf("Movies","TV shows"), close, if (f.tv) 1 else 0) {
                apply(if (f.tv == (it == 1)) f else f.copy(tv = it == 1, genre = null))
            }
            2 -> Choices("Genre", listOf("Any genre") + genres.map { it.title }, close,
                genres.indexOf(f.genre) + 1, message) { apply(f.copy(genre = genres.getOrNull(it-1))) }
            3 -> Choices("Release year", listOf("Any year") + years.map { it.toString() }, close,
                years.indexOf(f.year)+1) { apply(f.copy(year = years.getOrNull(it-1))) }
            4 -> Choices("Minimum TMDB rating", scores.map { if (it == 0) "Any rating" else "★ $it or higher" },
                close, scores.indexOf(f.score)) { apply(f.copy(score = scores[it])) }
            5 -> Choices("Sort by", SortBy.entries.map { it.title }, close, f.sort.ordinal) {
                apply(f.copy(sort = SortBy.entries[it]))
            }
        }
    }
}

@Composable
internal fun UpNext(show: Film, episode: Episode, autoplay: Boolean, resume: Int, start: () -> Unit, cancel: () -> Unit) {
    val focus = remember { FocusRequester() }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var remaining by remember { mutableIntStateOf(10) }
    var playFocused by remember { mutableStateOf(false) }
    var decided by remember { mutableStateOf(false) }
    val play by rememberUpdatedState(start)
    fun finish(action: () -> Unit) {
        if (decided) return
        decided = true
        action()
    }
    BackHandler { finish(cancel) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(playFocused) {
        while (autoplay && playFocused && remaining > 0 && !decided) {
            delay(1000)
            if (playFocused && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                remaining--
                if (remaining == 0) finish(play)
            }
        }
    }
    Box(Modifier.fillMaxSize().background(Ink), contentAlignment = Alignment.BottomStart) {
        var imageFailed by remember { mutableStateOf(false) }
        val still = episode.still?.takeUnless { imageFailed }?.let { "https://image.tmdb.org/t/p/w780$it" }
        AsyncImage(still ?: show.image(true), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
            onError = { imageFailed = true })
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Ink.copy(.93f), Color.Transparent)))
            .background(Brush.verticalGradient(listOf(Color.Transparent, Ink.copy(.94f)))))
        Column(Modifier.padding(48.dp).fillMaxWidth(.62f), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Kicker("Up next   /   " + show.name)
            Copy(episode.title.ifBlank { episode.code }, 34, lines=2, weight=FontWeight.Black)
            Copy(listOfNotNull("Season ${episode.season}", "Episode ${episode.number}",
                episode.runtime.takeIf { it > 0 }?.let { "$it min" }).joinToString("   ·   "),15,Muted)
            if (episode.overview.isNotBlank()) Copy(episode.overview,16,lines=3)
            Spacer(Modifier.height(5.dp))
            if (resume > 0) Copy("Resume at " + clock(resume),14,Muted)
            if (autoplay) {
                Copy(if (playFocused) "Playing in $remaining s" else "Autoplay paused",14,Muted)
                Progress(remaining / 10f)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Action(if (resume > 0) "Resume" else "Play now", Icons.Default.PlayArrow, Modifier.focusRequester(focus)
                    .onFocusChanged { playFocused = it.isFocused }) { finish(play) }
                Action("Episode details", Icons.Default.Close) { finish(cancel) }
            }
        }
    }
}
