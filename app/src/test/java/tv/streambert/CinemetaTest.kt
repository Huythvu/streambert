package tv.streambert

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class CinemetaTest {
    private val today = LocalDate.parse("2025-01-01")
    @Test fun queriesCatalogHostDirectlyIncludingGenre() {
        assertEquals("https://cinemeta-catalogs.strem.io/top/catalog/series/top/genre=Anime.json",
            Cinemeta.ANIME.url)
        assertEquals("https://cinemeta-catalogs.strem.io/imdbRating/catalog/movie/imdbRating.json",
            Cinemeta.FEATURED.url)
        assertTrue(Cinemeta.NEW.url.endsWith("/year/catalog/movie/year.json"))
    }
    private fun entry(id: Int, score: String = "8.0") = JSONObject()
        .put("id","tt100000$id").put("moviedb_id",id).put("type","movie")
        .put("released","2024-01-01T00:00:00Z").put("name","Test $id").put("imdbRating",score)

    private fun read(vararg items: JSONObject) =
        Cinemeta.MOVIES.read(JSONObject().put("metas",org.json.JSONArray(items.toList())),today)

    @Test fun requiresConsistentReleasedTitlesAndDeduplicates() {
        val items = read(entry(1),entry(1),entry(2).put("id","../../bad"),
            entry(3).put("imdb_id","tt1234567"),entry(4).put("adult",true),
            entry(5).put("type","series"),entry(6).put("released","2026-03-01"),
            entry(7).put("released",JSONObject.NULL),entry(8).put("moviedb_id",0))
        val film = items.single().film
        assertEquals(1,film.id)
        assertEquals(film,Film.read(JSONObject(film.json())))
        assertEquals("https://images.metahub.space/poster/small/tt1000001/img",film.image(false))
        assertEquals(0.0,film.rating,0.0)
    }

    @Test fun catalogScoresAreImmediatelyAvailableAndDoNotMaskAnime() = runBlocking {
        val items = read(entry(1),entry(2,"9.0"),entry(3,"11"),entry(4,"7.4"),
            entry(5).put("genres",org.json.JSONArray().put("Anime")))
        val ratings = Ratings(RatingLookup(Tmdb("test") { _,_ -> throw AssertionError() }),this)
        ratings.prime(items)
        ratings.load(items.first().film)
        assertEquals("IMDb 8.0",ratings.current(items.first().film)?.label)
        assertNull(ratings.current(items.last().film))
        assertEquals(listOf(2,1),Cinemeta.FEATURED.row(items).map { it.id })
    }

    @Test fun rankingExcludesHistoryAndOnlyBoostsWithinFourPlaces() {
        val films = (1..7).map { Film(it,"Title","2020","",null,null,0.0) }
        val ranked = rankPicks(films + films.first(),setOf("2"),mapOf("4" to 8.5,"7" to 10.0))
        assertEquals(listOf(4,1,3,7,5,6),ranked.map { it.id })
    }

    @Test fun onlySupportedSourcesReceiveSafeLanguageCodes() {
        val supported = listOf(MovieProvider.VIDRIFT, MovieProvider.VIDFAST)
        for (source in supported) {
            assertTrue(source.playerUrl(1,null,"en-US").endsWith("&sub=en"))
            assertTrue(source.playerUrl(1,Episode(1,2,"Episode"),"da").endsWith("&sub=da"))
            for (invalid in listOf("off","da&bad","English",null)) {
                assertEquals(source.movieUrl(1),source.playerUrl(1,null,invalid))
            }
        }
        for (other in MovieProvider.entries - supported)
            assertEquals(other.movieUrl(1),other.playerUrl(1,null,"en"))
    }
}
