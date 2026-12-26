package id.musenexus.domain.security

/**
 * Pure-JVM redaction policy for scrubbing secrets before data enters logs, DB events, or UI errors.
 * Uses linear, bounded regexes to avoid backtracking overhead on mobile devices.
 */
object RedactionPolicy {

    const val REDACTED_MARKER: String = "[REDACTED]"
    private const val MIN_ACTIVE_SECRET_LENGTH: Int = 4

    private val SENSITIVE_HEADERS: Set<String> = setOf(
        "authorization",
        "proxy-authorization",
        "x-api-key",
        "x-goog-api-key",
        "cookie",
        "set-cookie"
    )

    private val HEADER_LINE_REGEX = Regex(
        """(?i)("?(?:authorization|proxy-authorization|x-api-key|x-goog-api-key|cookie|set-cookie)"?\s*[:=]\s*)(?:"[^"\r\n]*"|'[^'\r\n]*'|[^\r\n,;]+)"""
    )

    private val QUERY_PARAM_REGEX = Regex(
        """(?i)([?&](?:key|apikey|api_key|token|access_token|secret|client_secret)=)([^&\s#"']+)"""
    )

    private val BEARER_TOKEN_REGEX = Regex(
        """(?i)(Bearer\s+)[A-Za-z0-9._\-~+/=]{6,}"""
    )

    private val KNOWN_KEY_REGEXES: List<Regex> = listOf(
        Regex("""\bsk-(?:ant|or|proj)-[A-Za-z0-9_\-]{8,}\b"""),
        Regex("""\bsk-[A-Za-z0-9_\-]{12,}\b"""),
        Regex("""\bAIza[0-9A-Za-z_\-]{20,}\b"""),
        Regex("""\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{16,}\b"""),
        Regex("""\bAKIA[0-9A-Z]{16}\b""")
    )

    fun redact(input: String, activeSecrets: Collection<String> = emptyList()): String {
        if (input.isEmpty()) return input

        var result = input
        val normalizedSecrets = activeSecrets
            .map { it.trim() }
            .filter { it.length >= MIN_ACTIVE_SECRET_LENGTH }
            .distinct()
            .sortedByDescending { it.length }

        for (secret in normalizedSecrets) {
            result = result.replace(secret, REDACTED_MARKER)
        }

        result = QUERY_PARAM_REGEX.replace(result) { match ->
            "${match.groupValues[1]}$REDACTED_MARKER"
        }

        result = HEADER_LINE_REGEX.replace(result) { match ->
            "${match.groupValues[1]}$REDACTED_MARKER"
        }

        result = BEARER_TOKEN_REGEX.replace(result) { match ->
            "${match.groupValues[1]}$REDACTED_MARKER"
        }

        for (pattern in KNOWN_KEY_REGEXES) {
            result = pattern.replace(result, REDACTED_MARKER)
        }

        return result
    }

    fun redactHeaders(headers: Map<String, String>): Map<String, String> =
        headers.mapValues { (name, value) ->
            if (name.lowercase() in SENSITIVE_HEADERS) REDACTED_MARKER else redact(value)
        }

    fun redactUrl(url: String, activeSecrets: Collection<String> = emptyList()): String =
        redact(url, activeSecrets)
}
