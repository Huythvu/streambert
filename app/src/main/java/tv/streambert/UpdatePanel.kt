package tv.streambert

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.*

@Composable
fun UpdatePanel(client: UpdateClient, manual: Boolean, allowOffer: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("updates", 0) }
    var preview by remember { mutableStateOf(prefs.getBoolean("preview", true)) }
    var automatic by remember { mutableStateOf(prefs.getBoolean("automatic", true)) }
    var pending by remember { mutableStateOf<TvRelease?>(null) }
    var message by remember { mutableStateOf("") }
    var percent by remember { mutableIntStateOf(-1) }
    var job by remember { mutableStateOf<Job?>(null) }
    var working by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun dismiss() {
        job?.cancel()
        working = false
        pending = null
        percent = -1
        message = ""
        close()
    }
    fun runTask(announce: Boolean, block: suspend () -> Unit) {
        job?.cancel()
        working = true
        job = scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (announce) message = if (e is IllegalStateException) e.message.orEmpty()
                    else "Could not complete the update. Check your connection, storage and installer settings."
            } finally { if (isActive) { working = false; percent = -1 } }
        }
    }
    fun checkNow(requested: Boolean) {
        pending = null
        message = "Checking GitHub…"
        runTask(requested) {
            val release = withContext(Dispatchers.IO) { client.latest(preview) }
            prefs.edit().putLong("last", System.currentTimeMillis()).apply()
            if (shouldOffer(release, client.code, prefs.getInt("skip", -1), requested)) {
                pending = release
                message = ""
            } else message = if (release == null) "No releases on this channel yet." else "You’re up to date."
        }
    }
    LifecycleResumeEffect(Unit) {
        val elapsed = System.currentTimeMillis() - prefs.getLong("last", 0)
        if (!manual && !working && pending == null && automatic && elapsed !in 0 until CHECK_INTERVAL)
            checkNow(false)
        onPauseOrDispose { }
    }
    LaunchedEffect(manual) { if (manual) checkNow(true) }
    if (!manual && (!allowOffer || pending == null)) return
    val release = pending
    val focus = remember { FocusRequester() }
    Dialog(onDismissRequest = ::dismiss) {
        LaunchedEffect(working, release) { focus.requestFocus() }
        Column(Modifier.fillMaxWidth().background(Color(0xff17191f), RoundedCornerShape(14.dp))
            .verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Label(if (release != null) "Streambert TV " + release.version else "TV updates", 23)
            Label("Installed  " + client.version + (if (preview) "   •   Preview" else "   •   Stable"), 14, false)
            if (message.isNotBlank()) Label(message, 15, false)
            if (working) {
                if (percent >= 0) {
                    Progress(percent / 100f)
                    Label("$percent%", 14)
                }
                Action("Cancel", Icons.Default.Close, Modifier.focusRequester(focus), click = ::dismiss)
            } else {
                if (release != null) {
                    Action("Update now", Icons.Default.Refresh, Modifier.focusRequester(focus)) {
                        if (!context.packageManager.canRequestPackageInstalls()) {
                            message = "Allow installs from Streambert in Android settings, then return and select Update now."
                            runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + context.packageName))) }
                        } else {
                            percent = 0
                            message = "Downloading and verifying…"
                            runTask(true) {
                                val apk = withContext(Dispatchers.IO) {
                                    client.download(release) { percent = it }
                                }
                                client.install(apk)
                                message = "Confirm the update in Android’s installer."
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Action("Later", Icons.Default.Close, click = ::dismiss)
                        Action("Skip version", Icons.Default.Clear) {
                            prefs.edit().putInt("skip", release.code).apply()
                            dismiss()
                        }
                    }
                    if (release.notes.isNotBlank()) Label(release.notes, 14, false)
                } else {
                    Action("Check again", Icons.Default.Refresh, Modifier.focusRequester(focus)) { checkNow(true) }
                    Action("Close", Icons.Default.Close, click = ::dismiss)
                }
                if (manual) {
                    Action("Channel: " + if (preview) "Preview" else "Stable", Icons.Default.Settings) {
                        preview = !preview
                        prefs.edit().putBoolean("preview", preview).apply()
                        checkNow(true)
                    }
                    Action("Automatic checks: " + if (automatic) "On" else "Off", Icons.Default.Settings) {
                        automatic = !automatic
                        prefs.edit().putBoolean("automatic", automatic).apply()
                    }
                }
            }
        }
    }
}
