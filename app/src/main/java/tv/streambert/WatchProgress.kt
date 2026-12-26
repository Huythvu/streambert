package tv.streambert

import android.content.SharedPreferences
import org.json.JSONObject

data class WatchProgress(val film: Film, val position: Int, val duration: Int, val updated: Long) {
    val fraction get() = position.toFloat() / duration
    val remainingMinutes get() = (duration - position + 59) / 60

    fun encode(): String = JSONObject(film.json()).put("position", position)
        .put("duration", duration).put("updated", updated).toString()

    companion object {
        fun decode(raw: String): WatchProgress? = runCatching {
            val obj = JSONObject(raw)
            val film = Film.read(obj) ?: return null
            val pos = obj.getInt("position")
            val length = obj.getInt("duration")
            if (!resumable(pos, length)) return null
            WatchProgress(film, pos, length, obj.getLong("updated"))
        }.getOrNull()

        fun resumable(position: Int, duration: Int) =
            duration in 1..86400 && position >= 5 && position < duration * 0.95
    }
}

internal data class LibraryHistory(val recent: List<Film> = emptyList(),
    val watched: List<Film> = emptyList(), val watchedKeys: Set<String> = emptySet())

// Keep separate winners for History and Watched. An unfinished episode
// must not hide a previous completed episode from the same series.
internal fun readHistory(records: Collection<*>): LibraryHistory {
    val recent = mutableMapOf<String,Pair<Long,Film>>()
    val watched = mutableMapOf<String,Pair<Long,Film>>()
    val keys = mutableSetOf<String>()
    for (raw in records) {
        runCatching {
            val obj = JSONObject(raw as String)
            val film = Film.read(obj) ?: return@runCatching
            val time = obj.getLong("when")
            val key = film.catalogKey
            if (time > (recent[key]?.first ?: Long.MIN_VALUE)) recent[key] = time to film
            if (obj.optBoolean("watched")) {
                keys.add(film.key)
                if (time > (watched[key]?.first ?: Long.MIN_VALUE)) watched[key] = time to film
            }
        }
    }
    return LibraryHistory(recent.values.sortedByDescending { it.first }.map { it.second },
        watched.values.sortedByDescending { it.first }.map { it.second },keys)
}

internal fun continueTitles(progress: List<WatchProgress>, queued: Collection<*>): List<Film> {
    val upcoming = queued.mapNotNull { raw ->
        runCatching {
            val obj = JSONObject(raw as String)
            val film = Film.read(obj) ?: return@runCatching null
            if (film.episode?.upcoming != false) return@runCatching null
            obj.getLong("queuedAt") to film
        }.getOrNull()
    }
    return (upcoming + progress.map { it.updated to it.film })
        .sortedByDescending { it.first }.map { it.second }.distinctBy { it.catalogKey }
}

class WatchHistory(private val prefs: SharedPreferences, private val journal: SharedPreferences) {
    private fun queueKey(film: Film) = "next." + film.catalogKey

    fun continuing(progress: List<WatchProgress>) =
        continueTitles(progress, prefs.all.filterKeys { it.startsWith("next.") }.values)

    fun queueNext(film: Film, episode: Episode?) {
        val edit = prefs.edit().remove(queueKey(film))
        if (episode != null && !episode.upcoming) {
            val title = film.copy(episode = episode)
            if (!isWatched(title)) edit.putString(queueKey(film),
                JSONObject(title.json()).put("queuedAt",System.currentTimeMillis()).toString())
        }
        edit.apply()
    }

    internal fun snapshot() = readHistory(journal.all.values)

    fun isWatched(film: Film) = runCatching {
        JSONObject(journal.getString(film.key, "{}")!!).optBoolean("watched")
    }.getOrDefault(false)

    fun record(film: Film, finished: Boolean, clearProgress: Boolean = finished) {
        val data = JSONObject(film.json()).put("when", System.currentTimeMillis()).put("watched", finished)
        journal.edit().putString(film.key, data.toString()).apply()
        if (clearProgress) remove(film)
    }

    fun forget(film: Film) {
        journal.edit().remove(film.key).apply()
        remove(film)
    }

    fun clear() {
        journal.edit().clear().apply()
        prefs.edit().clear().apply()
    }
    fun read() = prefs.all.filterKeys { !it.startsWith("next.") }.values.mapNotNull { (it as? String)?.let(WatchProgress::decode) }
        .sortedByDescending { it.updated }

