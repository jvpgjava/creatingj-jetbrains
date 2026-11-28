package io.github.jvpgjava.creatingj.jetbrains.agent

import io.github.jvpgjava.creatingj.jetbrains.api.CreatingJApiClient
import io.github.jvpgjava.creatingj.jetbrains.auth.AuthManager
import io.github.jvpgjava.creatingj.jetbrains.context.ContextGuard
import io.github.jvpgjava.creatingj.jetbrains.protocol.AgentRunDetailResponse
import io.github.jvpgjava.creatingj.jetbrains.protocol.AgentToolProposalResponse
import io.github.jvpgjava.creatingj.jetbrains.protocol.CreateAgentRunRequest
import io.github.jvpgjava.creatingj.jetbrains.protocol.WorkspaceFileSnapshotRequest
import io.github.jvpgjava.creatingj.jetbrains.tools.CommandDecision
import io.github.jvpgjava.creatingj.jetbrains.tools.CommandPolicy
import io.github.jvpgjava.creatingj.jetbrains.tools.PatchDecision
import io.github.jvpgjava.creatingj.jetbrains.tools.PatchPolicy
import io.github.jvpgjava.creatingj.jetbrains.tools.PatchProposal
import java.nio.file.Path

enum class ProposalOutcomeStatus {
    APPROVED,
    REJECTED_BY_USER,
    AUTO_BLOCKED_BY_LOCAL_POLICY,
    SKIPPED_ALREADY_DECIDED,
}

data class ProposalOutcome(
    val proposalId: String,
    val toolName: String,
    val status: ProposalOutcomeStatus,
    val detail: String,
)

data class AgentRunExecutionSummary(
    val runDetail: AgentRunDetailResponse,
    val outcomes: List<ProposalOutcome>,
)

fun interface ProposalApprovalHandler {
    fun requestApproval(proposal: AgentToolProposalResponse, localPolicyNote: String): Boolean
}

class AgentCoordinator(
    private val authManager: AuthManager,
    private val apiClientProvider: () -> CreatingJApiClient,
) {
    fun sanitizeWorkspaceSnapshots(
        workspaceRoot: Path,
        candidates: List<Pair<Path, String>>,
        maxBytesPerFile: Int = 32_768,
        maxFiles: Int = 12,
    ): List<WorkspaceFileSnapshotRequest> {
        val safe = mutableListOf<WorkspaceFileSnapshotRequest>()
        for ((path, content) in candidates) {
            if (safe.size >= maxFiles) break
            val rel = runCatching { ContextGuard.normalizeRelativePath(workspaceRoot, path) }.getOrNull()
                ?: continue
            val snippet = ContextGuard.sanitizeAndTruncate(content, maxBytesPerFile)
            safe.add(WorkspaceFileSnapshotRequest(relativePath = rel, content = snippet.content))
        }
        return safe
    }

    fun executeRun(
        projectId: String,
        goal: String,
        workspaceRoot: Path,
        workspaceFiles: List<WorkspaceFileSnapshotRequest>,
        approvalHandler: ProposalApprovalHandler,
    ): AgentRunExecutionSummary {
        val detail = authManager.withValidToken { token ->
            apiClientProvider().createAgentRun(
                accessToken = token,
                projectId = projectId,
                request = CreateAgentRunRequest(
                    goal = goal.trim(),
                    workspaceFiles = workspaceFiles,
                    includeProjectRag = true,
                    ragTopK = 6,
                ),
            )
        }

        val outcomes = mutableListOf<ProposalOutcome>()
        for (proposal in detail.proposals.sortedBy { it.stepIndex }) {
            if (!proposal.approvalStatus.equals("PENDING", ignoreCase = true)) {
                outcomes.add(
                    ProposalOutcome(
                        proposalId = proposal.id,
                        toolName = proposal.toolName,
                        status = ProposalOutcomeStatus.SKIPPED_ALREADY_DECIDED,
                        detail = "Status atual: ${proposal.approvalStatus}",
                    ),
                )
                continue
            }

            val localBlockReason = evaluateLocalBlock(workspaceRoot, proposal)
            if (localBlockReason != null) {
                submitDecision(projectId, detail.run.id, proposal.id, "REJECT")
                outcomes.add(
                    ProposalOutcome(
                        proposalId = proposal.id,
                        toolName = proposal.toolName,
                        status = ProposalOutcomeStatus.AUTO_BLOCKED_BY_LOCAL_POLICY,
                        detail = localBlockReason,
                    ),
                )
                continue
            }

            val localNote = buildLocalPolicyNote(workspaceRoot, proposal)
            val approved = approvalHandler.requestApproval(proposal, localNote)
            val action = if (approved) "APPROVE" else "REJECT"
            submitDecision(projectId, detail.run.id, proposal.id, action)
            outcomes.add(
                ProposalOutcome(
                    proposalId = proposal.id,
                    toolName = proposal.toolName,
                    status = if (approved) ProposalOutcomeStatus.APPROVED else ProposalOutcomeStatus.REJECTED_BY_USER,
                    detail = if (approved) "Aprovada pelo usuário." else "Recusada pelo usuário.",
                ),
            )
        }

        return AgentRunExecutionSummary(runDetail = detail, outcomes = outcomes)
    }

    private fun evaluateLocalBlock(workspaceRoot: Path, proposal: AgentToolProposalResponse): String? {
        if (!proposal.commandText.isNullOrBlank()) {
            val cmdEval = CommandPolicy.evaluate(workspaceRoot, proposal.commandText)
            if (cmdEval.decision == CommandDecision.BLOCK) {
                return cmdEval.reason
            }
        }
        if (!proposal.targetPath.isNullOrBlank()) {
            val patchEval = PatchPolicy.evaluate(workspaceRoot, PatchProposal(proposal.targetPath, ""))
            if (patchEval.decision == PatchDecision.BLOCK) {
                return patchEval.reason
            }
        }
        return null
    }

    private fun buildLocalPolicyNote(workspaceRoot: Path, proposal: AgentToolProposalResponse): String {
        val notes = mutableListOf<String>()
        if (!proposal.commandText.isNullOrBlank()) {
            val cmdEval = CommandPolicy.evaluate(workspaceRoot, proposal.commandText)
            notes.add("${cmdEval.reason} (hash: ${cmdEval.approvalHash.take(12)})")
        }
        if (!proposal.targetPath.isNullOrBlank()) {
            val patchEval = PatchPolicy.evaluate(workspaceRoot, PatchProposal(proposal.targetPath, ""))
            notes.add(patchEval.reason)
        }
        return notes.joinToString(" | ").ifBlank { "Revisão obrigatória antes da execução." }
    }

    private fun submitDecision(projectId: String, runId: String, proposalId: String, action: String) {
        authManager.withValidToken { token ->
            apiClientProvider().decideAgentProposal(
                accessToken = token,
                projectId = projectId,
                runId = runId,
                proposalId = proposalId,
                action = action,
            )
        }
    }
}
