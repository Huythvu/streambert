package tv.streambert

import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.net.Socket
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.concurrent.CompletableFuture
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class PairServerTest {
    private val loopback = InetAddress.getByName("127.0.0.1")
    private val token = "this.is.an.example.token"
    private fun session(ttl: Long = 5000) = PairServer(loopback, "page".toByteArray(), "js".toByteArray(), ttl)
    private fun seal(url: URI, text: String): ByteArray {
        val key = url.fragment.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val aes = Cipher.getInstance("AES/GCM/NoPadding")
        aes.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key,"AES"))
        return aes.iv + aes.doFinal(text.toByteArray())
    }

    private fun send(uri: URI, data: ByteArray, origin: String = "http://" + uri.authority,
                     host: String = uri.authority): String {
        return Socket(loopback, uri.port).use { socket ->
            socket.soTimeout = 3000
            val headers = listOf("POST /pair HTTP/1.1","Host: $host","Origin: $origin",
                "Content-Type: application/octet-stream", "Content-Length: ${data.size}", "", "")
            socket.getOutputStream().apply {
                write(headers.joinToString("\r\n").toByteArray() + data)
                flush()
            }
            socket.getInputStream().bufferedReader().readLine()
        }
    }

    @Test fun matchingSubmissionConsumesSession() {
        session().use { server ->
            val uri = URI(server.url)
            val packet = seal(uri, "002345:$token")
            val result = CompletableFuture.supplyAsync { server.receive() }
            assertTrue(send(uri,packet).contains("202"))
            val received = result.get(3,TimeUnit.SECONDS)!!
            assertEquals("002345",received.code)
            assertEquals(token,received.token)
            assertThrows(java.io.IOException::class.java) { send(uri,packet) }
        }
    }

    @Test fun rejectForeignOriginBadHostAndInvalidDataWithoutConsumingSession() {
        session().use { server ->
            val uri = URI(server.url)
            val data = seal(uri, "987654:$token")
            val result = CompletableFuture.supplyAsync { server.receive() }
            assertTrue(send(uri,data,origin = "https://example.org").contains("403"))
            assertTrue(send(uri,data,host = "example.org").contains("403"))
            assertTrue(send(uri,ByteArray(60)).contains("400"))
            assertTrue(send(uri,seal(uri, "noCode:$token")).contains("400"))
            assertTrue(send(uri,data).contains("202"))
            assertEquals(token,result.get(3,TimeUnit.SECONDS)?.token)
        }
    }

    @Test fun expiredSessionReturnsNothing() {
        session(0).use { assertNull(it.receive()) }
    }

    @Test fun subtitleUploadUsesSeparateSessionAndLargerBound() {
        val content = "1\n00:00:01,000 --> 00:01:00,000\nSubtitle text\n\n" + " ".repeat(60000)
        PairServer(loopback, byteArrayOf(), byteArrayOf(), 5000, subtitles = true).use { server ->
            val uri = URI(server.url)
            val result = CompletableFuture.supplyAsync { server.receive() }
            assertTrue(send(uri, seal(uri, "002345:$content")).contains("202"))
            val file = result.get(3, TimeUnit.SECONDS)!!
            assertEquals("002345", file.code)
            assertEquals("Subtitle text", SubtitleFile.parse(file.token).at(3000))
        }
        session().use { server ->
            val uri = URI(server.url)
            val result = CompletableFuture.supplyAsync { server.receive() }
            assertTrue(send(uri, seal(uri, "002345:1\n00:00:00,100 --> 00:01:00,000\nText")).contains("400"))
            assertTrue(send(uri, seal(uri, "002345:$token")).contains("202"))
            assertEquals(token, result.get(3, TimeUnit.SECONDS)?.token)
        }
    }

    @Test fun eachNewQrIsIndependent() {
        session().use { first ->
            session().use { second ->
                assertNotEquals(URI(first.url).fragment,URI(second.url).fragment)
                assertFalse(first.url.contains(token))
            }
        }
    }
}
