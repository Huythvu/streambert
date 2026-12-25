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
    IMDB("IMDb"), MAL("MAL"), ANILIST("AniList"), TMDB("TMDB")
}

internal data class Rating(val source: RatingSource, val value: Double) {
    val label: String get() = source.label + " " + when (source) {
        RatingSource.ANILIST -> "${value.toInt()}%"
        RatingSource.MAL -> "%.2f".format(Locale.US, value)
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
private fun publicJson(url: String, body: JSONObject?): JSONObject {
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

    data class AnimeMatch(val malId: Int?, val score: Rating?)

    fun anime(film: Film): AnimeMatch? {
        val year = film.year.toIntOrNull() ?: return null
        val name = normalized(film.name).ifEmpty { return null }
        val query = """
            query(${'$'}name: String!) {
              Page(perPage: 8) {
                media(search: ${'$'}name, type: ANIME, isAdult: false) {
                  idMal averageScore format startDate { year } title { english romaji native }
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
        return AnimeMatch(match.optInt("idMal").takeIf { it > 0 },
            match.optDouble("averageScore").score(RatingSource.ANILIST))
    }

    fun mal(id: Int): Rating? {
        val data = request("https://api.jikan.moe/v4/anime/$id", null).getJSONObject("data")
        if (data.optInt("mal_id") != id) return null
        return data.optDouble("score").score(RatingSource.MAL)
    }
}

// Only focused titles fetch scores. All visible cards read from the same bounded session cache.
internal class Ratings(private val lookup: RatingLookup, private val scope: CoroutineScope) {
    private data class Entry(val rating: Rating?, val expires: Long)
    private val entries = mutableStateMapOf<String, Entry>()
    private val active = mutableSetOf<String>()
    private val slots = Semaphore(2)
    private var nextAnime = 0L
    private var nextMal = 0L

    private fun store(key: String, rating: Rating?) {
        if (entries.size >= 256 && key !in entries) entries.remove(entries.minBy { it.value.expires }.key)
        entries[key] = Entry(rating, System.currentTimeMillis() + if (rating == null) 120_000L else 3_600_000L)
    }

    private suspend fun <T> fetch(block: () -> T): T? = try {
        withContext(Dispatchers.IO) { block() }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        null
    }

    fun load(film: Film) {
        val key = film.catalogKey
        if (!film.released() || (entries[key]?.expires ?: 0) > System.currentTimeMillis() ||
            active.size >= 4 || !active.add(key)) return
        scope.launch {
            try {
                slots.withPermit {
                    if (!film.anime) {
                        store(key, fetch { lookup.imdb(film) })
                        return@withPermit
                    }
                    val start = maxOf(nextAnime, System.currentTimeMillis())
                    nextAnime = start + 2200
                    delay(start - System.currentTimeMillis())
                    val match = fetch { lookup.anime(film) }
                    store(key, match?.score)
                    val id = match?.malId ?: return@withPermit
                    val time = maxOf(nextMal, System.currentTimeMillis())
                    nextMal = time + 1100
                    delay(time - System.currentTimeMillis())
                    fetch { lookup.mal(id) }?.let { store(key, it) }
                }
            } finally {
                active.remove(key)
            }
        }
    }

    fun current(film: Film): Rating? {
        if (!film.released()) return null
        return entries[film.catalogKey]?.rating ?: film.rating.score(RatingSource.TMDB)
    }
}

internal val LocalRatings = staticCompositionLocalOf<Ratings> { error("Missing catalog ratings") }

@Composable
internal fun catalogRating(film: Film, focused: Boolean = true): Rating? {
    val ratings = LocalRatings.current
    LaunchedEffect(film.catalogKey, focused, ratings) {
        if (focused) {
            delay(550)
            ratings.load(film)
        }
    }
    return ratings.current(film)
}
