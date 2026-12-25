package tv.streambert

import org.json.JSONArray
import java.security.MessageDigest

const val REPOSITORY = "Huythvu/streambert"
const val RELEASES = "https://api.github.com/repos/$REPOSITORY/releases?per_page=100"
const val MAX_APK = 150_000_000L
const val CHECK_INTERVAL = 6 * 60 * 60 * 1000L

data class TvRelease(val code: Int, val version: String, val url: String,
                     val digest: String, val bytes: Long, val notes: String)

fun latestTvRelease(json: String, preview: Boolean): TvRelease? {
    val items = JSONArray(json)
    var best: TvRelease? = null
    for (i in 0 until items.length()) {
        val item = items.getJSONObject(i)
        if (item.optBoolean("draft") || (!preview && item.optBoolean("prerelease"))) continue
        val tag = item.optString("tag_name")
        if (!tag.matches(Regex("""tv-v[0-9]+\.[0-9]+\.[0-9]+"""))) continue
        val files = item.optJSONArray("assets") ?: continue
        for (j in 0 until files.length()) {
            val file = files.getJSONObject(j)
            val name = file.optString("name")
            val match = Regex("""Streambert-TV-([1-9][0-9]*)\.apk""").matchEntire(name) ?: continue
            val code = match.groupValues[1].toIntOrNull() ?: continue
            val expected = "https://github.com/$REPOSITORY/releases/download/$tag/$name"
            val size = file.optLong("size")
            val digest = file.optString("digest")
            if (file.optString("state") != "uploaded" || file.optString("browser_download_url") != expected ||
                size !in 1..MAX_APK || !digest.matches(Regex("sha256:[0-9a-f]{64}"))) continue
            if (code > (best?.code ?: 0)) best = TvRelease(code, tag.removePrefix("tv-v"),
                expected, digest, size, item.optString("body").take(700))
        }
    }
    return best
}

fun shouldOffer(release: TvRelease?, installed: Int, skipped: Int, manual: Boolean) =
    release != null && release.code > installed && (manual || release.code != skipped)

fun checkIdentity(expected: TvRelease, installedCode: Int, installedPackage: String,
                  installedSigners: Set<String>, candidateCode: Int, candidatePackage: String,
                  candidateSigners: Set<String>) {
    check(candidateCode == expected.code && candidateCode > installedCode) { "Unexpected APK version." }
    check(installedPackage == candidatePackage) { "This APK belongs to another app." }
    check(installedSigners.isNotEmpty()) { "Android could not read the installed app’s signing certificate." }
    check(candidateSigners.isNotEmpty()) { "Android could not read the downloaded APK’s signing certificate." }
    check(installedSigners == candidateSigners) {
        "The downloaded APK has a different signing certificate. Update blocked."
    }
}

fun hashText(digest: MessageDigest) = "sha256:" + digest.digest().joinToString("") { "%02x".format(it) }
