package io.github.jvpgjava.creatingj.jetbrains.ui

import com.intellij.icons.AllIcons
import com.intellij.ide.BrowserUtil
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.Project
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBPanel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTabbedPane
import com.intellij.ui.components.JBTextArea
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import io.github.jvpgjava.creatingj.jetbrains.auth.AuthState
import io.github.jvpgjava.creatingj.jetbrains.auth.CreatingJAuthService
import io.github.jvpgjava.creatingj.jetbrains.chat.ChatController
import io.github.jvpgjava.creatingj.jetbrains.chat.ChatUiMessage
import io.github.jvpgjava.creatingj.jetbrains.chat.ChatUiState
import io.github.jvpgjava.creatingj.jetbrains.chat.MarkdownBlock
import io.github.jvpgjava.creatingj.jetbrains.chat.SafeMarkdownParser
import io.github.jvpgjava.creatingj.jetbrains.diagnostics.SecretRedactor
import io.github.jvpgjava.creatingj.jetbrains.protocol.ConversationSummaryResponse
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import java.awt.Image
import java.awt.datatransfer.StringSelection
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import javax.imageio.ImageIO
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.DefaultComboBoxModel
import javax.swing.DefaultListCellRenderer
import javax.swing.ImageIcon
import javax.swing.JButton
import javax.swing.JComboBox
import javax.swing.JComponent
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.SwingConstants
import javax.swing.SwingUtilities

