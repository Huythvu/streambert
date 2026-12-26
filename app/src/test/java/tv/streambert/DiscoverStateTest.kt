package tv.streambert

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class DiscoverStateTest {
    private val action = Genre(28,"Action")
    private val comedy = Genre(35,"Comedy")
    private val genres = listOf(action,comedy)
    private fun page(vararg ids: Int) = CatalogPage(ids.map {
        CatalogItem.Title(Film(it,"Test","","",null,null,0.0))
    },true,40)

    @Test fun matchingModesAndMediaTypes() {
        assertEquals(Filters(),Filters(matchAny=true).effective())
        assertEquals(Filters(genres=setOf(action)),Filters(genres=setOf(action),matchAny=true).effective())
        val filter = Filters(genres=setOf(comedy,action),year=2000,language="ja")
        assertTrue(filter.path(1).contains("with_genres=28,35"))
        assertTrue(filter.copy(matchAny=true).path(1).contains("with_genres=28%7C35"))
        val tv = filter.type(true)
        assertTrue(tv.genres.isEmpty())
        assertTrue(tv.path(1).contains("first_air_date_year=2000"))
        assertTrue(tv.path(1).contains("with_original_language=ja"))
        assertEquals(filter,filter.type(false))
        assertThrows(IllegalArgumentException::class.java) { filter.copy(language="ja&adult").path(1) }
    }

    @Test fun decadesUseCorrectDateFieldAndReleaseCutoff() {
        val path = Filters(decade=1990).path(1)
        assertTrue(path.contains("primary_release_date.gte=1990-01-01"))
        assertTrue(path.contains("primary_release_date.lte=1999-12-31"))
        val today = java.time.LocalDate.now()
        assertTrue(Filters(tv=true, decade=today.year/10*10).path(1).contains("first_air_date.lte=$today"))
        assertThrows(IllegalArgumentException::class.java) { Filters(year=2012,decade=1990).path(1) }
    }

    @Test fun previewIsReversibleAndRemovalTakesEffectUnderCursor() {
        val state = DiscoverState()
        state.openGenres()
        fun current() = choices(state.selected,state.panel,genres)[state.cursor]
        state.cursor = 2
        assertEquals(setOf(action),state.preview(current()).genres)
        assertTrue(state.selected.genres.isEmpty())
        state.choose(current())
        state.cursor = 3
        assertEquals(genres.toSet(),state.preview(current()).genres)
        assertEquals(setOf(action),state.selected.genres)
        state.choose(current())
        state.choose(current())
        assertEquals(setOf(action),state.preview(current()).genres)
        state.closePanel()
        assertEquals(Facet.ROOT,state.panel)
        assertEquals(1,state.cursor)
        assertEquals(setOf(action),state.selected.genres)
    }

    @Test fun movingQuicklyCancelsPendingRequests() = runBlocking {
        var calls = 0
        val state = DiscoverState()
        repeat(15) { i ->
            val job = launch(start=CoroutineStart.UNDISPATCHED) {
                state.show(Filters(year=2000+i),false) { _,_ -> calls++; page(i) }
            }
            job.cancelAndJoin()
        }
        assertEquals(0,calls)
        assertNull(state.results)
    }

    @Test fun cancellingInFlightStopsWorkAndPreservesCurrentPage() = runBlocking {
        val state = DiscoverState()
        state.show(Filters(),true) { _,_ -> page(1) }
        val started = CompletableDeferred<Unit>()
        val interrupted = CompletableDeferred<Unit>()
        val job = launch {
            state.show(Filters(tv=true),true) { _,_ ->
                started.complete(Unit)
                try { Thread.sleep(5000) } catch (e: InterruptedException) {
                    interrupted.complete(Unit)
                    throw e
                }
                page(2)
            }
        }
        withTimeout(2500) {
            started.await()
            job.cancelAndJoin()
            interrupted.await()
        }
        assertEquals(1,state.results!!.films.single().id)
        assertTrue(state.error.isEmpty())
    }

    @Test fun slowResponseCannotOverwriteNewerResults() = runBlocking {
        val state = DiscoverState()
        val slow = launch(start=CoroutineStart.UNDISPATCHED) {
            state.show(Filters(),true) { _,_ -> Thread.sleep(100); page(1) }
        }
        state.show(Filters(tv=true),true) { _,_ -> page(2) }
        slow.join()
        assertEquals(2,state.results!!.films.single().id)
    }

    @Test fun cacheReusesFirstPageExpiresAndEvicts() = runBlocking {
        var clock = 0L
        var calls = 0
        val state = DiscoverState { clock }
        suspend fun load(y: Int) = state.show(Filters(year=y),true) { _,_ -> calls++; page(y) }
        load(2000)
        load(2001)
        load(2000)
        assertEquals(2,calls)
        clock += 181_000
        load(2000)
        assertEquals(3,calls)
        for (i in 1..12) load(2000+i)
        load(2000)
        assertEquals(16,calls)
    }

    @Test fun pagingRequiresBrowsingAndRetainsPostersOnFailure() = runBlocking {
        val state = DiscoverState()
        state.show(Filters(),true) { _,_ -> page(1,2) }
        state.more { _,_ -> throw AssertionError() }
        state.browsing = true
        state.more { _,_ -> throw java.io.IOException() }
        assertTrue(state.error.isNotEmpty())
        assertEquals(1,state.results!!.page)
        state.more { _,p -> assertEquals(2,p); page(2,3) }
        assertEquals(listOf(1,2,3),state.results!!.films.map { it.id })
        assertEquals(40,state.results!!.total)
        state.show(Filters(year=1990),true) { _,_ -> throw java.io.IOException() }
        assertEquals(3,state.results!!.films.size)
    }

    @Test fun tmdbTotalIsIndependentOfPageLength() {
        val api = Tmdb("test") { _,_ -> """{"total_results":123,"total_pages":7,"results":[{"id":7,"title":"Test"}]}""" }
        assertEquals(123,api.browse(Listing(Shelf.DISCOVER),1).total)
    }
}