    fun save(film: Film, position: Int, duration: Int) {
        // A brief restart or a provider still seeking must not erase a saved resume point.
        if (duration !in 1..86400 || position < 5) return
        record(film, position >= 0.95 * duration || isWatched(film), clearProgress = false)
        val edit = prefs.edit()
        if (film.episode != null) edit.remove(queueKey(film))
        if (WatchProgress.resumable(position, duration)) {
            edit.putString(film.key, WatchProgress(film, position, duration,
                System.currentTimeMillis()).encode())
        } else edit.remove(film.key)
        edit.apply()
    }

    fun remove(film: Film) {
        val edit = prefs.edit().remove(film.key)
        val queued = prefs.getString(queueKey(film),null)
        if (queued != null && runCatching { Film.read(JSONObject(queued))?.key }.getOrNull() == film.key)
            edit.remove(queueKey(film))
        edit.apply()
    }
}

// Survives a WebView reload, resets when the provider changes.
internal class NetworkRecovery {
    var used = false
        private set
    fun tryOnce(): Boolean {
        if (used) return false
        used = true
        return true
    }
}

// One tracker per provider attempt. Only moving video can replace a saved checkpoint.
class PlaybackTracker(val target: Int, private val hasFallback: Boolean = false) {
    var started = false
        private set
    var position = target
        private set
    var duration = 0
        private set
    var idleSeconds = 0
        private set
    var ended = false
        private set
    private var previous: FrameSample? = null
    private var seekAttempts = 0
    private var seekAt = 0
    private var userSeeking = false
    private var savedPosition = -1
    private var savedDuration = -1

    // Back, lifecycle pause and view disposal can fire for a single exit.
    internal fun checkpointChanged(): Boolean {
        if (!started || ended || duration <= 0 || position < 5 ||
            position == savedPosition && duration == savedDuration) return false
        savedPosition = position
        savedDuration = duration
        return true
    }

    // A user seek can arrive between the first visible frame and playback confirmation.
    // Do not mistake it for a provider bookmark or save it until video advances.
    fun userSeek() {
        userSeeking = true
        idleSeconds = 0
    }

    enum class Event { WAIT, SEEK, SAVE, END, TIMEOUT }

    fun tick(sample: FrameSample?): Event {
        if (ended) return Event.WAIT
        if (started && sample?.ended == true) {
            ended = true
            return Event.END
        }
        if (started && sample?.paused == true) {
            idleSeconds = 0
            // A remote seek can land while paused. Keep the confirmed timeline without
            // counting a pause or the provider's initial bookmark as playback.
            if (duration > 0 && sample.duration == duration && sample.seconds.toInt() != position &&
                sample.seconds in 0.0..duration.toDouble()) {
                position = sample.seconds.toInt()
                previous = sample
                return Event.SAVE
            }
            return Event.WAIT
        }
        // Once playback is established, move on sooner if another source is available.
        val limit = if (started && hasFallback) 12 else 25
        // A frame arriving on the deadline is recovery, not another idle sample.
        val moving = started && sample != null && previous?.let(sample::advancedFrom) == true
        if (!moving && ++idleSeconds >= limit) return Event.TIMEOUT
        if (sample == null || sample.paused || sample.ended) return Event.WAIT
        if (!started && !userSeeking && (target > 0 || seekAttempts > 0 || (sample.duration > 0 && sample.seconds > 5))) {
            if (sample.duration <= target) return Event.WAIT
            // Some pages restore their own bookmark. Enforce Start over as well as Resume.
            val tolerance = if (seekAttempts > 0 || previous != null || target == 0) 5 else 1
            if (kotlin.math.abs(sample.seconds - target) > tolerance) {
                previous = null
                // Some players ignore the initial seek while the stream is loading.
                if (seekAttempts >= 3 || seekAttempts > 0 && idleSeconds - seekAt < 5) return Event.WAIT
                seekAt = idleSeconds
                seekAttempts++
                return Event.SEEK
            }
        }
        val last = previous
        previous = sample
        if (last == null || !sample.advancedFrom(last)) return Event.WAIT
        started = true
        idleSeconds = 0
        if (sample.duration <= 0 || sample.seconds > sample.duration + 1) return Event.WAIT
        position = sample.seconds.toInt()
        duration = sample.duration
        return Event.SAVE
    }
}
