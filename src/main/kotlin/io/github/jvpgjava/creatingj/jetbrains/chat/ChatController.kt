package io.github.jvpgjava.creatingj.jetbrains.chat

import io.github.jvpgjava.creatingj.jetbrains.api.CreatingJApiClient
import io.github.jvpgjava.creatingj.jetbrains.auth.AuthManager
import io.github.jvpgjava.creatingj.jetbrains.diagnostics.SecretRedactor
import io.github.jvpgjava.creatingj.jetbrains.protocol.ConversationSummaryResponse
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

data class ChatUiMessage(
    val id: String,
    val role: String,
    val content: String,
    val streaming: Boolean = false,
    val totalTokens: Int? = null,
)

data class ChatUiState(
    val conversations: List<ConversationSummaryResponse> = emptyList(),
    val activeConversationId: String? = null,
    val messages: List<ChatUiMessage> = emptyList(),
    val streaming: Boolean = false,
    val activeGenerationId: String? = null,
    val statusText: String? = null,
    val errorText: String? = null,
)

class ChatController(
    private val authManager: AuthManager,
    private val apiClientProvider: () -> CreatingJApiClient,
) {
    private val listeners = CopyOnWriteArrayList<(ChatUiState) -> Unit>()
    private val lock = Any()

    @Volatile
    private var activeCancelFlag: AtomicBoolean? = null

    @Volatile
    var state: ChatUiState = ChatUiState()
        private set

    fun addListener(listener: (ChatUiState) -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: (ChatUiState) -> Unit) {
        listeners.remove(listener)
    }

    fun loadConversations(): List<ConversationSummaryResponse> {
        return try {
            val page = authManager.withValidToken { token ->
                apiClientProvider().listConversations(token, page = 0, size = 30)
            }
            updateState {
                copy(
                    conversations = page.items,
                    errorText = null,
                )
            }
            page.items
        } catch (ex: Exception) {
            updateState {
                copy(errorText = SecretRedactor.redact(ex.message ?: "Falha ao carregar conversas."))
            }
            emptyList()
        }
    }

    fun selectConversation(conversationId: String) {
        try {
            val history = authManager.withValidToken { token ->
                apiClientProvider().getConversation(token, conversationId)
            }
            val mapped = history.messages
                .sortedBy { it.sequenceNum }
                .map { msg ->
                    ChatUiMessage(
                        id = msg.id,
                        role = msg.role.uppercase(),
                        content = msg.content,
                        streaming = false,
                    )
                }
            updateState {
                copy(
                    activeConversationId = history.conversation.id,
                    messages = mapped,
                    streaming = false,
                    activeGenerationId = null,
                    errorText = null,
                )
            }
        } catch (ex: Exception) {
            updateState {
                copy(errorText = SecretRedactor.redact(ex.message ?: "Falha ao abrir conversa."))
            }
        }
    }

    fun startNewConversation() {
        cancelStream()
        updateState {
            copy(
                activeConversationId = null,
                messages = emptyList(),
                streaming = false,
                activeGenerationId = null,
                statusText = "Nova conversa pronta.",
                errorText = null,
            )
        }
    }

    fun sendMessage(rawPrompt: String, contextPrefix: String? = null) {
        val trimmed = rawPrompt.trim()
        if (trimmed.isEmpty()) return

        val effectiveContent = if (!contextPrefix.isNullOrBlank()) {
            "$contextPrefix\n\n$trimmed"
        } else {
            trimmed
        }

        val cancelFlag = AtomicBoolean(false)
        activeCancelFlag = cancelFlag

        val userMsgId = "local-user-${UUID.randomUUID()}"
        val assistantMsgId = "local-assistant-${UUID.randomUUID()}"

        updateState {
            copy(
                messages = messages + listOf(
                    ChatUiMessage(id = userMsgId, role = "USER", content = trimmed),
                    ChatUiMessage(id = assistantMsgId, role = "ASSISTANT", content = "", streaming = true),
                ),
                streaming = true,
                activeGenerationId = null,
                statusText = "Conectando ao CreatingJ...",
                errorText = null,
            )
        }

        try {
            val convId = state.activeConversationId ?: run {
                val title = trimmed.lineSequence().firstOrNull()?.take(60)?.ifBlank { "Nova conversa" } ?: "Nova conversa"
                val created = authManager.withValidToken { token ->
                    apiClientProvider().createConversation(token, title = title)
                }
                updateState {
                    copy(
                        activeConversationId = created.id,
                        conversations = listOf(created) + conversations.filterNot { it.id == created.id },
                    )
                }
                created.id
            }

            val buffer = StringBuilder()
            var finalTokens: Int? = null

            authManager.withValidToken { token ->
                apiClientProvider().streamMessage(
                    accessToken = token,
                    conversationId = convId,
                    content = effectiveContent,
                    cancelled = cancelFlag,
                ) { event ->
                    val statusUpper = event.status.uppercase()
                    if (event.generationId.isNotBlank()) {
                        updateState { copy(activeGenerationId = event.generationId) }
                    }
                    if (!event.delta.isNullOrEmpty()) {
                        buffer.append(event.delta)
                        val snapshot = buffer.toString()
                        updateAssistantMessage(assistantMsgId, snapshot, streaming = true, totalTokens = null)
                    }
                    if (event.totalTokens != null) {
                        finalTokens = event.totalTokens
                    }
                    if (statusUpper == "ERROR" || !event.errorCode.isNullOrBlank()) {
                        updateState {
                            copy(errorText = "Erro na geração (${event.errorCode ?: "ERROR"}). ")
                        }
                    }
                }
            }

            val finalContent = if (buffer.isEmpty() && cancelFlag.get()) {
                "[Geração interrompida pelo usuário]"
            } else {
                buffer.toString()
            }

            updateAssistantMessage(
                messageId = assistantMsgId,
                content = finalContent,
                streaming = false,
                totalTokens = finalTokens,
            )
            updateState {
                copy(
                    streaming = false,
                    activeGenerationId = null,
                    statusText = if (cancelFlag.get()) "Geração cancelada." else "Concluído.",
                )
            }
        } catch (ex: Exception) {
            val redacted = SecretRedactor.redact(ex.message ?: "Erro ao enviar mensagem.")
            updateAssistantMessage(
                messageId = assistantMsgId,
                content = state.messages.firstOrNull { it.id == assistantMsgId }?.content.orEmpty(),
                streaming = false,
                totalTokens = null,
            )
            updateState {
                copy(
                    streaming = false,
                    activeGenerationId = null,
                    statusText = null,
                    errorText = redacted,
                )
            }
        } finally {
            if (activeCancelFlag === cancelFlag) {
                activeCancelFlag = null
            }
        }
    }

    fun cancelStream() {
        activeCancelFlag?.set(true)
        val convId = state.activeConversationId
        val genId = state.activeGenerationId
        if (convId != null && genId != null) {
            runCatching {
                authManager.withValidToken { token ->
                    apiClientProvider().cancelGeneration(token, convId, genId)
                }
            }
        }
        updateState {
            copy(
                streaming = false,
                statusText = "Cancelando geração...",
            )
        }
    }

    private fun updateAssistantMessage(
        messageId: String,
        content: String,
        streaming: Boolean,
        totalTokens: Int?,
    ) {
        updateState {
            copy(
                messages = messages.map { msg ->
                    if (msg.id == messageId) {
                        msg.copy(content = content, streaming = streaming, totalTokens = totalTokens)
                    } else {
                        msg
                    }
                },
            )
        }
    }

    private fun updateState(transform: ChatUiState.() -> ChatUiState) {
        val next = synchronized(lock) {
            val updated = state.transform()
            state = updated
            updated
        }
        listeners.forEach { listener ->
            runCatching { listener(next) }
        }
    }
}
