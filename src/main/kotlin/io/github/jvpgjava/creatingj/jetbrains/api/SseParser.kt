package io.github.jvpgjava.creatingj.jetbrains.api

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean

data class SseFrame(
    val event: String,
    val data: String,
    val id: String? = null,
)

object SseParser {
    fun parseBlock(block: String): SseFrame? {
        var event = "message"
        var id: String? = null
        val dataLines = mutableListOf<String>()

        for (rawLine in block.split('\n')) {
            val line = rawLine.trimEnd('\r')
            if (line.isEmpty() || line.startsWith(':')) {
                continue
            }
            when {
                line.startsWith("event:") -> event = line.substring(6).trim().ifEmpty { "message" }
                line.startsWith("data:") -> {
                    val value = line.substring(5)
                    dataLines.add(if (value.startsWith(' ')) value.substring(1) else value)
                }
                line.startsWith("id:") -> id = line.substring(3).trim()
            }
        }

        if (dataLines.isEmpty() && event == "message" && id == null) {
            return null
        }
        return SseFrame(event = event, data = dataLines.joinToString("\n"), id = id)
    }

    fun consumeStream(
        inputStream: InputStream,
        cancelled: AtomicBoolean,
        onFrame: (SseFrame) -> Unit,
    ) {
        BufferedReader(InputStreamReader(inputStream, StandardCharsets.UTF_8)).use { reader ->
            val block = StringBuilder()
            while (!cancelled.get()) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) {
                    if (block.isNotEmpty()) {
                        parseBlock(block.toString())?.let(onFrame)
                        block.setLength(0)
                    }
                } else {
                    if (block.isNotEmpty()) {
                        block.append('\n')
                    }
                    block.append(line)
                }
            }
            if (!cancelled.get() && block.isNotEmpty()) {
                parseBlock(block.toString())?.let(onFrame)
            }
        }
    }
}
