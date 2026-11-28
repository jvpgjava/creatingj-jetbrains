package io.github.jvpgjava.creatingj.jetbrains

import io.github.jvpgjava.creatingj.jetbrains.context.ContextDiagnostic
import io.github.jvpgjava.creatingj.jetbrains.context.ContextGuard
import io.github.jvpgjava.creatingj.jetbrains.context.ContextGuardException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets
import java.nio.file.Path

class F3ContextTest {
    @Test
    fun blocksSensitiveSecretAndEnvPathsWhileAllowingSourceCode() {
        val blocked = listOf(
            ".env",
            ".env.local",
            "config/.env.production",
            "certs/server.pem",
            "keys/private.key",
            "ssh/id_rsa",
            "aws/credentials.json",
            "src/main/resources/application-prod.yml",
            ".git/config",
        )
        blocked.forEach { path ->
            assertTrue(ContextGuard.isSensitivePath(path), "Esperava bloquear $path")
        }

        val allowed = listOf(
            "src/main/kotlin/App.kt",
            "src/main/resources/application.yml",
            "build.gradle.kts",
            "README.md",
        )
        allowed.forEach { path ->
            assertFalse(ContextGuard.isSensitivePath(path), "Não deveria bloquear $path")
        }
    }

    @Test
    fun blocksPathTraversalOutsideWorkspace(@TempDir tempDir: Path) {
        val workspace = tempDir.resolve("repo")
        val inside = workspace.resolve("src/Main.kt")
        val outside = tempDir.resolve("outside.txt")
        val envFile = workspace.resolve(".env.local")

        assertEquals("src/Main.kt", ContextGuard.normalizeRelativePath(workspace, inside))

        val outsideErr = assertThrows(ContextGuardException::class.java) {
            ContextGuard.normalizeRelativePath(workspace, outside)
        }
        assertEquals("OUTSIDE_WORKSPACE", outsideErr.code)

        val envErr = assertThrows(ContextGuardException::class.java) {
            ContextGuard.normalizeRelativePath(workspace, envFile)
        }
        assertEquals("SENSITIVE_FILE_BLOCKED", envErr.code)
    }

    @Test
    fun redactsSecretsAndTruncatesUtf8Cleanly() {
        val longText = "val token = \"Bearer tok_super_secret_1234567890\"\n" + "ação ".repeat(500)
        val snippet = ContextGuard.sanitizeAndTruncate(longText, maxBytes = 600)

        assertTrue(snippet.redacted)
        assertTrue(snippet.truncated)
        assertFalse(snippet.content.contains("tok_super_secret_1234567890"))
        assertTrue(snippet.content.contains("[REDACTED]"))
        assertFalse(snippet.content.contains('\uFFFD'))
        val bodyBeforeNotice = snippet.content.substringBefore("\n/* [contexto truncado")
        assertTrue(bodyBeforeNotice.toByteArray(StandardCharsets.UTF_8).size <= 600)
    }

    @Test
    fun formatsContextBlockWithDiagnosticsAndRedaction() {
        val snippet = ContextGuard.sanitizeAndTruncate("fun main() = println(\"ok\")", 4096)
        val block = ContextGuard.formatContextBlock(
            relativePath = "src/Main.kt",
            language = "kt",
            startLine = 1,
            endLine = 1,
            snippet = snippet,
            diagnostics = listOf(
                ContextDiagnostic(1, "ERROR", "Unresolved reference: api_key=sk-1234567890abcdef123456"),
            ),
        )
        assertTrue(block.contains("Arquivo: `src/Main.kt` (linhas 1–1)"))
        assertTrue(block.contains("[L1] ERROR:"))
        assertFalse(block.contains("sk-1234567890abcdef123456"))
        assertTrue(block.contains("```kt"))
    }
}
