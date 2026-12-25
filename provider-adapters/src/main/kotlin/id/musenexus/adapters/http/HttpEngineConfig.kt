package id.musenexus.adapters.http

/**
 * Shared limits and configuration for the reusable provider HTTP engine.
 * Bounds are chosen to protect memory and UI responsiveness on 6 GB RAM Android devices.
 */
data class HttpEngineConfig(
    val maxRequestBytes: Int = DEFAULT_MAX_REQUEST_BYTES,
    val maxResponseBytes: Int = DEFAULT_MAX_RESPONSE_BYTES,
    val maxErrorBodyBytes: Int = DEFAULT_MAX_ERROR_BODY_BYTES,
    val maxSseEventBytes: Int = DEFAULT_MAX_SSE_EVENT_BYTES,
    val maxRedirects: Int = DEFAULT_MAX_REDIRECTS,
    val writeTimeoutMs: Long = DEFAULT_WRITE_TIMEOUT_MS,
    val maxModelListPages: Int = DEFAULT_MAX_MODEL_LIST_PAGES,
    val allowedRedirectHosts: Set<String> = emptySet(),
    val diagnosticLogger: DiagnosticLogger = NoOpDiagnosticLogger
) {
    init {
        require(maxRequestBytes > 0) { "maxRequestBytes must be > 0" }
        require(maxResponseBytes > 0) { "maxResponseBytes must be > 0" }
        require(maxErrorBodyBytes > 0) { "maxErrorBodyBytes must be > 0" }
        require(maxSseEventBytes > 0) { "maxSseEventBytes must be > 0" }
        require(maxRedirects in 0..10) { "maxRedirects must be within 0..10" }
        require(writeTimeoutMs >= 1_000L) { "writeTimeoutMs must be >= 1000" }
        require(maxModelListPages in 1..50) { "maxModelListPages must be within 1..50" }
    }

    companion object {
        const val DEFAULT_MAX_REQUEST_BYTES: Int = 1_048_576 // 1 MiB
        const val DEFAULT_MAX_RESPONSE_BYTES: Int = 4_194_304 // 4 MiB
        const val DEFAULT_MAX_ERROR_BODY_BYTES: Int = 65_536 // 64 KiB
        const val DEFAULT_MAX_SSE_EVENT_BYTES: Int = 1_048_576 // 1 MiB
        const val DEFAULT_MAX_REDIRECTS: Int = 3
        const val DEFAULT_WRITE_TIMEOUT_MS: Long = 30_000L
        const val DEFAULT_MAX_MODEL_LIST_PAGES: Int = 10
    }
}

enum class LogLevel {
    DEBUG,
    INFO,
    WARN,
    ERROR
}

fun interface DiagnosticLogger {
    fun log(level: LogLevel, message: String)
}

object NoOpDiagnosticLogger : DiagnosticLogger {
    override fun log(level: LogLevel, message: String) = Unit
}

class PayloadLimitExceededException(message: String) : RuntimeException(message)
