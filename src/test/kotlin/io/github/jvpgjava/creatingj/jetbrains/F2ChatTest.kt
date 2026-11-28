package io.github.jvpgjava.creatingj.jetbrains

import com.sun.net.httpserver.HttpServer
import io.github.jvpgjava.creatingj.jetbrains.api.CreatingJApiClient
import io.github.jvpgjava.creatingj.jetbrains.auth.AuthManager
import io.github.jvpgjava.creatingj.jetbrains.auth.InMemoryCredentialStore
import io.github.jvpgjava.creatingj.jetbrains.auth.StoredSession
import io.github.jvpgjava.creatingj.jetbrains.chat.ChatController
import io.github.jvpgjava.creatingj.jetbrains.chat.MarkdownBlock
import io.github.jvpgjava.creatingj.jetbrains.chat.SafeMarkdownParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class F2ChatTest {
    @Test
    fun parsesMarkdownBlocksSafelyAndNeutralizesJavascriptLinks() {
        val md = """
            ## Solução
            Veja [clique](javascript:alert(1)) e `codigo`.
            - Item A
            - Item B
            ```kotlin
            fun soma(a: Int, b: Int) = a + b
            ```
        """.trimIndent()

        val blocks = SafeMarkdownParser.parse(md)
        assertEquals(4, blocks.size)
        assertEquals(MarkdownBlock.Heading(2, "Solução"), blocks[0])
        val paragraph = blocks[1] as MarkdownBlock.Paragraph
        assertFalse(paragraph.text.contains("javascript:", ignoreCase = true))
        assertTrue(paragraph.text.contains("clique"))
        assertEquals(MarkdownBlock.BulletList(listOf("Item A", "Item B")), blocks[2])
        val code = blocks[3] as MarkdownBlock.CodeBlock
        assertEquals("kotlin", code.language)
        assertEquals("fun soma(a: Int, b: Int) = a + b", code.code)
    }

    @Test
    fun streamsSseDeltasAndCreatesConversationLazily() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v1/conversations") { ex ->
            when {
                ex.requestMethod == "POST" && ex.requestURI.path == "/api/v1/conversations" -> {
                    val body = """
                        {
                          "id":"conv-1",
                          "title":"Explicar código",
                          "modelId":"default",
                          "createdAt":"2026-11-28T12:00:00Z",
                          "updatedAt":"2026-11-28T12:00:00Z"
                        }
                    """.trimIndent().toByteArray()
                    ex.responseHeaders.add("Content-Type", "application/json")
                    ex.sendResponseHeaders(200, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                }

                ex.requestURI.path == "/api/v1/conversations/conv-1/messages/stream" -> {
                    val sse = (
                        "event: generation.delta\n" +
                            "data: {\"generationId\":\"gen-1\",\"status\":\"DELTA\",\"delta\":\"Olá \"}\n\n" +
                            "event: generation.delta\n" +
                            "data: {\"generationId\":\"gen-1\",\"status\":\"DELTA\",\"delta\":\"CreatingJ!\"}\n\n" +
                            "event: generation.done\n" +
                            "data: {\"generationId\":\"gen-1\",\"status\":\"COMPLETED\",\"totalTokens\":42}\n\n"
                        ).toByteArray(StandardCharsets.UTF_8)
                    ex.responseHeaders.add("Content-Type", "text/event-stream; charset=UTF-8")
                    ex.sendResponseHeaders(200, sse.size.toLong())
                    ex.responseBody.use { it.write(sse) }
                }

                else -> {
                    ex.sendResponseHeaders(404, -1)
                    ex.close()
                }
            }
        }
        server.start()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val controller = buildController(baseUrl)
            controller.sendMessage("Explicar código")

            assertEquals("conv-1", controller.state.activeConversationId)
            assertFalse(controller.state.streaming)
            assertEquals(2, controller.state.messages.size)
            assertEquals("USER", controller.state.messages[0].role)
            assertEquals("ASSISTANT", controller.state.messages[1].role)
            assertEquals("Olá CreatingJ!", controller.state.messages[1].content)
            assertEquals(42, controller.state.messages[1].totalTokens)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun cancelsActiveGenerationAndCallsBackendCancelEndpoint() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val firstChunkSent = CountDownLatch(1)
        val cancelCalled = AtomicBoolean(false)

        server.createContext("/api/v1/conversations") { ex ->
            when {
                ex.requestMethod == "POST" && ex.requestURI.path == "/api/v1/conversations" -> {
                    val body = """
                        {
                          "id":"conv-2",
                          "title":"Teste cancel",
                          "createdAt":"2026-11-28T12:00:00Z",
                          "updatedAt":"2026-11-28T12:00:00Z"
                        }
                    """.trimIndent().toByteArray()
                    ex.responseHeaders.add("Content-Type", "application/json")
                    ex.sendResponseHeaders(200, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                }

                ex.requestURI.path == "/api/v1/conversations/conv-2/generations/gen-99/cancel" -> {
                    cancelCalled.set(true)
                    val body = """
                        {
                          "id":"gen-99",
                          "status":"CANCELLED",
                          "createdAt":"2026-11-28T12:00:00Z"
                        }
                    """.trimIndent().toByteArray()
                    ex.responseHeaders.add("Content-Type", "application/json")
                    ex.sendResponseHeaders(200, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                }

                ex.requestURI.path == "/api/v1/conversations/conv-2/messages/stream" -> {
                    ex.responseHeaders.add("Content-Type", "text/event-stream; charset=UTF-8")
                    ex.sendResponseHeaders(200, 0)
                    ex.responseBody.use { out ->
                        out.write("event: generation.delta\ndata: {\"generationId\":\"gen-99\",\"status\":\"DELTA\",\"delta\":\"Parcial\"}\n\n".toByteArray())
                        out.flush()
                        firstChunkSent.countDown()
                        Thread.sleep(600)
                        runCatching {
                            out.write("event: generation.delta\ndata: {\"generationId\":\"gen-99\",\"status\":\"DELTA\",\"delta\":\" ignorado\"}\n\n".toByteArray())
                            out.flush()
                        }
                    }
                }

                else -> {
                    ex.sendResponseHeaders(404, -1)
                    ex.close()
                }
            }
        }
        server.start()
        try {
            val controller = buildController("http://127.0.0.1:${server.address.port}")
            val worker = Thread { controller.sendMessage("Gerar texto longo") }
            worker.start()

            assertTrue(firstChunkSent.await(5, TimeUnit.SECONDS))
            Thread.sleep(100)
            controller.cancelStream()
            worker.join(5_000)

            assertTrue(cancelCalled.get())
            assertFalse(controller.state.streaming)
            assertTrue(controller.state.messages.last().content.contains("Parcial"))
        } finally {
            server.stop(0)
        }
    }

    private fun buildController(baseUrl: String): ChatController {
        val futureExp = Instant.now().plusSeconds(1200).toString()
        val store = InMemoryCredentialStore(
            StoredSession(
                accessToken = "valid_tok",
                refreshToken = "valid_ref",
                accessTokenExpiresAt = futureExp,
                refreshTokenExpiresAt = futureExp,
                userId = "u1",
                email = "dev@creatingj.local",
                roles = listOf("MEMBER"),
            ),
        )
        val auth = AuthManager(
            apiClientProvider = { CreatingJApiClient(baseUrl) },
            webAppUrlProvider = { "http://localhost:4200" },
            credentialStore = store,
        )
        return ChatController(auth) { CreatingJApiClient(baseUrl) }
    }
}
