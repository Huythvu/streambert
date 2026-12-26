package tv.streambert

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.io.IOException
import java.net.URL
import java.time.LocalDate
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

internal enum class RatingSource(val label: String) {
    IMDB("IMDb"), ANILIST("AniList"), TMDB("TMDB")
}

internal data class Rating(val source: RatingSource, val value: Double) {
    val label: String get() = source.label + " " + when (source) {
        RatingSource.ANILIST -> "${value.toInt()}%"
        else -> "%.1f".format(Locale.US, value)
    }
}

private fun Double.score(source: RatingSource): Rating? {
    val max = if (source == RatingSource.ANILIST) 100 else 10
    return if (this > 0 && this <= max) Rating(source, this) else null
}

internal fun Film.released(today: LocalDate = LocalDate.now()) =
    when (releaseDate.length) {
        10 -> releaseDate <= today.toString()
        4 -> releaseDate <= today.year.toString()
        else -> true
    }

// This client never receives TMDB credentials. IDs are validated before building URLs.
internal fun publicJson(url: String, body: JSONObject?): JSONObject {
    val conn = URL(url).openConnection() as HttpsURLConnection
    try {
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 3000
        conn.readTimeout = 4000
        conn.setRequestProperty("Accept", "application/json")
        if (body != null) {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        if (conn.responseCode != 200) throw IOException("Rating unavailable")
        return conn.inputStream.bufferedReader().use { JSONObject(it.readText()) }
    } finally {
        conn.disconnect()
    }
}

private fun normalized(name: String) = name.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

internal class RatingLookup(private val api: Tmdb,
    private val request: (String, JSONObject?) -> JSONObject = ::publicJson) {
    fun imdb(film: Film): Rating? {
        val id = api.imdbId(film) ?: return null
        val type = if (film.series) "series" else "movie"
        val meta = request("https://v3-cinemeta.strem.io/meta/$type/$id.json", null).getJSONObject("meta")
        if (meta.optString("id") != id || meta.optString("type") != type) return null
        return meta.optDouble("imdbRating").score(RatingSource.IMDB)
    }

    fun anime(film: Film): Rating? {
        val year = film.year.toIntOrNull() ?: return null
        val name = normalized(film.name).ifEmpty { return null }
        val query = """
            query(${'$'}name: String!) {
              Page(perPage: 8) {
                media(search: ${'$'}name, type: ANIME, isAdult: false) {
                  averageScore format startDate { year } title { english romaji native }
                }
              }
            }
        """.trimIndent()
        val body = JSONObject().put("query", query).put("variables", JSONObject().put("name", film.name))
        val list = request("https://graphql.anilist.co", body).getJSONObject("data")
            .getJSONObject("Page").getJSONArray("media")
        // Do not guess between remakes, recaps, and similarly named seasons.
        val match = (0 until list.length()).mapNotNull { list.optJSONObject(it) }.singleOrNull { item ->
            val titles = item.optJSONObject("title") ?: return@singleOrNull false
            val format = item.optString("format")
            val compatible = if (film.series) format in listOf("TV", "TV_SHORT", "ONA") else format == "MOVIE"
            compatible && item.optJSONObject("startDate")?.optInt("year") == year &&
                listOf("english","romaji","native").any { !titles.isNull(it) && normalized(titles.optString(it)) == name }
        } ?: return null
        return match.optDouble("averageScore").score(RatingSource.ANILIST)
    }
}

// One visible banner or detail owns its lookup. Scrolling cancels queued work.
internal class Ratings(private val lookup: RatingLookup, private val scope: CoroutineScope,
                       private val disk: ScoreStore? = null,
                       private val now: () -> Long = System::currentTimeMillis) {
    private val entries = mutableStateMapOf<String, CachedScore>()
    private val recent = LinkedHashSet<String>()
    private val primed = mutableSetOf<String>()
    private val slots = Semaphore(2)
    private var nextAnime = 0L
    private fun key(film: Film) = film.catalogKey + if (film.anime) ".anime" else ""

    fun prime(batch: List<CatalogScore>) {
        for ((film,score) in batch) {
            if (film.anime || score == null || !film.released()) continue
            val id = key(film)
            if (entries[id]?.rating?.source == RatingSource.IMDB || id !in entries && entries.size >= 100) continue
            store(id, CachedScore(score, now() + film.ratingLifetime()))
            primed.add(id)
        }
    }

    private fun store(key: String, entry: CachedScore) {
        recent.remove(key)
        recent.add(key)
        if (recent.size > 100) {
            val oldest = recent.first()
            recent.remove(oldest)
            entries.remove(oldest)
            primed.remove(oldest)
        }
        entries[key] = entry
    }

    private suspend fun <T> fetch(block: () -> T): T? = try {
        withContext(Dispatchers.IO) { block() }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        null
    }

    private val active = mutableMapOf<String, Job>()
    fun load(film: Film): Job? {
        if (!film.released()) return null
        val key = key(film)
        active[key]?.takeIf { it.isActive }?.let { return it }
        val cached = entries[key]
        if (cached != null) {
            recent.remove(key)
            recent.add(key)
            if (cached.expires > now()) {
                // Persist only catalog scores actually viewed, never entire feeds.
                if (disk != null && primed.remove(key)) scope.launch { fetch { disk.write(key,cached,now()) } }
                return null
            }
            primed.remove(key)
        }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val prior = cached ?: fetch { disk?.read(key, now()) }
            if (prior != null) {
                store(key, prior)
                if (prior.expires > now()) return@launch
            }
            if (film.anime) {
                // Don't occupy a network slot while waiting for the AniList rate limit.
                while (nextAnime > now()) delay((nextAnime - now()).coerceAtLeast(1))
                nextAnime = now() + 2200
            }
            val anime = if (film.anime) slots.withPermit { fetch { lookup.anime(film) } } else null
            val staleAnime = prior?.rating?.source == RatingSource.ANILIST
            val result = anime ?: if (staleAnime) null else slots.withPermit { fetch { lookup.imdb(film) } }
            if (key in primed) return@launch
            val best = result ?: prior?.rating ?: film.rating.score(RatingSource.TMDB)
            val lifetime = when {
                result == null -> 120_000L
                film.anime && anime == null -> 3_600_000L
                else -> film.ratingLifetime()
            }
            val entry = CachedScore(best, now() + lifetime)
            store(key, entry)
            if (disk != null && result != null)
                fetch { disk.write(key, entry, now()) }
        }
        active[key] = job
        job.invokeOnCompletion { if (active[key] === job) active.remove(key) }
        job.start()
        return job
    }

    fun current(film: Film): Rating? = if (film.released()) entries[key(film)]?.rating else null
}

internal val LocalRatings = staticCompositionLocalOf<Ratings> { error("Missing catalog ratings") }

@Composable
internal fun catalogRating(film: Film): Rating? {
    val ratings = LocalRatings.current
    LaunchedEffect(film.catalogKey, film.anime, ratings) {
        delay(220)
        val job = ratings.load(film)
        try { job?.join() } finally { job?.cancel() }
    }
    return ratings.current(film)
}
