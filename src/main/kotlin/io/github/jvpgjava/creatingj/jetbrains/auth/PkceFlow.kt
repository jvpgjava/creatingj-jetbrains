package io.github.jvpgjava.creatingj.jetbrains.auth

import com.sun.net.httpserver.HttpServer
import io.github.jvpgjava.creatingj.jetbrains.api.CreatingJApiClient
import io.github.jvpgjava.creatingj.jetbrains.api.CreatingJApiException
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class PkceChallenge(
    val codeVerifier: String,
    val codeChallenge: String,
    val state: String,
)

object PkceFlow {
    const val CLIENT_ID = "creatingj-jetbrains"
    private val secureRandom = SecureRandom()

    fun generateChallenge(): PkceChallenge {
        val verifierBytes = ByteArray(48)
        secureRandom.nextBytes(verifierBytes)
        val verifier = base64Url(verifierBytes)

        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(StandardCharsets.US_ASCII))
        val challenge = base64Url(digest)

        val stateBytes = ByteArray(24)
        secureRandom.nextBytes(stateBytes)
        val state = base64Url(stateBytes)

        return PkceChallenge(verifier, challenge, state)
    }

    fun buildAuthorizeUrl(
        webAppUrl: String,
        redirectUri: String,
        challenge: PkceChallenge,
        clientId: String = CLIENT_ID,
    ): String {
        val cleanWeb = CreatingJApiClient.validateBaseUrl(webAppUrl)
        val params = listOf(
            "client_id" to clientId,
            "redirect_uri" to redirectUri,
            "code_challenge" to challenge.codeChallenge,
            "code_challenge_method" to "S256",
            "state" to challenge.state,
        ).joinToString("&") { (k, v) -> "${encode(k)}=${encode(v)}" }
        return "$cleanWeb/auth/pkce?$params"
    }

    fun parseQueryParams(uri: URI): Map<String, String> {
        val raw = uri.rawQuery ?: return emptyMap()
        if (raw.isBlank()) return emptyMap()
        return raw.split("&")
            .mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) {
                    null
                } else {
                    val key = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8)
                    val value = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8)
                    key to value
                }
            }
            .toMap()
    }

    private fun base64Url(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8)
}

class LoopbackCallbackServer(
    private val expectedState: String,
) : AutoCloseable {
    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "creatingj-pkce-callback").apply { isDaemon = true }
    }
    private val codeFuture = CompletableFuture<String>()

    val redirectUri: String
        get() = "http://127.0.0.1:${server.address.port}/callback"

    init {
        server.executor = executor
        server.createContext("/callback") { exchange ->
            if (!exchange.requestMethod.equals("GET", ignoreCase = true)) {
                sendHtml(exchange, 405, "Método não permitido", "Apenas requisições GET são aceitas.")
                return@createContext
            }

            val params = PkceFlow.parseQueryParams(exchange.requestURI)
            val error = params["error"]
            val state = params["state"] ?: ""
            val code = params["code"] ?: ""

            val stateMatches = MessageDigest.isEqual(
                expectedState.toByteArray(StandardCharsets.UTF_8),
                state.toByteArray(StandardCharsets.UTF_8),
            )

            when {
                !stateMatches -> {
                    sendHtml(
                        exchange,
                        400,
                        "Falha na validação",
                        "Estado OAuth inválido. Reinicie o login na IDE JetBrains.",
                    )
                    codeFuture.completeExceptionally(
                        CreatingJApiException(400, "PKCE_STATE_MISMATCH", "Estado PKCE inválido no callback local."),
                    )
                }

                !error.isNullOrBlank() -> {
                    sendHtml(
                        exchange,
                        400,
                        "Autorização cancelada",
                        "A autenticação foi cancelada ou recusada no navegador.",
                    )
                    codeFuture.completeExceptionally(
                        CreatingJApiException(400, "PKCE_AUTH_DENIED", "Autorização recusada: $error"),
                    )
                }

                code.isBlank() -> {
                    sendHtml(
                        exchange,
                        400,
                        "Código ausente",
                        "Código de autorização não recebido no callback.",
                    )
                    codeFuture.completeExceptionally(
                        CreatingJApiException(400, "PKCE_CODE_MISSING", "Código PKCE ausente no callback."),
                    )
                }

                else -> {
                    sendHtml(
                        exchange,
                        200,
                        "Autenticação concluída",
                        "Login efetuado com sucesso na CreatingJ. Você já pode fechar esta aba e voltar à IDE.",
                    )
                    codeFuture.complete(code)
                }
            }
        }
        server.start()
    }

    fun awaitCode(timeoutSeconds: Long): String {
        return try {
            codeFuture.get(timeoutSeconds, TimeUnit.SECONDS)
        } catch (ex: java.util.concurrent.ExecutionException) {
            val cause = ex.cause
            if (cause is CreatingJApiException) throw cause
            throw CreatingJApiException(0, "PKCE_CALLBACK_ERROR", cause?.message ?: "Erro no callback PKCE.")
        } catch (ex: java.util.concurrent.TimeoutException) {
            throw CreatingJApiException(0, "PKCE_TIMEOUT", "Tempo limite esgotado aguardando login no navegador.")
        } catch (ex: InterruptedException) {
            Thread.currentThread().interrupt()
            throw CreatingJApiException(0, "PKCE_INTERRUPTED", "Fluxo de login interrompido.")
        }
    }

    override fun close() {
        runCatching { server.stop(0) }
        runCatching { executor.shutdownNow() }
    }

    private fun sendHtml(
        exchange: com.sun.net.httpserver.HttpExchange,
        status: Int,
        title: String,
        message: String,
    ) {
        val safeTitle = escapeHtml(title)
        val safeMessage = escapeHtml(message)
        val html = """
            <!DOCTYPE html>
            <html lang="pt-BR">
            <head>
              <meta charset="UTF-8" />
              <title>CreatingJ — $safeTitle</title>
              <style>
                body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; background: #0f1115; color: #f3f4f6; display: flex; align-items: center; justify-content: center; min-height: 100vh; margin: 0; }
                .card { max-width: 440px; background: #161922; border: 1px solid #262b38; border-radius: 12px; padding: 28px; box-shadow: 0 12px 32px rgba(0,0,0,0.4); }
                h1 { font-size: 18px; margin: 0 0 10px 0; color: #ffffff; }
                p { font-size: 14px; line-height: 1.5; margin: 0 0 14px 0; color: #cbd5e1; }
                .tagline { font-size: 12px; color: #94a3b8; border-top: 1px solid #262b38; padding-top: 12px; margin-top: 16px; }
              </style>
            </head>
            <body>
              <div class="card">
                <h1>$safeTitle</h1>
                <p>$safeMessage</p>
                <div class="tagline">CreatingJ — Não existe limite para sua imaginação.</div>
              </div>
            </body>
            </html>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        exchange.responseHeaders.set("Content-Type", "text/html; charset=UTF-8")
        exchange.responseHeaders.set("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'")
        exchange.responseHeaders.set("Cache-Control", "no-store")
        exchange.sendResponseHeaders(status, html.size.toLong())
        exchange.responseBody.use { it.write(html) }
    }

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")
}
