package id.musenexus.adapters.http

import id.musenexus.domain.security.UrlSafetyPolicy
import okhttp3.HttpUrl

internal sealed interface RedirectDecision {
    data class Follow(
        val targetUrl: HttpUrl,
        val preserveMethodAndBody: Boolean,
        val includeAuthHeaders: Boolean
    ) : RedirectDecision

    data class Block(val reason: String) : RedirectDecision
}

/**
 * Explicit redirect policy applied with OkHttp auto-redirect disabled.
 *
 * Security invariants:
 * - Never downgrades HTTPS to HTTP.
 * - Never forwards Authorization or API key headers to a different origin (scheme/host/port).
 * - Blocks redirects to any host outside the original origin unless explicitly allowlisted.
 * - Rejects redirects whose Location embeds user credentials or sensitive query parameters.
 */
internal object SafeRedirectPolicy {

    private val REDIRECT_STATUS_CODES = setOf(301, 302, 303, 307, 308)
    private val FORBIDDEN_QUERY_PARAMS = setOf(
        "key",
        "api_key",
        "apikey",
        "token",
        "access_token",
        "secret",
        "client_secret"
    )

    fun isRedirectStatus(statusCode: Int): Boolean = statusCode in REDIRECT_STATUS_CODES

    fun evaluate(
        originUrl: HttpUrl,
        currentUrl: HttpUrl,
        statusCode: Int,
        locationHeader: String?,
        method: String,
        allowCleartextLocal: Boolean,
        allowedRedirectHosts: Set<String>
    ): RedirectDecision {
        if (locationHeader.isNullOrBlank()) {
            return RedirectDecision.Block("Redirect response missing Location header")
        }

        val targetUrl = currentUrl.resolve(locationHeader)
            ?: return RedirectDecision.Block("Redirect Location header is not a valid URL")

        if (targetUrl.username.isNotEmpty() || targetUrl.password.isNotEmpty()) {
            return RedirectDecision.Block("Redirect URL contains embedded credentials")
        }

        if (targetUrl.queryParameterNames.any { it.lowercase() in FORBIDDEN_QUERY_PARAMS }) {
            return RedirectDecision.Block("Redirect URL contains disallowed credential query parameter")
        }

        if (originUrl.isHttps && !targetUrl.isHttps) {
            return RedirectDecision.Block("HTTPS-to-HTTP redirect downgrade is blocked")
        }

        if (!targetUrl.isHttps) {
            if (!allowCleartextLocal || !UrlSafetyPolicy.isLocalCleartextHost(targetUrl.host)) {
                return RedirectDecision.Block("Cleartext redirect target is not allowed")
            }
        }

        val sameOrigin = isSameOrigin(originUrl, targetUrl)
        val allowlistedHost = allowedRedirectHosts.any { it.equals(targetUrl.host, ignoreCase = true) }

        if (!sameOrigin && !allowlistedHost) {
            return RedirectDecision.Block("Redirect to disallowed host blocked")
        }

        val preserveMethodAndBody = when (statusCode) {
            307, 308 -> true
            301, 302, 303 -> method.equals("GET", ignoreCase = true) || method.equals("HEAD", ignoreCase = true)
            else -> return RedirectDecision.Block("Unsupported redirect status $statusCode")
        }

        if (!preserveMethodAndBody) {
            return RedirectDecision.Block("Redirect status $statusCode for $method blocked to avoid dropping request body")
        }

        return RedirectDecision.Follow(
            targetUrl = targetUrl,
            preserveMethodAndBody = true,
            includeAuthHeaders = sameOrigin
        )
    }

    fun isSameOrigin(a: HttpUrl, b: HttpUrl): Boolean =
        a.scheme.equals(b.scheme, ignoreCase = true) &&
            a.host.equals(b.host, ignoreCase = true) &&
            a.port == b.port
}
