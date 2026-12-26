package tv.streambert

import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class Build30Test {
    private val movie = Film(1,"Title","2020","",null,null,7.2,imdbId="tt1234567")
    private val show = movie.copy(series=true,episode=Episode(1,1,"Pilot"))
    private val api = Tmdb("unused") { _,_ -> error("no TMDB lookup expected") }
    private val memory = mutableMapOf<String,CachedScore>()
    private val store = object : ScoreStore {
        override fun read(key: String, now: Long) = memory[key]
        override fun write(key: String, score: CachedScore, now: Long) { memory[key] = score }
    }

    @Test fun noTemporaryScoreAndOfflineRefreshPreservesImdb() = runBlocking {
        var time = 100L
        var calls = 0
        val lookup = RatingLookup(api) { _,_ ->
            calls++
            if (calls > 1) throw java.io.IOException()
            JSONObject("""{"meta":{"id":"tt1234567","type":"movie","imdbRating":8.5}}""")
        }
        val first = Ratings(lookup,this,store) { time }
        assertNull(first.current(movie))
        first.load(movie)?.join()
        assertEquals("IMDb 8.5",first.current(movie)?.label)
        val reopened = Ratings(lookup,this,store) { time }
        reopened.load(movie)?.join()
        assertEquals(1,calls)
        time += 8 * 86_400_000L
        reopened.load(movie)?.join()
        assertEquals(2,calls)
        assertEquals("IMDb 8.5",reopened.current(movie)?.label)
    }

    @Test fun onlyViewedCatalogScoresPersist() = runBlocking {
        val scores = Ratings(RatingLookup(api),this,store)
        val rating = Rating(RatingSource.IMDB,7.8)
        scores.prime(listOf(CatalogScore(movie,rating),CatalogScore(movie.copy(id=2),rating)))
        assertTrue(memory.isEmpty())
        scores.load(movie)
        coroutineContext.job.children.toList().joinAll()
        assertEquals(1,memory.size)
        assertEquals(rating,memory.values.first().rating)
    }

    @Test fun animeTriesImdbBeforeTmdb() = runBlocking {
        val anime = show.copy(anime=true)
        val lookup = RatingLookup(api) { _,body ->
            if (body != null) JSONObject("""{"data":{"Page":{"media":[]}}}""")
            else JSONObject("""{"meta":{"id":"tt1234567","type":"series","imdbRating":8.1}}""")
        }
        val scores = Ratings(lookup,this)
        scores.load(anime)?.join()
        assertEquals("IMDb 8.1",scores.current(anime)?.label)
        assertNull(scores.current(movie))
    }

    @Test fun desktopAdHostsAreBlockedWithoutMatchingMediaPathsOrSimilarDomains() {
        assertTrue(PlayerBlocklist.blocks("Ads.DoubleClick.net."))
        assertTrue(PlayerBlocklist.blocks("imasdk.googleapis.com"))
        assertTrue(PlayerBlocklist.blocks("yt3.ggpht.com","/ytc/example"))
        assertFalse(PlayerBlocklist.blocks("yt3.ggpht.com","/video"))
        assertFalse(PlayerBlocklist.blocks("notdoubleclick.net"))
        assertFalse(PlayerBlocklist.blocks("doubleclick.net.example.org"))
        assertFalse(PlayerBlocklist.blocks("example.org","/doubleclick.net/master.m3u8"))
        MovieProvider.entries.forEach { assertFalse(PlayerBlocklist.blocks(it.host)) }
    }

    @Test fun shortLifetimeForNewTitles() {
        val day = LocalDate.parse("2026-03-01")
        assertEquals(86_400_000L,movie.copy(releaseDate="2026-01-30").ratingLifetime(day))
        assertEquals(604_800_000L,movie.ratingLifetime(day))
    }

    @Test fun memoryBoundAndDiskFailure() = runBlocking {
        val failing = object : ScoreStore {
            override fun read(key: String, now: Long): CachedScore? = error("IO")
            override fun write(key: String, score: CachedScore, now: Long) = error("IO")
        }
        val ratings = Ratings(RatingLookup(api) { _,_ ->
            JSONObject("""{"meta":{"id":"tt1234567","type":"movie","imdbRating":8.5}}""")
        },this,failing)
        for (i in 1..101) ratings.load(movie.copy(id=i))?.join()
        assertNull(ratings.current(movie))
        assertEquals("IMDb 8.5",ratings.current(movie.copy(id=101))?.label)
    }

    @Test fun languageMatchesOnlyOneTrackAndRespectsActiveTrack() {
        val options = listOf(StreamOption("Japanese",true),StreamOption("English",false))
        assertEquals(1,preferredAudio(options,"en-US"))
        assertNull(preferredAudio(options,"ja"))
        assertNull(preferredAudio(options,"ko"))
        assertNull(preferredAudio(options + options.last(),"en"))
        assertEquals(2,captionChoice(listOf(CaptionTrack(2,"CC",false,"en-US")),"english"))
    }

    @Test fun nextEpisodeDoesNotManufactureProgressOrDuplicateSeries() {
        val next = show.copy(episode=Episode(2,1,"Return"))
        fun queued(title: Film) = JSONObject(title.json()).put("queuedAt",50).toString()
        val progress = WatchProgress(show,40,3600,30)
        assertEquals(listOf(next),continueTitles(listOf(progress),listOf(queued(next))))
        assertEquals(listOf(show),continueTitles(listOf(progress.copy(updated=60)),listOf(queued(next))))
        val future = show.copy(episode=Episode(2,2,"Later",airDate="2999-01-01"))
        assertTrue(continueTitles(emptyList(),listOf(queued(future),"bad")).isEmpty())
    }

    @Test fun ignoredResumeRetriesThenConfirmsMovement() {
        val tracker = PlaybackTracker(600)
        fun tick(t: Int) = tracker.tick(FrameSample(t.toDouble(),t*25L,3600))
        assertEquals(PlaybackTracker.Event.SEEK,tick(1))
        for (t in 2..5) assertEquals(PlaybackTracker.Event.WAIT,tick(t))
        assertEquals(PlaybackTracker.Event.SEEK,tick(6))
        assertEquals(600,tracker.position)
        tick(600)
        assertEquals(PlaybackTracker.Event.SAVE,tick(601))
    }
}
