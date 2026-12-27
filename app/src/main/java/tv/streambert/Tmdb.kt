package tv.streambert

import java.io.IOException
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

const val SETTINGS_URL = "https://www.themoviedb.org/settings/api"
fun settingsMatrix() = QRCodeWriter().encode(SETTINGS_URL, BarcodeFormat.QR_CODE, 420, 420)
const val CREDIT = "This product uses the TMDB API but is not endorsed or certified by TMDB."

class DiscoveryError(val reason: String) : IOException(reason)

fun cleanToken(input: String): String {
    val value = input.trim().replaceFirst(Regex("(?i)^Bearer\\s+"), "").trim()
    if (value.matches(Regex("[a-fA-F0-9]{32}")))
        throw DiscoveryError("That looks like the short API key. Copy the API Read Access Token instead.")
    if (!value.matches(Regex("[A-Za-z0-9._~+/=-]{20,4096}")))
        throw DiscoveryError("Paste the complete API Read Access Token from TMDB.")
    return value
}

data class Season(val number: Int, val name: String)
data class Episode(val season: Int, val number: Int, val title: String, val overview: String = "",
                   val still: String? = null, val runtime: Int = 0, val airDate: String = "") {
    init { require(season >= 0 && number > 0) }
    val code get() = "S${season} E${number}"
    val upcoming get() = airDate.isNotEmpty() && airDate > java.time.LocalDate.now().toString()
}

data class Film(
    val id: Int, val name: String, val year: String, val summary: String,
    val poster: String?, val backdrop: String?, val rating: Double,
    val series: Boolean = false, val episode: Episode? = null,
    val anime: Boolean = false, val releaseDate: String = year, val imdbId: String? = null
) {
    val catalogKey get() = if (series) "tv.$id" else id.toString()
    val key get() = episode?.let { "$catalogKey.${it.season}.${it.number}" } ?: catalogKey
    val displayName get() = episode?.let { "$name  ·  ${it.code}" } ?: name
    fun image(hero: Boolean): String? {
        val path = if (hero) backdrop ?: poster else poster ?: backdrop
        if (path != null) return "https://image.tmdb.org/t/p/" + (if (hero) "w1280" else "w342") + path
        val art = if (hero) "background/medium" else "poster/small"
        return imdbId?.takeIf { it.matches(IMDB_ID) }?.let { "https://images.metahub.space/$art/$it/img" }
    }

    fun json() = JSONObject().put("id", id).put("title", name).put("release_date", releaseDate)
        .put("anime", anime).put("imdb_id", imdbId)
        .put("overview", summary).put("poster_path", poster).put("backdrop_path", backdrop)
        .put("vote_average", rating).put("media_type", if (series) "tv" else "movie")
        .apply { episode?.let {
            put("season", it.season).put("episode", it.number).put("episode_title", it.title)
            put("episode_overview", it.overview).put("still", it.still).put("runtime", it.runtime)
            put("air_date", it.airDate)
        } }.toString()

    companion object {
        fun read(obj: JSONObject, isTv: Boolean = false): Film? {
            fun field(key: String) = if (obj.isNull(key)) "" else obj.optString(key).trim()
            fun art(key: String) = field(key).takeIf { it.matches(Regex("/[a-zA-Z0-9_-]+\\.(jpg|png|webp)")) }
            val id = obj.optInt("id")
            if (field("media_type") !in listOf("", "tv", "movie")) return null
            val series = isTv || field("media_type") == "tv"
            val title = if (series) field("name").ifBlank { field("title") } else field("title")
            if (id <= 0 || title.isBlank() || obj.optBoolean("adult")) return null
            val episode = if (series && obj.has("episode")) Episode(obj.getInt("season"), obj.getInt("episode"),
                field("episode_title"), field("episode_overview"), art("still"), obj.optInt("runtime"), field("air_date")) else null
            val date = if (series) field("first_air_date").ifBlank { field("release_date") } else field("release_date")
            val genres = obj.optJSONArray("genre_ids")
            val anime = obj.optBoolean("anime") || (field("original_language") == "ja" &&
                genres != null && (0 until genres.length()).any { genres.optInt(it) == 16 })
            return Film(id, title, date.take(4), field("overview"),
                art("poster_path"), art("backdrop_path"), obj.optDouble("vote_average", 0.0),
                series, episode, anime, date, field("imdb_id").takeIf { it.matches(IMDB_ID) })
        }
    }
}

