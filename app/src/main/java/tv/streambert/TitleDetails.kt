package tv.streambert

import android.content.Intent
import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import org.json.JSONObject

internal enum class JobRole(val label: String) { CAST("Cast"), DIRECTOR("Director"), CREATOR("Creator") }
internal data class Credit(val id: Int, val name: String, val collection: Boolean = false,
                           val role: JobRole = JobRole.CAST) {
    val label get() = if (collection) name else "${role.label}   ·   $name"
}

private fun JSONObject.objects(key: String): List<JSONObject> {
    val items = optJSONArray(key) ?: return emptyList()
    return (0 until items.length()).mapNotNull { items.optJSONObject(it) }
}

internal data class TitleDetails(val info: String, val links: List<Credit>, val trailer: String?,
                                 val genres: List<Genre>, val language: String?, val facts: String) {
    companion object {
        fun read(data: JSONObject): TitleDetails {
            val credits = data.optJSONObject("credits") ?: JSONObject()
            val genreData = data.objects("genres")
            val genres = genreData.map { it.optString("name","").trim() }.filter { it.isNotBlank() }.take(4)
            val choices = genreData.mapNotNull {
                val id = it.optInt("id")
                val name = it.optString("name","").trim()
                if (id > 0 && name.isNotEmpty()) Genre(id,name) else null
            }.distinctBy { it.id }
            val language = data.optString("original_language","").takeIf { it in discoverLanguages }
            val directors = credits.objects("crew").filter { it.optString("job") == "Director" }
            val makers = directors.ifEmpty { data.objects("created_by") }.map { it.optString("name") }.take(3)
            val runtime = data.optInt("runtime").takeIf { it > 0 }?.let { "$it min" }
            val info = listOfNotNull(runtime, genres.joinToString(", "),
                data.optString("status", ""), makers.takeIf { it.isNotEmpty() }?.let {
                    (if (directors.isEmpty()) "Created by " else "Directed by ") + it.joinToString(", ")
                }).filter { it.isNotBlank() }.joinToString("   ·   ")
            fun credit(obj: JSONObject, collection: Boolean = false) =
                Credit(obj.optInt("id"), obj.optString("name", "").trim(), collection)
                    .takeIf { it.id > 0 && it.name.isNotBlank() }
            val collection = data.optJSONObject("belongs_to_collection")?.let { credit(it, true) }
            val cast = credits.objects("cast").mapNotNull { credit(it) }.distinctBy { it.id }.take(15)
            val trailer = data.optJSONObject("videos")?.objects("results")?.firstOrNull {
                it.optString("type") == "Trailer" && it.optString("site") == "YouTube" &&
                    it.optBoolean("official") && it.optString("key").matches(Regex("[A-Za-z0-9_-]{11}"))
            }?.optString("key")
            val makersLinks = (directors.mapNotNull { credit(it)?.copy(role=JobRole.DIRECTOR) } +
                data.objects("created_by").mapNotNull { credit(it)?.copy(role=JobRole.CREATOR) })
                .distinctBy { it.role to it.id }.take(6)
            val facts = listOfNotNull(runtime,data.optString("status","").takeIf { it.isNotBlank() })
                .joinToString("   ·   ")
            return TitleDetails(info, listOfNotNull(collection) + makersLinks + cast, trailer, choices, language, facts)
        }
    }
}

@Composable
internal fun InfoAction(api: Tmdb, film: Film, explore: (ExploreTarget) -> Unit) {
    val context = LocalContext.current
    var visible by remember(film.catalogKey) { mutableStateOf(false) }
    Action("Cast & info", Icons.Default.Info) { visible = true }
    if (!visible) return
    var details by remember { mutableStateOf<TitleDetails?>(null) }
    var error by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    var index by remember { mutableIntStateOf(0) }
    fun back() { visible = false }
    LaunchedEffect(retry) {
        try {
            details = withContext(Dispatchers.IO) { api.details(film) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            error = friendlyError(e)
        }
    }
    val data = details
    when {
        error.isNotEmpty() -> Choices("Couldn’t load details", listOf("Retry", "Back"), ::back, note = error) {
            if (it == 0) { error = ""; retry++ } else back()
        }
        data == null -> Choices("Loading…", listOf("Cancel"), ::back) { back() }
        else -> {
            val trailer = data.trailer
            val labels = listOfNotNull(trailer?.let { "Official trailer   ·   YouTube" }) +
                data.links.map { it.label }
            Choices(film.name.take(38), labels.ifEmpty { listOf("Back") }, ::back, index,
                data.info.ifBlank { "No additional details available." }) { i ->
                index = i
                when {
                    labels.isEmpty() -> back()
                    trailer != null && i == 0 -> try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$trailer")))
                    } catch (_: android.content.ActivityNotFoundException) {
                        android.widget.Toast.makeText(context, "Install YouTube to open trailers.", android.widget.Toast.LENGTH_LONG).show()
                    }
                    else -> explore(ExploreTarget(credit = data.links[if (trailer == null) i else i - 1]))
                }
            }
        }
    }
}
