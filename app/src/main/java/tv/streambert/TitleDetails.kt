package tv.streambert

import android.content.Intent
import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import org.json.JSONObject

internal data class Credit(val id: Int, val name: String, val collection: Boolean = false)

private fun JSONObject.objects(key: String): List<JSONObject> {
    val items = optJSONArray(key) ?: return emptyList()
    return (0 until items.length()).mapNotNull { items.optJSONObject(it) }
}

internal data class TitleDetails(val info: String, val links: List<Credit>, val trailer: String?) {
    companion object {
        fun read(data: JSONObject): TitleDetails {
            val credits = data.optJSONObject("credits") ?: JSONObject()
            val genres = data.objects("genres").map { it.optString("name") }.take(4)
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
            return TitleDetails(info, listOfNotNull(collection) + cast, trailer)
        }
    }
}

@Composable
internal fun InfoAction(api: Tmdb, film: Film, open: (Film) -> Unit) {
    val context = LocalContext.current
    var visible by remember(film.catalogKey) { mutableStateOf(false) }
    Action("Cast & info", Icons.Default.Info) { visible = true }
    if (!visible) return
    var details by remember { mutableStateOf<TitleDetails?>(null) }
    var selected by remember { mutableStateOf<Credit?>(null) }
    var works by remember { mutableStateOf<List<Film>?>(null) }
    var error by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    var index by remember { mutableIntStateOf(0) }
    fun back() {
        error = ""
        if (selected == null) visible = false else {
            selected = null
            works = null
        }
    }
    LaunchedEffect(selected, retry) {
        val link = selected
        try {
            if (link != null) works = withContext(Dispatchers.IO) { api.works(link) }
            else if (details == null) details = withContext(Dispatchers.IO) { api.details(film) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            error = friendlyError(e)
        }
    }
    val data = details
    val link = selected
    val titles = works
    when {
        error.isNotEmpty() -> Choices("Couldn’t load details", listOf("Retry", "Back"), ::back, note = error) {
            if (it == 0) { error = ""; retry++ } else back()
        }
        data == null || (link != null && titles == null) ->
            Choices("Loading…", listOf("Cancel"), ::back) { back() }
        link != null && titles != null -> {
            val labels = titles.map { (if (it.series) "TV" else "Movie") + "   " + it.year + "   " + it.name }
            Choices(link.name.take(35), labels.ifEmpty { listOf("Back") }, ::back,
                note = if (labels.isEmpty()) "No titles available." else "") { i ->
                if (titles.isEmpty()) back() else { visible = false; open(titles[i]) }
            }
        }
        else -> {
            val trailer = data.trailer
            val labels = listOfNotNull(trailer?.let { "Official trailer   ·   YouTube" }) +
                data.links.map { if (it.collection) it.name else "Cast   ·   " + it.name }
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
                    else -> selected = data.links[if (trailer == null) i else i - 1]
                }
            }
        }
    }
}