enum class Shelf(val label: String, val path: String) {
    WEEK("Trending", "trending/movie/week"),
    SERIES("TV shows", "trending/tv/week"),
    POPULAR("Popular", "movie/popular"),
    TOP("Top rated", "movie/top_rated"),
    NEW("Now playing", "movie/now_playing"),
    CONTINUE("Continue Watching", ""),
    SEARCH("Search", "search/multi"),
    SAVED("Watchlist", ""),
    FAVORITES("Favorites", ""),
    HISTORY("History", ""),
    WATCHED("Watched", ""),
    DISCOVER("Discover", ""),
    FOR_YOU("Recommended for you", ""),
    HIT_MOVIES("Popular movies", ""),
    HIT_SERIES("Popular series", ""),
    FRESH("New releases", ""),
    HIGH_SCORE("Highly rated movies", ""),
    ANIME("Popular anime", ""),
    BECAUSE("Because you watched", ""),
    RELATED("More like this", "");
    val local get() = this == SAVED || this == FAVORITES || this == HISTORY || this == WATCHED || this == CONTINUE
}

fun checkStatus(code: Int) {
    if (code != 200) throw DiscoveryError(when (code) {
        401 -> "TMDB rejected the token. Copy the API Read Access Token again."
        403 -> "TMDB denied access. Check your API account."
        429 -> "TMDB is receiving too many requests. Try again shortly."
        else -> "TMDB is unavailable (HTTP $code). Try again later."
    })
}

private fun fetch(path: String, token: String): String {
    val connection = URL("https://api.themoviedb.org/3/$path").openConnection() as HttpsURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.connectTimeout = 8000
        connection.readTimeout = 10000
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Accept", "application/json")
        checkStatus(connection.responseCode)
        return connection.inputStream.bufferedReader().use { it.readText() }
    } finally {
        connection.disconnect()
    }
}

class Tmdb(private val token: String, private val get: (String, String) -> String = ::fetch) {
    // Per client, so replacing credentials also discards all cached responses.
    private val detailCache = MetadataCache<String,TitleDetails>(48,600_000)
    private val seasonCache = MetadataCache<Int,List<Season>>(16,300_000)
    private val episodeCache = MetadataCache<Pair<Int,Int>,List<Episode>>(8,300_000)
    private val relatedCache = MetadataCache<String,List<Film>>(8,300_000)
    private val worksCache = MetadataCache<Credit,List<Film>>(5,300_000)
    private val logos = MetadataCache<String,String?>(100,1_800_000)
    internal fun imdbId(film: Film): String? {
        film.imdbId?.takeIf { it.matches(IMDB_ID) }?.let { return it }
        val type = if (film.series) "tv" else "movie"
        return JSONObject(get("$type/${film.id}/external_ids", token))
            .optString("imdb_id").takeIf { it.matches(IMDB_ID) }
    }

    internal fun logo(film: Film): String? = logos.get(film.catalogKey) {
        val kind = if (film.series) "tv" else "movie"
        val images = JSONObject(get("$kind/${film.id}/images?include_image_language=en,null", token))
            .getJSONArray("logos")
        val path = (0 until images.length()).mapNotNull { images.optJSONObject(it) }
            .filter { it.optString("file_path").matches(Regex("/[a-zA-Z0-9_-]+\\.png")) }
            .sortedByDescending { it.optString("iso_639_1") == "en" }
            .firstOrNull()?.getString("file_path")
        path?.let { "https://image.tmdb.org/t/p/w500$it" }
    }

