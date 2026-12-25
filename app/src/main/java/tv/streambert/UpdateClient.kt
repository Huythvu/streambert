@file:Suppress("DEPRECATION")
package tv.streambert

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

internal fun archiveSignerFlags(sdk: Int): Int {
    // Android 9 and 10 only collect archive certificates when GET_SIGNATURES is set.
    // Request both flags so SigningInfo still supplies the current APK signers.
    return when {
        sdk < 28 -> PackageManager.GET_SIGNATURES
        sdk <= 29 -> PackageManager.GET_SIGNATURES or PackageManager.GET_SIGNING_CERTIFICATES
        else -> PackageManager.GET_SIGNING_CERTIFICATES
    }
}

private fun PackageInfo.signers(): Set<String> {
    val signers = if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners else signatures
    return signers.orEmpty().map { it.toCharsString() }.toSet()
}

class UpdateClient(private val context: Context) {
    private val pm = context.packageManager
    private val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    private val current = pm.getPackageInfo(context.packageName, flags)
    val version = current.versionName.orEmpty()
    val code = current.versionCode

    private fun connect(address: String): HttpsURLConnection {
        var url = URL(address)
        repeat(5) {
            check(url.protocol == "https" && url.userInfo == null && url.port in listOf(-1,443) &&
                url.host in setOf("api.github.com","github.com","release-assets.githubusercontent.com","objects.githubusercontent.com")) {
                "Unexpected download destination."
            }
            val conn = url.openConnection() as HttpsURLConnection
            conn.connectTimeout = 12000
            conn.readTimeout = 25000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", "Streambert-TV/$version")
            try {
                when (val status = conn.responseCode) {
                    200 -> return conn
                    301,302,303,307,308 -> url = URL(url, conn.getHeaderField("Location"))
                    403,429 -> error("GitHub request limit reached. Try again later.")
                    else -> error("GitHub returned HTTP $status. Try again later.")
                }
            } catch (e: Exception) {
                conn.disconnect()
                throw e
            }
            conn.disconnect()
        }
        error("Too many redirects.")
    }

    fun latest(preview: Boolean): TvRelease? {
        val conn = connect(RELEASES)
        return try {
            latestTvRelease(conn.inputStream.bufferedReader().use { it.readText() }, preview)
        } finally { conn.disconnect() }
    }

    suspend fun download(release: TvRelease, progress: (Int) -> Unit): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val tmp = File.createTempFile("download", ".part", dir)
        val apk = File(dir, "tv-${release.code}.apk")
        try {
            val conn = connect(release.url)
            val sha = MessageDigest.getInstance("SHA-256")
            var count = 0L
            var shown = -1
            try {
                conn.inputStream.use { input ->
                    tmp.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            count += n
                            check(count <= release.bytes) { "Unexpected download size." }
                            output.write(buffer,0,n)
                            sha.update(buffer,0,n)
                            val percent = (100 * count / release.bytes).toInt()
                            if (shown != percent) { progress(percent); shown = percent }
                        }
                    }
                }
            } finally { conn.disconnect() }
            check(count == release.bytes && hashText(sha) == release.digest) { "Download integrity check failed." }
            currentCoroutineContext().ensureActive()
            check(tmp.renameTo(apk)) { "Could not save update." }
            val info = pm.getPackageArchiveInfo(apk.absolutePath, archiveSignerFlags(Build.VERSION.SDK_INT))
                ?: error("Android could not verify the downloaded APK.")
            checkIdentity(release, code, current.packageName, current.signers(),
                info.versionCode, info.packageName, info.signers())
            return apk
        } finally { tmp.delete() }
    }

    fun install(apk: File) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", apk)
        context.startActivity(Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
    }
}
