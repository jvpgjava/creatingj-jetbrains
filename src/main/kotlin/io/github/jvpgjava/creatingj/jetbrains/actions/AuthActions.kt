package io.github.jvpgjava.creatingj.jetbrains.actions

import com.intellij.ide.BrowserUtil
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import io.github.jvpgjava.creatingj.jetbrains.auth.CreatingJAuthService
import io.github.jvpgjava.creatingj.jetbrains.diagnostics.SecretRedactor

class SignInAction : AnAction("Entrar na CreatingJ", "Autenticar na plataforma CreatingJ via PKCE", null) {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project
        ProgressManager.getInstance().run(object : Task.Backgroundable(project, "Autenticando na CreatingJ...", true) {
            override fun run(indicator: ProgressIndicator) {
                indicator.isIndeterminate = true
                indicator.text = "Aguardando confirmação no navegador..."
                try {
                    val user = CreatingJAuthService.getInstance().authManager.login(
                        openBrowser = { url -> BrowserUtil.browse(url) },
                    )
                    notify(
                        project,
                        "CreatingJ conectado",
                        "Autenticado como ${user.displayName} (${user.email}).",
                        NotificationType.INFORMATION,
                    )
                } catch (ex: Exception) {
                    notify(
                        project,
                        "Falha ao entrar na CreatingJ",
                        SecretRedactor.redact(ex.message ?: "Erro desconhecido durante o login PKCE."),
                        NotificationType.ERROR,
                    )
                }
            }
        })
    }
}

class SignOutAction : AnAction("Sair da CreatingJ", "Encerrar sessão e limpar credenciais locais", null) {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project
        ProgressManager.getInstance().run(object : Task.Backgroundable(project, "Encerrando sessão CreatingJ...", false) {
            override fun run(indicator: ProgressIndicator) {
                CreatingJAuthService.getInstance().authManager.logout()
                notify(
                    project,
                    "CreatingJ desconectado",
                    "Sessão encerrada e credenciais removidas do cofre do sistema.",
                    NotificationType.INFORMATION,
                )
            }
        })
    }
}

internal fun notify(project: Project?, title: String, content: String, type: NotificationType) {
    NotificationGroupManager.getInstance()
        .getNotificationGroup("CreatingJ")
        .createNotification(title, content, type)
        .notify(project)
}
