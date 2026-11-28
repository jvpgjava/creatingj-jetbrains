package io.github.jvpgjava.creatingj.jetbrains.diagnostics

object SecretRedactor {
    private val patterns: List<Regex> = listOf(
        Regex("""(?i)(authorization\s*:\s*bearer\s+)[A-Za-z0-9._\-~+/]+=*"""),
        Regex("""(?i)(bearer\s+)[A-Za-z0-9._\-~+/]{12,}=*"""),
        Regex("""(?i)(x-device-token\s*:\s*)[A-Za-z0-9._\-~+/]{8,}=*"""),
        Regex("""(?i)((?:api[_-]?key|access[_-]?token|refresh[_-]?token|device[_-]?token|secret|password|passwd|token)\s*[:=]\s*['"]?)[^\s'",;]{6,}"""),
        Regex("""\bcrj_[A-Za-z0-9_-]{12,}\b"""),
        Regex("""\bsk-[A-Za-z0-9_-]{16,}\b"""),
        Regex("""\bghp_[A-Za-z0-9]{20,}\b"""),
        Regex("""\bAKIA[0-9A-Z]{16}\b"""),
        Regex("""-----BEGIN [A-Z ]*PRIVATE KEY-----[\s\S]*?-----END [A-Z ]*PRIVATE KEY-----"""),
    )

    fun redact(input: String): String {
        var output = input
        for (regex in patterns) {
            output = regex.replace(output) { match ->
                val prefix = match.groups[1]?.value
                if (prefix != null && match.value.startsWith(prefix) && prefix.length < match.value.length) {
                    "${prefix}[REDACTED]"
                } else {
                    "[REDACTED]"
                }
            }
        }
        return output
    }

    fun containsSecret(input: String): Boolean = patterns.any { it.containsMatchIn(input) }
}
