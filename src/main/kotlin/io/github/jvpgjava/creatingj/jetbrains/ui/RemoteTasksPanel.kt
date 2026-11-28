package io.github.jvpgjava.creatingj.jetbrains.ui

import com.intellij.icons.AllIcons
import com.intellij.openapi.application.ApplicationManager
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBPanel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import io.github.jvpgjava.creatingj.jetbrains.diagnostics.SecretRedactor
import io.github.jvpgjava.creatingj.jetbrains.protocol.RemoteTaskDetailResponse
import io.github.jvpgjava.creatingj.jetbrains.protocol.RemoteTaskSummaryResponse
import io.github.jvpgjava.creatingj.jetbrains.protocol.ToolApprovalResponse
import io.github.jvpgjava.creatingj.jetbrains.remote.RemoteTasksController
import io.github.jvpgjava.creatingj.jetbrains.remote.RemoteTasksUiState
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.DefaultListCellRenderer
import javax.swing.DefaultListModel
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.JSplitPane
import javax.swing.ListSelectionModel
import javax.swing.SwingUtilities

class RemoteTasksPanel(
    private val controller: RemoteTasksController,
) : JBPanel<RemoteTasksPanel>(BorderLayout()) {

    private val refreshButton = JButton("Atualizar", AllIcons.Actions.Refresh)
    private val statusLabel = JBLabel("Pronto").apply {
        font = JBUI.Fonts.smallFont()
        foreground = UIUtil.getContextHelpForeground()
    }
    private val errorLabel = JBLabel("").apply {
        font = JBUI.Fonts.smallFont()
        foreground = JBColor(0xB91C1C, 0xF87171)
        isVisible = false
    }

    private val taskListModel = DefaultListModel<RemoteTaskSummaryResponse>()
    private val taskList = JBList(taskListModel).apply {
        selectionMode = ListSelectionModel.SINGLE_SELECTION
        emptyText.text = "Nenhuma tarefa remota encontrada."
        cellRenderer = object : DefaultListCellRenderer() {
            override fun getListCellRendererComponent(
                list: JList<*>?,
                value: Any?,
                index: Int,
                isSelected: Boolean,
                cellHasFocus: Boolean,
            ): Component {
                val c = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus)
                val task = value as? RemoteTaskSummaryResponse
                text = if (task != null) "[${task.status}] ${task.title}" else ""
                border = JBUI.Borders.empty(4, 8)
                return c
            }
        }
    }

    private val detailContainer = JPanel().apply {
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        border = JBUI.Borders.empty(10)
        isOpaque = false
    }

    @Volatile
    private var suppressSelection = false

    private val listener: (RemoteTasksUiState) -> Unit = { state ->
        SwingUtilities.invokeLater { render(state) }
    }

    init {
        val topBar = JPanel(BorderLayout(8, 4)).apply {
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, JBColor.border()),
                JBUI.Borders.empty(6, 10),
            )
            val left = JPanel().apply {
                layout = BoxLayout(this, BoxLayout.Y_AXIS)
                isOpaque = false
                add(statusLabel)
                add(errorLabel)
            }
            add(left, BorderLayout.CENTER)
            add(refreshButton, BorderLayout.EAST)
        }

        val split = JSplitPane(
            JSplitPane.VERTICAL_SPLIT,
            JBScrollPane(taskList).apply { preferredSize = Dimension(200, 150) },
            JBScrollPane(detailContainer),
        ).apply {
            resizeWeight = 0.35
            border = JBUI.Borders.empty()
        }

        add(topBar, BorderLayout.NORTH)
        add(split, BorderLayout.CENTER)

        refreshButton.addActionListener {
            ApplicationManager.getApplication().executeOnPooledThread {
                controller.refreshTasks()
            }
        }

        taskList.addListSelectionListener { e ->
            if (e.valueIsAdjusting || suppressSelection) return@addListSelectionListener
            val selected = taskList.selectedValue ?: return@addListSelectionListener
            if (selected.id != controller.state.selectedTaskDetail?.task?.id) {
                ApplicationManager.getApplication().executeOnPooledThread {
                    controller.selectTask(selected.id)
                }
            }
        }

        controller.addListener(listener)
        render(controller.state)
    }

    fun disposePanel() {
        controller.removeListener(listener)
    }

    private fun render(state: RemoteTasksUiState) {
        refreshButton.isEnabled = !state.loading
        statusLabel.text = state.statusText ?: if (state.loading) "Carregando..." else "Pronto"
        if (!state.errorText.isNullOrBlank()) {
            errorLabel.text = state.errorText
            errorLabel.isVisible = true
        } else {
            errorLabel.isVisible = false
        }

        suppressSelection = true
        try {
            val selectedId = state.selectedTaskDetail?.task?.id
            taskListModel.clear()
            state.tasks.forEach { taskListModel.addElement(it) }
            if (selectedId != null) {
                val idx = state.tasks.indexOfFirst { it.id == selectedId }
                if (idx >= 0) taskList.selectedIndex = idx
            }
        } finally {
            suppressSelection = false
        }

        detailContainer.removeAll()
        val detail = state.selectedTaskDetail
        if (detail == null) {
            detailContainer.add(JBLabel("Selecione uma tarefa remota para ver eventos e aprovações.").apply {
                foreground = UIUtil.getContextHelpForeground()
                alignmentX = Component.LEFT_ALIGNMENT
            })
        } else {
            renderTaskDetail(detail)
        }
        detailContainer.revalidate()
        detailContainer.repaint()
    }

    private fun renderTaskDetail(detail: RemoteTaskDetailResponse) {
        val task = detail.task
        detailContainer.add(JBLabel(task.title).apply {
            font = font.deriveFont(Font.BOLD, 13.5f)
            alignmentX = Component.LEFT_ALIGNMENT
        })
        detailContainer.add(JBLabel("Status: ${task.status} · Device: ${task.deviceId}").apply {
            font = JBUI.Fonts.smallFont()
            foreground = UIUtil.getContextHelpForeground()
            alignmentX = Component.LEFT_ALIGNMENT
        })
        detailContainer.add(Box.createVerticalStrut(6))
        detailContainer.add(readOnlyBox(SecretRedactor.redact(task.instruction)))

        if (!task.resultSummary.isNullOrBlank()) {
            detailContainer.add(Box.createVerticalStrut(6))
            detailContainer.add(JBLabel("Resumo:").apply {
                font = font.deriveFont(Font.BOLD, 12f)
                alignmentX = Component.LEFT_ALIGNMENT
            })
            detailContainer.add(readOnlyBox(SecretRedactor.redact(task.resultSummary)))
        }

        val pendingApprovals = detail.approvals.filter { it.status.equals("PENDING", ignoreCase = true) }
        if (pendingApprovals.isNotEmpty()) {
            detailContainer.add(Box.createVerticalStrut(10))
            detailContainer.add(JBLabel("Aprovações Pendentes (${pendingApprovals.size})").apply {
                font = font.deriveFont(Font.BOLD, 12.5f)
                foreground = JBColor(0xB45309, 0xFBBF24)
                alignmentX = Component.LEFT_ALIGNMENT
            })
            detailContainer.add(Box.createVerticalStrut(4))
            pendingApprovals.forEach { approval ->
                detailContainer.add(buildApprovalCard(task.id, approval))
                detailContainer.add(Box.createVerticalStrut(6))
            }
        }

        detailContainer.add(Box.createVerticalStrut(10))
        detailContainer.add(JBLabel("Timeline de Eventos (${detail.events.size})").apply {
            font = font.deriveFont(Font.BOLD, 12.5f)
            alignmentX = Component.LEFT_ALIGNMENT
        })
        detailContainer.add(Box.createVerticalStrut(4))

        if (detail.events.isEmpty()) {
            detailContainer.add(JBLabel("Nenhum evento registrado ainda.").apply {
                font = JBUI.Fonts.smallFont()
                foreground = UIUtil.getContextHelpForeground()
                alignmentX = Component.LEFT_ALIGNMENT
            })
        } else {
            detail.events.forEach { ev ->
                val line = "[${ev.eventType}] ${SecretRedactor.redact(ev.message)} (${ev.createdAt})"
                detailContainer.add(readOnlyBox(line))
                detailContainer.add(Box.createVerticalStrut(3))
            }
        }
    }

    private fun buildApprovalCard(taskId: String, approval: ToolApprovalResponse): JComponent {
        val card = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            background = JBColor(0xFFFBEB, 0x2A2318)
            isOpaque = true
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(JBColor(0xD97706, 0xB45309), 1, true),
                JBUI.Borders.empty(8, 10),
            )
            alignmentX = Component.LEFT_ALIGNMENT
        }

        card.add(JBLabel("Ferramenta: ${approval.toolName}").apply {
            font = font.deriveFont(Font.BOLD, 12f)
            alignmentX = Component.LEFT_ALIGNMENT
        })
        approval.targetPath?.let {
            card.add(JBLabel("Arquivo: $it").apply {
                font = JBUI.Fonts.smallFont()
                alignmentX = Component.LEFT_ALIGNMENT
            })
        }
        approval.commandText?.let {
            card.add(JBLabel("Comando: ${SecretRedactor.redact(it)}").apply {
                font = Font(Font.MONOSPACED, Font.PLAIN, 11)
                alignmentX = Component.LEFT_ALIGNMENT
            })
        }
        if (!approval.diffPreview.isNullOrBlank()) {
            card.add(Box.createVerticalStrut(4))
            card.add(JBTextArea(SecretRedactor.redact(approval.diffPreview)).apply {
                isEditable = false
                font = Font(Font.MONOSPACED, Font.PLAIN, 11)
                background = JBColor(0xF8FAFC, 0x13161D)
                border = JBUI.Borders.empty(6)
                alignmentX = Component.LEFT_ALIGNMENT
            })
        }

        val actions = JPanel(FlowLayout(FlowLayout.LEFT, 6, 4)).apply {
            isOpaque = false
            alignmentX = Component.LEFT_ALIGNMENT
        }
        val approveBtn = JButton("Aprovar", AllIcons.Actions.Checked).apply {
            addActionListener {
                ApplicationManager.getApplication().executeOnPooledThread {
                    controller.submitApprovalDecision(taskId, approval.id, "APPROVE")
                }
            }
        }
        val rejectBtn = JButton("Recusar", AllIcons.Actions.Cancel).apply {
            addActionListener {
                ApplicationManager.getApplication().executeOnPooledThread {
                    controller.submitApprovalDecision(taskId, approval.id, "REJECT")
                }
            }
        }
        actions.add(approveBtn)
        actions.add(rejectBtn)
        card.add(actions)
        return card
    }

    private fun readOnlyBox(text: String): JComponent {
        return JBTextArea(text).apply {
            isEditable = false
            isOpaque = false
            lineWrap = true
            wrapStyleWord = true
            font = JBUI.Fonts.smallFont()
            border = JBUI.Borders.empty()
            alignmentX = Component.LEFT_ALIGNMENT
        }
    }
}
