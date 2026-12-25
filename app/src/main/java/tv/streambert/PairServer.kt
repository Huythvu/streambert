package tv.streambert

import java.io.Closeable
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

// Never include the QR, its fragment, or the submitted token in logs or saved state.
class PairRequest(val code: String, val token: String)

class PairServer(
    address: InetAddress,
    private val page: ByteArray,
    private val script: ByteArray,
    private val ttlMillis: Long = 300_000,
    private val subtitles: Boolean = false
) : Closeable {
    private val secret = ByteArray(32).also { SecureRandom().nextBytes(it) }
    private val listener = ServerSocket(0, 4, address).apply { soTimeout = 500 }
    private val start = System.nanoTime()
    private val authority = "${address.hostAddress}:${listener.localPort}"
    val url get() = "http://$authority/#" + secret.joinToString("") { "%02x".format(it) }
    val remaining get() = (ttlMillis - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)).coerceAtLeast(0)
    @Volatile private var current: Socket? = null

    override fun close() {
        listener.close()
        current?.close()
        secret.fill(0)
    }

    // Serve a single successful submission, with bounded HTTP requests and no external assets.
    fun receive(): PairRequest? {
        try {
            while (!listener.isClosed && remaining > 0) {
                val socket = try { listener.accept() } catch (_: SocketTimeoutException) { continue }
                current = socket
                socket.use {
                    if (listener.isClosed || remaining <= 0) return null
                    it.soTimeout = minOf(remaining, 2500L).toInt().coerceAtLeast(1)
                    val request = runCatching { handle(it) }.getOrNull()
                    if (request != null) return request
                }
                current = null
            }
            return null
        } finally { close() }
    }

    private fun handle(socket: Socket): PairRequest? {
        val input = socket.getInputStream().buffered()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        fun readByte(): Int {
            check(System.nanoTime() < deadline && remaining > 0)
            return input.read().also { check(it >= 0) }
        }
        val header = StringBuilder()
        while (!header.endsWith("\r\n\r\n")) {
            require(header.length < 16384)
            header.append(readByte().toChar())
        }
        val lines = header.toString().dropLast(4).split("\r\n")
        val headers = mutableMapOf<String,String>()
        for (line in lines.drop(1)) {
            val name = line.substringBefore(':').lowercase()
            require(':' in line && headers.put(name,line.substringAfter(':').trim()) == null)
        }
        if (headers["host"] != authority || headers.containsKey("transfer-encoding")) {
            reply(socket,"403 Forbidden")
            return null
        }
        when (lines.first()) {
            "GET / HTTP/1.1" -> reply(socket,"200 OK","text/html; charset=utf-8",page)
            "GET /pair.js HTTP/1.1" -> reply(socket,"200 OK","text/javascript; charset=utf-8",script)
            "POST /pair HTTP/1.1" -> {
                val length = headers["content-length"]?.toIntOrNull() ?: 0
                if (headers["origin"] != "http://$authority" ||
                    headers["content-type"] != "application/octet-stream" ||
                    length !in (if (subtitles) 36..2_000_035 else 55..4131)) {
                    reply(socket,"403 Forbidden")
                    return null
                }
                val packet = ByteArray(length)
                var offset = 0
                while (offset < length) {
                    check(System.nanoTime() < deadline && remaining > 0)
                    val count = input.read(packet, offset, length - offset)
                    check(count > 0)
                    offset += count
                }
                val request = runCatching { decode(packet) }.getOrNull()
                if (request == null || remaining == 0L) {
                    reply(socket,"400 Bad Request")
                    return null
                }
                reply(socket,"202 Accepted")
                return request
            }
            else -> reply(socket,"404 Not Found")
        }
        return null
    }

    private fun decode(bytes: ByteArray): PairRequest {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(secret, "AES"), GCMParameterSpec(128, bytes, 0, 12))
        val plain = cipher.doFinal(bytes, 12, bytes.size - 12)
        try {
            val text = plain.toString(Charsets.UTF_8)
            val code = text.substringBefore(':')
            require(code.matches(Regex("[0-9]{6}")) && text[6] == ':')
            val payload = text.substring(7)
            return PairRequest(code, if (subtitles) payload else cleanToken(payload))
        } finally { plain.fill(0) }
    }

    private fun reply(socket: Socket, status: String, type: String = "text/plain", body: ByteArray = byteArrayOf()) {
        val headers = listOf("HTTP/1.1 $status", "Content-Type: $type", "Content-Length: ${body.size}",
            "Connection: close", "Cache-Control: no-store", "Referrer-Policy: no-referrer",
            "X-Content-Type-Options: nosniff", "X-Frame-Options: DENY",
            "Content-Security-Policy: default-src 'none'; script-src 'self'; connect-src 'self'; style-src 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'")
        socket.getOutputStream().apply {
            write((headers.joinToString("\r\n") + "\r\n\r\n").toByteArray())
            write(body)
            flush()
        }
    }
}
