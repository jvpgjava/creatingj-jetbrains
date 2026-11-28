package io.github.jvpgjava.creatingj.jetbrains.tools

import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.security.MessageDigest

enum class CommandDecision {
    REQUIRE_APPROVAL,
    BLOCK,
}

data class CommandPolicyResult(
    val decision: CommandDecision,
    val reason: String,
    val normalizedCommand: String,
    val approvalHash: String,
)

object CommandPolicy {
    private const val MAX_COMMAND_LENGTH = 1000

    private val forbiddenOperators = listOf("&&", "||", ";", "|", "`", "$(", ">", "<")

    private val forbiddenPatterns = listOf(
        Regex("""\brm\s+-[a-zA-Z]*[rf][a-zA-Z]*\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(del|erase)\s+/[fqs]\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(rmdir|rd)\s+/s\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(mkfs|dd\s+if=|format\s+[a-z]:|shutdown|reboot)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(sudo|su|doas|runas)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bchmod\s+777\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(curl|wget|invoke-webrequest|iwr|nc|netcat|ncat|ssh|scp|sftp)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bpowershell(\.exe)?\s+.*(-enc|-encodedcommand)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bgit\s+push\s+.*(--force|-f)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bgit\s+reset\s+--hard\b""", RegexOption.IGNORE_CASE),
        Regex("""\breg\s+(delete|add)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(printenv|env)\s*$""", RegexOption.IGNORE_CASE),
        Regex("""\.(env|pem|key|p12|pfx|kdbx)\b""", RegexOption.IGNORE_CASE),
    )

    fun evaluate(workspaceRoot: Path, rawCommand: String): CommandPolicyResult {
        val trimmed = rawCommand.trim()
        val hash = approvalHash(workspaceRoot, trimmed)

        if (trimmed.isEmpty()) {
            return CommandPolicyResult(CommandDecision.BLOCK, "Comando vazio bloqueado.", trimmed, hash)
        }
        if (trimmed.length > MAX_COMMAND_LENGTH) {
            return CommandPolicyResult(CommandDecision.BLOCK, "Comando excede o tamanho máximo seguro.", trimmed, hash)
        }
        if (trimmed.any { it == '\n' || it == '\r' || it == '\u0000' }) {
            return CommandPolicyResult(CommandDecision.BLOCK, "Caracteres de controle ou múltiplas linhas não são permitidos.", trimmed, hash)
        }

        val operator = forbiddenOperators.firstOrNull { trimmed.contains(it) }
        if (operator != null) {
            return CommandPolicyResult(
                CommandDecision.BLOCK,
                "Encadeamento, redirecionamento ou substituição de shell ('$operator') bloqueado pela política.",
                trimmed,
                hash,
            )
        }

        val matchedPattern = forbiddenPatterns.firstOrNull { it.containsMatchIn(trimmed) }
        if (matchedPattern != null) {
            return CommandPolicyResult(
                CommandDecision.BLOCK,
                "Comando bloqueado por regra determinística de segurança (destrutivo, privilégio elevado ou exfiltração).",
                trimmed,
                hash,
            )
        }

        return CommandPolicyResult(
            CommandDecision.REQUIRE_APPROVAL,
            "Comando elegível somente mediante aprovação explícita do usuário.",
            trimmed,
            hash,
        )
    }

    fun approvalHash(workspaceRoot: Path, normalizedCommand: String): String {
        val canonical = "${workspaceRoot.toAbsolutePath().normalize()}::$normalizedCommand"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
