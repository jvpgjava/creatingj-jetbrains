package io.github.jvpgjava.creatingj.jetbrains.auth

import com.intellij.credentialStore.CredentialAttributes
import com.intellij.credentialStore.Credentials
import com.intellij.credentialStore.generateServiceName
import com.intellij.ide.passwordSafe.PasswordSafe
import io.github.jvpgjava.creatingj.jetbrains.protocol.TokenPairResponse
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant

@Serializable
data class StoredSession(
    val accessToken: String,
    val refreshToken: String,
    val accessTokenExpiresAt: String,
    val refreshTokenExpiresAt: String,
    val userId: String,
    val email: String,
    val roles: List<String> = emptyList(),
) {
    fun isAccessTokenExpiringSoon(now: Instant = Instant.now(), skewSeconds: Long = 60): Boolean {
        val expires = runCatching { Instant.parse(accessTokenExpiresAt) }.getOrNull() ?: return true
        return !expires.isAfter(now.plusSeconds(skewSeconds))
    }

    companion object {
        fun fromTokenPair(pair: TokenPairResponse): StoredSession = StoredSession(
            accessToken = pair.accessToken,
            refreshToken = pair.refreshToken,
            accessTokenExpiresAt = pair.accessTokenExpiresAt,
            refreshTokenExpiresAt = pair.refreshTokenExpiresAt,
            userId = pair.userId,
            email = pair.email,
            roles = pair.roles,
        )
    }
}

interface CredentialStore {
    fun loadSession(): StoredSession?
    fun saveSession(session: StoredSession)
    fun clearSession()
}

class PasswordSafeCredentialStore : CredentialStore {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val attributes = CredentialAttributes(
        generateServiceName("CreatingJ", "oauth-session"),
        "creatingj-jetbrains-session",
    )

    override fun loadSession(): StoredSession? {
        val raw = PasswordSafe.instance.getPassword(attributes) ?: return null
        if (raw.isBlank()) return null
        return runCatching { json.decodeFromString<StoredSession>(raw) }.getOrNull()
    }

    override fun saveSession(session: StoredSession) {
        val serialized = json.encodeToString(session)
        PasswordSafe.instance.set(attributes, Credentials(session.email, serialized))
    }

    override fun clearSession() {
        PasswordSafe.instance.set(attributes, null)
    }
}

class InMemoryCredentialStore(
    private var session: StoredSession? = null,
) : CredentialStore {
    override fun loadSession(): StoredSession? = session

    override fun saveSession(session: StoredSession) {
        this.session = session
    }

    override fun clearSession() {
        this.session = null
    }
}
