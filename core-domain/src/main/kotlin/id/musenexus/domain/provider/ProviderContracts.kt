package id.musenexus.domain.provider

import id.musenexus.domain.model.ChatMessage
import id.musenexus.domain.model.CredentialRef
import id.musenexus.domain.model.FinishReason
import id.musenexus.domain.model.IdempotencyKey
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.ProviderId
import id.musenexus.domain.model.ProviderStatus
import id.musenexus.domain.model.TokenUsage
import id.musenexus.domain.security.UrlSafetyPolicy
import id.musenexus.domain.security.UrlValidationResult
import kotlinx.coroutines.flow.Flow

enum class AdapterType {
    OPENAI,
    GEMINI,
    ANTHROPIC,
    OPENROUTER,
    LITELLM,
    VIKEY,
    OLLAMA,
    CUSTOM_OPENAI_COMPAT
}

enum class AuthScheme {
    BEARER_TOKEN,
    X_API_KEY_HEADER,
    GEMINI_API_KEY_HEADER,
    CUSTOM_HEADER,
    NONE_LOCAL
}

enum class ProviderErrorCategory {
    AUTHENTICATION,
    AUTHORIZATION,
    RATE_LIMITED,
    MODEL_NOT_FOUND,
    INVALID_REQUEST,
    CONTEXT_EXCEEDED,
    TIMEOUT,
    NETWORK_UNAVAILABLE,
    SERVER_ERROR,
    PARSE_ERROR,
    CANCELED,
    UNKNOWN
}

data class NormalizedProviderError(
    val category: ProviderErrorCategory,
    val httpStatus: Int? = null,
    val providerErrorCode: String? = null,
    val sanitizedMessage: String,
    val retryable: Boolean,
    val retryAfterSeconds: Long? = null,
    val recoveryHint: String
) {
    init {
        if (httpStatus != null) {
            require(httpStatus in 100..599) { "httpStatus must be within 100..599" }
        }
        if (retryAfterSeconds != null) {
            require(retryAfterSeconds >= 0L) { "retryAfterSeconds must be >= 0" }
        }
        require(sanitizedMessage.isNotBlank()) { "sanitizedMessage must not be blank" }
        require(recoveryHint.isNotBlank()) { "recoveryHint must not be blank" }
    }
}

data class ProviderConfig(
    val id: ProviderId,
    val displayName: String,
    val adapterType: AdapterType,
    val baseUrl: String,
    val authScheme: AuthScheme,
    val customAuthHeaderName: String? = null,
    val credentialRef: CredentialRef? = null,
    val allowCleartextLocal: Boolean = false,
    val connectTimeoutMs: Long = DEFAULT_CONNECT_TIMEOUT_MS,
    val readTimeoutMs: Long = DEFAULT_READ_TIMEOUT_MS,
    val declaredCapabilities: ProviderCapabilities,
    val status: ProviderStatus = ProviderStatus.CUSTOM_UNVERIFIED
) {
    init {
        require(displayName.isNotBlank()) { "ProviderConfig displayName must not be blank" }
        val urlResult = UrlSafetyPolicy.validateBaseUrl(baseUrl, allowCleartextLocal)
        require(urlResult is UrlValidationResult.Valid) {
            (urlResult as? UrlValidationResult.Invalid)?.reason ?: "Invalid baseUrl"
        }
        when (authScheme) {
            AuthScheme.CUSTOM_HEADER -> {
                require(!customAuthHeaderName.isNullOrBlank()) {
                    "customAuthHeaderName is required when authScheme is CUSTOM_HEADER"
                }
                require(HTTP_HEADER_NAME_REGEX.matches(customAuthHeaderName)) {
                    "customAuthHeaderName contains invalid HTTP header characters"
                }
            }
            else -> {
                require(customAuthHeaderName == null) {
                    "customAuthHeaderName must be null unless authScheme is CUSTOM_HEADER"
                }
            }
        }
        require(connectTimeoutMs in MIN_TIMEOUT_MS..MAX_CONNECT_TIMEOUT_MS) {
            "connectTimeoutMs must be within $MIN_TIMEOUT_MS..$MAX_CONNECT_TIMEOUT_MS"
        }
        require(readTimeoutMs in MIN_TIMEOUT_MS..MAX_READ_TIMEOUT_MS) {
            "readTimeoutMs must be within $MIN_TIMEOUT_MS..$MAX_READ_TIMEOUT_MS"
        }
    }

    val needsApiKey: Boolean
        get() = authScheme != AuthScheme.NONE_LOCAL && credentialRef == null

    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MS: Long = 15_000L
        const val DEFAULT_READ_TIMEOUT_MS: Long = 60_000L
        const val MIN_TIMEOUT_MS: Long = 1_000L
        const val MAX_CONNECT_TIMEOUT_MS: Long = 120_000L
        const val MAX_READ_TIMEOUT_MS: Long = 300_000L
        private val HTTP_HEADER_NAME_REGEX = Regex("^[!#$%&'*+\\-.^_`|~0-9A-Za-z]+$")
    }
}

