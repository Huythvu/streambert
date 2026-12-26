package tv.streambert

import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.io.IOException

class PerformanceTest {
    @Test fun obsoleteSearchCannotPublishResultsOrConsumeAPage() = runBlocking {
        val feed = CatalogFeed()
        val entered = CompletableDeferred<Unit>()
        val job = launch {
            feed.load {
                entered.complete(Unit)
                Thread.sleep(5000)
                CatalogPage(emptyList(),false)
            }
        }
        withTimeout(2500) {
            entered.await()
            job.cancelAndJoin()
        }
        assertTrue(feed.items.isEmpty() && feed.error.isEmpty() && feed.more && !feed.loading)
        assertEquals(1,feed.next)
    }

    @Test fun cacheBoundsLifetimeAndRecency() {
        var time = 0L
        val cache = MetadataCache<Int,String?>(2,1000) { time }
        assertNull(cache.get(1) { null })
        cache.get(2) { "two" }
        assertNull(cache.get(1) { error("cached missing logo") })
        cache.get(3) { "three" }
        assertEquals("evicted",cache.get(2) { "evicted" })
        time = 1000
        assertEquals("expired",cache.get(3) { "expired" })
    }

    @Test fun overlappingRequestsShareWorkAndDoNotBlockOtherKeys() {
        val cache = MetadataCache<Int,Int>(4,5000)
        val count = AtomicInteger()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(3)
        try {
            fun work() = cache.get(1) {
                val n = count.incrementAndGet()
                entered.countDown()
                check(release.await(5,TimeUnit.SECONDS))
                n
            }
            val a = pool.submit<Int> { work() }
            assertTrue(entered.await(2,TimeUnit.SECONDS))
            val b = pool.submit<Int> { work() }
            assertEquals(2,pool.submit<Int> { cache.get(2) { 2 } }.get(2,TimeUnit.SECONDS))
            release.countDown()
            assertEquals(a.get(2,TimeUnit.SECONDS),b.get(2,TimeUnit.SECONDS))
            assertEquals(1,count.get())
        } finally { release.countDown(); pool.shutdownNow() }
    }

    @Test fun errorsAllowRetryAndNeverPoisonCache() {
        val cache = MetadataCache<Int,String>(2,1000)
        assertThrows(IOException::class.java) { cache.get(7) { throw IOException() } }
        assertEquals("retry",cache.get(7) { "retry" })
    }

    @Test fun browsingEpisodesThenCheckingNeighborsReusesSeason() {
        var calls = 0
        val api = Tmdb("test") { _,_ ->
            calls++
            """{"episodes":[{"episode_number":1},{"episode_number":2},{"episode_number":3}]}"""
        }
        val list = api.episodes(1,1)
        assertEquals(list.first() to list.last(),api.neighbors(1,list[1]))
        assertEquals(1,calls)
        api.episodes(1,2)
        api.episodes(2,1)
        assertEquals(3,calls)
    }

    @Test fun repeatedLifecycleCallbacksWriteOneCheckpoint() {
        val tracker = PlaybackTracker(0)
        assertFalse(tracker.checkpointChanged())
        tracker.tick(FrameSample(4.0,100,100))
        tracker.tick(FrameSample(5.0,125,100))
        assertTrue(tracker.checkpointChanged())
        repeat(3) { assertFalse(tracker.checkpointChanged()) }
        tracker.tick(FrameSample(6.0,150,100))
        assertTrue(tracker.checkpointChanged())
        tracker.tick(FrameSample(0.0,0,0,true,true))
        assertFalse(tracker.checkpointChanged())
    }

    @Test fun onlyOneNetworkReloadPerSource() {
        val recovery = NetworkRecovery()
        assertTrue(recovery.tryOnce())
        assertFalse(recovery.tryOnce())
        assertTrue(NetworkRecovery().tryOnce())
    }

    @Test fun artworkBudgetFitsOlderDevices() {
        assertEquals(8,artworkBudget(64,true) / 1048576)
        assertEquals(16,artworkBudget(256,true) / 1048576)
        assertEquals(40,artworkBudget(512,false) / 1048576)
    }
}
