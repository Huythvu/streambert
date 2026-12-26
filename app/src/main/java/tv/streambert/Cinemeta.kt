package tv.streambert

import org.json.JSONObject
import java.time.LocalDate

internal val IMDB_ID = Regex("tt[0-9]{7,12}")
internal data class CatalogScore(val film: Film, val score: Rating?)

internal enum class Cinemeta(val path: String, val shelf: Shelf, val series: Boolean = false) {
    MOVIES("movie/top", Shelf.HIT_MOVIES),
    SERIES("series/top", Shelf.HIT_SERIES, true),
    FEATURED("movie/imdbRating", Shelf.HIGH_SCORE),
    ANIME("series/top/genre=Anime", Shelf.ANIME, true),
    NEW("movie/year", Shelf.FRESH);

    // The v3 metadata host redirects lists here. Keep the network client's no-redirect policy.
    val url: String get() {
        val collection = path.substringAfter('/').substringBefore('/')
        return "https://cinemeta-catalogs.strem.io/$collection/catalog/$path.json"
    }

    fun fetch() = read(publicJson(url, null))

    fun read(json: JSONObject, today: LocalDate = LocalDate.now()): List<CatalogScore> {
        val list = json.getJSONArray("metas")
        val type = if (series) "series" else "movie"
        return (0 until minOf(list.length(), 100)).mapNotNull { i ->
            val item = list.optJSONObject(i) ?: return@mapNotNull null
            val id = item.optInt("moviedb_id")
            val imdb = item.optString("id")
            val name = item.optString("name","").trim()
            val genres = item.optJSONArray("genres") ?: item.optJSONArray("genre")
            fun genre(value: String) = genres != null && (0 until genres.length()).any {
                genres.optString(it).equals(value,ignoreCase=true)
            }
            if (item.optString("type") != type || id <= 0 || !imdb.matches(IMDB_ID) ||
                item.optString("imdb_id",imdb) != imdb || name.isEmpty() || item.optBoolean("adult") ||
                genre("Adult") || genre("Hentai")) return@mapNotNull null
            val date = item.optString("released","").take(10)
            val release = runCatching { LocalDate.parse(date) }.getOrNull() ?: return@mapNotNull null
            if (release > today) return@mapNotNull null
            val anime = this == ANIME || genre("Anime") ||
                (genre("Animation") && item.optString("country").startsWith("Japan"))
            // Never mix an IMDb score into Film.rating, which is always TMDB's average.
            val film = Film(id,name,date.take(4),item.optString("description",""),null,null,0.0,
                series=series,anime=anime,releaseDate=date,imdbId=imdb)
            val score = item.optDouble("imdbRating").takeIf { it > 0 && it <= 10 }
                ?.let { Rating(RatingSource.IMDB,it) }
            CatalogScore(film,score)
        }.distinctBy { it.film.catalogKey }.distinctBy { it.film.imdbId }
    }

    fun row(batch: List<CatalogScore>): List<Film> = when(this) {
        FEATURED -> batch.filter { !it.film.anime && (it.score?.value ?: 0.0) >= 7.5 }
            .sortedByDescending { it.score?.value }
        NEW -> batch.sortedByDescending { it.film.releaseDate }
        else -> batch
    }.map { it.film }
}

// Keep TMDB relevance as the main signal. Boost strong IMDb scores by at most four places.
internal fun rankPicks(items: List<Film>, excluded: Set<String>, scores: Map<String,Double>): List<Film> =
    items.distinctBy { it.catalogKey }.filter { it.catalogKey !in excluded && it.released() }
        .withIndex().sortedBy { (index,film) ->
            index - ((scores[film.catalogKey] ?: 7.0) - 7.0).coerceIn(0.0,2.0) * 2
        }.map { it.value }
