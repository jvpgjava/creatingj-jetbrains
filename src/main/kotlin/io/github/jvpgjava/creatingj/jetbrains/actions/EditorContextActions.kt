package io.github.jvpgjava.creatingj.jetbrains.actions

import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import io.github.jvpgjava.creatingj.jetbrains.context.ContextGuardException
import io.github.jvpgjava.creatingj.jetbrains.context.EditorContextCollector
import io.github.jvpgjava.creatingj.jetbrains.diagnostics.SecretRedactor
import io.github.jvpgjava.creatingj.jetbrains.ui.CreatingJProjectService

class ExplainSelectionAction : AnAction(
    "CreatingJ: Explicar Seleção",
    "Envia a seleção ou arquivo atual (com proteção de segredos) para explicação no Chat CreatingJ",
    null,
) {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = e.project != null && e.getData(CommonDataKeys.EDITOR) != null
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val editor = e.getData(CommonDataKeys.EDITOR) ?: return
        try {
            val ctx = EditorContextCollector.collect(project, editor, includeDiagnostics = true, preferSelection = true)
            CreatingJProjectService.getInstance(project).openAndSendPrompt(
                prompt = "Explique de forma clara e objetiva o código selecionado, destacando responsabilidades, riscos e possíveis melhorias.",
                contextPrefix = ctx.formattedPromptPrefix,
            )
        } catch (ex: ContextGuardException) {
            notify(project, "Contexto bloqueado", ex.message, NotificationType.WARNING)
        } catch (ex: Exception) {
            notify(
                project,
                "Erro ao coletar contexto",
                SecretRedactor.redact(ex.message ?: "Falha inesperada."),
                NotificationType.ERROR,
            )
        }
    }
}

class FixDiagnosticsAction : AnAction(
    "CreatingJ: Corrigir Problemas do Arquivo",
    "Envia o arquivo ativo e seus diagnósticos (erros/avisos) para sugestão de correção na CreatingJ",
    null,
) {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = e.project != null && e.getData(CommonDataKeys.EDITOR) != null
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val editor = e.getData(CommonDataKeys.EDITOR) ?: return
        try {
            val ctx = EditorContextCollector.collect(project, editor, includeDiagnostics = true, preferSelection = false)
            val prompt = if (ctx.diagnosticsCount > 0) {
                "Analise os ${ctx.diagnosticsCount} diagnósticos encontrados neste arquivo e proponha a correção mínima e segura."
            } else {
                "Revise este arquivo em busca de bugs, problemas de tipagem ou falhas de segurança e proponha correções objetivas."
            }
            CreatingJProjectService.getInstance(project).openAndSendPrompt(
                prompt = prompt,
                contextPrefix = ctx.formattedPromptPrefix,
            )
        } catch (ex: ContextGuardException) {
            notify(project, "Contexto bloqueado", ex.message, NotificationType.WARNING)
        } catch (ex: Exception) {
            notify(
                project,
                "Erro ao coletar diagnósticos",
                SecretRedactor.redact(ex.message ?: "Falha inesperada."),
                NotificationType.ERROR,
            )
        }
    }
}
