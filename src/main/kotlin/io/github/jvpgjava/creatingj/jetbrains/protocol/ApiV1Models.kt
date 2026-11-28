package io.github.jvpgjava.creatingj.jetbrains.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class ProblemDetail(
    val type: String? = null,
    val title: String? = null,
    val status: Int? = null,
    val detail: String? = null,
    val errorCode: String? = null,
    val traceId: String? = null,
    val properties: JsonObject? = null,
)

@Serializable
data class SystemStatusResponse(
    val service: String,
    val apiVersion: String,
    val status: String,
    val timestamp: String,
)

@Serializable
data class CurrentUserResponse(
    val id: String,
    val email: String,
    val displayName: String,
    val status: String,
    val roles: List<String>,
    val sessionId: String? = null,
    val sessionExpiresAt: String? = null,
)

@Serializable
data class PkceTokenRequest(
    val code: String,
    val clientId: String,
    val redirectUri: String,
    val codeVerifier: String,
)

@Serializable
data class RefreshTokenRequest(
    val refreshToken: String,
)

@Serializable
data class TokenPairResponse(
    val accessToken: String,
    val tokenType: String,
    val accessTokenExpiresAt: String,
    val refreshToken: String,
    val refreshTokenExpiresAt: String,
    val userId: String,
    val email: String,
    val roles: List<String>,
)

@Serializable
data class CreateConversationRequest(
    val title: String,
    val modelId: String? = null,
)

@Serializable
data class ConversationSummaryResponse(
    val id: String,
    val title: String,
    val modelId: String? = null,
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
data class ConversationsPageResponse(
    val items: List<ConversationSummaryResponse>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
)

@Serializable
data class SendMessageRequest(
    val content: String,
)

@Serializable
data class MessageResponse(
    val id: String,
    val role: String,
    val content: String,
    val sequenceNum: Int,
    val createdAt: String,
)

@Serializable
data class GenerationSummaryResponse(
    val id: String,
    val modelId: String? = null,
    val status: String,
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val totalTokens: Int? = null,
    val errorCode: String? = null,
    val createdAt: String,
    val completedAt: String? = null,
)

@Serializable
data class ConversationHistoryResponse(
    val conversation: ConversationSummaryResponse,
    val messages: List<MessageResponse>,
    val generations: List<GenerationSummaryResponse> = emptyList(),
)

@Serializable
data class SseGenerationEventPayload(
    val generationId: String,
    val status: String,
    val delta: String? = null,
    val assistantMessageId: String? = null,
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val totalTokens: Int? = null,
    val errorCode: String? = null,
)

@Serializable
data class ProjectResponse(
    val id: String,
    val name: String,
    val slug: String,
    val description: String? = null,
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
data class ProjectsPageResponse(
    val items: List<ProjectResponse>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
)

@Serializable
data class WorkspaceFileSnapshotRequest(
    val relativePath: String,
    val content: String,
)

@Serializable
data class CreateAgentRunRequest(
    val goal: String,
    val modelId: String? = null,
    val workspaceFiles: List<WorkspaceFileSnapshotRequest> = emptyList(),
    val includeProjectRag: Boolean = true,
    val ragTopK: Int? = 6,
)

@Serializable
data class AgentRunSummaryResponse(
    val id: String,
    val projectId: String,
    val goal: String,
    val modelId: String? = null,
    val planSummary: String? = null,
    val status: String,
    val workspaceFileCount: Int,
    val ragMatchCount: Int,
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
data class AgentToolProposalResponse(
    val id: String,
    val stepIndex: Int,
    val toolName: String,
    val targetPath: String? = null,
    val commandText: String? = null,
    val rationale: String? = null,
    val policyDecision: String,
    val policyReason: String? = null,
    val approvalStatus: String,
    val decidedAt: String? = null,
    val createdAt: String,
)

@Serializable
data class AgentRunDetailResponse(
    val run: AgentRunSummaryResponse,
    val proposals: List<AgentToolProposalResponse> = emptyList(),
)

@Serializable
data class DecisionRequest(
    val action: String,
)

@Serializable
data class RemoteTaskSummaryResponse(
    val id: String,
    val projectId: String,
    val deviceId: String,
    val title: String,
    val instruction: String,
    val status: String,
    val leaseExpiresAt: String? = null,
    val resultSummary: String? = null,
    val errorCode: String? = null,
    val createdAt: String,
    val updatedAt: String,
    val completedAt: String? = null,
)

@Serializable
data class RemoteTasksResponse(
    val items: List<RemoteTaskSummaryResponse>,
)

@Serializable
data class TaskEventResponse(
    val id: String,
    val eventKey: String,
    val eventType: String,
    val message: String,
    val createdAt: String,
)

@Serializable
data class ToolApprovalResponse(
    val id: String,
    val taskId: String,
    val toolName: String,
    val targetPath: String? = null,
    val commandText: String? = null,
    val diffPreview: String? = null,
    val status: String,
    val expiresAt: String,
    val decidedAt: String? = null,
    val createdAt: String,
)

@Serializable
data class RemoteTaskDetailResponse(
    val task: RemoteTaskSummaryResponse,
    val events: List<TaskEventResponse> = emptyList(),
    val approvals: List<ToolApprovalResponse> = emptyList(),
)
