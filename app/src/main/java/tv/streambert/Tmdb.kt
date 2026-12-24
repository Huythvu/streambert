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

data class Film(
    val id: Int, val name: String, val year: String, val summary: String,
    val poster: String?, val backdrop: String?, val rating: Double
) {
    fun image(hero: Boolean): String? {
        val path = if (hero) backdrop ?: poster else poster ?: backdrop
        return path?.let { "https://image.tmdb.org/t/p/" + (if (hero) "w1280" else "w342") + it }
    }

    fun json() = JSONObject().put("id", id).put("title", name).put("release_date", year)
        .put("overview", summary).put("poster_path", poster).put("backdrop_path", backdrop)
        .put("vote_average", rating).toString()

    companion object {
        fun read(obj: JSONObject): Film? {
            fun field(key: String) = if (obj.isNull(key)) "" else obj.optString(key).trim()
            fun art(key: String) = field(key).takeIf { it.matches(Regex("/[a-zA-Z0-9_-]+\\.(jpg|png|webp)")) }
            val id = obj.optInt("id")
            val title = field("title")
            if (id <= 0 || title.isBlank() || obj.optBoolean("adult")) return null
            return Film(id, title, field("release_date").take(4), field("overview"),
                art("poster_path"), art("backdrop_path"), obj.optDouble("vote_average", 0.0))
        }
    }
}

enum class Shelf(val label: String, val path: String) {
    WEEK("Trending", "trending/movie/week"),
    POPULAR("Popular", "movie/popular"),
    TOP("Top rated", "movie/top_rated"),
    SEARCH("Search", "search/movie"),
    SAVED("Watchlist", "")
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
    fun movies(shelf: Shelf, query: String = ""): List<Film> {
        require(shelf != Shelf.SAVED)
        val params = if (shelf == Shelf.SEARCH)
            "&include_adult=false&query=" + URLEncoder.encode(query.trim(), "UTF-8") else ""
        val response = get(shelf.path + "?language=en-US" + params, token)
        val results = JSONObject(response).getJSONArray("results")
        return (0 until results.length()).mapNotNull { results.optJSONObject(it)?.let(Film::read) }
            .distinctBy { it.id }
    }
}

fun friendlyError(error: Throwable) = when (error) {
    is DiscoveryError -> error.reason
    is java.net.SocketTimeoutException -> "TMDB timed out. Check the connection and try again."
    is IOException -> "Cannot reach TMDB. Check the TV’s internet connection and retry."
    else -> "Could not read the response or access secure storage. Please retry."
}
