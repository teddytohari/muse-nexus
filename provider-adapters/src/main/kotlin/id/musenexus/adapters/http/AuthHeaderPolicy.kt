package id.musenexus.adapters.http

import id.musenexus.domain.provider.AuthScheme
import id.musenexus.domain.provider.ProviderConfig

internal data class AuthHeader(
    val name: String,
    val value: String
)

/**
 * Builds provider authentication strictly as HTTP headers (never query parameters or URLs).
 * Rejects control characters / CRLF to prevent header injection.
 */
internal object AuthHeaderPolicy {

    private val STANDARD_SENSITIVE_HEADERS: Set<String> = setOf(
        "authorization",
        "proxy-authorization",
        "x-api-key",
        "x-goog-api-key",
        "cookie",
        "set-cookie"
    )

    fun sensitiveHeaderNames(config: ProviderConfig): Set<String> {
        val custom = config.customAuthHeaderName?.lowercase()
        return if (custom != null) STANDARD_SENSITIVE_HEADERS + custom else STANDARD_SENSITIVE_HEADERS
    }

    fun buildHeader(config: ProviderConfig, secretChars: CharArray?): AuthHeader? {
        if (config.authScheme == AuthScheme.NONE_LOCAL) {
            return null
        }

        if (secretChars == null || secretChars.isEmpty() || secretChars.all { it.isWhitespace() }) {
            throw MissingCredentialException("API key is required for ${config.adapterType}")
        }

        for (ch in secretChars) {
            if (ch == '\r' || ch == '\n' || ch == '\u0000') {
                throw InvalidCredentialException("API key contains disallowed control characters")
            }
        }

        val rawValue = String(secretChars)
        return when (config.authScheme) {
            AuthScheme.BEARER_TOKEN -> AuthHeader("Authorization", "Bearer $rawValue")
            AuthScheme.X_API_KEY_HEADER -> AuthHeader("x-api-key", rawValue)
            AuthScheme.GEMINI_API_KEY_HEADER -> AuthHeader("x-goog-api-key", rawValue)
            AuthScheme.CUSTOM_HEADER -> {
                val headerName = config.customAuthHeaderName
                    ?: throw InvalidCredentialException("Custom auth header name is missing")
                AuthHeader(headerName, rawValue)
            }
            AuthScheme.NONE_LOCAL -> null
        }
    }
}

internal class MissingCredentialException(message: String) : RuntimeException(message)
internal class InvalidCredentialException(message: String) : RuntimeException(message)
