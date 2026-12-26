package tv.streambert

import org.junit.Assert.*
import org.junit.Test

class BrowseTest {
    @Test fun recommendationsAlternateAcrossSeedsAndRemoveDuplicates() {
        val api = Tmdb("token") { path, _ ->
            when (path.substringBefore('?')) {
                "movie/1/recommendations" -> """{"results":[{"id":2,"title":"Known"},{"id":3,"title":"New"}]}"""
                "movie/2/recommendations" -> """{"results":[{"id":4,"title":"Other"},{"id":3,"title":"New"}]}"""
                else -> error(path)
            }
        }
        val seed = Film(1, "First", "", "", null, null, 0.0)
        assertTrue(api.recommendations(emptyList()).isEmpty())
        assertEquals(listOf(4,3), api.recommendations(listOf(seed,seed,seed.copy(id=2))).map { it.id })
    }
    @Test fun profileIsolationPreservesOldStore() {
        assertEquals("tmdb_watchlist", profileStore("tmdb_watchlist", "main"))
        assertNotEquals(profileStore("movie_progress","one"),profileStore("movie_progress","two"))
    }
    @Test fun recentQueriesAreBoundedAndDeduplicated() {
        assertEquals(listOf("Ocean","Film"),recentSearches(listOf("ocean","Film"), " Ocean "))
        assertEquals(8,recentSearches((1..10).map { it.toString() }, "new").size)
    }
    @Test fun movieAndSeriesFilters() {
        val f = Filters(genres=setOf(Genre(28,"Action")),year=2020,score=7,sort=SortBy.RATING)
        val path = f.path(2)
        assertTrue(path.startsWith("discover/movie?"))
        assertTrue(path.contains("primary_release_year=2020"))
        assertTrue(path.contains("page=2"))
        assertTrue(path.contains("sort_by=vote_average.desc"))
        assertTrue(path.contains("with_genres=28"))
        assertTrue(path.contains("vote_average.gte=7"))
        val tv = f.copy(tv=true,sort=SortBy.NEW).path(3)
        assertTrue(tv.startsWith("discover/tv?"))
        assertTrue(tv.contains("sort_by=first_air_date.desc"))
        assertTrue(tv.contains("first_air_date_year=2020"))
        assertThrows(IllegalArgumentException::class.java) { f.path(501) }
    }
    @Test fun liveGenreAndSimilarFallback() {
        val calls = mutableListOf<String>()
        val api = Tmdb("token") { path, _ ->
            calls += path.substringBefore('?')
            when(calls.last()) {
                "genre/tv/list" -> """{"genres":[{"id":18,"name":"Drama"},{"id":0,"name":"bad"}]}"""
                "discover/tv" -> """{"results":[{"id":8,"name":"Test"}]}"""
                "tv/8/recommendations" -> """{"results":[]}"""
                "tv/8/similar" -> """{"results":[{"id":8,"name":"Test"},{"id":10,"name":"Pilot"}]}"""
                else -> error(path)
            }
        }
        assertEquals(listOf(Genre(18,"Drama")),api.genres(true))
        val show = api.discover(Filters(tv=true)).single()
        assertTrue(show.series)
        assertEquals("tv.10",api.related(show).single().key)
    }
}
