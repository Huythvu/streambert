package tv.streambert

import org.junit.Assert.*
import org.junit.Test

class MovieProviderTest {
    @Test fun onlyCountMovingVideo() {
        val first = FrameSample(1.0, 20)
        assertNull(FrameSample.parse("null"))
        assertNull(FrameSample.parse("\"waiting\""))
        assertFalse(FrameSample.parse("[2,20]")!!.advancedFrom(first))
        assertFalse(FrameSample.parse("[1,30]")!!.advancedFrom(first))
        assertTrue(FrameSample.parse("[2.15,45]")!!.advancedFrom(first))
    }
    @Test fun desktopRoutesUseTheSelectedTmdbId() {
        assertEquals("https://embed.vidrift.net/embed/movie/775", MovieProvider.VIDRIFT.movieUrl(775).substringBefore('?'))
        assertEquals("https://aether.ist/media/tmdb-movie-775", MovieProvider.AETHER.movieUrl(775))
        assertEquals("https://vidnest.fun/movie/775", MovieProvider.VIDNEST.movieUrl(775))
        assertThrows(IllegalArgumentException::class.java) { MovieProvider.AETHER.movieUrl(0) }
    }

    @Test fun automaticAndManualSelection() {
        val all = MovieProvider.order(null)
        assertEquals(listOf(MovieProvider.VIDRIFT, MovieProvider.VIDNEST, MovieProvider.AETHER), all)
        for (p in all) assertEquals(listOf(p), MovieProvider.order(MovieProvider.fromId(p.name)))
        assertNull(MovieProvider.fromId("retired"))
    }

    @Test fun navigationStaysOnTheMovie() {
        for (p in MovieProvider.entries) {
            val url = p.movieUrl(775)
            assertTrue(p.allowsNavigation(url, 775))
            assertTrue(p.allowsNavigation("$url#play", 775))
            assertFalse(p.allowsNavigation(url, 7))
            assertFalse(p.allowsNavigation(url.replace("https:", "http:"), 775))
            assertFalse(p.allowsNavigation(url.replace(p.host, p.host + ".example.org"), 775))
            assertFalse(p.allowsNavigation("intent://external", 775))
        }
    }
}
