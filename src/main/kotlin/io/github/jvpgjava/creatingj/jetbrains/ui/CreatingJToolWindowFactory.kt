package io.github.jvpgjava.creatingj.jetbrains.ui

import com.intellij.openapi.Disposable
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.ui.content.ContentFactory
import io.github.jvpgjava.creatingj.jetbrains.auth.CreatingJAuthService
import io.github.jvpgjava.creatingj.jetbrains.chat.ChatController

class CreatingJProjectService(private val project: Project) : Disposable {
    private val authService = CreatingJAuthService.getInstance()

    val chatController: ChatController = ChatController(
        authManager = authService.authManager,
        apiClientProvider = { authService.apiClient() },
    )

    @Volatile
    var activePanel: CreatingJToolWindowPanel? = null
        internal set

    fun openAndSendPrompt(prompt: String, contextPrefix: String? = null) {
        val toolWindow = ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID)
        toolWindow?.show {
            activePanel?.submitWithContext(prompt, contextPrefix)
        }
    }

    override fun dispose() {
        activePanel?.disposePanel()
        activePanel = null
    }

    companion object {
        const val TOOL_WINDOW_ID = "CreatingJ"

        fun getInstance(project: Project): CreatingJProjectService =
            project.getService(CreatingJProjectService::class.java)
    }
}

class CreatingJToolWindowFactory : ToolWindowFactory, DumbAware {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val projectService = CreatingJProjectService.getInstance(project)
        val panel = CreatingJToolWindowPanel(project, projectService.chatController)
        projectService.activePanel = panel

        val content = ContentFactory.getInstance().createContent(panel, "", false)
        Disposer.register(content) {
            panel.disposePanel()
            if (projectService.activePanel === panel) {
                projectService.activePanel = null
            }
        }
        toolWindow.contentManager.addContent(content)
    }
}
