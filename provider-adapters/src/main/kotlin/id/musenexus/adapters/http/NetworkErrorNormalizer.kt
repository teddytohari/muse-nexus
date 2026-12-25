package id.musenexus.adapters.http

import id.musenexus.domain.provider.NormalizedProviderError
import id.musenexus.domain.provider.ProviderErrorCategory
import id.musenexus.domain.security.RedactionPolicy
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.CancellationException
import javax.net.ssl.SSLException
import kotlinx.serialization.SerializationException

data class ExtractedProviderError(
    val code: String?,
    val message: String?
)

fun interface ProviderErrorBodyExtractor {
    fun extract(statusCode: Int, rawBody: String): ExtractedProviderError?
}

/**
 * Normalizes HTTP statuses, transport exceptions, parser errors, and redirect blocks into
 * sanitized [NormalizedProviderError] instances without ever exposing secrets.
 */
object NetworkErrorNormalizer {

    private const val MAX_MESSAGE_LENGTH = 300
    private val CONTEXT_EXCEEDED_REGEX = Regex(
        """(?i)(context[_ ]?(?:length|window)|maximum context|too many tokens|prompt is too long|exceeds.*token)"""
    )

    fun fromHttpStatus(
        statusCode: Int,
        rawBody: String,
        retryAfterHeader: String?,
        activeSecrets: Collection<String> = emptyList(),
        extractor: ProviderErrorBodyExtractor? = null
    ): NormalizedProviderError {
        val extracted = runCatching { extractor?.extract(statusCode, rawBody) }.getOrNull()
        val providerCode = extracted?.code?.takeIf { it.isNotBlank() }?.let { sanitizeText(it, activeSecrets, 80) }
        val rawMessage = extracted?.message?.takeIf { it.isNotBlank() }
            ?: defaultHttpMessage(statusCode)
        val sanitizedMessage = sanitizeText(rawMessage, activeSecrets, MAX_MESSAGE_LENGTH)
        val retryAfterSeconds = parseRetryAfterSeconds(retryAfterHeader)

        val isContextExceeded = statusCode in setOf(400, 413, 422) && (
            providerCode.equals("context_length_exceeded", ignoreCase = true) ||
                CONTEXT_EXCEEDED_REGEX.containsMatchIn(sanitizedMessage)
            )

        val category = when {
            isContextExceeded -> ProviderErrorCategory.CONTEXT_EXCEEDED
            statusCode == 401 -> ProviderErrorCategory.AUTHENTICATION
            statusCode == 403 -> ProviderErrorCategory.AUTHORIZATION
            statusCode == 404 -> ProviderErrorCategory.MODEL_NOT_FOUND
            statusCode == 408 -> ProviderErrorCategory.TIMEOUT
            statusCode == 429 -> ProviderErrorCategory.RATE_LIMITED
            statusCode in setOf(400, 413, 422) -> ProviderErrorCategory.INVALID_REQUEST
            statusCode in 500..599 -> ProviderErrorCategory.SERVER_ERROR
            else -> ProviderErrorCategory.UNKNOWN
        }

        val retryable = category == ProviderErrorCategory.RATE_LIMITED ||
            category == ProviderErrorCategory.TIMEOUT ||
            category == ProviderErrorCategory.SERVER_ERROR

        return NormalizedProviderError(
            category = category,
            httpStatus = statusCode.takeIf { it in 100..599 },
            providerErrorCode = providerCode,
            sanitizedMessage = sanitizedMessage,
            retryable = retryable,
            retryAfterSeconds = retryAfterSeconds,
            recoveryHint = defaultRecoveryHint(category)
        )
    }

