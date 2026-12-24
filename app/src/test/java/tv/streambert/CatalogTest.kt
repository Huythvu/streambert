package tv.streambert

import org.junit.Assert.*
import org.junit.Test

class CatalogTest {
    @Test fun times() {
        assertEquals("0:00", clock(-1))
        assertEquals("42:00", clock(2520))
        assertEquals("1:52:00", clock(6720))
    }

    @Test fun completedTitlesStartOver() {
        assertEquals(0, resumeAt(100,100))
        assertEquals(0, resumeAt(-5,100))
        assertEquals(99, resumeAt(99,100))
    }

    @Test fun streamAddresses() {
        listOf("", "file:///sample", "http://example.org", "https://a:b@example.org", "https:video").forEach {
            assertNull(streamUrl(it))
        }
        assertEquals("https://example.org/test.m3u8?q=2", streamUrl(" https://example.org/test.m3u8?q=2 "))
    }
}
