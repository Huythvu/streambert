package tv.streambert

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.time.LocalDate

internal val discoverLanguages = linkedMapOf(
    "en" to "English", "ja" to "Japanese", "ko" to "Korean", "da" to "Danish",
    "sv" to "Swedish", "no" to "Norwegian", "fi" to "Finnish", "vi" to "Vietnamese",
    "zh" to "Chinese", "es" to "Spanish", "fr" to "French", "de" to "German",
    "it" to "Italian", "pt" to "Portuguese", "hi" to "Hindi", "ar" to "Arabic",
    "th" to "Thai", "nl" to "Dutch", "pl" to "Polish", "tr" to "Turkish"
)

internal enum class Facet(val title: String) {
    ROOT("Filters"), TYPE("Type"), GENRES("Genres"), SORT("Sort by"),
    PERIOD("Year or decade"), SCORE("TMDB rating"), LANGUAGE("Original language")
}

internal data class Pick(val name: String, val value: Filters? = null,
    val checked: Boolean = false, val detail: String = "", val child: Facet? = null,
    val preview: Boolean = true)

// The open panel is independent of the saved selection. Hover is reversible.
internal fun choices(f: Filters, panel: Facet, genres: List<Genre>): List<Pick> = buildList {
    fun option(name: String, value: Filters) { add(Pick(name,value,value == f)) }
    when (panel) {
        Facet.ROOT -> {
            fun row(field: Facet, summary: String) { add(Pick(field.title,detail=summary,child=field)) }
            row(Facet.TYPE,if (f.tv) "TV shows" else "Movies")
            row(Facet.GENRES,when (f.genres.size) {
                0 -> "All"
                1 -> f.genres.first().title
                else -> "${f.genres.size} selected"
            })
            row(Facet.SORT,f.sort.title)
            row(Facet.PERIOD,f.period ?: "Any")
            row(Facet.SCORE,if (f.score == 0) "Any" else "${f.score}+")
            add(Pick("Language",detail=discoverLanguages[f.language] ?: "All",child=Facet.LANGUAGE))
            add(Pick("Reset filters",Filters(),preview=false))
        }
        Facet.TYPE -> {
            option("Movies",f.type(false))
            option("TV shows",f.type(true))
        }
        Facet.GENRES -> {
            add(Pick("Match genres",f.copy(matchAny=!f.matchAny),
                detail=if (f.matchAny) "Any" else "All",preview=false))
            add(Pick("All genres",f.copy(genres=emptySet()),f.genres.isEmpty()))
            for (g in genres) add(Pick(g.title,f.toggle(g),g in f.genres))
        }
        Facet.SORT -> for (sort in SortBy.entries) option(sort.title,f.copy(sort=sort))
        Facet.PERIOD -> {
            val year = LocalDate.now().year
            option("Any year",f.copy(year=null,decade=null))
            for (y in year downTo year-9) option(y.toString(),f.copy(year=y,decade=null))
            for (d in year/10*10 downTo 1900 step 10) option("${d}s",f.copy(year=null,decade=d))
            for (y in year-10 downTo 1900) option(y.toString(),f.copy(year=y,decade=null))
        }
        Facet.SCORE -> for (score in listOf(0,5,6,7,8,9))
            option(if (score == 0) "Any rating" else "$score or higher",f.copy(score=score))
        Facet.LANGUAGE -> {
            option("All languages",f.copy(language=null))
            for ((code,name) in discoverLanguages) option(name,f.copy(language=code))
        }
    }
}

internal data class DiscoverResults(val filter: Filters, val films: List<Film>, val page: Int,
    val more: Boolean, val total: Int?, val created: Long)

internal class DiscoverState(private val now: () -> Long = { System.nanoTime()/1_000_000 }) {
    var selected by mutableStateOf(Filters())
    var panel by mutableStateOf(Facet.ROOT)
    private var position by mutableIntStateOf(0)
    private var justRemoved by mutableStateOf(false)
    var cursor: Int
        get() = position
        set(value) {
            if (value != position) justRemoved = false
            position = value
        }
    var browsing by mutableStateOf(false)
    var index by mutableIntStateOf(0)
    var results by mutableStateOf<DiscoverResults?>(null)
        private set
    var error by mutableStateOf("")
        private set
    val genres = mutableStateMapOf<Boolean,List<Genre>>()
    // Only the active combination retains additional pages.
    private val cache = object : LinkedHashMap<Filters,DiscoverResults>(16,.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Filters,DiscoverResults>?) = size > 12
    }
    @OptIn(ExperimentalCoroutinesApi::class)
    private val io = Dispatchers.IO.limitedParallelism(2)
    private var generation = 0

    fun openGenres() {
        justRemoved = false
        browsing = false
        panel = Facet.GENRES
        cursor = 1
    }

    fun closePanel() {
        justRemoved = false
        cursor = (panel.ordinal-1).coerceAtLeast(0)
        panel = Facet.ROOT
    }

    fun choose(pick: Pick) {
        justRemoved = panel == Facet.GENRES && pick.checked && cursor > 1
        val child = pick.child
        if (child != null) {
            panel = child
            cursor = choices(selected,child,genres[selected.tv].orEmpty()).indexOfFirst { it.checked }
                .takeIf { it >= 0 } ?: if (child == Facet.GENRES) 1 else 0
        } else {
            selected = pick.value ?: return
            if (panel != Facet.GENRES && panel != Facet.ROOT) closePanel()
        }
    }

    fun preview(pick: Pick?) =
        if (justRemoved || pick == null || !pick.preview || pick.checked) selected else pick.value ?: selected

    suspend fun show(filter: Filters, immediate: Boolean, fetch: (Filters,Int) -> CatalogPage) {
        val id = ++generation
        error = ""
        val current = results
        if (current?.filter == filter && (browsing || now()-current.created < 180_000)) return
        val cached = cache[filter]
        if (cached != null && now()-cached.created < 180_000) {
            results = cached
            index = 0
            return
        }
        if (!immediate) delay(350)
        if (generation == id) request(id,filter,null,fetch)
    }

    suspend fun more(fetch: (Filters,Int) -> CatalogPage) {
        val prior = results ?: return
        if (!prior.more || !browsing) return
        error = ""
        request(generation,prior.filter,prior,fetch)
    }

    private suspend fun request(id: Int, filter: Filters, prior: DiscoverResults?,
                                fetch: (Filters,Int) -> CatalogPage) {
        try {
            val page = (prior?.page ?: 0) + 1
            val data = runInterruptible(io) { fetch(filter,page) }
            currentCoroutineContext().ensureActive()
            if (id != generation || prior != null && results !== prior) return
            val added = data.items.mapNotNull { (it as? CatalogItem.Title)?.film }
            val films = (prior?.films.orEmpty() + added).distinctBy { it.catalogKey }
            val value = DiscoverResults(filter,films,page,data.more && page < 500,
                data.total ?: prior?.total,prior?.created ?: now())
            if (prior == null) {
                cache[filter] = value
                index = 0
            }
            results = value
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            currentCoroutineContext().ensureActive()
            if (id == generation) error = friendlyError(e)
        }
    }
}
