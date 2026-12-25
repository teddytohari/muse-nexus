package id.musenexus.adapters.http

import okio.Buffer
import okio.BufferedSource

/**
 * Provider-agnostic Server-Sent Event frame emitted on blank-line boundaries.
 */
data class SseEvent(
    val event: String? = null,
    val id: String? = null,
    val data: String
)

data class SseParseSummary(
    val eventCount: Int,
    val hadTrailingIncompleteData: Boolean
)

/**
 * Streaming SSE parser supporting LF, CRLF, standalone CR, arbitrary chunk fragmentation,
 * multi-line `data:` fields (joined with `\n`), comment lines (`:`), `event:`, and `id:`.
 *
 * Intentionally does NOT interpret provider-specific sentinels such as OpenAI's `[DONE]`.
 */
object SseParser {

    private const val LF: Byte = 0x0A
    private const val CR: Byte = 0x0D
    private const val UTF8_BOM: Char = '\uFEFF'

    suspend fun parse(
        source: BufferedSource,
        maxEventBytes: Int = HttpEngineConfig.DEFAULT_MAX_SSE_EVENT_BYTES,
        onEvent: suspend (SseEvent) -> Boolean
    ): SseParseSummary {
        require(maxEventBytes > 0) { "maxEventBytes must be > 0" }

        val lineBuffer = Buffer()
        var pendingCr = false
        var isFirstLine = true
        var stoppedEarly = false

        var eventType: String? = null
        var lastEventId: String? = null
        val dataLines = mutableListOf<String>()
        var accumulatedEventBytes = 0
        var eventCount = 0

        suspend fun processLine(rawLine: String) {
            val line = if (isFirstLine) {
                isFirstLine = false
                if (rawLine.startsWith(UTF8_BOM)) rawLine.substring(1) else rawLine
            } else {
                rawLine
            }

            if (line.isEmpty()) {
                if (dataLines.isNotEmpty()) {
                    val shouldContinue = onEvent(
                        SseEvent(
                            event = eventType,
                            id = lastEventId,
                            data = dataLines.joinToString(separator = "\n")
                        )
                    )
                    eventCount++
                    dataLines.clear()
                    if (!shouldContinue) {
                        stoppedEarly = true
                    }
                }
                eventType = null
                accumulatedEventBytes = 0
                return
            }

            if (line.startsWith(':')) {
                return
            }

            val colonIndex = line.indexOf(':')
            val field: String
            val value: String
            if (colonIndex < 0) {
                field = line
                value = ""
            } else {
                field = line.substring(0, colonIndex)
                val rawValue = line.substring(colonIndex + 1)
                value = if (rawValue.startsWith(' ')) rawValue.substring(1) else rawValue
            }

            when (field) {
                "data" -> {
                    val addedBytes = value.toByteArray(Charsets.UTF_8).size + if (dataLines.isEmpty()) 0 else 1
                    accumulatedEventBytes += addedBytes
                    if (accumulatedEventBytes > maxEventBytes) {
                        throw PayloadLimitExceededException("SSE event exceeded maximum allowed size ($maxEventBytes bytes)")
                    }
                    dataLines.add(value)
                }
                "event" -> {
                    accumulatedEventBytes += value.toByteArray(Charsets.UTF_8).size
                    if (accumulatedEventBytes > maxEventBytes) {
                        throw PayloadLimitExceededException("SSE event exceeded maximum allowed size ($maxEventBytes bytes)")
                    }
                    eventType = value
                }
                "id" -> {
                    if ('\u0000' !in value) {
                        lastEventId = value
                    }
                }
                else -> Unit // ignore "retry" and unknown fields per SSE spec
            }
        }

        while (!stoppedEarly && !source.exhausted()) {
            val b = source.readByte()
            if (pendingCr) {
                pendingCr = false
                if (b == LF) {
                    continue
                }
            }

            if (b == CR) {
                pendingCr = true
                processLine(lineBuffer.readUtf8())
            } else if (b == LF) {
                processLine(lineBuffer.readUtf8())
            } else {
                if (lineBuffer.size + 1 > maxEventBytes) {
                    throw PayloadLimitExceededException("SSE line exceeded maximum allowed size ($maxEventBytes bytes)")
                }
                lineBuffer.writeByte(b.toInt())
            }
        }

        // Handle a final non-empty line lacking a trailing newline.
        if (!stoppedEarly && lineBuffer.size > 0L) {
            processLine(lineBuffer.readUtf8())
        }

        return SseParseSummary(
            eventCount = eventCount,
            hadTrailingIncompleteData = !stoppedEarly && dataLines.isNotEmpty()
        )
    }
}
