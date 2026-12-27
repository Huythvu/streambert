package tv.streambert

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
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
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip

data class Genre(val id: Int, val title: String)
enum class SortBy(val title: String) { POPULAR("Popular"), RATING("TMDB top rated"), NEW("Newest") }
data class Filters(val tv: Boolean = false, val genres: Set<Genre> = emptySet(), val year: Int? = null,
                   val score: Int = 0, val sort: SortBy = SortBy.POPULAR, val matchAny: Boolean = false,
                   val decade: Int? = null, val language: String? = null) {
    val period get() = year?.toString() ?: decade?.let { "${it}s" }
    val genreLabel get() = genres.joinToString(if (matchAny) " or " else " + ") { it.title }
    val label get() = listOfNotNull(if (tv) "TV shows" else "Movies", genreLabel.takeIf { it.isNotBlank() },
        period, language?.let { discoverLanguages[it] }, if (score > 0) "TMDB $score+" else null,
        sort.title).joinToString("   ·   ")
    fun type(series: Boolean) = if (tv == series) this else copy(tv = series, genres = emptySet())
    fun toggle(genre: Genre) = copy(genres = if (genre in genres) genres - genre else genres + genre)
    fun effective() = if (matchAny && genres.size < 2) copy(matchAny=false) else this
    fun path(page: Int): String {
        require(page in 1..500 && score in 0..10)
        require(genres.all { it.id > 0 } && (language == null || language in discoverLanguages))
        require(decade == null || year == null && decade in 1900..2100 && decade % 10 == 0)
        val type = if (tv) "tv" else "movie"
        val date = if (tv) "first_air_date" else "primary_release_date"
        val order = when (sort) {
            SortBy.POPULAR -> "popularity"
            SortBy.RATING -> "vote_average"
            SortBy.NEW -> date
        }
        return buildString {
            append("discover/$type?language=en-US&include_adult=false&sort_by=$order.desc&page=$page")
            val today = LocalDate.now()
            val until = decade?.let { LocalDate.of(it + 9,12,31).coerceAtMost(today) } ?: today
            append("&$date.lte=$until")
            if (decade != null) append("&$date.gte=$decade-01-01")
            if (language != null) append("&with_original_language=$language")
            if (genres.isNotEmpty()) {
                val ids = genres.map { it.id }.distinct().sorted()
                append("&with_genres=" + ids.joinToString(if (matchAny) "%7C" else ","))
            }
            if (year != null) append(if (tv) "&first_air_date_year=$year" else "&primary_release_year=$year")
            if (score > 0) append("&vote_average.gte=$score")
            if (sort == SortBy.RATING || score > 0) append("&vote_count.gte=50")
        }
    }
}

@Composable
internal fun Choices(title: String, labels: List<String>, close: () -> Unit,
                     initial: Int = 0, note: String = "", values: Map<Int,String?> = emptyMap(),
                     select: (Int) -> Unit) {
    val focus = remember { FocusRequester() }
    val start = initial.coerceIn(0, labels.lastIndex)
    val list = rememberLazyListState(start)
    Dialog(onDismissRequest = close) {
        Column(Modifier.fillMaxWidth().tvPanel()
            .padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Copy(title,23,lines=2,weight=FontWeight.Bold)
            if (note.isNotBlank()) Copy(note,14,Muted,4)
            LazyColumn(Modifier.weight(1f, fill = false), state = list,
                verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(vertical=2.dp)) {
                itemsIndexed(labels) { i, label ->
                    var focused by remember { mutableStateOf(false) }
                    MenuRow(label,focused,Modifier
                        .then(if (i == start) Modifier.focusRequester(focus) else Modifier)
                        .clip(TileShape).onFocusChanged { focused = it.isFocused }
                        .clickable { select(i) }, forward=true, value=values[i])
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
