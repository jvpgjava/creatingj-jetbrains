package io.github.jvpgjava.creatingj.jetbrains.api

import io.github.jvpgjava.creatingj.jetbrains.protocol.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import java.io.InputStream
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean

class CreatingJApiException(
    val status: Int,
    val errorCode: String,
    override val message: String,
    val traceId: String? = null,
) : RuntimeException(message)

class CreatingJApiClient(
    rawBaseUrl: String,
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(15))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build(),
) {
    val baseUrl: String = validateBaseUrl(rawBaseUrl)

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun systemStatus(): SystemStatusResponse =
        sendJson("GET", "/api/v1/system/status")

    fun exchangePkceToken(request: PkceTokenRequest): TokenPairResponse =
        sendJson("POST", "/api/v1/auth/pkce/token", body = json.encodeToString(request))

    fun refreshToken(refreshToken: String): TokenPairResponse =
        sendJson(
            "POST",
            "/api/v1/auth/token/refresh",
            body = json.encodeToString(RefreshTokenRequest(refreshToken)),
        )

    fun logout(accessToken: String) {
        sendVoid("POST", "/api/v1/auth/logout", accessToken = accessToken)
    }

    fun me(accessToken: String): CurrentUserResponse =
        sendJson("GET", "/api/v1/auth/me", accessToken = accessToken)

    fun listConversations(accessToken: String, page: Int = 0, size: Int = 30): ConversationsPageResponse =
        sendJson("GET", "/api/v1/conversations?page=$page&size=$size", accessToken = accessToken)

    fun createConversation(
        accessToken: String,
        title: String,
        modelId: String? = null,
    ): ConversationSummaryResponse = sendJson(
        "POST",
        "/api/v1/conversations",
        accessToken = accessToken,
        body = json.encodeToString(CreateConversationRequest(title, modelId)),
    )

    fun getConversation(accessToken: String, conversationId: String): ConversationHistoryResponse =
        sendJson("GET", "/api/v1/conversations/${encode(conversationId)}", accessToken = accessToken)

    fun cancelGeneration(
        accessToken: String,
        conversationId: String,
        generationId: String,
    ): GenerationSummaryResponse = sendJson(
        "POST",
        "/api/v1/conversations/${encode(conversationId)}/generations/${encode(generationId)}/cancel",
        accessToken = accessToken,
    )

    fun streamMessage(
        accessToken: String,
        conversationId: String,
        content: String,
        cancelled: AtomicBoolean,
        onEvent: (SseGenerationEventPayload) -> Unit,
    ) {
        val req = HttpRequest.newBuilder()
            .uri(URI.create("$baseUrl/api/v1/conversations/${encode(conversationId)}/messages/stream"))
            .timeout(Duration.ofMinutes(5))
            .header("Authorization", "Bearer $accessToken")
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .POST(HttpRequest.BodyPublishers.ofString(json.encodeToString(SendMessageRequest(content))))
            .build()

        val response: HttpResponse<InputStream> = try {
            httpClient.send(req, HttpResponse.BodyHandlers.ofInputStream())
        } catch (ex: Exception) {
            throw CreatingJApiException(0, "NETWORK_UNREACHABLE", "Não foi possível conectar ao servidor CreatingJ.")
        }

        if (response.statusCode() !in 200..299) {
            val bodyText = response.body().readAllBytes().toString(StandardCharsets.UTF_8)
            throw parseError(response.statusCode(), bodyText)
        }

        SseParser.consumeStream(response.body(), cancelled) { frame ->
            if (frame.data.isNotBlank()) {
                runCatching { json.decodeFromString<SseGenerationEventPayload>(frame.data) }
                    .onSuccess(onEvent)
            }
        }
    }

    fun listProjects(accessToken: String): ProjectsPageResponse =
        sendJson("GET", "/api/v1/projects?page=0&size=50", accessToken = accessToken)

    fun createAgentRun(
        accessToken: String,
        projectId: String,
        request: CreateAgentRunRequest,
    ): AgentRunDetailResponse = sendJson(
        "POST",
        "/api/v1/projects/${encode(projectId)}/agent/runs",
        accessToken = accessToken,
        body = json.encodeToString(request),
        timeoutSeconds = 120,
    )

    fun decideAgentProposal(
        accessToken: String,
        projectId: String,
        runId: String,
        proposalId: String,
        action: String,
    ) {
        sendVoid(
            "POST",
            "/api/v1/projects/${encode(projectId)}/agent/runs/${encode(runId)}/proposals/${encode(proposalId)}/decision",
            accessToken = accessToken,
            body = json.encodeToString(DecisionRequest(action)),
        )
    }

    fun listTasks(accessToken: String, limit: Int = 25): RemoteTasksResponse =
        sendJson("GET", "/api/v1/tasks?limit=$limit", accessToken = accessToken)

    fun getTaskDetail(accessToken: String, taskId: String): RemoteTaskDetailResponse =
        sendJson("GET", "/api/v1/tasks/${encode(taskId)}", accessToken = accessToken)

    fun decideTaskApproval(
        accessToken: String,
        taskId: String,
        approvalId: String,
        action: String,
    ) {
        sendVoid(
            "POST",
            "/api/v1/tasks/${encode(taskId)}/approvals/${encode(approvalId)}/decision",
            accessToken = accessToken,
            body = json.encodeToString(DecisionRequest(action)),
        )
    }

    private inline fun <reified T> sendJson(
        method: String,
        path: String,
        accessToken: String? = null,
        body: String? = null,
        timeoutSeconds: Long = 45,
    ): T {
        val raw = sendRaw(method, path, accessToken, body, timeoutSeconds)
        return json.decodeFromString(raw)
    }

    private fun sendVoid(
        method: String,
        path: String,
        accessToken: String? = null,
        body: String? = null,
    ) {
        sendRaw(method, path, accessToken, body, 45)
    }

    private fun sendRaw(
        method: String,
        path: String,
        accessToken: String?,
        body: String?,
        timeoutSeconds: Long,
    ): String {
        val builder = HttpRequest.newBuilder()
            .uri(URI.create("$baseUrl$path"))
            .timeout(Duration.ofSeconds(timeoutSeconds))
            .header("Accept", "application/json")

        if (accessToken != null) {
            builder.header("Authorization", "Bearer $accessToken")
        }

        val publisher = if (body != null) {
            builder.header("Content-Type", "application/json")
            HttpRequest.BodyPublishers.ofString(body)
        } else {
            HttpRequest.BodyPublishers.noBody()
        }

        val request = builder.method(method, publisher).build()
        val response = try {
            httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        } catch (ex: Exception) {
            throw CreatingJApiException(0, "NETWORK_UNREACHABLE", "Não foi possível conectar ao servidor CreatingJ.")
        }

        if (response.statusCode() !in 200..299) {
            throw parseError(response.statusCode(), response.body())
        }
        return response.body()
    }

    private fun parseError(status: Int, body: String): CreatingJApiException {
        val problem = runCatching { json.decodeFromString<ProblemDetail>(body) }.getOrNull()
        val propCode = problem?.properties?.get("errorCode")?.jsonPrimitive?.content
        val propTrace = problem?.properties?.get("traceId")?.jsonPrimitive?.content
        val code = problem?.errorCode ?: propCode ?: "HTTP_$status"
        val trace = problem?.traceId ?: propTrace
        val detail = problem?.detail ?: problem?.title ?: when (status) {
            401 -> "Sessão expirada ou não autenticado."
            403 -> "Acesso negado."
            429 -> "Limite de requisições atingido."
            else -> "Erro HTTP $status"
        }
        return CreatingJApiException(status, code, detail, trace)
    }

    companion object {
        fun validateBaseUrl(rawUrl: String): String {
            val parsed = try {
                URI.create(rawUrl.trim())
            } catch (ex: Exception) {
                throw CreatingJApiException(0, "INVALID_URL", "URL base da API CreatingJ inválida.")
            }

            val scheme = parsed.scheme?.lowercase() ?: ""
            val host = parsed.host?.lowercase() ?: ""
            val isLoopback = host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "[::1]"
            if (scheme == "https" || (scheme == "http" && isLoopback)) {
                return rawUrl.trim().trimEnd('/')
            }
            throw CreatingJApiException(
                0,
                "INSECURE_TRANSPORT",
                "HTTP sem TLS é permitido apenas em loopback local; use HTTPS para servidores remotos.",
            )
        }

        private fun encode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8)
    }
}
