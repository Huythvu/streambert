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
    var verified by remember(pending) { mutableStateOf<java.io.File?>(null) }
    var openingSettings by remember { mutableStateOf(false) }
    var installing by remember { mutableStateOf(false) }
    var sessionActive by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(context.packageManager.canRequestPackageInstalls()) }
    var message by remember { mutableStateOf("") }
    var percent by remember { mutableIntStateOf(-1) }
    var job by remember { mutableStateOf<Job?>(null) }
    var working by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun dismiss() {
        job?.cancel()
        sessionActive = false
        installing = false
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
        allowed = context.packageManager.canRequestPackageInstalls()
        if (openingSettings) {
            openingSettings = false
            message = if (allowed) "Permission granted. Select Download update to continue."
                else "Allow Streambert to install apps in Android settings, then press Back."
        }
        if (installing) {
            installing = false
            message = "Still running ${client.version}. Select Install again and choose Update in Android."
        }
        val elapsed = System.currentTimeMillis() - prefs.getLong("last", 0)
        if (!manual && !working && pending == null && automatic && elapsed !in 0 until CHECK_INTERVAL)
            checkNow(false)
        onPauseOrDispose { }
    }
    LaunchedEffect(manual) { if (manual) checkNow(true) }
    if (!manual && (!allowOffer || pending == null)) return
    val release = pending
    val focus = remember { FocusRequester() }
    fun cancelOrDismiss() {
        if (sessionActive) {
            job?.cancel()
            working = false
            sessionActive = false
            message = "Check your installed version or try the alternate installer."
        } else dismiss()
    }
    Dialog(onDismissRequest = ::cancelOrDismiss) {
        LaunchedEffect(working, release) { focus.requestFocus() }
        Column(Modifier.fillMaxWidth().background(Color(0xff17191f), RoundedCornerShape(14.dp))
            .verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Label(if (release != null) "Available  " + release.version else "TV updates", 23)
            Label("Installed  " + client.version + (if (preview) "   •   Preview" else "   •   Stable"), 14, false)
            if (message.isNotBlank()) Label(message, 15, false)
            if (working) {
                if (percent >= 0) {
                    Progress(percent / 100f)
                    Label("$percent%", 14)
                }
                Action("Cancel", Icons.Default.Close, Modifier.focusRequester(focus), click = ::cancelOrDismiss)
            } else {
                if (release != null) {
                    val apk = verified
                    val action = when {
                        !allowed -> "Allow installs"
                        apk == null -> "Download update"
                        else -> "Install " + release.version
                    }
                    Action(action, Icons.Default.Refresh, Modifier.focusRequester(focus)) {
                        if (!context.packageManager.canRequestPackageInstalls()) {
                            allowed = false
                            openingSettings = true
                            runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + context.packageName))) }
                                .onFailure {
                                    openingSettings = false
                                    message = "Open Android settings → Install unknown apps and allow Streambert."
                                }
                        } else if (apk != null && apk.isFile) {
                            message = "Preparing Android installation…"
                            sessionActive = true
                            runTask(true) {
                                try {
                                    message = installUpdate(context, apk) { message = it }
                                } finally { if (currentCoroutineContext().isActive) sessionActive = false }
                            }
                        } else {
                            allowed = true
                            verified = null
                            percent = 0
                            message = "Downloading and verifying…"
                            runTask(true) {
                                verified = withContext(Dispatchers.IO) {
                                    client.download(release) {
                                        if (it == 100) {
                                            percent = -1
                                            message = "Checking APK size, signature and version…"
                                        } else percent = it
                                    }
                                }
                                message = "Download verified. Select Install, then choose Update in Android. Cancel may be highlighted."
                            }
                        }
                    }
                    if (allowed && apk != null) {
                        Action("Alternate installer", Icons.Default.Settings) {
                            installing = true
                            message = "Opening Android’s APK viewer. If no prompt appears, use Install above."
                            runCatching { client.install(apk) }.onFailure {
                                installing = false
                                message = "Android couldn’t open the APK. Try Install above."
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
