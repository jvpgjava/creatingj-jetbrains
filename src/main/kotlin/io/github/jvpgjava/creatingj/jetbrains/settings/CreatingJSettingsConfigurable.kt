package io.github.jvpgjava.creatingj.jetbrains.settings

import com.intellij.openapi.options.Configurable
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import io.github.jvpgjava.creatingj.jetbrains.api.CreatingJApiClient
import javax.swing.JComponent
import javax.swing.JPanel

class CreatingJSettingsConfigurable : Configurable {
    private val apiUrlField = JBTextField()
    private val webUrlField = JBTextField()
    private val maxBytesField = JBTextField()
    private var panel: JPanel? = null

    override fun getDisplayName(): String = "CreatingJ"

    override fun createComponent(): JComponent {
        reset()
        panel = FormBuilder.createFormBuilder()
            .addLabeledComponent(JBLabel("URL base da API CreatingJ:"), apiUrlField, 1, false)
            .addLabeledComponent(JBLabel("URL do CreatingJ Web (PKCE):"), webUrlField, 1, false)
            .addLabeledComponent(JBLabel("Limite de contexto (bytes):"), maxBytesField, 1, false)
            .addComponentFillVertically(JPanel(), 0)
            .panel
        return panel!!
    }

    override fun isModified(): Boolean {
        val s = CreatingJSettingsState.getInstance().state
        return apiUrlField.text.trim() != s.apiBaseUrl ||
            webUrlField.text.trim() != s.webAppUrl ||
            maxBytesField.text.trim() != s.maxContextBytes.toString()
    }

    override fun apply() {
        val validatedApi = CreatingJApiClient.validateBaseUrl(apiUrlField.text)
        val validatedWeb = CreatingJApiClient.validateBaseUrl(webUrlField.text)
        val parsedBytes = maxBytesField.text.trim().toIntOrNull()?.coerceIn(1024, 262_144) ?: 65_536

        val s = CreatingJSettingsState.getInstance().state
        s.apiBaseUrl = validatedApi
        s.webAppUrl = validatedWeb
        s.maxContextBytes = parsedBytes
    }

    override fun reset() {
        val s = CreatingJSettingsState.getInstance().state
        apiUrlField.text = s.apiBaseUrl
        webUrlField.text = s.webAppUrl
        maxBytesField.text = s.maxContextBytes.toString()
    }
}
