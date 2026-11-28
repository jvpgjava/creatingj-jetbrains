package io.github.jvpgjava.creatingj.jetbrains.actions

import com.intellij.ide.impl.isTrusted
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.ui.components.JBLabel
import java.awt.BorderLayout
import javax.swing.JComponent
import javax.swing.JPanel
import io.github.jvpgjava.creatingj.jetbrains.agent.AgentCoordinator
import io.github.jvpgjava.creatingj.jetbrains.agent.ProposalOutcomeStatus
import io.github.jvpgjava.creatingj.jetbrains.auth.CreatingJAuthService
import io.github.jvpgjava.creatingj.jetbrains.diagnostics.SecretRedactor
import io.github.jvpgjava.creatingj.jetbrains.settings.CreatingJSettingsState
import java.nio.file.Path

class RunAgentAction : AnAction(
    "Executar Agente no Projeto",
    "Inicia uma execução do Agente CreatingJ com política local de segurança e aprovação explícita",
    null,
) {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = e.project != null
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        if (!project.isTrusted()) {
            notify(
                project,
                "Projeto não confiável",
                "Confie neste projeto (Trusted Project) antes de executar o Agente CreatingJ.",
                NotificationType.WARNING,
            )
            return
        }

        val basePath = project.basePath ?: run {
            notify(project, "Workspace indefinido", "O projeto não possui diretório base.", NotificationType.WARNING)
            return
        }

        val goal = Messages.showInputDialog(
            project,
            "Descreva o objetivo para o Agente CreatingJ planejar e propor alterações:",
            "CreatingJ — Executar Agente",
            Messages.getQuestionIcon(),
        )?.trim()
        if (goal.isNullOrEmpty()) return

        val openFiles = FileEditorManager.getInstance(project).openFiles.mapNotNull { vf ->
            val doc = FileDocumentManager.getInstance().getDocument(vf) ?: return@mapNotNull null
            Path.of(vf.path) to doc.text
        }

        ProgressManager.getInstance().run(object : Task.Backgroundable(project, "Executando Agente CreatingJ...", true) {
            override fun run(indicator: ProgressIndicator) {
                indicator.isIndeterminate = true
                val authService = CreatingJAuthService.getInstance()
                val coordinator = AgentCoordinator(authService.authManager) { authService.apiClient() }

                try {
                    val projectsPage = authService.authManager.withValidToken { token ->
                        authService.apiClient().listProjects(token)
                    }
                    if (projectsPage.items.isEmpty()) {
                        notify(
                            project,
                            "Nenhum projeto CreatingJ encontrado",
                            "Crie um projeto na plataforma CreatingJ antes de executar o agente.",
                            NotificationType.WARNING,
                        )
                        return
                    }

                    val selectedProject = if (projectsPage.items.size == 1) {
                        projectsPage.items.first()
                    } else {
                        var chosenIdx = -1
                        ApplicationManager.getApplication().invokeAndWait {
                            val names = projectsPage.items.map { "${it.name} (${it.slug})" }.toTypedArray()
                            val dialog = ProjectChooserDialog(project, names)
                            if (dialog.showAndGet()) {
                                chosenIdx = dialog.selectedIndex
                            }
                        }
                        if (chosenIdx < 0) return
                        projectsPage.items[chosenIdx]
                    }

                    val workspaceRoot = Path.of(basePath)
                    val maxBytes = CreatingJSettingsState.getInstance().state.maxContextBytes
                    val snapshots = coordinator.sanitizeWorkspaceSnapshots(workspaceRoot, openFiles, maxBytesPerFile = maxBytes)

                    val summary = coordinator.executeRun(
                        projectId = selectedProject.id,
                        goal = goal,
                        workspaceRoot = workspaceRoot,
                        workspaceFiles = snapshots,
                    ) { proposal, policyNote ->
                        var approved = false
                        ApplicationManager.getApplication().invokeAndWait {
                            val details = buildString {
                                appendLine("Ferramenta: ${proposal.toolName}")
                                proposal.targetPath?.let { appendLine("Arquivo: $it") }
                                proposal.commandText?.let { appendLine("Comando: $it") }
                                proposal.rationale?.let { appendLine("Justificativa: $it") }
                                appendLine()
                                appendLine("Política local: $policyNote")
                            }
                            val answer = Messages.showYesNoDialog(
                                project,
                                details,
                                "CreatingJ — Aprovar Proposta do Agente",
                                "Aprovar",
                                "Recusar",
                                Messages.getQuestionIcon(),
                            )
                            approved = answer == Messages.YES
                        }
                        approved
                    }

                    val approvedCount = summary.outcomes.count { it.status == ProposalOutcomeStatus.APPROVED }
                    val blockedCount = summary.outcomes.count { it.status == ProposalOutcomeStatus.AUTO_BLOCKED_BY_LOCAL_POLICY }
                    notify(
                        project,
                        "Agente CreatingJ concluído",
                        "Run ${summary.runDetail.run.id}: ${summary.outcomes.size} propostas analisadas ($approvedCount aprovadas, $blockedCount bloqueadas pela política local).",
                        NotificationType.INFORMATION,
                    )
                } catch (ex: Exception) {
                    notify(
                        project,
                        "Erro na execução do Agente",
                        SecretRedactor.redact(ex.message ?: "Falha inesperada."),
                        NotificationType.ERROR,
                    )
                }
            }
        })
    }
}

private class ProjectChooserDialog(
    project: Project,
    items: Array<String>,
) : DialogWrapper(project) {
    private val comboBox = ComboBox(items)

    val selectedIndex: Int
        get() = comboBox.selectedIndex

    init {
        title = "CreatingJ — Selecionar Projeto"
        init()
    }

    override fun createCenterPanel(): JComponent {
        return JPanel(BorderLayout(0, 6)).apply {
            add(JBLabel("Selecione o projeto CreatingJ de destino:"), BorderLayout.NORTH)
            add(comboBox, BorderLayout.CENTER)
        }
    }
}
