package tv.streambert

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import java.util.UUID

internal fun profileStore(name: String, id: String) = if (id == "main") name else "$name.$id"
internal fun Context.personal(name: String) = getSharedPreferences(
    profileStore(name, getSharedPreferences("profiles", 0).getString("active", "main") ?: "main"), 0)

@Composable
internal fun ProfileMenu(close: () -> Unit, switch: (String) -> Unit) {
    val context = LocalContext.current
    val store = remember { context.getSharedPreferences("profiles", 0) }
    val active = store.getString("active", "main") ?: "main"
    val names = remember {
        mutableStateMapOf("main" to "Home").apply {
            store.all.forEach { (k, v) -> if (k.startsWith("name.") && v is String) put(k.drop(5), v) }
        }
    }
    val ids = names.keys.sortedBy { names[it] }
    var mode by remember { mutableIntStateOf(0) }
    fun activate(id: String) {
        store.edit().putString("active", id).apply()
        switch(id)
    }
    if (mode > 0) {
        InputDialog(false, { mode = 0 }, profile = true) { name ->
            val id = if (mode == 1) UUID.randomUUID().toString() else active
            val label = name.take(20)
            names[id] = label
            store.edit().putString("name.$id", label).apply()
            activate(id)
        }
    } else {
        Choices("Profiles", ids.map { names[it].orEmpty() + if (it == active) "   ✓" else "" } +
            listOf("Create profile", "Rename current profile"), close, ids.indexOf(active),
            "Each profile has its own library, search history and playback settings. All profiles use the TV’s TMDB connection.") {
            if (it < ids.size) activate(ids[it]) else mode = it-ids.size+1
        }
    }
}

internal fun recentSearches(existing: List<String>, query: String) =
    (listOf(query.trim()) + existing).filter { it.isNotBlank() }.distinctBy { it.lowercase() }.take(8)
