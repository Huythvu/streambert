package tv.streambert

import java.net.URI
import java.util.Locale

data class Movie(
    val id: String, val title: String, val genre: String, val synopsis: String,
    val minutes: Int, val initialSeconds: Int, val tile: Int
) {
    val duration get() = minutes * 60
}

val movies = listOf(
    Movie("ice", "Whiteout", "Sci-Fi Thriller",
        "A distress call from a vanished crew draws a radio operator back to the ice.", 112, 2520, 0),
    Movie("city", "Night Shift", "Mystery",
        "A cab driver follows a trail of forgotten fares through the city before sunrise.", 98, 3950, 1),
    Movie("sea", "The Crossing", "Adventure",
        "A young navigator stakes her future on a route no ship has ever survived.", 121, 1600, 2),
    Movie("coast", "Wild Coast", "Documentary",
        "A field team tracks the return of seabirds to a remote volcanic island.", 84, 4120, 3)
)

fun clock(seconds: Int): String {
    val s = seconds.coerceAtLeast(0)
    return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s/3600, s/60%60, s%60)
    else String.format(Locale.US, "%d:%02d", s/60, s%60)
}

fun resumeAt(seconds: Int, duration: Int) = if (seconds in 1 until duration) seconds else 0

fun streamUrl(text: String): String? = runCatching {
    val url = URI(text.trim())
    require(url.scheme.equals("https", true) && !url.host.isNullOrBlank() && url.userInfo == null)
    url.toASCIIString()
}.getOrNull()