    fun movies(shelf: Shelf, query: String = ""): List<Film> {
        require(shelf.path.isNotEmpty())
        val params = if (shelf == Shelf.SEARCH)
            "&include_adult=false&query=" + URLEncoder.encode(query.trim(), "UTF-8") else ""
        return titles(shelf.path + "?language=en-US" + params, shelf == Shelf.SERIES)
    }

    fun discover(filter: Filters, page: Int = 1) = titles(filter.path(page), filter.tv)

    internal fun browse(request: Listing, page: Int): CatalogPage {
        require(page in 1..500)
        val source = request.source
        val path = when (source) {
            Shelf.DISCOVER -> request.filters.path(page)
            Shelf.SEARCH -> {
                val q = URLEncoder.encode(request.query.trim().take(128), "UTF-8")
                if (q.isEmpty()) {
                    val type = if (request.kind == SearchKind.ALL) "all" else request.kind.endpoint
                    "trending/$type/week?language=en-US&page=$page"
                } else "search/${request.kind.endpoint}?language=en-US&include_adult=false&query=$q&page=$page"
            }
            else -> {
                require(source.path.isNotEmpty())
                "${source.path}?language=en-US&page=$page"
            }
        }
        val data = JSONObject(get(path, token))
        val results = data.getJSONArray("results")
        val tv = source == Shelf.SERIES || (source == Shelf.DISCOVER && request.filters.tv) ||
            (source == Shelf.SEARCH && request.kind == SearchKind.SHOWS)
        val entries = (0 until results.length()).mapNotNull { i ->
            val obj = results.optJSONObject(i) ?: return@mapNotNull null
            if (obj.optBoolean("adult")) return@mapNotNull null
            if (source == Shelf.SEARCH && (request.kind == SearchKind.PEOPLE || obj.optString("media_type") == "person")) {
                val id = obj.optInt("id")
                val name = obj.optString("name", "").trim()
                if (id <= 0 || name.isEmpty()) return@mapNotNull null
                val pathToPhoto = obj.optString("profile_path").takeIf { it.matches(Regex("/[a-zA-Z0-9_-]+[.](jpg|png|webp)")) }
                CatalogItem.Person(Credit(id,name), pathToPhoto, obj.optString("known_for_department",""))
            } else Film.read(obj, tv)?.let { CatalogItem.Title(it) }
        }.distinctBy { it.key }
        return CatalogPage(entries, page < data.optInt("total_pages",1).coerceAtMost(500),
            data.optInt("total_results",-1).takeIf { it >= 0 })
    }

    fun genres(tv: Boolean): List<Genre> {
        val type = if (tv) "tv" else "movie"
        val list = JSONObject(get("genre/$type/list?language=en-US", token)).getJSONArray("genres")
        return (0 until list.length()).mapNotNull { i ->
            val item = list.optJSONObject(i) ?: return@mapNotNull null
            val name = item.optString("name", "").trim()
            val id = item.optInt("id")
            if (id > 0 && name.isNotEmpty()) Genre(id, name) else null
        }
    }

    fun related(film: Film): List<Film> = relatedCache.get(film.catalogKey) {
        val path = (if (film.series) "tv" else "movie") + "/" + film.id
        titles("$path/recommendations?language=en-US", film.series)
            .ifEmpty { titles("$path/similar?language=en-US", film.series) }
            .filterNot { it.id == film.id }
    }

    fun recommendations(seeds: List<Film>): List<Film> {
        val titles = seeds.distinctBy { it.catalogKey }
        val excluded = titles.map { it.catalogKey }.toSet()
        val lists = titles.take(3).map { related(it) }
        return (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i ->
            lists.mapNotNull { it.getOrNull(i) }
        }.filterNot { it.catalogKey in excluded }.distinctBy { it.catalogKey }
    }

    private fun titles(path: String, tv: Boolean): List<Film> {
        val response = get(path, token)
        val results = JSONObject(response).getJSONArray("results")
        return (0 until results.length()).mapNotNull { results.optJSONObject(it)?.let { obj ->
            Film.read(obj, tv)
        } }.distinctBy { it.catalogKey }
    }

