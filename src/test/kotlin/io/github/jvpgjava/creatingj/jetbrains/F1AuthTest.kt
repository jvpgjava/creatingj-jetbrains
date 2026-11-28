package io.github.jvpgjava.creatingj.jetbrains

import com.sun.net.httpserver.HttpServer
import io.github.jvpgjava.creatingj.jetbrains.api.CreatingJApiClient
import io.github.jvpgjava.creatingj.jetbrains.api.CreatingJApiException
import io.github.jvpgjava.creatingj.jetbrains.auth.AuthManager
import io.github.jvpgjava.creatingj.jetbrains.auth.InMemoryCredentialStore
import io.github.jvpgjava.creatingj.jetbrains.auth.PkceFlow
import io.github.jvpgjava.creatingj.jetbrains.auth.StoredSession
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class F1AuthTest {
    @Test
    fun generatesValidPkceS256ChallengeAndAuthorizeUrl() {
        val challenge = PkceFlow.generateChallenge()
        assertTrue(challenge.codeVerifier.length >= 43)
        assertFalse(challenge.codeVerifier.contains("="))
        assertFalse(challenge.codeChallenge.contains("="))

        val expected = Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256")
                .digest(challenge.codeVerifier.toByteArray(StandardCharsets.US_ASCII)),
        )
        assertEquals(expected, challenge.codeChallenge)

        val url = PkceFlow.buildAuthorizeUrl(
            webAppUrl = "https://app.creatingj.dev/",
            redirectUri = "http://127.0.0.1:41234/callback",
            challenge = challenge,
        )
        assertTrue(url.startsWith("https://app.creatingj.dev/auth/pkce?"))
        val params = PkceFlow.parseQueryParams(URI.create(url))
        assertEquals("creatingj-jetbrains", params["client_id"])
        assertEquals("S256", params["code_challenge_method"])
        assertEquals(challenge.codeChallenge, params["code_challenge"])
        assertEquals(challenge.state, params["state"])
    }

    @Test
    fun completesFullPkceLoopbackLoginAndPersistsSession() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val futureExp = Instant.now().plusSeconds(900).toString()
        val futureRefreshExp = Instant.now().plusSeconds(86_400).toString()

        server.createContext("/api/v1/auth/pkce/token") { ex ->
            val reqBody = ex.requestBody.readAllBytes().toString(StandardCharsets.UTF_8)
            assertTrue(reqBody.contains("\"code\":\"auth_code_ok\""))
            assertTrue(reqBody.contains("\"clientId\":\"creatingj-jetbrains\""))
            val body = """
                {
                  "accessToken":"acc_tok_1",
                  "tokenType":"Bearer",
                  "accessTokenExpiresAt":"$futureExp",
                  "refreshToken":"ref_tok_1",
                  "refreshTokenExpiresAt":"$futureRefreshExp",
                  "userId":"u1",
                  "email":"dev@creatingj.local",
                  "roles":["MEMBER"]
                }
            """.trimIndent().toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }

        server.createContext("/api/v1/auth/me") { ex ->
            assertEquals("Bearer acc_tok_1", ex.requestHeaders.getFirst("Authorization"))
            val body = """
                {
                  "id":"u1",
                  "email":"dev@creatingj.local",
                  "displayName":"João Dev",
                  "status":"ACTIVE",
                  "roles":["MEMBER"]
                }
            """.trimIndent().toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }

        server.start()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val store = InMemoryCredentialStore()
            val auth = AuthManager(
                apiClientProvider = { CreatingJApiClient(baseUrl) },
                webAppUrlProvider = { "http://localhost:4200" },
                credentialStore = store,
            )

            val http = HttpClient.newHttpClient()
            val user = auth.login(
                openBrowser = { authorizeUrl ->
                    val params = PkceFlow.parseQueryParams(URI.create(authorizeUrl))
                    val redirectUri = params.getValue("redirect_uri")
                    val state = params.getValue("state")
                    CompletableFuture.runAsync {
                        val cb = HttpRequest.newBuilder()
                            .uri(URI.create("$redirectUri?code=auth_code_ok&state=$state"))
                            .GET()
                            .build()
                        val res = http.send(cb, HttpResponse.BodyHandlers.ofString())
                        assertEquals(200, res.statusCode())
                    }
                },
                timeoutSeconds = 10,
            )

            assertEquals("dev@creatingj.local", user.email)
            assertTrue(auth.currentState.authenticated)
            val saved = store.loadSession()
            assertNotNull(saved)
            assertEquals("acc_tok_1", saved?.accessToken)
            assertEquals("ref_tok_1", saved?.refreshToken)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun rejectsMismatchedStateInPkceCallback() {
        val store = InMemoryCredentialStore()
        val auth = AuthManager(
            apiClientProvider = { CreatingJApiClient("http://127.0.0.1:8080") },
            webAppUrlProvider = { "http://localhost:4200" },
            credentialStore = store,
        )

        val http = HttpClient.newHttpClient()
        val ex = assertThrows(CreatingJApiException::class.java) {
            auth.login(
                openBrowser = { authorizeUrl ->
                    val params = PkceFlow.parseQueryParams(URI.create(authorizeUrl))
                    val redirectUri = params.getValue("redirect_uri")
                    CompletableFuture.runAsync {
                        val cb = HttpRequest.newBuilder()
                            .uri(URI.create("$redirectUri?code=spoofed&state=wrong_state"))
                            .GET()
                            .build()
                        val res = http.send(cb, HttpResponse.BodyHandlers.ofString())
                        assertEquals(400, res.statusCode())
                    }
                },
                timeoutSeconds = 10,
            )
        }
        assertEquals("PKCE_STATE_MISMATCH", ex.errorCode)
        assertNull(store.loadSession())
        assertFalse(auth.currentState.authenticated)
    }

    @Test
    fun refreshesExpiredTokenAndRetriesOn401() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val refreshCalls = AtomicInteger(0)
        val futureExp = Instant.now().plusSeconds(1200).toString()

        server.createContext("/api/v1/auth/token/refresh") { ex ->
            refreshCalls.incrementAndGet()
            val body = """
                {
                  "accessToken":"acc_rotated",
                  "tokenType":"Bearer",
                  "accessTokenExpiresAt":"$futureExp",
                  "refreshToken":"ref_rotated",
                  "refreshTokenExpiresAt":"$futureExp",
                  "userId":"u1",
                  "email":"dev@creatingj.local",
                  "roles":["MEMBER"]
                }
            """.trimIndent().toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }

        server.createContext("/api/v1/auth/logout") { ex ->
            ex.sendResponseHeaders(204, -1)
            ex.close()
        }

        server.start()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val expiredSession = StoredSession(
                accessToken = "acc_old",
                refreshToken = "ref_old",
                accessTokenExpiresAt = Instant.now().minusSeconds(30).toString(),
                refreshTokenExpiresAt = futureExp,
                userId = "u1",
                email = "dev@creatingj.local",
                roles = listOf("MEMBER"),
            )
            val store = InMemoryCredentialStore(expiredSession)
            val auth = AuthManager(
                apiClientProvider = { CreatingJApiClient(baseUrl) },
                webAppUrlProvider = { "http://localhost:4200" },
                credentialStore = store,
            )

            val usedTokens = mutableListOf<String>()
            val result = auth.withValidToken { token ->
                usedTokens.add(token)
                "ok:$token"
            }

            assertEquals("ok:acc_rotated", result)
            assertEquals(listOf("acc_rotated"), usedTokens)
            assertEquals(1, refreshCalls.get())
            assertEquals("ref_rotated", store.loadSession()?.refreshToken)

            val listenerCalled = AtomicBoolean(false)
            auth.addListener { if (!it.authenticated) listenerCalled.set(true) }
            auth.logout()
            assertNull(store.loadSession())
            assertTrue(listenerCalled.get())
        } finally {
            server.stop(0)
        }
    }
}