    fun fromThrowable(
        throwable: Throwable,
        activeSecrets: Collection<String> = emptyList()
    ): NormalizedProviderError = when (throwable) {
        is CancellationException -> NormalizedProviderError(
            category = ProviderErrorCategory.CANCELED,
            sanitizedMessage = "Permintaan dibatalkan.",
            retryable = false,
            recoveryHint = "Kirim ulang permintaan jika masih diperlukan."
        )
        is MissingCredentialException -> NormalizedProviderError(
            category = ProviderErrorCategory.AUTHENTICATION,
            sanitizedMessage = "API key belum tersedia di Vault.",
            retryable = false,
            recoveryHint = "Tambahkan API key yang valid di pengaturan provider."
        )
        is InvalidCredentialException -> NormalizedProviderError(
            category = ProviderErrorCategory.AUTHENTICATION,
            sanitizedMessage = sanitizeText(throwable.message ?: "Format API key tidak valid.", activeSecrets, MAX_MESSAGE_LENGTH),
            retryable = false,
            recoveryHint = "Periksa kembali API key dan pastikan tidak ada karakter kontrol."
        )
        is PayloadLimitExceededException -> NormalizedProviderError(
            category = ProviderErrorCategory.PARSE_ERROR,
            providerErrorCode = "PAYLOAD_TOO_LARGE",
            sanitizedMessage = sanitizeText(throwable.message ?: "Ukuran respons melebihi batas aman.", activeSecrets, MAX_MESSAGE_LENGTH),
            retryable = false,
            recoveryHint = "Kurangi ukuran prompt atau gunakan model dengan respons lebih ringkas."
        )
        is SerializationException -> NormalizedProviderError(
            category = ProviderErrorCategory.PARSE_ERROR,
            providerErrorCode = "INVALID_JSON",
            sanitizedMessage = "Respons JSON dari provider tidak valid atau tidak sesuai skema.",
            retryable = false,
            recoveryHint = "Periksa base URL dan kompatibilitas API provider."
        )
        is SocketTimeoutException -> NormalizedProviderError(
            category = ProviderErrorCategory.TIMEOUT,
            sanitizedMessage = "Waktu koneksi atau pembacaan respons habis (timeout).",
            retryable = true,
            recoveryHint = "Periksa jaringan atau coba ulang beberapa saat lagi."
        )
        is InterruptedIOException -> {
            val isTimeout = throwable.message?.contains("timeout", ignoreCase = true) == true
            NormalizedProviderError(
                category = if (isTimeout) ProviderErrorCategory.TIMEOUT else ProviderErrorCategory.NETWORK_UNAVAILABLE,
                sanitizedMessage = if (isTimeout) {
                    "Waktu permintaan habis (timeout)."
                } else {
                    "Koneksi I/O terputus saat berkomunikasi dengan provider."
                },
                retryable = true,
                recoveryHint = "Periksa stabilitas jaringan lalu coba ulang."
            )
        }
        is UnknownHostException -> NormalizedProviderError(
            category = ProviderErrorCategory.NETWORK_UNAVAILABLE,
            sanitizedMessage = "Host provider tidak dapat ditemukan (DNS gagal).",
            retryable = true,
            recoveryHint = "Periksa koneksi internet dan alamat base URL provider."
        )
        is SSLException -> NormalizedProviderError(
            category = ProviderErrorCategory.NETWORK_UNAVAILABLE,
            providerErrorCode = "TLS_ERROR",
            sanitizedMessage = "Koneksi TLS/HTTPS ke provider gagal diverifikasi.",
            retryable = false,
            recoveryHint = "Pastikan sertifikat HTTPS valid dan waktu perangkat akurat."
        )
        is ConnectException -> NormalizedProviderError(
            category = ProviderErrorCategory.NETWORK_UNAVAILABLE,
            sanitizedMessage = "Gagal terhubung ke server provider.",
            retryable = true,
            recoveryHint = "Periksa koneksi internet atau status server provider."
        )
        is IOException -> NormalizedProviderError(
            category = ProviderErrorCategory.NETWORK_UNAVAILABLE,
            sanitizedMessage = sanitizeText(
                throwable.message ?: "Terjadi gangguan jaringan saat menghubungi provider.",
                activeSecrets,
                MAX_MESSAGE_LENGTH
            ),
            retryable = true,
            recoveryHint = "Periksa koneksi jaringan lalu coba kembali."
        )
        else -> NormalizedProviderError(
            category = ProviderErrorCategory.UNKNOWN,
            sanitizedMessage = sanitizeText(
                throwable.message ?: "Terjadi kesalahan yang tidak dikenali.",
                activeSecrets,
                MAX_MESSAGE_LENGTH
            ),
            retryable = false,
            recoveryHint = "Periksa konfigurasi provider dan coba ulang."
        )
    }