data class GenerationRequest(
    val idempotencyKey: IdempotencyKey,
    val modelId: ModelId,
    val messages: List<ChatMessage>,
    val systemPrompt: String? = null,
    val temperature: Double? = null,
    val maxOutputTokens: Int? = null,
    val stream: Boolean = true
) {
    init {
        require(messages.isNotEmpty()) { "GenerationRequest messages must not be empty" }
        if (temperature != null) {
            require(temperature.isFinite() && temperature in 0.0..2.0) {
                "temperature must be finite and within 0.0..2.0"
            }
        }
        if (maxOutputTokens != null) {
            require(maxOutputTokens > 0) { "maxOutputTokens must be > 0" }
        }
    }
}

data class ModelInfo(
    val id: ModelId,
    val displayName: String,
    val contextWindowTokens: Int? = null,
    val capabilitiesOverride: ProviderCapabilities? = null
) {
    init {
        require(displayName.isNotBlank()) { "ModelInfo displayName must not be blank" }
        if (contextWindowTokens != null) {
            require(contextWindowTokens > 0) { "contextWindowTokens must be > 0" }
        }
    }
}

sealed interface ConnectionTestResult {
    data class Success(
        val latencyMs: Long,
        val availableModelsCount: Int? = null,
        val message: String
    ) : ConnectionTestResult {
        init {
            require(latencyMs >= 0L) { "latencyMs must be >= 0" }
            if (availableModelsCount != null) {
                require(availableModelsCount >= 0) { "availableModelsCount must be >= 0" }
            }
            require(message.isNotBlank()) { "message must not be blank" }
        }
    }

    data class Failure(
        val error: NormalizedProviderError
    ) : ConnectionTestResult
}

sealed interface StreamEvent {
    data class Started(val providerRequestId: String? = null) : StreamEvent
    data class TextDelta(val text: String) : StreamEvent
    data class ReasoningDelta(val text: String) : StreamEvent
    data class UsageReported(val usage: TokenUsage) : StreamEvent
    data class Completed(
        val finishReason: FinishReason,
        val usage: TokenUsage
    ) : StreamEvent
    data class Failed(val error: NormalizedProviderError) : StreamEvent
}

interface ProviderAdapter {
    val adapterType: AdapterType
    val authScheme: AuthScheme
    val defaultCapabilities: ProviderCapabilities

    suspend fun testConnection(
        config: ProviderConfig,
        apiKey: String?
    ): ConnectionTestResult

    suspend fun listModels(
        config: ProviderConfig,
        apiKey: String?
    ): Result<List<ModelInfo>>

    fun streamChat(
        config: ProviderConfig,
        apiKey: String?,
        request: GenerationRequest
    ): Flow<StreamEvent>
}