class CreatingJToolWindowPanel(
    private val project: Project,
    private val chatController: ChatController,
) : JBPanel<CreatingJToolWindowPanel>(BorderLayout()) {

    private val authService = CreatingJAuthService.getInstance()
    private val tabs = JBTabbedPane()

    private val userStatusLabel = JBLabel("Desconectado")
    private val authButton = JButton("Entrar", AllIcons.Actions.Execute)
    private val newChatButton = JButton("Nova", AllIcons.General.Add)
    private val refreshButton = JButton(AllIcons.Actions.Refresh).apply {
        toolTipText = "Atualizar conversas"
    }

    private val conversationComboModel = DefaultComboBoxModel<ConversationSummaryResponse>()
    private val conversationCombo = JComboBox(conversationComboModel).apply {
        renderer = object : DefaultListCellRenderer() {
            override fun getListCellRendererComponent(
                list: JList<*>?,
                value: Any?,
                index: Int,
                isSelected: Boolean,
                cellHasFocus: Boolean,
            ): Component {
                val c = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus)
                text = (value as? ConversationSummaryResponse)?.title ?: "Nova conversa"
                return c
            }
        }
    }

    private val messagesContainer = JPanel().apply {
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        border = JBUI.Borders.empty(10)
        isOpaque = false
    }
    private val messagesScroll = JBScrollPane(
        messagesContainer,
        JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
        JScrollPane.HORIZONTAL_SCROLLBAR_NEVER,
    ).apply {
        border = JBUI.Borders.empty()
    }

    private val promptInput = JBTextArea(3, 20).apply {
        lineWrap = true
        wrapStyleWord = true
        border = JBUI.Borders.empty(6)
        emptyText.text = "Pergunte à CreatingJ sobre o código... (Ctrl+Enter para enviar)"
    }
    private val sendOrStopButton = JButton("Enviar", AllIcons.Actions.Execute)
    private val statusLabel = JBLabel("Pronto").apply {
        foreground = UIUtil.getContextHelpForeground()
        font = JBUI.Fonts.smallFont()
    }
    private val errorLabel = JBLabel("").apply {
        foreground = JBColor(0xB91C1C, 0xF87171)
        font = JBUI.Fonts.smallFont()
        isVisible = false
    }

    private val remoteTasksContainer = JPanel(BorderLayout()).apply {
        border = JBUI.Borders.empty(16)
        add(
            JBLabel("Painel de Tarefas Remotas pronto para sincronização.", SwingConstants.CENTER).apply {
                foreground = UIUtil.getContextHelpForeground()
            },
            BorderLayout.CENTER,
        )
    }

    @Volatile
    private var suppressComboEvents = false

    private val authListener: (AuthState) -> Unit = { state ->
        SwingUtilities.invokeLater { applyAuthState(state) }
    }

    private val chatListener: (ChatUiState) -> Unit = { state ->
        SwingUtilities.invokeLater { renderChatState(state) }
    }

    init {
        add(buildHeader(), BorderLayout.NORTH)
        tabs.addTab("Chat IA", AllIcons.Toolwindows.ToolWindowMessages, buildChatTab())
        tabs.addTab("Tarefas Remotas", AllIcons.Nodes.Services, remoteTasksContainer)
        add(tabs, BorderLayout.CENTER)

        wireEvents()

        authService.authManager.addListener(authListener)
        chatController.addListener(chatListener)

        applyAuthState(authService.authManager.currentState)
        renderChatState(chatController.state)

        ApplicationManager.getApplication().executeOnPooledThread {
            val restored = authService.authManager.restoreSession()
            if (restored != null) {
                chatController.loadConversations()
            }
        }
    }

    fun setRemoteTasksComponent(component: JComponent) {
        SwingUtilities.invokeLater {
            remoteTasksContainer.removeAll()
            remoteTasksContainer.add(component, BorderLayout.CENTER)
            remoteTasksContainer.revalidate()
            remoteTasksContainer.repaint()
        }
    }

    fun submitWithContext(prompt: String, contextPrefix: String? = null) {
        SwingUtilities.invokeLater {
            tabs.selectedIndex = 0
            promptInput.text = ""
        }
        ApplicationManager.getApplication().executeOnPooledThread {
            chatController.sendMessage(prompt, contextPrefix)
        }
    }

    fun prefillPrompt(text: String) {
        SwingUtilities.invokeLater {
            tabs.selectedIndex = 0
            promptInput.text = text
            promptInput.requestFocusInWindow()
        }
    }

    fun disposePanel() {
        authService.authManager.removeListener(authListener)
        chatController.removeListener(chatListener)
    }

    private fun buildHeader(): JComponent {
        val header = JPanel(BorderLayout(10, 0)).apply {
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, JBColor.border()),
                JBUI.Borders.empty(10, 12),
            )
        }

        val left = JPanel(FlowLayout(FlowLayout.LEFT, 8, 0)).apply { isOpaque = false }
        loadMascotIcon(34)?.let { left.add(JBLabel(it)) }

        val brandStack = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
            add(JBLabel("CreatingJ Code").apply {
                font = font.deriveFont(Font.BOLD, 13f)
            })
            add(JBLabel("Não existe limite para sua imaginação.").apply {
                font = JBUI.Fonts.smallFont()
                foreground = UIUtil.getContextHelpForeground()
            })
        }
        left.add(brandStack)

        val right = JPanel(FlowLayout(FlowLayout.RIGHT, 6, 0)).apply {
            isOpaque = false
            add(userStatusLabel.apply {
                font = JBUI.Fonts.smallFont()
                foreground = UIUtil.getContextHelpForeground()
            })
            add(authButton)
        }

        header.add(left, BorderLayout.WEST)
        header.add(right, BorderLayout.EAST)
        return header
    }

    private fun buildChatTab(): JComponent {
        val root = JPanel(BorderLayout())

        val toolbar = JPanel(BorderLayout(6, 0)).apply {
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, JBColor.border()),
                JBUI.Borders.empty(6, 10),
            )
            add(conversationCombo, BorderLayout.CENTER)
            val actions = JPanel(FlowLayout(FlowLayout.RIGHT, 4, 0)).apply {
                isOpaque = false
                add(newChatButton)
                add(refreshButton)
            }
            add(actions, BorderLayout.EAST)
        }

        val composer = JPanel(BorderLayout(6, 6)).apply {
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, JBColor.border()),
                JBUI.Borders.empty(8, 10),
            )
            val statusStack = JPanel().apply {
                layout = BoxLayout(this, BoxLayout.Y_AXIS)
                isOpaque = false
                add(errorLabel)
                add(statusLabel)
            }
            add(statusStack, BorderLayout.NORTH)
            add(JBScrollPane(promptInput).apply {
                preferredSize = Dimension(200, 74)
            }, BorderLayout.CENTER)

            val footer = JPanel(BorderLayout()).apply {
                isOpaque = false
                add(JBLabel("Ctrl+Enter para enviar").apply {
                    font = JBUI.Fonts.smallFont()
                    foreground = UIUtil.getContextHelpForeground()
                }, BorderLayout.WEST)
                add(sendOrStopButton, BorderLayout.EAST)
            }
            add(footer, BorderLayout.SOUTH)
        }

        root.add(toolbar, BorderLayout.NORTH)
        root.add(messagesScroll, BorderLayout.CENTER)
        root.add(composer, BorderLayout.SOUTH)
        return root
    }

    private fun wireEvents() {
        authButton.addActionListener {
            if (authService.authManager.currentState.authenticated) {
                ApplicationManager.getApplication().executeOnPooledThread {
                    authService.authManager.logout()
                    chatController.startNewConversation()
                }
            } else {
                authButton.isEnabled = false
                statusLabel.text = "Aguardando login PKCE no navegador..."
                ApplicationManager.getApplication().executeOnPooledThread {
                    try {
                        authService.authManager.login(openBrowser = { url -> BrowserUtil.browse(url) })
                        chatController.loadConversations()
                    } catch (ex: Exception) {
                        val safe = SecretRedactor.redact(ex.message ?: "Erro ao autenticar.")
                        SwingUtilities.invokeLater {
                            errorLabel.text = safe
                            errorLabel.isVisible = true
                            authButton.isEnabled = true
                        }
                    }
                }
            }
        }

        newChatButton.addActionListener {
            chatController.startNewConversation()
        }

        refreshButton.addActionListener {
            ApplicationManager.getApplication().executeOnPooledThread {
                chatController.loadConversations()
            }
        }

        conversationCombo.addActionListener {
            if (suppressComboEvents) return@addActionListener
            val selected = conversationCombo.selectedItem as? ConversationSummaryResponse ?: return@addActionListener
            if (selected.id != chatController.state.activeConversationId) {
                ApplicationManager.getApplication().executeOnPooledThread {
                    chatController.selectConversation(selected.id)
                }
            }
        }

        sendOrStopButton.addActionListener {
            if (chatController.state.streaming) {
                ApplicationManager.getApplication().executeOnPooledThread {
                    chatController.cancelStream()
                }
            } else {
                triggerSend()
            }
        }

        promptInput.addKeyListener(object : KeyAdapter() {
            override fun keyPressed(e: KeyEvent) {
                if (e.keyCode == KeyEvent.VK_ENTER && (e.isControlDown || e.isMetaDown)) {
                    e.consume()
                    if (!chatController.state.streaming) {
                        triggerSend()
                    }
                }
            }
        })
    }

    private fun triggerSend() {
        val prompt = promptInput.text.trim()
        if (prompt.isEmpty()) return
        promptInput.text = ""
        ApplicationManager.getApplication().executeOnPooledThread {
            chatController.sendMessage(prompt)
        }
    }

    private fun applyAuthState(state: AuthState) {
        authButton.isEnabled = true
        if (state.authenticated && state.user != null) {
            userStatusLabel.text = state.user.displayName
            authButton.text = "Sair"
            authButton.icon = AllIcons.Actions.Exit
        } else {
            userStatusLabel.text = "Desconectado"
            authButton.text = "Entrar"
            authButton.icon = AllIcons.Actions.Execute
        }
    }

    private fun renderChatState(state: ChatUiState) {
        suppressComboEvents = true
        try {
            conversationComboModel.removeAllElements()
            state.conversations.forEach { conversationComboModel.addElement(it) }
            val active = state.conversations.firstOrNull { it.id == state.activeConversationId }
            if (active != null) {
                conversationCombo.selectedItem = active
            }
        } finally {
            suppressComboEvents = false
        }

        sendOrStopButton.text = if (state.streaming) "Parar" else "Enviar"
        sendOrStopButton.icon = if (state.streaming) AllIcons.Actions.Suspend else AllIcons.Actions.Execute
        promptInput.isEnabled = !state.streaming

        statusLabel.text = state.statusText ?: if (state.streaming) "Recebendo resposta via SSE..." else "Pronto"
        if (!state.errorText.isNullOrBlank()) {
            errorLabel.text = state.errorText
            errorLabel.isVisible = true
        } else {
            errorLabel.isVisible = false
        }

        messagesContainer.removeAll()
        if (state.messages.isEmpty()) {
            messagesContainer.add(buildEmptyWelcome())
        } else {
            state.messages.forEach { msg ->
                messagesContainer.add(buildMessageCard(msg))
                messagesContainer.add(Box.createVerticalStrut(10))
            }
        }
        messagesContainer.revalidate()
        messagesContainer.repaint()

        SwingUtilities.invokeLater {
            val bar = messagesScroll.verticalScrollBar
            bar.value = bar.maximum
        }
    }

    private fun buildEmptyWelcome(): JComponent {
        val panel = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
            border = JBUI.Borders.empty(28, 16)
            alignmentX = Component.LEFT_ALIGNMENT
        }
        loadMascotIcon(72)?.let {
            panel.add(JBLabel(it).apply { alignmentX = Component.CENTER_ALIGNMENT })
            panel.add(Box.createVerticalStrut(10))
        }
        panel.add(JBLabel("Bem-vindo ao CreatingJ Code").apply {
            font = font.deriveFont(Font.BOLD, 15f)
            alignmentX = Component.CENTER_ALIGNMENT
        })
        panel.add(Box.createVerticalStrut(6))
        panel.add(JBLabel("Não existe limite para sua imaginação.").apply {
            foreground = UIUtil.getContextHelpForeground()
            alignmentX = Component.CENTER_ALIGNMENT
        })
        panel.add(Box.createVerticalStrut(12))
        panel.add(JBLabel("Faça login via PKCE e converse com a IA diretamente na sua IDE JetBrains.").apply {
            font = JBUI.Fonts.smallFont()
            foreground = UIUtil.getContextHelpForeground()
            alignmentX = Component.CENTER_ALIGNMENT
        })
        return panel
    }

    private fun buildMessageCard(message: ChatUiMessage): JComponent {
        val isUser = message.role.equals("USER", ignoreCase = true)
        val bg = if (isUser) {
            JBColor(0xEEF2FF, 0x242A3A)
        } else {
            JBColor(0xF8FAFC, 0x1E222B)
        }

        val card = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            background = bg
            isOpaque = true
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(JBColor.border(), 1, true),
                JBUI.Borders.empty(8, 10),
            )
            alignmentX = Component.LEFT_ALIGNMENT
        }

        val roleTitle = buildString {
            append(if (isUser) "Você" else "CreatingJ")
            if (message.streaming) append(" (gerando...)")
            if (message.totalTokens != null) append(" · ${message.totalTokens} tokens")
        }
        card.add(JBLabel(roleTitle).apply {
            font = font.deriveFont(Font.BOLD, 11.5f)
            foreground = if (isUser) JBColor(0x1D4ED8, 0x93C5FD) else JBColor(0x0F766E, 0x5EEAD4)
            alignmentX = Component.LEFT_ALIGNMENT
        })
        card.add(Box.createVerticalStrut(6))

        val blocks = SafeMarkdownParser.parse(message.content)
        if (blocks.isEmpty()) {
            card.add(readOnlyTextArea(if (message.streaming) "..." else ""))
        } else {
            blocks.forEach { block ->
                when (block) {
                    is MarkdownBlock.Heading -> {
                        card.add(JBLabel(block.text).apply {
                            font = font.deriveFont(Font.BOLD, if (block.level <= 2) 13.5f else 12.5f)
                            alignmentX = Component.LEFT_ALIGNMENT
                        })
                    }

                    is MarkdownBlock.Paragraph -> {
                        card.add(readOnlyTextArea(block.text))
                    }

                    is MarkdownBlock.BulletList -> {
                        val listText = block.items.joinToString("\n") { "• $it" }
                        card.add(readOnlyTextArea(listText))
                    }

                    is MarkdownBlock.CodeBlock -> {
                        card.add(buildCodeBlockPanel(block))
                    }
                }
                card.add(Box.createVerticalStrut(4))
            }
        }

        return card
    }

    private fun readOnlyTextArea(text: String): JComponent {
        return JBTextArea(text).apply {
            isEditable = false
            isOpaque = false
            lineWrap = true
            wrapStyleWord = true
            border = JBUI.Borders.empty()
            alignmentX = Component.LEFT_ALIGNMENT
        }
    }

    private fun buildCodeBlockPanel(block: MarkdownBlock.CodeBlock): JComponent {
        val wrapper = JPanel(BorderLayout()).apply {
            background = JBColor(0xF1F5F9, 0x13161D)
            isOpaque = true
            border = BorderFactory.createLineBorder(JBColor.border(), 1, true)
            alignmentX = Component.LEFT_ALIGNMENT
        }

        val topBar = JPanel(BorderLayout()).apply {
            isOpaque = false
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, JBColor.border()),
                JBUI.Borders.empty(3, 8),
            )
            add(JBLabel(block.language.ifBlank { "código" }).apply {
                font = JBUI.Fonts.smallFont()
                foreground = UIUtil.getContextHelpForeground()
            }, BorderLayout.WEST)

            val copyBtn = JButton("Copiar", AllIcons.Actions.Copy).apply {
                isBorderPainted = false
                isContentAreaFilled = false
                font = JBUI.Fonts.smallFont()
                addActionListener {
                    CopyPasteManager.getInstance().setContents(StringSelection(block.code))
                    statusLabel.text = "Bloco de código copiado."
                }
            }
            add(copyBtn, BorderLayout.EAST)
        }

        val codeArea = JBTextArea(block.code).apply {
            isEditable = false
            isOpaque = false
            font = Font(Font.MONOSPACED, Font.PLAIN, 12)
            border = JBUI.Borders.empty(8)
        }

        wrapper.add(topBar, BorderLayout.NORTH)
        wrapper.add(codeArea, BorderLayout.CENTER)
        return wrapper
    }

    private fun loadMascotIcon(size: Int): ImageIcon? {
        return runCatching {
            val stream = javaClass.getResourceAsStream("/icons/creatingj-mascot.png") ?: return null
            stream.use { input ->
                val img = ImageIO.read(input) ?: return null
                ImageIcon(img.getScaledInstance(size, size, Image.SCALE_SMOOTH))
            }
        }.getOrNull()
    }
}
