package tv.streambert

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SeriesTest {
    private val api = Tmdb("test") { path, _ ->
        when (path.substringBefore('?')) {
            "trending/tv/week" -> """{"results":[{"id":7,"name":"Seas","first_air_date":"2025-01-02"}]}"""
            "search/multi" -> """{"results":[{"id":7,"media_type":"movie","title":"Film"},
                {"id":7,"media_type":"tv","name":"Seas"},{"id":8,"media_type":"person","name":"Actor"}]}"""
            "tv/7" -> """{"seasons":[{"season_number":0},{"season_number":3},{"season_number":1},
                {"season_number":2,"episode_count":0}]}"""
            "tv/7/season/1" -> """{"episodes":[{"episode_number":3,"name":"Storm","runtime":44},
                {"episode_number":1,"name":"Rain","still_path":"/a.jpg","overview":"Some rain."},
                {"episode_number":1},{"episode_number":0},{"season_number":2,"episode_number":4}]}"""
            "tv/7/season/3" -> """{"episodes":[{"episode_number":1},{"episode_number":2,"air_date":"2999-01-01"}]}"""
            else -> error(path)
        }
    }

    @Test fun mixedResultsAndLegacyMovieKeys() {
        val titles = api.movies(Shelf.SEARCH, "water")
        assertEquals(listOf("7","tv.7"), titles.map { it.key })
        assertEquals("2025", api.movies(Shelf.SERIES).single().year)
        assertEquals("7", Film.read(JSONObject("""{"id":7,"title":"Film"}"""))!!.key)
        assertEquals(titles.last(), Film.read(JSONObject(titles.last().json())))
    }

    @Test fun seasonOrderAndEpisodeProgress() {
        assertEquals(listOf(1,3,0), api.seasons(7).map { it.number })
        val episodes = api.episodes(7,1)
        assertEquals(listOf(1,3), episodes.map { it.number })
        val item = api.movies(Shelf.SERIES).single().copy(episode = episodes.first())
        assertEquals("tv.7.1.1", item.key)
        assertEquals("tv.7", item.catalogKey)
        val progress = WatchProgress(item, 42, 900, 12L)
        assertEquals(progress, WatchProgress.decode(progress.encode()))
        assertNotEquals(item.key, item.copy(episode = episodes.last()).key)
    }

    @Test fun nextEpisodeAcrossSeasonsAndUnairedBoundary() {
        val episodes = api.episodes(7,1)
        assertEquals(null to episodes.last(), api.neighbors(7,episodes.first()))
        val next = api.neighbors(7,episodes.last()).second!!
        assertEquals("S3 E1", next.code)
        assertEquals(episodes.last() to null, api.neighbors(7,next))
    }

    @Test fun providersStayOnTheSelectedEpisode() {
        val episode = Episode(2, 4, "Pilot")
        for (provider in MovieProvider.entries) {
            val url = provider.playerUrl(7,episode)
            assertTrue(url.substringBefore('?').endsWith("7/2/4"))
            assertTrue(provider.allowsNavigation(url,7,episode))
            assertFalse(provider.allowsNavigation(url,7,episode.copy(number = 5)))
            assertFalse(provider.allowsNavigation(url,7))
            assertEquals(provider.movieUrl(7), provider.playerUrl(7,null))
        }
    }

    @Test fun scrubbingAcceleratesAndClamps() {
        assertEquals(15, scrub(0,600,true,0))
        assertEquals(60, scrub(0,600,true,7))
        assertEquals(120, scrub(0,600,true,20))
        assertEquals(0, scrub(25,600,false,20))
        assertEquals(599, scrub(590,600,true,0))
    }
}
