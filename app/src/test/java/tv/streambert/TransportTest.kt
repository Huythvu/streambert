package tv.streambert

import org.junit.Assert.*
import org.junit.Test

class TransportTest {
    @Test fun contextualPlaybackButtons() {
        assertEquals(Tool.CC, Tool.PLAY.horizontal(true,false,false))
        assertEquals(Tool.SPEED, Tool.PLAY.horizontal(false,false,true))
        assertEquals(Tool.PREVIOUS, Tool.PLAY.horizontal(false,true,true))
        assertEquals(Tool.NEXT, Tool.PLAY.horizontal(true,true,true))
        assertEquals(Tool.PLAY, Tool.NEXT.horizontal(false,true,true))
        assertEquals(Tool.TIME, Tool.PREVIOUS.vertical(true))
        assertEquals(Tool.TIME, Tool.TIME.vertical(true))
        assertEquals(Tool.PLAY, Tool.TIME.vertical(false))
        assertEquals(Tool.PLAY, Tool.SPEED.horizontal(true,false,false))
        assertEquals(Tool.PREVIOUS, Tool.SPEED.horizontal(true,true,true))
        assertEquals(Tool.CC, Tool.NEXT.horizontal(true,true,true))
        assertEquals(Tool.PLAY, Tool.CC.horizontal(false,true,false))
        assertEquals(Tool.SETTINGS, Tool.CC.horizontal(true,true,true))
    }

    @Test fun captionIndicesAndLanguageFallback() {
        val result = parseTracks("""[{"index":2,"title":"English","active":true},{"index":5,"lang":"sv"},{"index":-1}]""")
        assertEquals(listOf(CaptionTrack(2,"English",true),CaptionTrack(5,"Swedish",false,"sv")), result)
        assertTrue(parseTracks("null").isEmpty())
        assertTrue(parseTracks("garbage").isEmpty())
        assertThrows(IllegalArgumentException::class.java) { captionScript(-2) }
    }

    @Test fun srtTimingAndBackwardSeek() {
        val captions = SubtitleFile.parse("\uFEFF1\r\n00:00:01,100 --> 00:00:02,800\r\n<i>Hi</i>\r\nthere\r\n\r\n2\r\n00:00:03,000 --> 00:00:04,000\r\nHello")
        assertEquals("", captions.at(1099))
        assertEquals("Hi\nthere", captions.at(1100))
        assertEquals("", captions.at(2800))
        assertEquals("Hello", captions.at(3000))
        assertEquals("Hi\nthere", captions.at(2400))
    }

    @Test fun webVttCueIdsAndSettings() {
        val captions = SubtitleFile.parse("WEBVTT\n\ncue1\n01:03.200 --> 01:05.000 align:start\nRain &amp; snow")
        assertEquals("Rain & snow", captions.at(63500))
        assertEquals("", captions.at(65000))
        assertThrows(IllegalArgumentException::class.java) { SubtitleFile.parse("No timing") }
    }
}
