package io.github.jvpgjava.creatingj.jetbrains.auth

import com.intellij.openapi.application.ApplicationManager
import io.github.jvpgjava.creatingj.jetbrains.api.CreatingJApiClient
import io.github.jvpgjava.creatingj.jetbrains.api.CreatingJApiException
import io.github.jvpgjava.creatingj.jetbrains.protocol.CurrentUserResponse
import io.github.jvpgjava.creatingj.jetbrains.protocol.PkceTokenRequest
import io.github.jvpgjava.creatingj.jetbrains.settings.CreatingJSettingsState
import java.time.Clock
import java.util.concurrent.CopyOnWriteArrayList

data class AuthState(
    val authenticated: Boolean,
    val user: CurrentUserResponse? = null,
)

class AuthManager(
    private val apiClientProvider: () -> CreatingJApiClient,
    private val webAppUrlProvider: () -> String,
    private val credentialStore: CredentialStore,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val lock = Any()
    private val listeners = CopyOnWriteArrayList<(AuthState) -> Unit>()

    @Volatile
    var currentState: AuthState = AuthState(authenticated = false, user = null)
        private set

    fun addListener(listener: (AuthState) -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: (AuthState) -> Unit) {
        listeners.remove(listener)
    }

    fun login(
        openBrowser: (String) -> Unit,
        timeoutSeconds: Long = 180,
    ): CurrentUserResponse {
        val challenge = PkceFlow.generateChallenge()
        val code: String
        val redirectUri: String

        LoopbackCallbackServer(challenge.state).use { callbackServer ->
            redirectUri = callbackServer.redirectUri
            val authorizeUrl = PkceFlow.buildAuthorizeUrl(
                webAppUrl = webAppUrlProvider(),
                redirectUri = redirectUri,
                challenge = challenge,
            )
            openBrowser(authorizeUrl)
            code = callbackServer.awaitCode(timeoutSeconds)
        }

        val api = apiClientProvider()
        val tokenPair = api.exchangePkceToken(
            PkceTokenRequest(
                code = code,
                clientId = PkceFlow.CLIENT_ID,
                redirectUri = redirectUri,
                codeVerifier = challenge.codeVerifier,
            ),
        )

        val session = StoredSession.fromTokenPair(tokenPair)
        synchronized(lock) {
            credentialStore.saveSession(session)
        }

        val user = api.me(session.accessToken)
        updateState(AuthState(authenticated = true, user = user))
        return user
    }

    fun restoreSession(): CurrentUserResponse? {
        val stored = synchronized(lock) { credentialStore.loadSession() } ?: run {
            updateState(AuthState(authenticated = false, user = null))
            return null
        }

        return try {
            val token = ensureFreshTokenLocked(stored, forceRefresh = false)
            val user = apiClientProvider().me(token)
            updateState(AuthState(authenticated = true, user = user))
            user
        } catch (ex: CreatingJApiException) {
            if (ex.status == 401) {
                try {
                    val refreshedToken = ensureFreshTokenLocked(stored, forceRefresh = true)
                    val user = apiClientProvider().me(refreshedToken)
                    updateState(AuthState(authenticated = true, user = user))
                    return user
                } catch (_: Exception) {
                    clearLocalSession()
                    return null
                }
            }
            updateState(AuthState(authenticated = false, user = null))
            null
        }
    }

    fun getValidAccessToken(): String {
        val stored = synchronized(lock) { credentialStore.loadSession() }
            ?: throw CreatingJApiException(401, "NOT_AUTHENTICATED", "Faça login na CreatingJ para continuar.")
        return ensureFreshTokenLocked(stored, forceRefresh = false)
    }

    fun <T> withValidToken(block: (String) -> T): T {
        val token = getValidAccessToken()
        return try {
            block(token)
        } catch (ex: CreatingJApiException) {
            if (ex.status != 401) throw ex
            val stored = synchronized(lock) { credentialStore.loadSession() }
                ?: throw ex
            val refreshed = try {
                ensureFreshTokenLocked(stored, forceRefresh = true)
            } catch (refreshEx: Exception) {
                clearLocalSession()
                throw refreshEx
            }
            block(refreshed)
        }
    }

    fun logout() {
        val stored = synchronized(lock) { credentialStore.loadSession() }
        if (stored != null) {
            runCatching { apiClientProvider().logout(stored.accessToken) }
        }
        clearLocalSession()
    }

    private fun ensureFreshTokenLocked(initial: StoredSession, forceRefresh: Boolean): String {
        synchronized(lock) {
            val latest = credentialStore.loadSession() ?: initial
            if (!forceRefresh && !latest.isAccessTokenExpiringSoon(clock.instant())) {
                return latest.accessToken
            }
            val refreshedPair = apiClientProvider().refreshToken(latest.refreshToken)
            val updated = StoredSession.fromTokenPair(refreshedPair)
            credentialStore.saveSession(updated)
            return updated.accessToken
        }
    }

    private fun clearLocalSession() {
        synchronized(lock) {
            credentialStore.clearSession()
        }
        updateState(AuthState(authenticated = false, user = null))
    }

    private fun updateState(newState: AuthState) {
        currentState = newState
        listeners.forEach { listener ->
            runCatching { listener(newState) }
        }
    }
}

class CreatingJAuthService {
    val authManager: AuthManager = AuthManager(
        apiClientProvider = {
            CreatingJApiClient(CreatingJSettingsState.getInstance().state.apiBaseUrl)
        },
        webAppUrlProvider = {
            CreatingJSettingsState.getInstance().state.webAppUrl
        },
        credentialStore = PasswordSafeCredentialStore(),
    )

    fun apiClient(): CreatingJApiClient =
        CreatingJApiClient(CreatingJSettingsState.getInstance().state.apiBaseUrl)

    companion object {
        fun getInstance(): CreatingJAuthService =
            ApplicationManager.getApplication().getService(CreatingJAuthService::class.java)
    }
}
