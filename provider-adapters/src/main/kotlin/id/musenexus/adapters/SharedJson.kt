package id.musenexus.adapters

import id.musenexus.domain.provider.ConnectionTestResult
import id.musenexus.domain.provider.GenerationRequest
import id.musenexus.domain.provider.ModelInfo
import id.musenexus.domain.provider.NormalizedProviderError
import id.musenexus.domain.provider.ProviderAdapter
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.provider.StreamEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

internal object AdapterJson {
    val codec: Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = false
        isLenient = false
    }
}

/**
 * Typed wrapper carrying a [NormalizedProviderError] through Kotlin `Result` failures.
 */
class ProviderAdapterException(val error: NormalizedProviderError) :
    RuntimeException(error.sanitizedMessage)

/**
 * Optional internal extension implemented by first-party adapters so [VaultBackedProviderClient]
 * can pass short-lived [CharArray] secrets directly to the HTTP header boundary without retaining
 * an intermediate `String` across adapter code.
 */
internal interface CharArrayAwareProviderAdapter : ProviderAdapter {
    suspend fun testConnectionWithSecret(
        config: ProviderConfig,
        secretChars: CharArray?
    ): ConnectionTestResult

    suspend fun listModelsWithSecret(
        config: ProviderConfig,
        secretChars: CharArray?
    ): Result<List<ModelInfo>>

    fun streamChatWithSecret(
        config: ProviderConfig,
        secretChars: CharArray?,
        request: GenerationRequest
    ): Flow<StreamEvent>
}

internal inline fun <T> withTransientCharArray(apiKey: String?, block: (CharArray?) -> T): T {
    val chars = apiKey?.toCharArray()
    return try {
        block(chars)
    } finally {
        chars?.fill('\u0000')
    }
}
