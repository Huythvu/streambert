package tv.streambert

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

internal data class ExploreTarget(val filters: Filters? = null, val credit: Credit? = null)

internal fun TitleDetails.shortcuts(film: Film) = buildList {
    val base = Filters(tv = film.series)
    for (genre in genres) add(genre.title to ExploreTarget(base.toggle(genre)))
    language?.let { add(discoverLanguages.getValue(it) to ExploreTarget(base.copy(language = it))) }
    film.year.toIntOrNull()?.takeIf { it in 1888..2100 }?.let {
        add(it.toString() to ExploreTarget(base.copy(year = it)))
    }
}

@Composable
internal fun InteractiveInfo(api: Tmdb, film: Film, explore: (ExploreTarget) -> Unit) {
    var details by remember(film.catalogKey) { mutableStateOf<TitleDetails?>(null) }
    LaunchedEffect(film.catalogKey) {
        try { details = withContext(Dispatchers.IO) { api.details(film) } }
        catch (e: Exception) { if (e is CancellationException) throw e }
    }
    val data = details ?: return
    val shortcuts = remember(data,film) { data.shortcuts(film) }
    if (shortcuts.isNotEmpty() || data.facts.isNotBlank()) {
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
            shortcuts.forEach { (name,target) -> Chip(name,size=13) { explore(target) } }
            if (data.facts.isNotBlank()) Copy(data.facts,13,Muted)
        }
    }
    if (data.links.isNotEmpty()) {
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(7.dp)) {
            data.links.take(5).forEach { link ->
                Chip(if (link.role == JobRole.CAST) link.name else link.label,size=13) {
                    explore(ExploreTarget(credit = link))
                }
            }
        }
    }
}

// A drill-down owns its filters and poster position independently of Search and Discover.
internal class ExplorePage(val origin: Film, val target: ExploreTarget, val cursor: Episode?) {
    val feed = CatalogFeed()
    val nav = CatalogNav().apply {
        if (target.filters != null) filters = target.filters
        else {
            expanded = Shelf.RELATED
            person = target.credit
            if (person == null) related = origin.copy(episode = null)
        }
    }
}

@Composable
internal fun ExploreBrowser(api: Tmdb, page: ExplorePage, watched: Set<String>,
                            progress: Map<String,WatchProgress>, back: () -> Unit, open: (Film) -> Unit) {
    BackHandler(onBack = back)
    val nav = page.nav
    Column(Modifier.fillMaxSize().background(Ink)) {
        if (page.target.filters != null) {
            val anchor = remember { FocusRequester() }
            Row(Modifier.padding(18.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Chip("‹ Back",Modifier.focusRequester(anchor),click=back)
                Copy("Discover   /   " + page.origin.name,18)
            }
            LiveDiscover(api,nav.discover,anchor,progress,watched,open)
        } else {
            val feed = page.feed
            suspend fun load() {
                feed.load {
                    val titles = page.target.credit?.let { api.works(it) } ?: api.related(page.origin)
                    CatalogPage(titles.map { CatalogItem.Title(it) },false)
                }
            }
            LaunchedEffect(page) { if (feed.next == 1) load() }
            GridScreen(api,nav,feed.items,feed,::load,watched,progress,emptyList(),{},{},back) {
                if (it is CatalogItem.Title) open(it.film)
            }
        }
    }
}
