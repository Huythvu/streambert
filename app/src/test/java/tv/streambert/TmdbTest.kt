package tv.streambert

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TmdbTest {
    @Test fun qrLeadsOnlyToTmdbSettings() {
        val bits = com.google.zxing.qrcode.detector.Detector(settingsMatrix()).detect().bits
        val decoded = com.google.zxing.qrcode.decoder.Decoder().decode(bits)
        assertEquals("https://www.themoviedb.org/settings/api", decoded.text)
    }

    private val fake = "example.section.signature"
    private val sample = """{"results":[
        {"id":22,"title":"Glacier","overview":"Snow","release_date":"2026-03-04",
        "vote_average":7.8,"poster_path":"/abcdef.jpg","backdrop_path":"/other.png"},
        {"id":23,"title":"City","release_date":null,"poster_path":null},
        {"id":22,"title":"Repeat"},{"id":24,"title":"Excluded","adult":true},
        {"id":25,"title":null},null]}"""

    @Test fun pastedToken() {
        assertEquals(fake, cleanToken(" Bearer  $fake\n"))
        assertEquals(fake, cleanToken("  $fake "))
        for (invalid in listOf("", "a".repeat(32), "$fake\nHeader:value", "short")) {
            assertThrows(DiscoveryError::class.java) { cleanToken(invalid) }
        }
    }

    @Test fun pathsAndTokenSeparation() {
        val calls = mutableListOf<String>()
        val api = Tmdb(fake) { path, token ->
            assertEquals(fake, token)
            assertFalse(path.contains(fake))
            calls.add(path)
            sample
        }
        api.movies(Shelf.WEEK)
        api.movies(Shelf.POPULAR)
        api.movies(Shelf.TOP)
        api.movies(Shelf.SEARCH, "Star & Sky?")
        assertEquals(listOf("trending/movie/week?language=en-US", "movie/popular?language=en-US",
            "movie/top_rated?language=en-US", "search/multi?language=en-US&include_adult=false&query=Star+%26+Sky%3F"), calls)
    }

    @Test fun filmParsingAndWatchlistRoundTrip() {
        val items = Tmdb(fake) { _, _ -> sample }.movies(Shelf.WEEK)
        assertEquals(listOf(22,23), items.map { it.id })
        assertEquals("2026", items.first().year)
        assertTrue(items.first().image(true)!!.endsWith("/w1280/other.png"))
        assertTrue(items.first().image(false)!!.endsWith("/w342/abcdef.jpg"))
        assertNull(items.last().image(true))
        assertEquals("", items.last().year)
        items.forEach { assertEquals(it, Film.read(JSONObject(it.json()))) }
    }

    @Test fun separateErrors() {
        checkStatus(200)
        val reasons = listOf(401,403,429,503).map { code ->
            friendlyError(assertThrows(DiscoveryError::class.java) { checkStatus(code) })
        }
        assertEquals(4, reasons.distinct().size)
        assertFalse(reasons.contains(friendlyError(java.net.SocketTimeoutException())))
    }

    @Test fun emptyResponse() {
        assertTrue(Tmdb(fake) { _, _ -> """{"results":[]}""" }.movies(Shelf.WEEK).isEmpty())
    }
}
