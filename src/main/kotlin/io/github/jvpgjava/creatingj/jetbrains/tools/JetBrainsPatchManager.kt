package io.github.jvpgjava.creatingj.jetbrains.tools

import com.intellij.diff.DiffContentFactory
import com.intellij.diff.DiffManager
import com.intellij.diff.requests.SimpleDiffRequest
import com.intellij.ide.impl.isTrusted
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

enum class PatchApplyStatus {
    APPLIED,
    REJECTED_BY_USER,
    BLOCKED_BY_POLICY,
}

data class PatchApplyResult(
    val status: PatchApplyStatus,
    val message: String,
    val appliedSha256: String? = null,
)

object JetBrainsPatchManager {
    fun previewAndApply(project: Project, proposal: PatchProposal): PatchApplyResult {
        if (!project.isTrusted()) {
            throw PatchException(
                "UNTRUSTED_PROJECT",
                "Não é permitido aplicar patches em projetos não confiáveis (Trusted Project).",
            )
        }

        val basePath = project.basePath
            ?: throw PatchException("NO_WORKSPACE", "Projeto sem diretório raiz definido.")
        val workspaceRoot = Path.of(basePath)

        val policy = PatchPolicy.evaluate(workspaceRoot, proposal)
        if (policy.decision == PatchDecision.BLOCK) {
            return PatchApplyResult(PatchApplyStatus.BLOCKED_BY_POLICY, policy.reason)
        }

        val targetPath = workspaceRoot.resolve(proposal.relativePath).normalize()
        val beforeText = readCurrentText(targetPath)
        val baselineSha = proposal.expectedOriginalSha256 ?: PatchPolicy.sha256Hex(beforeText)
        PatchPolicy.verifyNoConflict(beforeText, proposal.expectedOriginalSha256)

        val approved = showNativeDiffAndConfirm(project, proposal, policy, beforeText)
        if (!approved) {
            return PatchApplyResult(PatchApplyStatus.REJECTED_BY_USER, "Patch rejeitado pelo usuário.")
        }

        val freshBefore = readCurrentText(targetPath)
        PatchPolicy.verifyNoConflict(freshBefore, baselineSha)

        applyWithUndo(project, targetPath, proposal.proposedContent)
        val newSha = PatchPolicy.sha256Hex(proposal.proposedContent)
        return PatchApplyResult(
            status = PatchApplyStatus.APPLIED,
            message = "Alteração aplicada em ${proposal.relativePath} (desfazer disponível via Ctrl+Z).",
            appliedSha256 = newSha,
        )
    }

    private fun readCurrentText(targetPath: Path): String {
        val vFile = LocalFileSystem.getInstance().findFileByNioFile(targetPath)
        if (vFile != null) {
            val cachedDoc = FileDocumentManager.getInstance().getCachedDocument(vFile)
            if (cachedDoc != null) {
                return cachedDoc.text
            }
        }
        return if (Files.exists(targetPath)) {
            Files.readString(targetPath, StandardCharsets.UTF_8)
        } else {
            ""
        }
    }

    private fun showNativeDiffAndConfirm(
        project: Project,
        proposal: PatchProposal,
        policy: PatchPolicyResult,
        beforeText: String,
    ): Boolean {
        var result = false
        ApplicationManager.getApplication().invokeAndWait {
            val fileType = FileTypeManager.getInstance().getFileTypeByFileName(proposal.relativePath)
            val factory = DiffContentFactory.getInstance()
            val left = factory.create(project, beforeText, fileType)
            val right = factory.create(project, proposal.proposedContent, fileType)
            val request = SimpleDiffRequest(
                "CreatingJ — Revisar alteração em ${proposal.relativePath}",
                left,
                right,
                "Atual (${proposal.relativePath})",
                "Proposta CreatingJ",
            )
            DiffManager.getInstance().showDiff(project, request)

            val warningPrefix = if (policy.decision == PatchDecision.REQUIRE_EXPLICIT_APPROVAL) {
                "ATENÇÃO: ${policy.reason}\n\n"
            } else {
                ""
            }
            val rationaleLine = if (!proposal.rationale.isNullOrBlank()) {
                "Motivo: ${proposal.rationale}\n\n"
            } else {
                ""
            }
            val answer = Messages.showYesNoDialog(
                project,
                "${warningPrefix}${rationaleLine}Deseja aplicar esta alteração em ${proposal.relativePath}?\nVocê poderá desfazer com Ctrl+Z.",
                "CreatingJ — Confirmar Patch",
                "Aplicar alteração",
                "Cancelar",
                if (policy.decision == PatchDecision.REQUIRE_EXPLICIT_APPROVAL) {
                    Messages.getWarningIcon()
                } else {
                    Messages.getQuestionIcon()
                },
            )
            result = answer == Messages.YES
        }
        return result
    }

    private fun applyWithUndo(project: Project, targetPath: Path, newContent: String) {
        ApplicationManager.getApplication().invokeAndWait {
            WriteCommandAction.runWriteCommandAction(
                project,
                "CreatingJ: Aplicar Patch",
                null,
                Runnable {
                    val parent = targetPath.parent
                    if (parent != null && !Files.exists(parent)) {
                        Files.createDirectories(parent)
                    }
                    val vParent = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(parent)
                        ?: throw PatchException("FS_ERROR", "Diretório destino inacessível.")
                    val fileName = targetPath.fileName.toString()
                    val vFile = vParent.findChild(fileName)
                        ?: vParent.createChildData(JetBrainsPatchManager, fileName)

                    val doc = FileDocumentManager.getInstance().getDocument(vFile)
                    if (doc != null) {
                        val normalized = newContent.replace("\r\n", "\n")
                        doc.setText(normalized)
                        FileDocumentManager.getInstance().saveDocument(doc)
                    } else {
                        VfsUtil.saveText(vFile, newContent)
                    }
                },
            )
        }
    }
}
