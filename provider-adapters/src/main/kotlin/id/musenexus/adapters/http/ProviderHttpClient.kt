package id.musenexus.adapters.http

import id.musenexus.domain.provider.NormalizedProviderError
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.provider.ProviderErrorCategory
import id.musenexus.domain.security.RedactionPolicy
import id.musenexus.domain.security.UrlSafetyPolicy
import id.musenexus.domain.security.UrlValidationResult
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.Buffer
import okio.BufferedSource
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal sealed interface HttpCallResult {
    data class Success(
        val statusCode: Int,
        val body: String,
        val headers: Map<String, String>,
        val latencyMs: Long
    ) : HttpCallResult

    data class Failure(
        val error: NormalizedProviderError,
        val latencyMs: Long
    ) : HttpCallResult
}

internal data class OpenStreamResponse(
    val statusCode: Int,
    val contentType: String?,
    val headers: Map<String, String>,
    val source: BufferedSource,
    val latencyMs: Long
)

/**
 * Reusable OkHttp engine enforcing timeouts, safe redirects, bounded payloads,
 * coroutine-to-Call cancellation, deterministic response closing, and redacted logging.
 */
class ProviderHttpClient(
    baseClient: OkHttpClient = defaultOkHttpClient(),
    val config: HttpEngineConfig = HttpEngineConfig()
) {
    private val sharedBaseClient: OkHttpClient = baseClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    internal suspend fun executeJson(
        providerConfig: ProviderConfig,
        method: String,
        url: String,
        secretChars: CharArray?,
        jsonBody: String? = null,
        acceptHeader: String = "application/json",
        errorExtractor: ProviderErrorBodyExtractor? = null
    ): HttpCallResult = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        val activeSecrets = transientSecretList(secretChars)
        val activeCallRef = AtomicReference<Call?>(null)
        val completionHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause != null) activeCallRef.get()?.cancel()
        }

        try {
            val response = openResponseWithRedirects(
                providerConfig = providerConfig,
                method = method,
                rawUrl = url,
                secretChars = secretChars,
                jsonBody = jsonBody,
                acceptHeader = acceptHeader,
                activeCallRef = activeCallRef
            )

            response.use { res ->
                val latencyMs = elapsedMs(startNs)
                val headers = res.headers.toMultimap()
                    .mapValues { (_, values) -> values.firstOrNull().orEmpty() }

                if (!res.isSuccessful) {
                    val errBody = res.body?.source()?.let {
                        readBoundedUtf8(it, config.maxErrorBodyBytes, allowTruncate = true)
                    }.orEmpty()
                    val error = NetworkErrorNormalizer.fromHttpStatus(
                        statusCode = res.code,
                        rawBody = errBody,
                        retryAfterHeader = res.header("Retry-After"),
                        activeSecrets = activeSecrets,
                        extractor = errorExtractor
                    )
                    logSafe(
                        level = LogLevel.WARN,
                        method = method,
                        url = res.request.url.toString(),
                        statusCode = res.code,
                        latencyMs = latencyMs,
                        detail = "error=${error.category}",
                        activeSecrets = activeSecrets
                    )
                    return@withContext HttpCallResult.Failure(error, latencyMs)
                }

                val body = res.body?.source()?.let {
                    readBoundedUtf8(it, config.maxResponseBytes, allowTruncate = false)
                }.orEmpty()

                logSafe(
                    level = LogLevel.INFO,
                    method = method,
                    url = res.request.url.toString(),
                    statusCode = res.code,
                    latencyMs = latencyMs,
                    detail = "ok",
                    activeSecrets = activeSecrets
                )
                HttpCallResult.Success(
                    statusCode = res.code,
                    body = body,
                    headers = headers,
                    latencyMs = latencyMs
                )
            }
        } catch (ex: RedirectBlockedException) {
            val latencyMs = elapsedMs(startNs)
            val error = NormalizedProviderError(
                category = ProviderErrorCategory.NETWORK_UNAVAILABLE,
                httpStatus = ex.statusCode,
                providerErrorCode = "REDIRECT_BLOCKED",
                sanitizedMessage = NetworkErrorNormalizer.sanitizeText(ex.message ?: "Redirect blocked", activeSecrets),
                retryable = false,
                recoveryHint = "Periksa base URL provider agar mengarah langsung ke endpoint resmi."
            )
            logSafe(LogLevel.WARN, method, url, ex.statusCode, latencyMs, "error=REDIRECT_BLOCKED", activeSecrets)
            HttpCallResult.Failure(error, latencyMs)
        } catch (ex: CancellationException) {
            activeCallRef.get()?.cancel()
            throw ex
        } catch (ex: Exception) {
            val latencyMs = elapsedMs(startNs)
            val error = NetworkErrorNormalizer.fromThrowable(ex, activeSecrets)
            logSafe(LogLevel.WARN, method, url, null, latencyMs, "error=${error.category}", activeSecrets)
            HttpCallResult.Failure(error, latencyMs)
        } finally {
            completionHandle.dispose()
            activeCallRef.set(null)
        }
    }

    internal suspend fun withStream(
        providerConfig: ProviderConfig,
        method: String,
        url: String,
        secretChars: CharArray?,
        jsonBody: String? = null,
        acceptHeader: String = "text/event-stream",
        errorExtractor: ProviderErrorBodyExtractor? = null,
        onOpen: suspend (OpenStreamResponse) -> Unit
    ): NormalizedProviderError? = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        val activeSecrets = transientSecretList(secretChars)
        val activeCallRef = AtomicReference<Call?>(null)
        val completionHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause != null) activeCallRef.get()?.cancel()
        }

        try {
            val response = openResponseWithRedirects(
                providerConfig = providerConfig,
                method = method,
                rawUrl = url,
                secretChars = secretChars,
                jsonBody = jsonBody,
                acceptHeader = acceptHeader,
                activeCallRef = activeCallRef
            )

            response.use { res ->
                val latencyMs = elapsedMs(startNs)
                val headers = res.headers.toMultimap()
                    .mapValues { (_, values) -> values.firstOrNull().orEmpty() }

                if (!res.isSuccessful) {
                    val errBody = res.body?.source()?.let {
                        readBoundedUtf8(it, config.maxErrorBodyBytes, allowTruncate = true)
                    }.orEmpty()
                    val error = NetworkErrorNormalizer.fromHttpStatus(
                        statusCode = res.code,
                        rawBody = errBody,
                        retryAfterHeader = res.header("Retry-After"),
                        activeSecrets = activeSecrets,
                        extractor = errorExtractor
                    )
                    logSafe(LogLevel.WARN, method, res.request.url.toString(), res.code, latencyMs, "stream_error=${error.category}", activeSecrets)
                    return@withContext error
                }

                val body = res.body ?: run {
                    return@withContext NormalizedProviderError(
                        category = ProviderErrorCategory.PARSE_ERROR,
                        httpStatus = res.code,
                        providerErrorCode = "EMPTY_RESPONSE",
                        sanitizedMessage = "Provider mengembalikan response stream kosong.",
                        retryable = false,
                        recoveryHint = "Coba ulang permintaan atau periksa konfigurasi model."
                    )
                }

                logSafe(LogLevel.INFO, method, res.request.url.toString(), res.code, latencyMs, "stream_open", activeSecrets)
                currentCoroutineContext().ensureActive()
                onOpen(
                    OpenStreamResponse(
                        statusCode = res.code,
                        contentType = res.header("Content-Type"),
                        headers = headers,
                        source = body.source(),
                        latencyMs = latencyMs
                    )
                )
                null
            }
        } catch (ex: RedirectBlockedException) {
            val latencyMs = elapsedMs(startNs)
            val error = NormalizedProviderError(
                category = ProviderErrorCategory.NETWORK_UNAVAILABLE,
                httpStatus = ex.statusCode,
                providerErrorCode = "REDIRECT_BLOCKED",
                sanitizedMessage = NetworkErrorNormalizer.sanitizeText(ex.message ?: "Redirect blocked", activeSecrets),
                retryable = false,
                recoveryHint = "Periksa base URL provider agar mengarah langsung ke endpoint resmi."
            )
            logSafe(LogLevel.WARN, method, url, ex.statusCode, latencyMs, "stream_error=REDIRECT_BLOCKED", activeSecrets)
            error
        } catch (ex: CancellationException) {
            activeCallRef.get()?.cancel()
            throw ex
        } catch (ex: Exception) {
            val latencyMs = elapsedMs(startNs)
            val error = NetworkErrorNormalizer.fromThrowable(ex, activeSecrets)
            logSafe(LogLevel.WARN, method, url, null, latencyMs, "stream_error=${error.category}", activeSecrets)
            error
        } finally {
            completionHandle.dispose()
            activeCallRef.get()?.cancel()
            activeCallRef.set(null)
        }
    }

    private suspend fun openResponseWithRedirects(
        providerConfig: ProviderConfig,
        method: String,
        rawUrl: String,
        secretChars: CharArray?,
        jsonBody: String?,
        acceptHeader: String,
        activeCallRef: AtomicReference<Call?>
    ): Response {
        val baseCheck = UrlSafetyPolicy.validateBaseUrl(providerConfig.baseUrl, providerConfig.allowCleartextLocal)
        if (baseCheck is UrlValidationResult.Invalid) {
            throw IOException("Invalid provider base URL: ${baseCheck.reason}")
        }

        val originUrl = rawUrl.toHttpUrlOrNull()
            ?: throw IOException("Request URL is invalid")
        if (originUrl.username.isNotEmpty() || originUrl.password.isNotEmpty()) {
            throw IOException("Request URL must not embed credentials")
        }
        if (originUrl.queryParameterNames.any { it.lowercase() in FORBIDDEN_QUERY_PARAMS }) {
            throw IOException("Request URL must not pass API keys or secrets in query parameters")
        }

        val requestBytes = jsonBody?.toByteArray(Charsets.UTF_8)
        if (requestBytes != null && requestBytes.size > config.maxRequestBytes) {
            throw PayloadLimitExceededException(
                "Request payload exceeded maximum allowed size (${config.maxRequestBytes} bytes)"
            )
        }

        val authHeader = AuthHeaderPolicy.buildHeader(providerConfig, secretChars)
        val perRequestClient = sharedBaseClient.newBuilder()
            .connectTimeout(providerConfig.connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(providerConfig.readTimeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(config.writeTimeoutMs, TimeUnit.MILLISECONDS)
            .build()

        var currentUrl = originUrl
        var includeAuth = true
        var redirectsFollowed = 0

        while (true) {
            currentCoroutineContext().ensureActive()
            val body: RequestBody? = when {
                method.equals("GET", ignoreCase = true) || method.equals("HEAD", ignoreCase = true) -> null
                requestBytes != null -> requestBytes.toRequestBody(JSON_MEDIA_TYPE)
                else -> ByteArray(0).toRequestBody(JSON_MEDIA_TYPE)
            }

            val reqBuilder = Request.Builder()
                .url(currentUrl)
                .header("Accept", acceptHeader)
                .method(method, body)

            if (includeAuth && authHeader != null) {
                reqBuilder.header(authHeader.name, authHeader.value)
            }

            val call = perRequestClient.newCall(reqBuilder.build())
            activeCallRef.set(call)
            val response = call.awaitCancellable()

            if (!SafeRedirectPolicy.isRedirectStatus(response.code)) {
                return response
            }

            val statusCode = response.code
            val location = response.header("Location")
            response.close()

            if (redirectsFollowed >= config.maxRedirects) {
                throw RedirectBlockedException(statusCode, "Too many redirects (max ${config.maxRedirects})")
            }

            when (
                val decision = SafeRedirectPolicy.evaluate(
                    originUrl = originUrl,
                    currentUrl = currentUrl,
                    statusCode = statusCode,
                    locationHeader = location,
                    method = method,
                    allowCleartextLocal = providerConfig.allowCleartextLocal,
                    allowedRedirectHosts = config.allowedRedirectHosts
                )
            ) {
                is RedirectDecision.Block -> throw RedirectBlockedException(statusCode, decision.reason)
                is RedirectDecision.Follow -> {
                    currentUrl = decision.targetUrl
                    includeAuth = includeAuth && decision.includeAuthHeaders
                    redirectsFollowed++
                }
            }
        }
    }

    private suspend fun Call.awaitCancellable(): Response =
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation {
                cancel()
            }
            enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (!cont.isCancelled) {
                            cont.resumeWithException(e)
                        }
                    }

                    override fun onResponse(call: Call, response: Response) {
                        if (cont.isCancelled) {
                            response.close()
                        } else {
                            cont.resume(response)
                        }
                    }
                }
            )
        }

    private fun readBoundedUtf8(
        source: BufferedSource,
        maxBytes: Int,
        allowTruncate: Boolean
    ): String {
        val out = Buffer()
        var total = 0L
        while (total <= maxBytes) {
            val toRead = (maxBytes.toLong() + 1L - total)
            val read = source.read(out, toRead)
            if (read == -1L) break
            total += read
            if (total > maxBytes) {
                if (allowTruncate) {
                    return out.readUtf8(maxBytes.toLong())
                }
                throw PayloadLimitExceededException("Response exceeded maximum allowed size ($maxBytes bytes)")
            }
        }
        return out.readUtf8()
    }

    private fun transientSecretList(secretChars: CharArray?): List<String> =
        if (secretChars != null && secretChars.isNotEmpty()) listOf(String(secretChars)) else emptyList()

    private fun logSafe(
        level: LogLevel,
        method: String,
        url: String,
        statusCode: Int?,
        latencyMs: Long,
        detail: String,
        activeSecrets: Collection<String>
    ) {
        val parsed = url.toHttpUrlOrNull()
        val safePath = parsed?.encodedPath ?: "[invalid-url]"
        val statusPart = statusCode?.toString() ?: "ERR"
        val raw = "$method $safePath -> $statusPart (${latencyMs}ms) $detail"
        config.diagnosticLogger.log(level, RedactionPolicy.redact(raw, activeSecrets))
    }

    private fun elapsedMs(startNs: Long): Long = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)

    private class RedirectBlockedException(
        val statusCode: Int,
        message: String
    ) : RuntimeException(message)

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val FORBIDDEN_QUERY_PARAMS = setOf(
            "key",
            "api_key",
            "apikey",
            "token",
            "access_token",
            "secret",
            "client_secret"
        )

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .build()
    }
}
