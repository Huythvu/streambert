package tv.streambert

import androidx.compose.runtime.*
import kotlinx.coroutines.*

internal enum class Destination(val label: String) {
    HOME("Home"), DISCOVER("Discover"), LIBRARY("Library"), SEARCH("Search")
}

internal enum class SearchKind(val label: String, val endpoint: String) {
    ALL("All","multi"), MOVIES("Movies","movie"), SHOWS("TV shows","tv"), PEOPLE("People","person")
}

internal sealed class CatalogItem(val key: String, val name: String, val image: String?) {
    class Title(val film: Film) : CatalogItem(film.key, film.name, film.image(false))
    class Person(val person: Credit, photo: String?, val role: String) :
        CatalogItem("person.${person.id}", person.name, photo?.let { "https://image.tmdb.org/t/p/w342$it" })
}
internal data class Listing(val source: Shelf, val filters: Filters = Filters(),
    val query: String = "", val kind: SearchKind = SearchKind.ALL)
internal data class CatalogPage(val items: List<CatalogItem>, val more: Boolean, val total: Int? = null)

internal class CatalogFeed {
    private val seen = hashSetOf<String>()
    private companion object {
        // All search terms share this limit, including requests winding down
        // after the user has typed the next character.
        @OptIn(ExperimentalCoroutinesApi::class)
        val io = Dispatchers.IO.limitedParallelism(2)
    }
    var items by mutableStateOf(emptyList<CatalogItem>())
        private set
    var next by mutableIntStateOf(1)
        private set
    var more by mutableStateOf(true)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf("")
        private set

    suspend fun load(fetch: (Int) -> CatalogPage) {
        if (loading || !more) return
        loading = true
        error = ""
        try {
            val page = next
            val result = runInterruptible(io) { fetch(page) }
            currentCoroutineContext().ensureActive()
            items = items + result.items.filter { seen.add(it.key) }
            more = result.more && next < 500
            next++
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            currentCoroutineContext().ensureActive()
            error = friendlyError(e)
        } finally { loading = false }
    }
}

internal val libraryTabs = listOf(Shelf.SAVED,Shelf.FAVORITES,Shelf.CONTINUE,Shelf.HISTORY,Shelf.WATCHED)
internal val homeShelves = listOf(Shelf.CONTINUE,Shelf.WEEK,Shelf.FOR_YOU,Shelf.HIT_MOVIES,Shelf.HIT_SERIES,
    Shelf.HIGH_SCORE,Shelf.ANIME,Shelf.BECAUSE,Shelf.FRESH,Shelf.SAVED,Shelf.FAVORITES,
    Shelf.SERIES,Shelf.NEW,Shelf.TOP)
internal val Shelf.heading get() = when(this) {
    Shelf.WEEK -> "Trending movies"
    Shelf.SERIES -> "Trending TV shows"
    Shelf.TOP -> "Top rated movies on TMDB"
    else -> label
}

internal class CatalogNav {
    var tab by mutableStateOf(Destination.HOME)
    var library by mutableStateOf(Shelf.SAVED)
    var sorting by mutableIntStateOf(0)
    val discover = DiscoverState()
    var filters: Filters
        get() = discover.selected
        set(value) { discover.selected = value }
    var query by mutableStateOf("")
    var searchKeyFocus by mutableStateOf('A')
    var kind by mutableStateOf(SearchKind.ALL)
    var expanded by mutableStateOf<Shelf?>(null)
    var person by mutableStateOf<Credit?>(null)
    var related by mutableStateOf<Film?>(null)
    var returnTo by mutableStateOf<String?>(null)
    var homeSource by mutableStateOf<Shelf?>(null)
    val positions = mutableStateMapOf<Shelf,Int>()
    val homeKeys = mutableStateMapOf<Shelf,String>()
    fun homeIndex(row: Shelf?, titles: List<Film>): Int {
        val key = homeKeys[row]
        val index = (positions[row] ?: 0).coerceIn(0,titles.lastIndex.coerceAtLeast(0))
        if (key == null || titles.getOrNull(index)?.catalogKey == key) return index
        return titles.indexOfFirst { it.catalogKey == key }.takeIf { it >= 0 } ?: index
    }
    val selected = mutableStateMapOf<String,String>()
    val source get() = expanded ?: when(tab) {
        Destination.HOME -> Shelf.WEEK
        Destination.DISCOVER -> Shelf.DISCOVER
        Destination.LIBRARY -> library
        Destination.SEARCH -> Shelf.SEARCH
    }
    fun navigate(target: Destination) {
        tab = target
        expanded = null
        person = null
        related = null
        returnTo = null
    }
    fun collapse() {
        expanded = null
        related = null
        person = null
        returnTo = selected[tab.name]
    }
    fun type(text: String) {
        query = text.take(128)
        returnTo = null
    }
}
