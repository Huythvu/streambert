package tv.streambert

import org.junit.Assert.*
import org.junit.Test

class MovieProviderTest {
    @Test fun resolutionUsesCurrentVideoDimensionsAndToleratesMissingValues() {
        assertEquals("1920 × 1080", FrameSample.parse("[4,90,600,false,false,1920,1080]")!!.resolution)
        assertEquals("1280 × 720", FrameSample.parse("[5,110,600,true,false,1280,720]")!!.resolution)
        assertEquals("", FrameSample.parse("[6,120,600,false,false,0,720]")!!.resolution)
        assertEquals("", FrameSample.parse("[6,120,600,false,false]")!!.resolution)
    }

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
        assertEquals(listOf(MovieProvider.VIDRIFT), MovieProvider.order(null))
        assertEquals(listOf(MovieProvider.VIDRIFT), MovieProvider.order(null, false))
        assertEquals(listOf(MovieProvider.VIDRIFT, MovieProvider.VIDFAST, MovieProvider.VIDNEST, MovieProvider.AETHER),
            MovieProvider.order(null, true))
        for (p in MovieProvider.entries) assertEquals(listOf(p), MovieProvider.order(p))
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

    @Test fun vidfastUsesDesktopMovieAndEpisodeRoutes() {
        val provider = MovieProvider.VIDFAST
        val episode = Episode(2,4,"Episode")
        val url = provider.playerUrl(122,episode,"ja")
        assertEquals("https://vidfast.vc/movie/122",provider.movieUrl(122).substringBefore('?'))
        assertEquals("https://vidfast.vc/tv/122/2/4",url.substringBefore('?'))
        assertTrue(url.endsWith("&sub=ja"))
        assertTrue(provider.allowsNavigation(url,122,episode))
        assertFalse(provider.allowsNavigation(url,122,episode.copy(number=5)))
        assertFalse(provider.allowsNavigation(url.replace("vidfast.vc","vidfast.vc.example"),122,episode))
    }
}
