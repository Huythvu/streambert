package tv.streambert

import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class RatingsTest {
    private val movie = Film(157336,"Interstellar","2014","",null,null,8.4)
    private val anime = Film(1429,"Attack on Titan","2013","",null,null,8.6,true,anime=true)
    private val api = Tmdb("sample") { path, _ ->
        if (path == "tv/1429/external_ids") return@Tmdb "{}"
        assertEquals("movie/157336/external_ids",path)
        """{"imdb_id":"tt0816692"}"""
    }
    private val match = """{"title":{"english":"Attack on Titan"},"format":"TV",
        "startDate":{"year":2013},"averageScore":85}"""
    private fun page(items: String) = JSONObject("""{"data":{"Page":{"media":[$items]}}}""")

    private fun resolve(film: Film, lookup: RatingLookup) = runBlocking {
        val ratings = Ratings(lookup,this)
        ratings.load(film)
        ratings.load(film)
        coroutineContext.job.children.toList().joinAll()
        ratings.load(film)
        ratings.current(film)?.label
    }

    @Test fun imdbRequiresMatchingIdAndTypeAndCachesLookups() {
        var calls = 0
        val client = RatingLookup(api) { url, body ->
            assertNull(body)
            assertEquals("https://v3-cinemeta.strem.io/meta/movie/tt0816692.json",url)
            calls++
            JSONObject("""{"meta":{"id":"tt0816692","type":"movie","imdbRating":"8.7"}}""")
        }
        assertEquals("IMDb 8.7",resolve(movie,client))
        assertEquals(1,calls)
        for (pair in listOf("tt0816692" to "series","tt1234567" to "movie")) {
            assertEquals("TMDB 8.4",resolve(movie,RatingLookup(api) { _,_ ->
                JSONObject("""{"meta":{"id":"${pair.first}","type":"${pair.second}","imdbRating":"8.7"}}""")
            }))
        }
    }

    @Test fun animeUsesOnePublicLookupAndCachesIt() {
        var calls = 0
        val lookup = RatingLookup(api) { url, body ->
            calls++
            assertEquals("https://graphql.anilist.co", url)
            assertEquals(anime.name, body!!.getJSONObject("variables").getString("name"))
            page(match)
        }
        assertEquals("AniList 85%", resolve(anime, lookup))
        assertEquals(1, calls)
    }

    @Test fun missingOrUnavailableAnimeScoreKeepsTmdb() {
        for (invalid in listOf("0","null","101")) {
            assertEquals("TMDB 8.6", resolve(anime, RatingLookup(api) { _,_ -> page(match.replace("85",invalid)) }))
        }
        assertEquals("TMDB 8.6", resolve(anime, RatingLookup(api) { _,_ -> throw java.net.SocketTimeoutException() }))
    }

    @Test fun uncertainMatchesKeepTmdb() {
        for (items in listOf("$match,$match", match.replace("2013","2014"),
            match.replace("TV","MOVIE"),match.replace("Titan","Titan II"))) {
            assertEquals("TMDB 8.6",resolve(anime,RatingLookup(api) { _,_ -> page(items) }))
        }
    }

    @Test fun animeAndReleaseDateSurviveSaving() {
        val raw = JSONObject("""{"id":1429,"name":"Attack on Titan","media_type":"tv",
            "first_air_date":"2013-04-07","genre_ids":[16,10759],"original_language":"ja"}""")
        val film = Film.read(raw)!!
        assertTrue(film.anime)
        assertEquals(film,Film.read(JSONObject(film.json())))
        assertFalse(film.released(LocalDate.parse("2013-04-06")))
        assertTrue(film.released(LocalDate.parse("2013-04-07")))
        assertFalse(Film.read(raw.put("original_language","en"))!!.anime)
        assertNull(resolve(film.copy(releaseDate="2999-01-01"), RatingLookup(api) { _,_ ->
            throw AssertionError("Unexpected request")
        }))
    }
}