    internal fun details(film: Film): TitleDetails = detailCache.get(film.catalogKey) {
        val type = if (film.series) "tv" else "movie"
        val path = "$type/${film.id}?language=en-US&append_to_response=credits,videos"
        TitleDetails.read(JSONObject(get(path, token)))
    }

    internal fun works(item: Credit): List<Film> = worksCache.get(item) {
        require(item.id > 0)
        val path = if (item.collection) "collection/${item.id}" else "person/${item.id}/combined_credits"
        val group = when {
            item.collection -> "parts"
            item.role == JobRole.CAST -> "cast"
            else -> "crew"
        }
        val list = JSONObject(get("$path?language=en-US", token)).getJSONArray(group)
        val results = (0 until list.length()).mapNotNull { list.optJSONObject(it) }.filter {
            when (item.role) {
                JobRole.CAST -> true
                JobRole.DIRECTOR -> it.optString("job") == "Director"
                JobRole.CREATOR -> it.optString("job") == "Creator"
            }
        }
        (if (item.collection) results.sortedBy { it.optString("release_date", "9999") }
                else results.sortedByDescending { it.optDouble("popularity", 0.0) })
            .mapNotNull { Film.read(it) }.distinctBy { it.catalogKey }.take(100)
    }

    fun seasons(id: Int): List<Season> = seasonCache.get(id) {
        require(id > 0)
        val list = JSONObject(get("tv/$id?language=en-US", token)).getJSONArray("seasons")
        (0 until list.length()).mapNotNull {
            val item = list.optJSONObject(it) ?: return@mapNotNull null
            val n = item.optInt("season_number", -1)
            if (n < 0 || item.optInt("episode_count", 1) == 0) return@mapNotNull null
            Season(n, item.optString("name", "").ifBlank { if (n == 0) "Specials" else "Season $n" })
        }.distinctBy { it.number }.sortedBy { if (it.number == 0) Int.MAX_VALUE else it.number }
    }

    fun episodes(id: Int, season: Int): List<Episode> = episodeCache.get(id to season) {
        require(id > 0 && season >= 0)
        val list = JSONObject(get("tv/$id/season/$season?language=en-US", token)).getJSONArray("episodes")
        (0 until list.length()).mapNotNull {
            val item = list.optJSONObject(it) ?: return@mapNotNull null
            val n = item.optInt("episode_number")
            if (n <= 0 || item.optInt("season_number", season) != season) return@mapNotNull null
            Episode(season, n, item.optString("name", "").ifBlank { "Episode $n" },
                item.optString("overview", ""), item.optString("still_path", "").takeIf { path ->
                    path.matches(Regex("/[a-zA-Z0-9_-]+[.](jpg|png|webp)"))
                }, item.optInt("runtime"), item.optString("air_date", ""))
        }.distinctBy { it.number }.sortedBy { it.number }
    }

    fun neighbors(id: Int, current: Episode): Pair<Episode?, Episode?> {
        val list = episodes(id, current.season)
        val seasons by lazy { seasons(id).filter { it.number > 0 } }
        fun adjacent(forward: Boolean): Episode? {
            val nearby = if (forward) list.firstOrNull { it.number > current.number }
                else list.lastOrNull { it.number < current.number }
            if (nearby != null || current.season == 0) return nearby
            return runCatching {
                if (forward) seasons.firstOrNull { it.number > current.season }
                    ?.let { episodes(id, it.number).firstOrNull() }
                else seasons.lastOrNull { it.number < current.season }
                    ?.let { episodes(id, it.number).lastOrNull() }
            }.getOrNull()
        }
        return adjacent(false)?.takeUnless { it.upcoming } to adjacent(true)?.takeUnless { it.upcoming }
    }
}

fun friendlyError(error: Throwable) = when (error) {
    is DiscoveryError -> error.reason
    is java.net.SocketTimeoutException -> "TMDB timed out. Check the connection and try again."
    is IOException -> "Cannot reach TMDB. Check the TV’s internet connection and retry."
    else -> "Could not read the response or access secure storage. Please retry."
}
