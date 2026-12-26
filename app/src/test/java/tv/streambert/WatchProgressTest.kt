package tv.streambert

import org.junit.Assert.*
import org.junit.Test
import tv.streambert.PlaybackTracker.Event.*

class WatchProgressTest {
    private val movie = Film(12, "Home", "2024", "A film", "/ab.jpg", null, 8.0)
    private fun sample(time: Int, frames: Long = time.toLong() * 25) =
        FrameSample(time.toDouble(), frames, 3600)

    @Test fun roundTripAndCorruptHistory() {
        val record = WatchProgress(movie, 605, 3600, 1000)
        assertEquals(record, WatchProgress.decode(record.encode()))
        assertEquals(50, record.remainingMinutes)
        assertNull(WatchProgress.decode("garbage"))
        assertNull(WatchProgress.decode(record.copy(duration = 0).encode()))
    }

    @Test fun omitAccidentalStartsAndCredits() {
        assertFalse(WatchProgress.resumable(4, 100))
        assertTrue(WatchProgress.resumable(5, 100))
        assertTrue(WatchProgress.resumable(94, 100))
        assertFalse(WatchProgress.resumable(95, 100))
        assertFalse(WatchProgress.resumable(100, 100))
    }

    @Test fun webViewSamplesAreBounded() {
        assertEquals(sample(20), FrameSample.parse("[20,500,3600,false,false]"))
        listOf("[NaN,5]", "[-1,3]", "[10,2,-1,false,false]", "[10,12,100,1,false]",
            "[10,-2,3600,false,false]").forEach { assertNull(FrameSample.parse(it)) }
    }

    @Test fun earlyRemoteSeekOverridesAutomaticResume() {
        for (start in listOf(0, 170)) {
            val tracker = PlaybackTracker(start)
            assertEquals(WAIT, tracker.tick(sample(start)))
            tracker.userSeek()
            assertEquals(start, tracker.position)
            assertEquals(SAVE, tracker.tick(sample(start + 15)))
            assertEquals(start + 15, tracker.position)
        }
    }

    @Test fun fallbackSeeksBeforeReplacingProgress() {
        val first = PlaybackTracker(100)
        assertEquals(WAIT, first.tick(sample(100)))
        assertEquals(SAVE, first.tick(sample(101)))
        val second = PlaybackTracker(first.position)
        assertEquals(SEEK, second.tick(sample(1)))
        assertEquals(WAIT, second.tick(sample(2)))
        assertEquals(101, second.position)
        assertEquals(WAIT, second.tick(sample(101)))
        assertEquals(SAVE, second.tick(sample(102)))
        assertEquals(102, second.position)
    }

    @Test fun failedSeekNeverOverwritesCheckpoint() {
        val t = PlaybackTracker(600)
        assertEquals(SEEK, t.tick(sample(1)))
        repeat(23) { assertEquals(if (it == 4 || it == 9) SEEK else WAIT, t.tick(sample(it + 2))) }
        assertEquals(TIMEOUT, t.tick(sample(25)))
        assertFalse(t.started)
        assertEquals(600, t.position)
    }

    @Test fun pausedVideoDoesNotTimeOutButFrozenFramesDo() {
        val t = PlaybackTracker(10)
        t.tick(sample(10))
        t.tick(sample(11))
        repeat(60) { assertEquals(WAIT, t.tick(sample(11).copy(paused = true))) }
        repeat(24) { assertEquals(WAIT, t.tick(sample(12 + it, 275))) }
        assertEquals(TIMEOUT, t.tick(sample(36, 275)))
        assertEquals(11, t.position)
    }

    @Test fun startOverOverridesProviderBookmark() {
        val t = PlaybackTracker(0)
        assertEquals(SEEK, t.tick(sample(240)))
        assertEquals(WAIT, t.tick(sample(1)))
        assertEquals(SAVE, t.tick(sample(2)))
        assertEquals(2, t.position)
    }

    @Test fun saveSeekWhilePausedOnConfirmedTimeline() {
        val tracker = PlaybackTracker(0)
        tracker.tick(sample(1))
        tracker.tick(sample(2))
        assertEquals(SAVE, tracker.tick(sample(60).copy(paused = true)))
        assertEquals(60, tracker.position)
        assertEquals(WAIT, tracker.tick(sample(60).copy(paused = true)))
    }

    @Test fun seekBackAndFinish() {
        val t = PlaybackTracker(200)
        t.tick(sample(200))
        t.tick(sample(201))
        t.tick(sample(190))
        assertEquals(SAVE, t.tick(sample(191)))
        assertEquals(191, t.position)
        assertEquals(END, t.tick(sample(3600).copy(ended = true, paused = true)))
        assertTrue(t.ended)
    }

    @Test fun missingVideoAfterPlaybackTriggersTimeout() {
        val t = PlaybackTracker(0)
        t.tick(sample(1))
        t.tick(sample(2))
        repeat(24) { assertEquals(WAIT, t.tick(null)) }
        assertEquals(TIMEOUT, t.tick(null))
    }

    @Test fun autoMovesOnFromFrozenVideoAtLastConfirmedPosition() {
        val tracker = PlaybackTracker(300, hasFallback = true)
        tracker.tick(sample(300))
        tracker.tick(sample(301))
        repeat(11) { assertEquals(WAIT,tracker.tick(sample(302 + it, 7525))) }
        assertEquals(TIMEOUT,tracker.tick(null))
        assertEquals(301,tracker.position)
        assertEquals(SEEK,PlaybackTracker(tracker.position).tick(sample(0)))
    }

    @Test fun automaticFallbackAllowsStartupAndResetsAfterRecoveryOrPause() {
        val tracker = PlaybackTracker(0, hasFallback = true)
        repeat(20) { assertEquals(WAIT,tracker.tick(null)) }
        tracker.tick(sample(1))
        tracker.tick(sample(2))
        repeat(11) { tracker.tick(null) }
        assertEquals(SAVE,tracker.tick(sample(3)))
        repeat(30) { assertEquals(WAIT,tracker.tick(sample(3).copy(paused=true))) }
        assertEquals(0,tracker.idleSeconds)
    }
}
