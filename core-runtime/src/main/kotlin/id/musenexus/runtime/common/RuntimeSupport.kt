package id.musenexus.runtime.common

import id.musenexus.domain.provider.NormalizedProviderError
import id.musenexus.domain.provider.ProviderErrorCategory
import java.util.UUID
import kotlin.math.min

fun interface RuntimeClock {
    fun nowEpochMs(): Long
}

object SystemRuntimeClock : RuntimeClock {
    override fun nowEpochMs(): Long = System.currentTimeMillis()
}

fun interface IdGenerator {
    fun nextId(prefix: String): String
}

object UuidIdGenerator : IdGenerator {
    override fun nextId(prefix: String): String {
        val cleanPrefix = prefix.trim().ifEmpty { "id" }
        return "${cleanPrefix}_${UUID.randomUUID()}"
    }
}

/**
 * Controlled retry policy for transient provider errors prior to receiving any partial output.
 *
 * Security & cost-safety invariants:
 * - Permanent errors (`AUTHENTICATION`, `AUTHORIZATION`, `INVALID_REQUEST`, `MODEL_NOT_FOUND`,
 *   `CONTEXT_EXCEEDED`, `PARSE_ERROR`, `CANCELED`, `UNKNOWN`) are NEVER retried.
 * - Mid-stream failures after output chunks were emitted are NEVER retried automatically.
 * - `TIMEOUT` and `NETWORK_UNAVAILABLE` default to `false` to prevent silent duplicate billing
 *   when a request may already have reached the provider.
 */
data class RetryPolicy(
    val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    val retryOnRateLimit: Boolean = true,
    val retryOnServerError: Boolean = true,
    val retryOnTimeout: Boolean = false,
    val retryOnNetworkUnavailable: Boolean = false,
    val baseBackoffMs: Long = DEFAULT_BASE_BACKOFF_MS,
    val maxBackoffMs: Long = DEFAULT_MAX_BACKOFF_MS
) {
    init {
        require(maxAttempts in 1..MAX_ALLOWED_ATTEMPTS) {
            "maxAttempts must be within 1..$MAX_ALLOWED_ATTEMPTS"
        }
        require(baseBackoffMs >= 0L) { "baseBackoffMs must be >= 0" }
        require(maxBackoffMs >= baseBackoffMs) { "maxBackoffMs must be >= baseBackoffMs" }
    }

    fun shouldRetry(
        error: NormalizedProviderError,
        attemptNumber: Int,
        hasReceivedAnyOutput: Boolean
    ): Boolean {
        if (attemptNumber >= maxAttempts) return false
        if (hasReceivedAnyOutput) return false
        if (!error.retryable) return false

        return when (error.category) {
            ProviderErrorCategory.RATE_LIMITED -> {
                if (!retryOnRateLimit) return false
                val retryAfterMs = error.retryAfterSeconds?.times(1000L)
                retryAfterMs == null || retryAfterMs <= maxBackoffMs
            }
            ProviderErrorCategory.SERVER_ERROR -> retryOnServerError
            ProviderErrorCategory.TIMEOUT -> retryOnTimeout
            ProviderErrorCategory.NETWORK_UNAVAILABLE -> retryOnNetworkUnavailable
            ProviderErrorCategory.AUTHENTICATION,
            ProviderErrorCategory.AUTHORIZATION,
            ProviderErrorCategory.INVALID_REQUEST,
            ProviderErrorCategory.MODEL_NOT_FOUND,
            ProviderErrorCategory.CONTEXT_EXCEEDED,
            ProviderErrorCategory.PARSE_ERROR,
            ProviderErrorCategory.CANCELED,
            ProviderErrorCategory.UNKNOWN -> false
        }
    }

    fun computeBackoffMs(error: NormalizedProviderError, attemptNumber: Int): Long {
        val retryAfterMs = error.retryAfterSeconds?.times(1000L)
        if (retryAfterMs != null) {
            return retryAfterMs.coerceIn(0L, maxBackoffMs)
        }
        val shift = (attemptNumber - 1).coerceIn(0, 10)
        val exp = baseBackoffMs * (1L shl shift)
        return min(exp, maxBackoffMs)
    }

    companion object {
        const val DEFAULT_MAX_ATTEMPTS: Int = 2
        const val MAX_ALLOWED_ATTEMPTS: Int = 4
        const val DEFAULT_BASE_BACKOFF_MS: Long = 250L
        const val DEFAULT_MAX_BACKOFF_MS: Long = 5_000L

        val NO_RETRY: RetryPolicy = RetryPolicy(maxAttempts = 1)
        val CONTROLLED_DEFAULT: RetryPolicy = RetryPolicy()
    }
}

/**
 * Memory-bounded text accumulator protecting 6 GB RAM devices against unbounded response accumulation.
 */
internal class BoundedTextAccumulator(
    private val maxChars: Int = DEFAULT_MAX_PERSISTED_CHARS
) {
    init {
        require(maxChars >= 1) { "maxChars must be >= 1" }
    }

    private val builder = StringBuilder()
    var wasTruncated: Boolean = false
        private set

    val length: Int
        get() = builder.length

    fun append(chunk: String) {
        if (chunk.isEmpty()) return
        val remaining = maxChars - builder.length
        if (remaining <= 0) {
            wasTruncated = true
            return
        }
        if (chunk.length <= remaining) {
            builder.append(chunk)
        } else {
            var end = remaining
            if (end > 0 && Character.isHighSurrogate(chunk[end - 1])) {
                end -= 1
            }
            if (end > 0) {
                builder.append(chunk, 0, end)
            }
            wasTruncated = true
        }
    }

    fun snapshot(): String = builder.toString()

    fun clear() {
        builder.setLength(0)
        builder.trimToSize()
    }

    companion object {
        const val DEFAULT_MAX_PERSISTED_CHARS: Int = 262_144
    }
}
