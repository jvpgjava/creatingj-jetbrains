package io.github.jvpgjava.creatingj.jetbrains

import com.sun.net.httpserver.HttpServer
import io.github.jvpgjava.creatingj.jetbrains.api.CreatingJApiClient
import io.github.jvpgjava.creatingj.jetbrains.api.CreatingJApiException
import io.github.jvpgjava.creatingj.jetbrains.api.SseParser
import io.github.jvpgjava.creatingj.jetbrains.diagnostics.SecretRedactor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean

class F0FoundationTest {
    @Test
    fun redactsBearerTokensAndProviderKeys() {
        val raw = "Authorization: Bearer tok_1234567890abcdef api_key=sk-1234567890abcdefghij"
        val clean = SecretRedactor.redact(raw)
        assertFalse(clean.contains("tok_1234567890abcdef"))
        assertFalse(clean.contains("sk-1234567890abcdefghij"))
        assertTrue(clean.contains("[REDACTED]"))
        assertTrue(SecretRedactor.containsSecret(raw))
    }

    @Test
    fun rejectsInsecureRemoteHttpAndAcceptsHttpsOrLoopback() {
        assertEquals("http://127.0.0.1:8080", CreatingJApiClient.validateBaseUrl("http://127.0.0.1:8080/"))
        assertEquals("https://api.creatingj.dev", CreatingJApiClient.validateBaseUrl("https://api.creatingj.dev/"))
        assertThrows(CreatingJApiException::class.java) {
            CreatingJApiClient.validateBaseUrl("http://api.creatingj.dev")
        }
    }

    @Test
    fun parsesUtf8SseStreamWithoutCorruption() {
        val payload = "event: generation.delta\ndata: {\"generationId\":\"g1\",\"status\":\"DELTA\",\"delta\":\"ação\"}\n\n"
        val received = mutableListOf<String>()
        SseParser.consumeStream(
            ByteArrayInputStream(payload.toByteArray(StandardCharsets.UTF_8)),
            AtomicBoolean(false),
        ) { frame -> received.add(frame.data) }
        assertEquals(listOf("""{"generationId":"g1","status":"DELTA","delta":"ação"}"""), received)
    }

    @Test
    fun mapsProblemDetails401ErrorFromBackend() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v1/auth/me") { ex ->
            val body = """{"status":401,"detail":"Sessão expirada","errorCode":"AUTH_EXPIRED"}""".toByteArray()
            ex.responseHeaders.add("Content-Type", "application/problem+json")
            ex.sendResponseHeaders(401, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val client = CreatingJApiClient("http://127.0.0.1:${server.address.port}")
            val err = assertThrows(CreatingJApiException::class.java) { client.me("expired") }
            assertEquals(401, err.status)
            assertEquals("AUTH_EXPIRED", err.errorCode)
        } finally {
            server.stop(0)
        }
    }
}
