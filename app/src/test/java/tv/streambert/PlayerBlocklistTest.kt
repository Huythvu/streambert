package tv.streambert

import org.junit.Assert.*
import org.junit.Test

class PlayerBlocklistTest {
    @Test fun rotatedHostsMatchOnlyAtDomainBoundaries() {
        for (host in listOf("nc313wwmv2z816r5h2.cfd", "ujtz8m15vepr3igye.rest",
            "profitableratecpm.com", "googlesyndication.com", "popads.net")) {
            assertTrue(PlayerBlocklist.blocks("new.${host.uppercase()}."))
            assertFalse(PlayerBlocklist.blocks("not$host"))
            assertFalse(PlayerBlocklist.blocks("$host.example.org"))
        }
    }

    @Test fun repeatedSegmentsAndCaptionRequestsRemainAllowed() {
        repeat(3) {
            assertFalse(PlayerBlocklist.blocks("media.example.org", "/ad-overlay.ts"))
            assertFalse(PlayerBlocklist.blocks("opensubs.vidfast.vc"))
            assertTrue(PlayerBlocklist.blocks("umami.vidfast.vc"))
            assertFalse(PlayerBlocklist.blocks("yt3.ggpht.com", "/video"))
            assertTrue(PlayerBlocklist.blocks("yt3.ggpht.com", "/ytc/example"))
        }
    }

    @Test fun vidfastRejectsExternalHtmlButKeepsCdnFetches() {
        val source = MovieProvider.VIDFAST
        val html = "text/html,application/xhtml+xml,*/*"
        assertTrue(PlayerBlocklist.blocksFrame(source, "vidfast.vc.example.com", html))
        assertTrue(PlayerBlocklist.blocksFrame(source, "notvidfast.vc", html))
        assertFalse(PlayerBlocklist.blocksFrame(source, "vidfast.vc", html))
        assertFalse(PlayerBlocklist.blocksFrame(source, "api.vidfast.vc", html))
        for (accept in listOf(null, "*/*", "video/mp4", "text/vtt", "application/json"))
            assertFalse(PlayerBlocklist.blocksFrame(source, "example.com", accept))
        assertFalse(PlayerBlocklist.blocksFrame(MovieProvider.VIDRIFT, "example.com", html))
    }
}
