package io.github.jvpgjava.creatingj.jetbrains.settings

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage

@State(
    name = "CreatingJSettingsState",
    storages = [Storage("creatingj.xml")],
)
class CreatingJSettingsState : PersistentStateComponent<CreatingJSettingsState.State> {
    data class State(
        var apiBaseUrl: String = "http://127.0.0.1:8080",
        var webAppUrl: String = "http://localhost:4200",
        var maxContextBytes: Int = 65_536,
    )

    private var internalState = State()

    override fun getState(): State = internalState

    override fun loadState(state: State) {
        internalState = state
    }

    companion object {
        fun getInstance(): CreatingJSettingsState =
            ApplicationManager.getApplication().getService(CreatingJSettingsState::class.java)
    }
}
