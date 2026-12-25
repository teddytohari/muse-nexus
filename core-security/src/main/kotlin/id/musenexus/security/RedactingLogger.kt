package id.musenexus.security

import android.util.Log
import id.musenexus.domain.security.RedactionPolicy

/**
 * Logging wrapper that always passes messages through [RedactionPolicy] before emitting.
 */
class RedactingLogger(
    private val sink: (level: Int, tag: String, message: String) -> Unit = { level, tag, msg ->
        Log.println(level, tag, msg)
    }
) {
    fun d(tag: String, message: String, activeSecrets: Collection<String> = emptyList()) {
        sink(Log.DEBUG, tag, RedactionPolicy.redact(message, activeSecrets))
    }

    fun i(tag: String, message: String, activeSecrets: Collection<String> = emptyList()) {
        sink(Log.INFO, tag, RedactionPolicy.redact(message, activeSecrets))
    }

    fun w(tag: String, message: String, activeSecrets: Collection<String> = emptyList()) {
        sink(Log.WARN, tag, RedactionPolicy.redact(message, activeSecrets))
    }

    fun e(
        tag: String,
        message: String,
        throwable: Throwable? = null,
        activeSecrets: Collection<String> = emptyList()
    ) {
        val base = RedactionPolicy.redact(message, activeSecrets)
        val combined = if (throwable != null) {
            val detail = RedactionPolicy.redact(
                throwable.message ?: throwable::class.simpleName.orEmpty(),
                activeSecrets
            )
            "$base | cause=${throwable::class.simpleName}: $detail"
        } else {
            base
        }
        sink(Log.ERROR, tag, combined)
    }
}
