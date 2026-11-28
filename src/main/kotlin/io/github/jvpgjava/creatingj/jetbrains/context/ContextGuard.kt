package io.github.jvpgjava.creatingj.jetbrains.context

import io.github.jvpgjava.creatingj.jetbrains.diagnostics.SecretRedactor
import java.nio.charset.StandardCharsets
import java.nio.file.Path

data class ContextDiagnostic(
    val line: Int,
    val severity: String,
    val message: String,
)

data class SanitizedSnippet(
    val content: String,
    val truncated: Boolean,
    val redacted: Boolean,
)

class ContextGuardException(
    val code: String,
    override val message: String,
) : RuntimeException(message)

object ContextGuard {
    private val blockedExactNames = setOf(
        ".env",
        "id_rsa",
        "id_ed25519",
        "id_ecdsa",
        ".npmrc",
        ".pypirc",
        ".netrc",
        "credentials.json",
        "secrets.json",
        "secrets.yaml",
        "secrets.yml",
        "service-account.json",
    )

    private val blockedExtensions = setOf(
        ".pem",
        ".key",
        ".p12",
        ".pfx",
        ".jks",
        ".keystore",
        ".kdbx",
        ".tfstate",
    )

    fun isSensitivePath(relativePath: String): Boolean {
        val normalized = relativePath.replace('\\', '/').trimStart('/').lowercase()
        if (normalized.isEmpty()) return true
        val segments = normalized.split('/')
        val fileName = segments.last()

        if (normalized == ".git/config" || normalized.startsWith(".git/")) return true
        if (fileName in blockedExactNames) return true
        if (fileName.startsWith(".env.")) return true
        if (blockedExtensions.any { fileName.endsWith(it) }) return true
        if (fileName.contains("secret") || fileName.contains("credential")) return true
        if (fileName.matches(Regex("^application-(prod|production|secret).*\\.(yml|yaml|properties)$"))) return true
        return false
    }

    fun normalizeRelativePath(workspaceRoot: Path, candidate: Path): String {
        val absRoot = workspaceRoot.toAbsolutePath().normalize()
        val absCandidate = candidate.toAbsolutePath().normalize()
        if (!absCandidate.startsWith(absRoot)) {
            throw ContextGuardException(
                "OUTSIDE_WORKSPACE",
                "Arquivo fora do diretório raiz do workspace não pode ser coletado.",
            )
        }
        val rel = absRoot.relativize(absCandidate).toString().replace('\\', '/')
        if (rel.isBlank() || rel.startsWith("..") || rel.contains("/../")) {
            throw ContextGuardException("PATH_TRAVERSAL", "Caminho inválido fora do workspace.")
        }
        if (isSensitivePath(rel)) {
            throw ContextGuardException(
                "SENSITIVE_FILE_BLOCKED",
                "Arquivo sensível bloqueado pela política de segurança ($rel).",
            )
        }
        return rel
    }

    fun sanitizeAndTruncate(rawContent: String, maxBytes: Int): SanitizedSnippet {
        val safeMax = maxBytes.coerceIn(512, 262_144)
        val redacted = SecretRedactor.redact(rawContent)
        val wasRedacted = redacted != rawContent
        val bytes = redacted.toByteArray(StandardCharsets.UTF_8)
        if (bytes.size <= safeMax) {
            return SanitizedSnippet(content = redacted, truncated = false, redacted = wasRedacted)
        }

        var end = safeMax
        while (end > 0 && (bytes[end].toInt() and 0xC0) == 0x80) {
            end--
        }
        val clipped = String(bytes, 0, end, StandardCharsets.UTF_8)
        return SanitizedSnippet(
            content = "$clipped\n/* [contexto truncado ao limite configurado de $safeMax bytes] */",
            truncated = true,
            redacted = wasRedacted,
        )
    }

    fun formatContextBlock(
        relativePath: String,
        language: String,
        startLine: Int?,
        endLine: Int?,
        snippet: SanitizedSnippet,
        diagnostics: List<ContextDiagnostic> = emptyList(),
    ): String {
        val rangeInfo = if (startLine != null && endLine != null) " (linhas $startLine–$endLine)" else ""
        val sb = StringBuilder()
        sb.appendLine("Contexto do editor JetBrains:")
        sb.appendLine("Arquivo: `$relativePath`$rangeInfo")
        if (diagnostics.isNotEmpty()) {
            sb.appendLine("Diagnósticos:")
            diagnostics.take(25).forEach { diag ->
                val cleanMsg = SecretRedactor.redact(diag.message).replace('\n', ' ').trim()
                sb.appendLine("- [L${diag.line}] ${diag.severity}: $cleanMsg")
            }
        }
        sb.appendLine("```$language")
        sb.appendLine(snippet.content)
        sb.append("```")
        return sb.toString()
    }
}
