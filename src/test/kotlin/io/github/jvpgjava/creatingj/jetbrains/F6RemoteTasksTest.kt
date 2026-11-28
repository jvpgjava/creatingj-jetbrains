package io.github.jvpgjava.creatingj.jetbrains

import com.sun.net.httpserver.HttpServer
import io.github.jvpgjava.creatingj.jetbrains.api.CreatingJApiClient
import io.github.jvpgjava.creatingj.jetbrains.api.CreatingJApiException
import io.github.jvpgjava.creatingj.jetbrains.auth.AuthManager
import io.github.jvpgjava.creatingj.jetbrains.auth.InMemoryCredentialStore
import io.github.jvpgjava.creatingj.jetbrains.auth.StoredSession
import io.github.jvpgjava.creatingj.jetbrains.remote.RemoteTasksController
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

class F6RemoteTasksTest {
    @Test
    fun listsTasksLoadsTimelineAndSubmitsApprovalDecision() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val approvalStatus = AtomicReference("PENDING")
        val recordedAction = AtomicReference<String?>(null)

        server.createContext("/api/v1/tasks") { ex ->
            val path = ex.requestURI.path
            when {
                path == "/api/v1/tasks" -> {
                    val body = """
                        {
                          "items": [
                            {
                              "id": "task-1",
                              "projectId": "proj-1",
                              "deviceId": "dev-win",
                              "title": "Executar testes do módulo core",
                              "instruction": "Rodar gradle test e reportar falhas",
                              "status": "AWAITING_APPROVAL",
                              "createdAt": "2026-11-28T13:00:00Z",
                              "updatedAt": "2026-11-28T13:01:00Z"
                            }
                          ]
                        }
                    """.trimIndent().toByteArray()
                    ex.responseHeaders.add("Content-Type", "application/json")
                    ex.sendResponseHeaders(200, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                }

                path == "/api/v1/tasks/task-1" -> {
                    val current = approvalStatus.get()
                    val taskStatus = if (current == "APPROVED") "RUNNING" else "AWAITING_APPROVAL"
                    val body = """
                        {
                          "task": {
                            "id": "task-1",
                            "projectId": "proj-1",
                            "deviceId": "dev-win",
                            "title": "Executar testes do módulo core",
                            "instruction": "Rodar gradle test e reportar falhas",
                            "status": "$taskStatus",
                            "createdAt": "2026-11-28T13:00:00Z",
                            "updatedAt": "2026-11-28T13:01:00Z"
                          },
                          "events": [
                            {
                              "id": "ev-1",
                              "eventKey": "started",
                              "eventType": "TASK_STARTED",
                              "message": "Runner iniciou a tarefa",
                              "createdAt": "2026-11-28T13:00:10Z"
                            }
                          ],
                          "approvals": [
                            {
                              "id": "apr-1",
                              "taskId": "task-1",
                              "toolName": "run_command",
                              "commandText": "./gradlew test",
                              "status": "$current",
                              "expiresAt": "2026-11-28T14:00:00Z",
                              "createdAt": "2026-11-28T13:00:15Z"
                            }
                          ]
                        }
                    """.trimIndent().toByteArray()
                    ex.responseHeaders.add("Content-Type", "application/json")
                    ex.sendResponseHeaders(200, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                }

                path == "/api/v1/tasks/task-1/approvals/apr-1/decision" -> {
                    val reqBody = ex.requestBody.readAllBytes().toString(StandardCharsets.UTF_8)
                    val action = if (reqBody.contains("APPROVE")) "APPROVE" else "REJECT"
                    recordedAction.set(action)
                    approvalStatus.set(if (action == "APPROVE") "APPROVED" else "REJECTED")
                    ex.sendResponseHeaders(204, -1)
                    ex.close()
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

            val tasks = controller.refreshTasks()
            assertEquals(1, tasks.size)
            assertEquals("task-1", tasks.first().id)

            val detail = controller.selectTask("task-1")
            assertNotNull(detail)
            assertEquals(1, detail?.events?.size)
            assertEquals("PENDING", detail?.approvals?.first()?.status)

            val updated = controller.submitApprovalDecision("task-1", "apr-1", "APPROVE")
            assertEquals("APPROVE", recordedAction.get())
            assertEquals("RUNNING", updated?.task?.status)
            assertEquals("APPROVED", updated?.approvals?.first()?.status)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun rejectsInvalidApprovalActionLocally() {
        val controller = buildController("http://127.0.0.1:8080")
        val ex = assertThrows(CreatingJApiException::class.java) {
            controller.submitApprovalDecision("task-1", "apr-1", "BYPASS")
        }
        assertEquals("INVALID_APPROVAL_ACTION", ex.errorCode)
    }

    private fun buildController(baseUrl: String): RemoteTasksController {
        val futureExp = Instant.now().plusSeconds(1200).toString()
        val store = InMemoryCredentialStore(
            StoredSession(
                accessToken = "tok",
                refreshToken = "ref",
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
        return RemoteTasksController(auth) { CreatingJApiClient(baseUrl) }
    }
}
