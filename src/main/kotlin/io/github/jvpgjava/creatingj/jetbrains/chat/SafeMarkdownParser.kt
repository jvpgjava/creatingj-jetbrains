package io.github.jvpgjava.creatingj.jetbrains.chat

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class BulletList(val items: List<String>) : MarkdownBlock
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock
}

object SafeMarkdownParser {
    private val headingRegex = Regex("^(#{1,6})\\s+(.+)$")
    private val bulletRegex = Regex("^\\s*[-*+]\\s+(.+)$")

    fun parse(markdown: String): List<MarkdownBlock> {
        if (markdown.isEmpty()) return emptyList()
        val lines = markdown.replace("\r\n", "\n").split("\n")
        val blocks = mutableListOf<MarkdownBlock>()
        val paragraphBuf = mutableListOf<String>()
        val bulletBuf = mutableListOf<String>()

        fun flushParagraph() {
            if (paragraphBuf.isNotEmpty()) {
                blocks.add(MarkdownBlock.Paragraph(sanitizeInlineText(paragraphBuf.joinToString("\n"))))
                paragraphBuf.clear()
            }
        }

        fun flushBullets() {
            if (bulletBuf.isNotEmpty()) {
                blocks.add(MarkdownBlock.BulletList(bulletBuf.toList()))
                bulletBuf.clear()
            }
        }

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trimStart()

            if (trimmed.startsWith("```")) {
                flushParagraph()
                flushBullets()
                val lang = trimmed.removePrefix("```").trim().take(32)
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trimStart().startsWith("```")) {
                    codeLines.add(lines[i])
                    i++
                }
                blocks.add(MarkdownBlock.CodeBlock(language = lang, code = codeLines.joinToString("\n")))
                i++
                continue
            }

            if (line.isBlank()) {
                flushParagraph()
                flushBullets()
                i++
                continue
            }

            val headingMatch = headingRegex.matchEntire(trimmed)
            if (headingMatch != null) {
                flushParagraph()
                flushBullets()
                val level = headingMatch.groupValues[1].length
                val text = sanitizeInlineText(headingMatch.groupValues[2].trim())
                blocks.add(MarkdownBlock.Heading(level, text))
                i++
                continue
            }

            val bulletMatch = bulletRegex.matchEntire(line)
            if (bulletMatch != null) {
                flushParagraph()
                bulletBuf.add(sanitizeInlineText(bulletMatch.groupValues[1].trim()))
                i++
                continue
            }

            flushBullets()
            paragraphBuf.add(line)
            i++
        }

        flushParagraph()
        flushBullets()
        return blocks
    }

    fun sanitizeInlineText(raw: String): String {
        return raw
            .replace(Regex("`([^`]+)`"), "$1")
            .replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
            .replace(Regex("__([^_]+)__"), "$1")
            .replace(Regex("\\[([^\\]]+)]\\((javascript:|data:|vbscript:)[^)]*\\)", RegexOption.IGNORE_CASE), "$1")
    }
}
