package tv.streambert

import java.net.URI

data class FrameSample(val seconds: Double, val frames: Long, val duration: Int = 0,
                       val paused: Boolean = false, val ended: Boolean = false,
                       val width: Int = 0, val height: Int = 0) {
    val resolution get() = if (width > 0 && height > 0) "$width × $height" else ""
    fun advancedFrom(previous: FrameSample) =
        seconds > previous.seconds + 0.1 && frames > previous.frames

    companion object {
        fun parse(result: String?): FrameSample? {
            if (result == null || !result.startsWith("[")) return null
            val parts = result.removeSurrounding("[", "]").split(',')
            if (parts.size != 2 && parts.size != 5 && parts.size != 7) return null
            val seconds = parts[0].toDoubleOrNull()?.takeIf { it in 0.0..86400.0 } ?: return null
            val frames = parts[1].toLongOrNull()?.takeIf { it >= 0 } ?: return null
            if (parts.size == 2) return FrameSample(seconds, frames)
            return FrameSample(seconds, frames,
                parts[2].toIntOrNull()?.takeIf { it in 0..86400 } ?: return null,
                parts[3].toBooleanStrictOrNull() ?: return null,
                parts[4].toBooleanStrictOrNull() ?: return null,
                parts.getOrNull(5)?.toIntOrNull()?.takeIf { it in 1..32768 } ?: 0,
                parts.getOrNull(6)?.toIntOrNull()?.takeIf { it in 1..32768 } ?: 0)
        }
    }
}

// Only desktop routes that accept a numeric TMDB ID without Electron interception.
enum class MovieProvider(val label: String, val host: String) {
    VIDRIFT("Vidrift", "embed.vidrift.net"),
    VIDFAST("Vidfast", "vidfast.vc"),
    VIDNEST("Vidnest", "vidnest.fun"),
    AETHER("Aether", "aether.ist");

    val supportsCaptionRequest get() = this == VIDRIFT || this == VIDFAST

    fun movieUrl(id: Int): String {
        require(id > 0)
        val route = when (this) {
            VIDRIFT -> "/embed/movie/$id?hide=next,episodes,cast&brandColor=e50914"
            VIDFAST -> "/movie/$id$VIDFAST_OPTIONS"
            AETHER -> "/media/tmdb-movie-$id"
            VIDNEST -> "/movie/$id"
        }
        return "https://$host$route"
    }

    fun playerUrl(id: Int, episode: Episode?, captions: String? = null): String {
        require(id > 0)
        val language = captions?.substringBefore('-')?.lowercase()
        val sub = if (supportsCaptionRequest && language != null && language.matches(Regex("[a-z]{2}")))
            "&sub=$language" else ""
        if (episode == null) return movieUrl(id) + sub
        val path = "$id/${episode.season}/${episode.number}"
        return "https://$host" + when (this) {
            VIDRIFT -> "/embed/tv/$path?hide=next,episodes,cast&brandColor=e50914$sub"
            VIDFAST -> "/tv/$path$VIDFAST_OPTIONS$sub"
            VIDNEST -> "/tv/$path"
            AETHER -> "/media/tmdb-tv-$path"
        }
    }

    fun allowsNavigation(url: String, id: Int, episode: Episode? = null): Boolean = runCatching {
        val uri = URI(url)
        uri.scheme == "https" && uri.host == host && uri.userInfo == null &&
            uri.port in listOf(-1, 443) && uri.rawPath.trimEnd('/') == URI(playerUrl(id, episode)).rawPath
    }.getOrDefault(false)

    companion object {
        private const val VIDFAST_OPTIONS = "?autoPlay=true&poster=true&title=true&pip=hide"
        const val AUTO_BACKUPS = "automaticBackups"
        // Only explicitly reviewed sources belong in the automatic retry queue.
        val backups = listOf(VIDFAST, VIDNEST, AETHER)
        fun order(preference: MovieProvider?, automaticBackups: Boolean = false): List<MovieProvider> = when {
            preference != null -> listOf(preference)
            automaticBackups -> listOf(VIDRIFT) + backups
            else -> listOf(VIDRIFT)
        }
    }
}
