package io.github.jvpgjava.creatingj.jetbrains.remote

import io.github.jvpgjava.creatingj.jetbrains.api.CreatingJApiClient
import io.github.jvpgjava.creatingj.jetbrains.api.CreatingJApiException
import io.github.jvpgjava.creatingj.jetbrains.auth.AuthManager
import io.github.jvpgjava.creatingj.jetbrains.diagnostics.SecretRedactor
import io.github.jvpgjava.creatingj.jetbrains.protocol.RemoteTaskDetailResponse
import io.github.jvpgjava.creatingj.jetbrains.protocol.RemoteTaskSummaryResponse
import java.util.concurrent.CopyOnWriteArrayList

data class RemoteTasksUiState(
    val tasks: List<RemoteTaskSummaryResponse> = emptyList(),
    val selectedTaskDetail: RemoteTaskDetailResponse? = null,
    val loading: Boolean = false,
    val statusText: String? = null,
    val errorText: String? = null,
)

class RemoteTasksController(
    private val authManager: AuthManager,
    private val apiClientProvider: () -> CreatingJApiClient,
) {
    private val listeners = CopyOnWriteArrayList<(RemoteTasksUiState) -> Unit>()
    private val lock = Any()

    @Volatile
    var state: RemoteTasksUiState = RemoteTasksUiState()
        private set

    fun addListener(listener: (RemoteTasksUiState) -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: (RemoteTasksUiState) -> Unit) {
        listeners.remove(listener)
    }

    fun refreshTasks(limit: Int = 25): List<RemoteTaskSummaryResponse> {
        updateState { copy(loading = true, errorText = null, statusText = "Sincronizando tarefas remotas...") }
        return try {
            val res = authManager.withValidToken { token ->
                apiClientProvider().listTasks(token, limit = limit)
            }
            val selectedId = state.selectedTaskDetail?.task?.id
            val refreshedDetail = if (selectedId != null && res.items.any { it.id == selectedId }) {
                runCatching {
                    authManager.withValidToken { token ->
                        apiClientProvider().getTaskDetail(token, selectedId)
                    }
                }.getOrNull()
            } else {
                null
            }
            updateState {
                copy(
                    tasks = res.items,
                    selectedTaskDetail = refreshedDetail ?: selectedTaskDetail?.takeIf { sel ->
                        res.items.any { it.id == sel.task.id }
                    },
                    loading = false,
                    statusText = "${res.items.size} tarefa(s) sincronizada(s).",
                    errorText = null,
                )
            }
            res.items
        } catch (ex: Exception) {
            updateState {
                copy(
                    loading = false,
                    statusText = null,
                    errorText = SecretRedactor.redact(ex.message ?: "Falha ao listar tarefas remotas."),
                )
            }
            emptyList()
        }
    }

    fun selectTask(taskId: String): RemoteTaskDetailResponse? {
        updateState { copy(loading = true, errorText = null, statusText = "Carregando detalhes da tarefa...") }
        return try {
            val detail = authManager.withValidToken { token ->
                apiClientProvider().getTaskDetail(token, taskId)
            }
            updateState {
                copy(
                    selectedTaskDetail = detail,
                    loading = false,
                    statusText = "Tarefa ${detail.task.status}.",
                    errorText = null,
                )
            }
            detail
        } catch (ex: Exception) {
            updateState {
                copy(
                    loading = false,
                    statusText = null,
                    errorText = SecretRedactor.redact(ex.message ?: "Falha ao carregar tarefa."),
                )
            }
            null
        }
    }

    fun submitApprovalDecision(taskId: String, approvalId: String, rawAction: String): RemoteTaskDetailResponse? {
        val action = rawAction.trim().uppercase()
        if (action != "APPROVE" && action != "REJECT") {
            throw CreatingJApiException(400, "INVALID_APPROVAL_ACTION", "Ação de aprovação inválida: $rawAction")
        }

        updateState { copy(loading = true, errorText = null, statusText = "Enviando decisão ($action)...") }
        return try {
            authManager.withValidToken { token ->
                apiClientProvider().decideTaskApproval(token, taskId, approvalId, action)
            }
            val updated = authManager.withValidToken { token ->
                apiClientProvider().getTaskDetail(token, taskId)
            }
            updateState {
                copy(
                    selectedTaskDetail = updated,
                    loading = false,
                    statusText = if (action == "APPROVE") "Aprovação confirmada." else "Aprovação recusada.",
                    errorText = null,
                )
            }
            updated
        } catch (ex: Exception) {
            updateState {
                copy(
                    loading = false,
                    statusText = null,
                    errorText = SecretRedactor.redact(ex.message ?: "Falha ao registrar decisão."),
                )
            }
            null
        }
    }

    private fun updateState(transform: RemoteTasksUiState.() -> RemoteTasksUiState) {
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
