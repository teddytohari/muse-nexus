package id.musenexus.domain.security

import java.net.URI
import java.net.URISyntaxException

sealed interface UrlValidationResult {
    data class Valid(val normalizedUrl: String) : UrlValidationResult
    data class Invalid(val reason: String) : UrlValidationResult
}

/**
 * Pure-JVM base URL security validator.
 * Blocks public HTTP cleartext, embedded user credentials, query strings, and fragments.
 */
object UrlSafetyPolicy {

    fun validateBaseUrl(baseUrl: String, allowCleartextLocal: Boolean): UrlValidationResult {
        if (baseUrl.isBlank()) return UrlValidationResult.Invalid("baseUrl must not be blank")
        if (baseUrl != baseUrl.trim()) {
            return UrlValidationResult.Invalid("baseUrl must not have leading or trailing whitespace")
        }

        val uri = try {
            URI(baseUrl)
        } catch (_: URISyntaxException) {
            return UrlValidationResult.Invalid("baseUrl is not a valid URI")
        }

        val scheme = uri.scheme?.lowercase() ?: return UrlValidationResult.Invalid("baseUrl must include scheme")
        if (scheme != "https" && scheme != "http") {
            return UrlValidationResult.Invalid("baseUrl scheme must be https or http")
        }

        val host = uri.host ?: return UrlValidationResult.Invalid("baseUrl must include a valid host")
        if (host.isBlank()) return UrlValidationResult.Invalid("baseUrl host must not be blank")

        if (uri.rawUserInfo != null) {
            return UrlValidationResult.Invalid("baseUrl must not contain embedded user credentials")
        }
        if (uri.rawQuery != null) {
            return UrlValidationResult.Invalid("baseUrl must not contain query parameters")
        }
        if (uri.rawFragment != null) {
            return UrlValidationResult.Invalid("baseUrl must not contain a fragment")
        }

        if (scheme == "http") {
            if (!allowCleartextLocal) {
                return UrlValidationResult.Invalid("Cleartext HTTP is disallowed unless local opt-in is enabled")
            }
            if (!isLocalCleartextHost(host)) {
                return UrlValidationResult.Invalid("Cleartext HTTP is only permitted for localhost, loopback, RFC1918 LAN, or .local hosts")
            }
        }

        return UrlValidationResult.Valid(baseUrl.trimEnd('/'))
    }

    fun isLocalCleartextHost(rawHost: String): Boolean {
        val host = rawHost.lowercase().removePrefix("[").removeSuffix("]")
        if (host == "localhost" || host == "::1") return true
        if (host.endsWith(".local") && host.length > ".local".length) return true

        val octets = parseIpv4Octets(host) ?: return false
        val a = octets[0]
        val b = octets[1]
        return when {
            a == 127 -> true // loopback 127.0.0.0/8
            a == 10 -> true // RFC1918 10.0.0.0/8
            a == 172 && b in 16..31 -> true // RFC1918 172.16.0.0/12
            a == 192 && b == 168 -> true // RFC1918 192.168.0.0/16
            else -> false
        }
    }

    private fun parseIpv4Octets(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val octets = IntArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3 || !part.all { it.isDigit() }) return null
            if (part.length > 1 && part[0] == '0') return null
            val value = part.toIntOrNull() ?: return null
            if (value !in 0..255) return null
            octets[i] = value
        }
        return octets
    }
}
