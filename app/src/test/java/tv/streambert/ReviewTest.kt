package tv.streambert

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReviewTest {
    @Test fun vidfastUndeterminedTagsUseTheLanguageLabel() {
        val tracks = parseTracks("""[{"index":0,"title":"Danish (full)","lang":"und"},
            {"index":1,"title":"English (full)","lang":"und"},{"index":2,"title":"Custom","lang":"und"}]""")
        assertEquals("en", tracks[1].preference)
        assertEquals("custom", tracks[2].preference)
        assertEquals(1, captionChoice(tracks, "en"))
        assertEquals(0, captionChoice(tracks, "da"))
        assertEquals(-1, captionChoice(tracks, "off"))
        val competing = tracks + CaptionTrack(9, "English", true, "en")
        assertEquals(1, captionChoice(competing, "en", "English (full)"))
        assertEquals(9, captionChoice(competing, "en", "Missing"))
        assertEquals(0, captionChoice(competing, "da", "English (full)"))
    }

    @Test fun streamChoicesKeepTheProviderOrderAndRejectInvalidSelections() {
        val raw = """[{"label":"Japanese","selected":true},{"label":"English"}]"""
        assertEquals(listOf(StreamOption("Japanese",true),StreamOption("English",false)), streamOptions(raw))
        assertTrue(streamOptions("""[{"label":""},{"label":"English"}]""").isEmpty())
        assertTrue(streamOptions("null").isEmpty())
        assertThrows(IllegalArgumentException::class.java) { streamMenuScript(true, -1) }
        assertThrows(IllegalArgumentException::class.java) { streamMenuScript(false, 64) }
    }

    @Test fun customOverlayUsesTheSameCaptionStyleAndFixedBottomInsetAfterSeeking() {
        val css = CaptionStyle(28, CaptionInk.YELLOW, CaptionBox.SOLID).cueScript()
        val overlay = css.substringAfter("html body .caption-overlay {", "")
        assertTrue(overlay.contains("bottom:7.78vh !important"))
        assertTrue(overlay.contains("color:#FFE270"))
        assertTrue(overlay.contains("rgba(0,0,0,1.0)"))
        assertTrue(overlay.contains("font-size:"))
        assertTrue(overlay.contains("transition:none"))
        assertTrue(TV_VIDEO_CONTROLS.contains(".caption-overlay"))
    }

    @Test fun keepSelectedTranslationWhenThereAreSeveralEnglishTracks() {
        val tracks = listOf(CaptionTrack(500,"English",false,"en"),
            CaptionTrack(502,"English 2",true,"en"),CaptionTrack(504,"Arabic",false,"ar"))
        assertEquals(502,captionChoice(tracks,"en"))
        assertEquals(504,captionChoice(tracks,"ar"))
        assertEquals(-1,captionChoice(tracks,"off"))
    }

    @Test fun subtitleAppearanceCyclesAndProducesBoundedWebVttStyle() {
        val style = CaptionStyle()
        assertEquals(style,style.nextSize().nextSize().nextSize().nextSize())
        assertEquals(style,style.nextColor().nextColor().nextColor())
        assertEquals(style,style.nextBox().nextBox().nextBox())
        val css = style.nextBox().nextColor().cueScript()
        assertTrue(css.contains("video::cue"))
        assertTrue(css.contains("#FFE270"))
        assertTrue(css.contains("rgba(0,0,0,1.0)"))
    }

    @Test fun manualSourceNeverFallsThroughEvenWithAutomaticBackups() {
        for (provider in MovieProvider.entries) {
            assertEquals(listOf(provider), MovieProvider.order(provider, true))
        }
    }

    @Test fun backupsRequireOptInAndNeverStartFirst() {
        val backups = MovieProvider.backups
        assertTrue(backups.none { it in MovieProvider.order(null) })
        assertEquals(MovieProvider.VIDRIFT, MovieProvider.order(null, true).first())
        assertEquals(backups, MovieProvider.order(null, true).drop(1))
    }

    @Test fun captionDefaultsRespectRegionAndExplicitOff() {
        val tracks = listOf(CaptionTrack(2, "English", false), CaptionTrack(3, "Svenska", false, "sv-SE"),
            CaptionTrack(4, "Swedish", false, "sv"))
        assertEquals(2, captionChoice(tracks, "en"))
        assertEquals(3, captionChoice(tracks, "sv-se"))
        assertEquals(4, captionChoice(tracks, "sv"))
        assertEquals(3, captionChoice(tracks, "sv-fi"))
        assertEquals(-1, captionChoice(tracks, "off"))
        assertNull(captionChoice(tracks, null))
        assertNull(captionChoice(tracks, "vi"))
    }

    @Test fun toolbarTraversesEveryAvailableControlBothWays() {
        for (prev in listOf(false,true)) for (next in listOf(false,true)) {
            val row = listOfNotNull(Tool.SPEED, Tool.PREVIOUS.takeIf { prev }, Tool.PLAY,
                Tool.NEXT.takeIf { next }, Tool.CC, Tool.SETTINGS)
            row.forEachIndexed { index, item ->
                assertEquals(row.getOrNull(index+1) ?: item, item.horizontal(true,prev,next))
                assertEquals(row.getOrNull(index-1) ?: item, item.horizontal(false,prev,next))
                assertEquals(Tool.TIME, item.vertical(true))
                assertEquals(item, item.vertical(false))
            }
        }
    }

    @Test fun detailsLimitTrailerLinksAndIgnoreMissingCredits() {
        val raw = """{"runtime":115,"genres":[{"name":"Drama"}],"belongs_to_collection":{"id":7,"name":"Orbit"},
            "credits":{"cast":[{"id":7,"name":"A"},{"id":7,"name":"A"},{"id":0,"name":"X"}]},
            "videos":{"results":[{"key":"../bad-link","site":"YouTube","type":"Trailer","official":true},
            {"key":"abcdefghijk","site":"YouTube","type":"Trailer","official":true}]}}"""
        val info = TitleDetails.read(JSONObject(raw))
        assertEquals("115 min   ·   Drama", info.info)
        assertEquals(listOf(Credit(7,"Orbit",true), Credit(7,"A")), info.links)
        assertEquals("abcdefghijk", info.trailer)
        assertNull(TitleDetails.read(JSONObject(raw.replace("true","false"))).trailer)
        assertTrue(TitleDetails.read(JSONObject()).links.isEmpty())
    }

    @Test fun worksFilterAdultsKeepBothTypesAndSortByPopularity() {
        val api = Tmdb("test") { path, _ ->
            assertTrue(path.startsWith("person/7/combined_credits?"))
            """{"cast":[{"id":2,"title":"Film","media_type":"movie"},{"id":2,"title":"Film"},
                {"id":5,"title":"Skip","adult":true},{"id":2,"name":"Series","media_type":"tv","popularity":4}]}"""
        }
        assertEquals(listOf("tv.2","2"), api.works(Credit(7,"A")).map { it.key })
    }

    @Test fun collectionInReleaseOrder() {
        val api = Tmdb("test") { path, _ ->
            assertTrue(path.startsWith("collection/1?"))
            """{"parts":[{"id":3,"title":"B","release_date":"2025-01-01"},{"id":2,"title":"A","release_date":"2020-01-01"}]}"""
        }
        assertEquals(listOf(2,3), api.works(Credit(1,"Set",true)).map { it.id })
    }
}
