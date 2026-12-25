package tv.streambert

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.IntentCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

private val results = ConcurrentHashMap<Int, Channel<Intent>>()

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        results[id]?.trySend(intent)
    }
}

// Only called from the Install button, after UpdateClient verifies the APK.
suspend fun installUpdate(context: Context, apk: File, status: (String) -> Unit): String {
    val installer = context.packageManager.packageInstaller
    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
        setAppPackageName(context.packageName)
        setSize(apk.length())
        if (Build.VERSION.SDK_INT >= 31) {
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
    }
    var id = -1
    val events = Channel<Intent>(Channel.UNLIMITED)
    var finished = false
    try {
        withContext(Dispatchers.IO) {
            id = installer.createSession(params)
            results[id] = events
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { output ->
                    apk.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
                ensureActive()
                val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val callback = PendingIntent.getBroadcast(context, id,
                    Intent(context, InstallResultReceiver::class.java), flags)
                session.commit(callback.intentSender)
            }
        }
        var prompted = false
        while (true) {
            val event = withTimeoutOrNull(if (prompted) 180_000L else 30_000L) { events.receive() }
                ?: return "Android hasn’t reported a result. Check the installed version or try the alternate installer."
            val code = event.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            if (code == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                val prompt = IntentCompat.getParcelableExtra(event, Intent.EXTRA_INTENT, Intent::class.java)
                    ?: return "Android didn’t provide a confirmation screen. Try the alternate installer."
                status("Choose Update in Android. If no prompt appears, press Back and try the alternate installer.")
                context.startActivity(prompt)
                prompted = true
                continue
            }
            finished = true
            return when (code) {
                PackageInstaller.STATUS_SUCCESS -> "Update installed. Reopen Streambert."
                PackageInstaller.STATUS_FAILURE_ABORTED -> "Installation canceled. Select Install to retry."
                PackageInstaller.STATUS_FAILURE_BLOCKED -> "Android blocked installation. Check install permissions and device restrictions."
                PackageInstaller.STATUS_FAILURE_STORAGE -> "Not enough space. Free up storage on the TV and retry."
                PackageInstaller.STATUS_FAILURE_CONFLICT -> "Android reported a conflict with an installed app."
                PackageInstaller.STATUS_FAILURE_INVALID -> "Android rejected the APK. Close Updates and download again."
                PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "Android says this APK is incompatible with the TV."
                else -> "Android installation failed (status $code). Try the alternate installer."
            }
        }
    } catch (e: IOException) {
        return "Couldn’t stage the APK. Check available TV storage and retry."
    } catch (e: SecurityException) {
        return "Android denied installation. Check Install unknown apps for Streambert."
    } catch (e: android.content.ActivityNotFoundException) {
        return "No confirmation screen found. Try the alternate installer."
    } finally {
        results.remove(id)
        if (id >= 0 && !finished) withContext(NonCancellable + Dispatchers.IO) {
            runCatching { installer.abandonSession(id) }
        }
    }
}
