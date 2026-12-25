package tv.streambert

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.*
import java.net.Inet4Address
import java.util.concurrent.atomic.AtomicReference

private fun homeAddress(context: Context): Inet4Address? {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    val network = cm.activeNetwork ?: return null
    val caps = cm.getNetworkCapabilities(network) ?: return null
    if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
        !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return null
    return cm.getLinkProperties(network)?.linkAddresses?.map { it.address }
        ?.filterIsInstance<Inet4Address>()?.firstOrNull { it.isSiteLocalAddress }
}

@Composable
fun PhonePairing(busy: Boolean, error: String, replacing: Boolean, confirm: (String) -> Unit,
                 subtitles: Boolean = false, close: () -> Unit) {
    val context = LocalContext.current
    var round by remember { mutableIntStateOf(0) }
    var qr by remember { mutableStateOf<ImageBitmap?>(null) }
    var request by remember { mutableStateOf<PairRequest?>(null) }
    var notice by remember { mutableStateOf("") }
    var remaining by remember { mutableIntStateOf(300) }
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    BackHandler { if (!busy) close() }
    LifecycleStartEffect(round, busy) {
        val server = AtomicReference<PairServer?>()
        val job = scope.launch {
            if (busy || request != null) return@launch
            notice = ""
            qr = null
            request = null
            remaining = 300
            try {
                val address = homeAddress(context)
                if (address == null) {
                    notice = "Connect the TV to home Wi-Fi or Ethernet and turn off any VPN, then try again."
                    return@launch
                }
                val session = withContext(Dispatchers.IO) {
                    val html = context.assets.open(if (subtitles) "pair/subtitles.html" else "pair/index.html").use { it.readBytes() }
                    val js = context.assets.open("pair/pair.js").use { it.readBytes() }
                    PairServer(address, html, js, subtitles = subtitles).also {
                        server.set(it)
                        if (!isActive) it.close()
                    }
                }
                qr = qrImage(QRCodeWriter().encode(session.url, BarcodeFormat.QR_CODE, 420, 420))
                val timer = launch {
                    while (isActive) {
                        remaining = ((session.remaining + 999) / 1000).toInt()
                        if (remaining == 0) {
                            session.close()
                            break
                        }
                        delay(500)
                    }
                }
                try {
                    request = withContext(Dispatchers.IO) { session.receive() }
                    if (request == null) notice = "Pairing expired. Start again for a new code."
                } finally { timer.cancel() }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                notice = if (remaining == 0) "Pairing expired. Start again for a new code."
                    else "Could not open pairing. Check your home network and try again."
            } finally {
                server.getAndSet(null)?.close()
                qr = null
            }
        }
        onStopOrDispose {
            job.cancel()
            server.getAndSet(null)?.close()
            qr = null
        }
    }
    val pending = request
    LaunchedEffect(pending, busy) {
        if (pending != null && !busy) {
            delay(90_000)
            request = null
            notice = "Confirmation expired. Start again for a new code."
        }
    }
    LaunchedEffect(busy, pending, notice) { if (!busy) focus.requestFocus() }
    Row(Modifier.fillMaxSize().background(Color(0xff101218)).verticalScroll(rememberScrollState()).padding(44.dp),
        horizontalArrangement = Arrangement.spacedBy(30.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Label("Streambert TV", 20)
            when {
                busy -> Label(if (subtitles) "Loading subtitles…" else "Checking token with TMDB…", 26)
                pending != null -> {
                    Label("Do the codes match?", 30)
                    Label(pending.code.chunked(3).joinToString("  "), 42)
                    Label(if (replacing) "Confirm only if your phone shows this code. This replaces your saved token."
                        else "Confirm only if your phone shows this code.", 16, false)
                    if (error.isNotBlank()) Label(error, 15, false)
                    Action(if (error.isBlank()) "Confirm" else "Retry", Icons.Default.Check,
                        Modifier.focusRequester(focus)) { confirm(pending.token) }
                }
                notice.isNotBlank() -> {
                    Label(notice, 19, false)
                    Action("Start again", Icons.Default.Refresh, Modifier.focusRequester(focus)) { round++ }
                }
                else -> {
                    Label(if (subtitles) "Send subtitles from phone" else "Pair with phone", 32)
                    Label("1   Connect your phone to the same home network.", 16, false)
                    Label(if (subtitles) "2   Scan the QR code and choose a UTF-8 SRT or WebVTT file up to 2 MB."
                        else "2   Scan this QR code and paste your TMDB API Read Access Token on your phone.", 16, false)
                    Label("3   Check the matching code here before confirming.", 16, false)
                    Label("Use trusted Wi-Fi only. The local page uses HTTP and encrypts the transfer before sending.", 14, false)
                }
            }
            if (!busy) Action("Cancel", Icons.Default.Close,
                if (pending == null && notice.isBlank()) Modifier.focusRequester(focus) else Modifier,
                click = close)
        }
        qr?.let {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Image(it, "Scan to pair with this TV", Modifier.size(240.dp), filterQuality = FilterQuality.None)
                Spacer(Modifier.height(12.dp))
                Label("Expires in " + clock(remaining), 16)
            }
        }
    }
}
