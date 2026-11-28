package io.github.jvpgjava.creatingj.jetbrains.context

import com.intellij.codeInsight.daemon.impl.DaemonCodeAnalyzerEx
import com.intellij.ide.impl.isTrusted
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import io.github.jvpgjava.creatingj.jetbrains.settings.CreatingJSettingsState
import java.nio.file.Path

data class CollectedEditorContext(
    val relativePath: String,
    val language: String,
    val startLine: Int,
    val endLine: Int,
    val formattedPromptPrefix: String,
    val diagnosticsCount: Int,
    val truncated: Boolean,
    val redacted: Boolean,
)

object EditorContextCollector {
    fun collect(
        project: Project,
        editor: Editor,
        includeDiagnostics: Boolean = true,
        preferSelection: Boolean = true,
    ): CollectedEditorContext {
        if (!project.isTrusted()) {
            throw ContextGuardException(
                "UNTRUSTED_PROJECT",
                "Projeto não confiável (Trusted Project). Confie no projeto antes de enviar contexto à IA.",
            )
        }

        val basePath = project.basePath
            ?: throw ContextGuardException("NO_WORKSPACE", "Projeto sem diretório raiz definido.")
        val document = editor.document
        val virtualFile = FileDocumentManager.getInstance().getFile(document)
            ?: throw ContextGuardException("NO_FILE", "Nenhum arquivo ativo associado ao editor.")

        val relativePath = ContextGuard.normalizeRelativePath(
            workspaceRoot = Path.of(basePath),
            candidate = Path.of(virtualFile.path),
        )

        val selectionModel = editor.selectionModel
        val hasSelection = preferSelection && selectionModel.hasSelection() && !selectionModel.selectedText.isNullOrBlank()

        val rawText: String
        val startLine: Int
        val endLine: Int
        if (hasSelection) {
            rawText = selectionModel.selectedText.orEmpty()
            startLine = document.getLineNumber(selectionModel.selectionStart) + 1
            endLine = document.getLineNumber(selectionModel.selectionEnd) + 1
        } else {
            rawText = document.text
            startLine = 1
            endLine = document.lineCount.coerceAtLeast(1)
        }

        val maxBytes = CreatingJSettingsState.getInstance().state.maxContextBytes
        val snippet = ContextGuard.sanitizeAndTruncate(rawText, maxBytes)

        val diagnostics = if (includeDiagnostics) {
            collectDiagnostics(project, editor)
        } else {
            emptyList()
        }

        val lang = virtualFile.extension?.lowercase().orEmpty()
        val formatted = ContextGuard.formatContextBlock(
            relativePath = relativePath,
            language = lang,
            startLine = startLine,
            endLine = endLine,
            snippet = snippet,
            diagnostics = diagnostics,
        )

        return CollectedEditorContext(
            relativePath = relativePath,
            language = lang,
            startLine = startLine,
            endLine = endLine,
            formattedPromptPrefix = formatted,
            diagnosticsCount = diagnostics.size,
            truncated = snippet.truncated,
            redacted = snippet.redacted,
        )
    }

    private fun collectDiagnostics(project: Project, editor: Editor): List<ContextDiagnostic> {
        val doc = editor.document
        val results = mutableListOf<ContextDiagnostic>()
        DaemonCodeAnalyzerEx.processHighlights(
            doc,
            project,
            HighlightSeverity.WARNING,
            0,
            doc.textLength,
        ) { info ->
            val desc = info.description
            if (!desc.isNullOrBlank() && results.size < 25) {
                val line = doc.getLineNumber(info.startOffset.coerceIn(0, doc.textLength)) + 1
                results.add(
                    ContextDiagnostic(
                        line = line,
                        severity = info.severity.name,
                        message = desc,
                    ),
                )
            }
            results.size < 25
        }
        return results
    }
}
