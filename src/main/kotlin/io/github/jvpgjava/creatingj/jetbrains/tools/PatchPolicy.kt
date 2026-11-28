package io.github.jvpgjava.creatingj.jetbrains.tools

import io.github.jvpgjava.creatingj.jetbrains.context.ContextGuard
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.security.MessageDigest

enum class PatchDecision {
    ALLOW,
    REQUIRE_EXPLICIT_APPROVAL,
    BLOCK,
}

data class PatchProposal(
    val relativePath: String,
    val proposedContent: String,
    val expectedOriginalSha256: String? = null,
    val rationale: String? = null,
)

data class PatchPolicyResult(
    val decision: PatchDecision,
    val reason: String,
)

class PatchException(
    val code: String,
    override val message: String,
) : RuntimeException(message)

object PatchPolicy {
    private const val MAX_PATCH_BYTES = 1_048_576

    private val protectedExactNames = setOf(
        "jenkinsfile",
        "pom.xml",
        "build.gradle",
        "build.gradle.kts",
        "settings.gradle",
        "settings.gradle.kts",
        "gradle.properties",
        "package.json",
        "package-lock.json",
        "cargo.toml",
        "cargo.lock",
        "dockerfile",
    )

    private val protectedScriptExtensions = setOf(
        ".sh",
        ".bash",
        ".zsh",
        ".ps1",
        ".bat",
        ".cmd",
    )

    fun evaluate(workspaceRoot: Path, proposal: PatchProposal): PatchPolicyResult {
        val rawPath = proposal.relativePath.replace('\\', '/').trim()
        if (rawPath.isEmpty() || rawPath.startsWith("/") || rawPath.contains("..")) {
            return PatchPolicyResult(PatchDecision.BLOCK, "Caminho de patch inválido ou com traversal.")
        }

        val absRoot = workspaceRoot.toAbsolutePath().normalize()
        val resolved = absRoot.resolve(rawPath).normalize()
        if (!resolved.startsWith(absRoot)) {
            return PatchPolicyResult(PatchDecision.BLOCK, "Escrita fora da raiz do workspace bloqueada.")
        }

        val normalizedRel = absRoot.relativize(resolved).toString().replace('\\', '/')
        if (ContextGuard.isSensitivePath(normalizedRel)) {
            return PatchPolicyResult(
                PatchDecision.BLOCK,
                "Escrita em arquivo sensível bloqueada pela política ($normalizedRel).",
            )
        }

        if (proposal.proposedContent.toByteArray(StandardCharsets.UTF_8).size > MAX_PATCH_BYTES) {
            return PatchPolicyResult(PatchDecision.BLOCK, "Patch excede o limite de segurança de 1 MB.")
        }

        val lower = normalizedRel.lowercase()
        val fileName = lower.substringAfterLast('/')
        val isProtected = fileName in protectedExactNames ||
            fileName.startsWith("dockerfile.") ||
            fileName.startsWith("docker-compose") ||
            lower.startsWith(".github/workflows/") ||
            lower.startsWith(".idea/") ||
            lower.startsWith(".vscode/") ||
            protectedScriptExtensions.any { fileName.endsWith(it) }

        if (isProtected) {
            return PatchPolicyResult(
                PatchDecision.REQUIRE_EXPLICIT_APPROVAL,
                "Arquivo de build, CI ou script protegido exige confirmação reforçada ($normalizedRel).",
            )
        }

        return PatchPolicyResult(PatchDecision.ALLOW, "Arquivo elegível para revisão em Diff nativo.")
    }

    fun sha256Hex(content: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(content.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun verifyNoConflict(currentContent: String?, expectedSha256: String?) {
        if (expectedSha256.isNullOrBlank()) return
        val actual = sha256Hex(currentContent.orEmpty())
        if (!actual.equals(expectedSha256.trim(), ignoreCase = true)) {
            throw PatchException(
                "PATCH_CONFLICT",
                "O arquivo foi modificado desde a geração da proposta (SHA-256 divergente). Gere o patch novamente.",
            )
        }
    }

    fun buildUnifiedSummary(relativePath: String, before: String, after: String, maxLines: Int = 40): String {
        val oldLines = before.replace("\r\n", "\n").lines()
        val newLines = after.replace("\r\n", "\n").lines()
        val out = mutableListOf("--- a/$relativePath", "+++ b/$relativePath")
        val limit = maxOf(oldLines.size, newLines.size)
        for (i in 0 until limit) {
            val oldLine = oldLines.getOrNull(i)
            val newLine = newLines.getOrNull(i)
            if (oldLine != newLine) {
                if (oldLine != null) out.add("- $oldLine")
                if (newLine != null) out.add("+ $newLine")
            }
            if (out.size >= maxLines) {
                out.add("... (diff resumido)")
                break
            }
        }
        return out.joinToString("\n")
    }
}
