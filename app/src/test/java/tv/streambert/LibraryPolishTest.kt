package tv.streambert

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LibraryPolishTest {
    private val movie = Film(12, "Home", "2024", "", null, null, 8.0)
    private fun episode(number: Int) = movie.copy(series = true, episode = Episode(1, number, "Episode"))
    private fun entry(film: Film, time: Long, finished: Boolean) =
        JSONObject(film.json()).put("when", time).put("watched", finished).toString()

    @Test fun historyUsesViewingOrderNotEpisodeNumber() {
        val journal = listOf(entry(episode(2), 30, false), entry(movie, 20, true),
            entry(episode(8), 10, true), "broken")
        val snapshot = readHistory(journal)
        assertEquals(listOf(episode(2), movie), snapshot.recent)
        assertEquals(listOf(movie, episode(8)), snapshot.watched)
        assertTrue(episode(8).key in snapshot.watchedKeys)
        assertFalse(episode(2).key in snapshot.watchedKeys)
    }

    @Test fun continueWatchingKeepsFocusWhenShowMovesToFront() {
        val nav = CatalogNav()
        nav.positions[Shelf.CONTINUE] = 1
        nav.homeKeys[Shelf.CONTINUE] = episode(1).catalogKey
        assertEquals(0, nav.homeIndex(Shelf.CONTINUE, listOf(episode(2), movie)))
        assertEquals(0, nav.homeIndex(Shelf.CONTINUE, listOf(movie)))
    }

    // Exercise the real serialization path across fresh WatchHistory instances.
    private fun preferences(): SharedPreferences {
        val values = mutableMapOf<String, String>()
        return Proxy.newProxyInstance(javaClass.classLoader,
            arrayOf(SharedPreferences::class.java, SharedPreferences.Editor::class.java)) { proxy, method, args ->
            when (method.name) {
                "getAll" -> values.toMap()
                "getString" -> values[args[0]] ?: args[1]
                "edit" -> proxy
                "putString" -> { values[args[0] as String] = args[1] as String; proxy }
                "remove" -> { values.remove(args[0]); proxy }
                "apply" -> null
                else -> error(method.name)
            }
        } as SharedPreferences
    }

    @Test fun checkpointsSurviveReopenAndBriefRestartUntilCompletion() {
        val progress = preferences()
        val journal = preferences()
        fun reopen() = WatchHistory(progress, journal)
        reopen().save(episode(1), 300, 1200)
        reopen().save(episode(2), 600, 1200)
        reopen().save(episode(2), 2, 1200)
        assertEquals(1, reopen().snapshot().recent.size)
        assertEquals(600, reopen().read().single { it.film == episode(2) }.position)
        reopen().save(episode(2), 1180, 1200)
        assertTrue(reopen().isWatched(episode(2)))
        assertEquals(episode(1), reopen().read().single().film)
        reopen().forget(episode(2))
        assertEquals(episode(1), reopen().snapshot().recent.single())
    }

    @Test fun logosPreferEnglishPngAndShareCacheAcrossEpisodes() {
        var calls = 0
        val api = Tmdb("test") { path, _ ->
            calls++
            assertTrue(path.startsWith("tv/12/images?"))
            """{"logos":[{"file_path":"/a.png"},{"iso_639_1":"en","file_path":"/../bad.png"},
                {"iso_639_1":"en","file_path":"/logo.png"}]}"""
        }
        assertEquals("https://image.tmdb.org/t/p/w500/logo.png", api.logo(episode(1)))
        assertNotNull(api.logo(episode(2)))
        assertEquals(1, calls)
        assertNull(Tmdb("test") { _, _ -> """{"logos":[]}""" }.logo(movie))
    }
}