    fun sanitizeText(
        raw: String,
        activeSecrets: Collection<String> = emptyList(),
        maxLength: Int = MAX_MESSAGE_LENGTH
    ): String {
        val redacted = RedactionPolicy.redact(raw, activeSecrets)
            .replace(Regex("[\\r\\n\\t]+"), " ")
            .trim()
        val bounded = if (redacted.length > maxLength) {
            redacted.take(maxLength).trimEnd() + "..."
        } else {
            redacted
        }
        return bounded.ifBlank { "Terjadi kesalahan pada permintaan provider." }
    }

    fun parseRetryAfterSeconds(headerValue: String?, nowEpochMs: Long = System.currentTimeMillis()): Long? {
        val trimmed = headerValue?.trim().orEmpty()
        if (trimmed.isEmpty()) return null

        trimmed.toLongOrNull()?.let { seconds ->
            return seconds.coerceAtLeast(0L)
        }

        return runCatching {
            val targetEpochMs = ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant()
                .toEpochMilli()
            ((targetEpochMs - nowEpochMs) / 1000L).coerceAtLeast(0L)
        }.getOrNull()
    }

    private fun defaultHttpMessage(statusCode: Int): String = when (statusCode) {
        400 -> "Permintaan ditolak oleh provider (HTTP 400)."
        401 -> "Autentikasi ditolak oleh provider (HTTP 401)."
        403 -> "Akses ke resource/model ditolak (HTTP 403)."
        404 -> "Endpoint atau model tidak ditemukan (HTTP 404)."
        408 -> "Server provider mengalami timeout (HTTP 408)."
        413 -> "Ukuran permintaan terlalu besar (HTTP 413)."
        422 -> "Parameter permintaan tidak dapat diproses (HTTP 422)."
        429 -> "Batas laju atau kuota tercapai (HTTP 429)."
        in 500..599 -> "Server provider mengalami gangguan (HTTP $statusCode)."
        else -> "Provider mengembalikan status HTTP $statusCode."
    }

    private fun defaultRecoveryHint(category: ProviderErrorCategory): String = when (category) {
        ProviderErrorCategory.AUTHENTICATION -> "Periksa dan perbarui API key provider di Vault."
        ProviderErrorCategory.AUTHORIZATION -> "Pastikan akun/API key memiliki izin untuk model dan wilayah ini."
        ProviderErrorCategory.RATE_LIMITED -> "Tunggu sesuai Retry-After atau kurangi frekuensi permintaan."
        ProviderErrorCategory.MODEL_NOT_FOUND -> "Periksa ID model melalui daftar model provider."
        ProviderErrorCategory.INVALID_REQUEST -> "Periksa parameter permintaan dan kemampuan model yang dipilih."
        ProviderErrorCategory.CONTEXT_EXCEEDED -> "Kurangi panjang riwayat percakapan atau batas token."
        ProviderErrorCategory.TIMEOUT -> "Coba lagi atau periksa stabilitas jaringan."
        ProviderErrorCategory.NETWORK_UNAVAILABLE -> "Periksa koneksi internet dan konfigurasi base URL."
        ProviderErrorCategory.SERVER_ERROR -> "Tunggu sebentar lalu coba ulang permintaan."
        ProviderErrorCategory.PARSE_ERROR -> "Periksa kompatibilitas endpoint dan format respons provider."
        ProviderErrorCategory.CANCELED -> "Permintaan dibatalkan oleh pengguna."
        ProviderErrorCategory.UNKNOWN -> "Periksa konfigurasi provider dan coba ulang."
    }
}
