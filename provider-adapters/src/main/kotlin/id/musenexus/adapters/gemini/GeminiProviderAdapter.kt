package id.musenexus.adapters.gemini

import id.musenexus.adapters.AdapterJson
import id.musenexus.adapters.CharArrayAwareProviderAdapter
import id.musenexus.adapters.http.ExtractedProviderError
import id.musenexus.adapters.http.HttpCallResult
import id.musenexus.adapters.http.NetworkErrorNormalizer
import id.musenexus.adapters.http.ProviderErrorBodyExtractor
import id.musenexus.adapters.http.ProviderHttpClient
import id.musenexus.adapters.http.SseParser
import id.musenexus.adapters.ProviderAdapterException
import id.musenexus.adapters.withTransientCharArray
import id.musenexus.domain.model.FinishReason
import id.musenexus.domain.model.MessageRole
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.TokenUsage
import id.musenexus.domain.provider.AdapterType
import id.musenexus.domain.provider.AuthScheme
import id.musenexus.domain.provider.ConnectionTestResult
import id.musenexus.domain.provider.GenerationRequest
import id.musenexus.domain.provider.ModelInfo
import id.musenexus.domain.provider.NormalizedProviderError
import id.musenexus.domain.provider.ProviderCapabilities
import id.musenexus.domain.provider.ProviderCapabilityRegistry
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.provider.ProviderErrorCategory
import id.musenexus.domain.provider.RequestValidationResult
import id.musenexus.domain.provider.StreamEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Official Google Gemini REST adapter (`v1beta`):
 * - `POST /models/{model}:generateContent`
 * - `POST /models/{model}:streamGenerateContent?alt=sse` (no `[DONE]` sentinel; EOF after final chunk)
 * - `GET /models`
 *
 * Authentication is strictly sent via `x-goog-api-key` header (never in URL query string).
 * Differentiates blocked responses, empty responses, and transport errors.
 */
class GeminiProviderAdapter(
    private val httpClient: ProviderHttpClient = ProviderHttpClient(),
    private val capabilityRegistry: ProviderCapabilityRegistry = ProviderCapabilityRegistry(),
    private val modelInfoResolver: (ModelId) -> ModelInfo? = { null }
) : CharArrayAwareProviderAdapter {

    override val adapterType: AdapterType = AdapterType.GEMINI
    override val authScheme: AuthScheme = AuthScheme.GEMINI_API_KEY_HEADER

    override val defaultCapabilities: ProviderCapabilities = DEFAULT_CAPABILITIES

    private val errorExtractor = ProviderErrorBodyExtractor { _, rawBody ->
        runCatching {
            val env = AdapterJson.codec.decodeFromString<GeminiErrorEnvelopeDto>(rawBody)
            env.error?.let {
                ExtractedProviderError(
                    code = it.status ?: it.code?.toString(),
                    message = it.message
                )
            }
        }.getOrNull()
    }

    override suspend fun testConnection(
        config: ProviderConfig,
        apiKey: String?
    ): ConnectionTestResult = withTransientCharArray(apiKey) { chars ->
        testConnectionWithSecret(config, chars)
    }

    override suspend fun testConnectionWithSecret(
        config: ProviderConfig,
        secretChars: CharArray?
    ): ConnectionTestResult {
        validateConfigMatch(config)?.let { return ConnectionTestResult.Failure(it) }
        val url = buildModelsUrl(config.baseUrl, pageSize = 1, pageToken = null)
            ?: return ConnectionTestResult.Failure(invalidBaseUrlError())

        return when (
            val result = httpClient.executeJson(
                providerConfig = config,
                method = "GET",
                url = url,
                secretChars = secretChars,
                errorExtractor = errorExtractor
            )
        ) {
            is HttpCallResult.Failure -> ConnectionTestResult.Failure(result.error)
            is HttpCallResult.Success -> {
                if (result.body.isBlank()) {
                    return ConnectionTestResult.Failure(emptyResponseError(result.statusCode))
                }
                val dto = try {
                    AdapterJson.codec.decodeFromString<GeminiModelListDto>(result.body)
                } catch (ex: SerializationException) {
                    return ConnectionTestResult.Failure(NetworkErrorNormalizer.fromThrowable(ex))
                }
                val modelsCount = if (!dto.nextPageToken.isNullOrBlank()) null else dto.models.orEmpty().size
                ConnectionTestResult.Success(
                    latencyMs = result.latencyMs,
                    availableModelsCount = modelsCount,
                    message = "Koneksi Gemini berhasil."
                )
            }
        }
    }

    override suspend fun listModels(
        config: ProviderConfig,
        apiKey: String?
    ): Result<List<ModelInfo>> = withTransientCharArray(apiKey) { chars ->
        listModelsWithSecret(config, chars)
    }

    override suspend fun listModelsWithSecret(
        config: ProviderConfig,
        secretChars: CharArray?
    ): Result<List<ModelInfo>> {
        validateConfigMatch(config)?.let { return Result.failure(ProviderAdapterException(it)) }

        val discovered = linkedMapOf<ModelId, ModelInfo>()
        var pageToken: String? = null
        val seenTokens = mutableSetOf<String>()

        repeat(httpClient.config.maxModelListPages) {
            val url = buildModelsUrl(config.baseUrl, pageSize = null, pageToken = pageToken)
                ?: return Result.failure(ProviderAdapterException(invalidBaseUrlError()))

            val result = httpClient.executeJson(
                providerConfig = config,
                method = "GET",
                url = url,
                secretChars = secretChars,
                errorExtractor = errorExtractor
            )

            when (result) {
                is HttpCallResult.Failure -> return Result.failure(ProviderAdapterException(result.error))
                is HttpCallResult.Success -> {
                    if (result.body.isBlank()) {
                        return Result.failure(ProviderAdapterException(emptyResponseError(result.statusCode)))
                    }
                    val page = try {
                        AdapterJson.codec.decodeFromString<GeminiModelListDto>(result.body)
                    } catch (ex: SerializationException) {
                        return Result.failure(ProviderAdapterException(NetworkErrorNormalizer.fromThrowable(ex)))
                    }

                    for (model in page.models.orEmpty()) {
                        val mapped = mapModelInfo(model) ?: continue
                        discovered.putIfAbsent(mapped.id, mapped)
                    }

                    val next = page.nextPageToken?.takeIf { it.isNotBlank() }
                    if (next == null || !seenTokens.add(next)) {
                        return Result.success(discovered.values.toList())
                    }
                    pageToken = next
                }
            }
        }

        return Result.success(discovered.values.toList())
    }

    override fun streamChat(
        config: ProviderConfig,
        apiKey: String?,
        request: GenerationRequest
    ): Flow<StreamEvent> = flow {
        withTransientCharArray(apiKey) { chars ->
            streamChatWithSecret(config, chars, request).collect { emit(it) }
        }
    }

    override fun streamChatWithSecret(
        config: ProviderConfig,
        secretChars: CharArray?,
        request: GenerationRequest
    ): Flow<StreamEvent> = channelFlow {
        validateConfigMatch(config)?.let {
            send(StreamEvent.Failed(it))
            return@channelFlow
        }

        val normalizedModelId = normalizeAndValidateModelId(request.modelId.value)
        if (normalizedModelId == null) {
            send(
                StreamEvent.Failed(
                    NormalizedProviderError(
                        category = ProviderErrorCategory.INVALID_REQUEST,
                        providerErrorCode = "INVALID_MODEL_ID",
                        sanitizedMessage = "ID model Gemini mengandung karakter yang tidak valid.",
                        retryable = false,
                        recoveryHint = "Gunakan ID model Gemini resmi seperti dari daftar model."
                    )
                )
            )
            return@channelFlow
        }

        val modelInfo = modelInfoResolver(request.modelId)
        val effectiveCaps = capabilityRegistry.resolveEffectiveCapabilities(config, modelInfo)
        when (val validation = capabilityRegistry.validateRequest(effectiveCaps, request)) {
            RequestValidationResult.Valid -> Unit
            is RequestValidationResult.Unsupported -> {
                send(
                    StreamEvent.Failed(
                        NormalizedProviderError(
                            category = ProviderErrorCategory.INVALID_REQUEST,
                            providerErrorCode = "UNSUPPORTED_CAPABILITY",
                            sanitizedMessage = "Permintaan memakai parameter yang tidak didukung model: ${validation.reasons.joinToString()}",
                            retryable = false,
                            recoveryHint = "Sesuaikan parameter atau pilih model dengan kemampuan yang sesuai."
                        )
                    )
                )
                return@channelFlow
            }
        }

        val payload = buildGenerateRequest(request)
        if (payload.contents.isEmpty()) {
            send(
                StreamEvent.Failed(
                    NormalizedProviderError(
                        category = ProviderErrorCategory.INVALID_REQUEST,
                        providerErrorCode = "EMPTY_CONTENTS",
                        sanitizedMessage = "Permintaan Gemini memerlukan minimal satu pesan user atau model.",
                        retryable = false,
                        recoveryHint = "Tambahkan pesan pengguna sebelum mengirim."
                    )
                )
            )
            return@channelFlow
        }

        val jsonBody = AdapterJson.codec.encodeToString(payload)
        val activeSecrets = if (secretChars != null && secretChars.isNotEmpty()) listOf(String(secretChars)) else emptyList()

        if (!request.stream) {
            val url = "${config.baseUrl.trimEnd('/')}/models/$normalizedModelId:generateContent"
            emitNonStreaming(config, url, secretChars, jsonBody, activeSecrets) { send(it) }
            return@channelFlow
        }

        val url = "${config.baseUrl.trimEnd('/')}/models/$normalizedModelId:streamGenerateContent?alt=sse"
        var startedEmitted = false
        var sawAnyEvent = false
        var sawFinishReason = false
        var emittedAnyTextOrThought = false
        var finalFinishReason: FinishReason? = null
        var lastUsage: TokenUsage? = null
        var blockedOrParseError: NormalizedProviderError? = null

        val transportError = httpClient.withStream(
            providerConfig = config,
            method = "POST",
            url = url,
            secretChars = secretChars,
            jsonBody = jsonBody,
            acceptHeader = "text/event-stream",
            errorExtractor = errorExtractor
        ) { openStream ->
            val sseSummary = SseParser.parse(
                source = openStream.source,
                maxEventBytes = httpClient.config.maxSseEventBytes
            ) { sseEvent ->
                if (blockedOrParseError != null) return@parse false
                val data = sseEvent.data.trim()
                if (data.isEmpty()) return@parse true

                val chunk = try {
                    AdapterJson.codec.decodeFromString<GeminiGenerateContentResponse>(data)
                } catch (ex: SerializationException) {
                    blockedOrParseError = NetworkErrorNormalizer.fromThrowable(ex, activeSecrets)
                    return@parse false
                }

                sawAnyEvent = true
                if (!startedEmitted) {
                    send(StreamEvent.Started(chunk.responseId?.takeIf { it.isNotBlank() }))
                    startedEmitted = true
                }

                val mappedUsage = mapUsage(chunk.usageMetadata)
                if (mappedUsage != null) {
                    lastUsage = mappedUsage
                    send(StreamEvent.UsageReported(mappedUsage))
                }

                val blockReason = chunk.promptFeedback?.blockReason?.takeIf {
                    it.isNotBlank() && !it.equals("BLOCK_REASON_UNSPECIFIED", ignoreCase = true)
                }
                if (blockReason != null) {
                    blockedOrParseError = buildPromptBlockedError(
                        blockReason = blockReason,
                        safetyRatings = chunk.promptFeedback.safetyRatings,
                        activeSecrets = activeSecrets
                    )
                    return@parse false
                }

                val candidate = chunk.candidates?.firstOrNull { (it.index ?: 0) == 0 }
                    ?: chunk.candidates?.firstOrNull()
                if (candidate != null) {
                    for (part in candidate.content?.parts.orEmpty()) {
                        val text = part.text
                        if (!text.isNullOrEmpty()) {
                            emittedAnyTextOrThought = true
                            if (part.thought == true) {
                                send(StreamEvent.ReasoningDelta(text))
                            } else {
                                send(StreamEvent.TextDelta(text))
                            }
                        }
                    }

                    if (!candidate.finishReason.isNullOrBlank()) {
                        sawFinishReason = true
                        finalFinishReason = mapFinishReason(candidate.finishReason)
                    }
                }
                true
            }

            if (blockedOrParseError == null && sseSummary.hadTrailingIncompleteData) {
                blockedOrParseError = NormalizedProviderError(
                    category = ProviderErrorCategory.PARSE_ERROR,
                    httpStatus = 200,
                    providerErrorCode = "INCOMPLETE_STREAM",
                    sanitizedMessage = "Stream Gemini terputus sebelum event JSON lengkap diterima.",
                    retryable = true,
                    recoveryHint = "Coba ulang permintaan untuk mendapatkan respons lengkap."
                )
            }
        }

        if (transportError != null) {
            send(StreamEvent.Failed(transportError))
            return@channelFlow
        }

        blockedOrParseError?.let {
            send(StreamEvent.Failed(it))
            return@channelFlow
        }

        if (!sawAnyEvent) {
            send(StreamEvent.Failed(emptyResponseError(200)))
            return@channelFlow
        }

        if (!emittedAnyTextOrThought && !sawFinishReason) {
            send(StreamEvent.Failed(emptyResponseError(200)))
            return@channelFlow
        }

        if (!sawFinishReason) {
            send(
                StreamEvent.Failed(
                    NormalizedProviderError(
                        category = ProviderErrorCategory.PARSE_ERROR,
                        httpStatus = 200,
                        providerErrorCode = "INCOMPLETE_STREAM",
                        sanitizedMessage = "Stream Gemini berakhir tanpa finishReason.",
                        retryable = true,
                        recoveryHint = "Periksa kestabilan jaringan dan coba ulang permintaan."
                    )
                )
            )
            return@channelFlow
        }

        send(
            StreamEvent.Completed(
                finishReason = finalFinishReason ?: FinishReason.UNKNOWN,
                usage = lastUsage ?: TokenUsage.unavailable()
            )
        )
    }

    private suspend fun emitNonStreaming(
        config: ProviderConfig,
        url: String,
        secretChars: CharArray?,
        jsonBody: String,
        activeSecrets: List<String>,
        emitEvent: suspend (StreamEvent) -> Unit
    ) {
        when (
            val result = httpClient.executeJson(
                providerConfig = config,
                method = "POST",
                url = url,
                secretChars = secretChars,
                jsonBody = jsonBody,
                errorExtractor = errorExtractor
            )
        ) {
            is HttpCallResult.Failure -> emitEvent(StreamEvent.Failed(result.error))
            is HttpCallResult.Success -> {
                if (result.body.isBlank()) {
                    emitEvent(StreamEvent.Failed(emptyResponseError(result.statusCode)))
                    return
                }
                val dto = try {
                    AdapterJson.codec.decodeFromString<GeminiGenerateContentResponse>(result.body)
                } catch (ex: SerializationException) {
                    emitEvent(StreamEvent.Failed(NetworkErrorNormalizer.fromThrowable(ex, activeSecrets)))
                    return
                }

                val usage = mapUsage(dto.usageMetadata)
                val blockReason = dto.promptFeedback?.blockReason?.takeIf {
                    it.isNotBlank() && !it.equals("BLOCK_REASON_UNSPECIFIED", ignoreCase = true)
                }
                if (blockReason != null) {
                    if (usage != null) emitEvent(StreamEvent.UsageReported(usage))
                    emitEvent(
                        StreamEvent.Failed(
                            buildPromptBlockedError(
                                blockReason = blockReason,
                                safetyRatings = dto.promptFeedback.safetyRatings,
                                activeSecrets = activeSecrets
                            )
                        )
                    )
                    return
                }

                val candidate = dto.candidates?.firstOrNull { (it.index ?: 0) == 0 }
                    ?: dto.candidates?.firstOrNull()
                if (candidate == null) {
                    emitEvent(StreamEvent.Failed(emptyResponseError(result.statusCode)))
                    return
                }

                val parts = candidate.content?.parts.orEmpty()
                val hasText = parts.any { !it.text.isNullOrEmpty() }
                if (!hasText && candidate.finishReason.isNullOrBlank()) {
                    emitEvent(StreamEvent.Failed(emptyResponseError(result.statusCode)))
                    return
                }

                emitEvent(StreamEvent.Started(dto.responseId?.takeIf { it.isNotBlank() }))
                for (part in parts) {
                    val text = part.text
                    if (!text.isNullOrEmpty()) {
                        if (part.thought == true) {
                            emitEvent(StreamEvent.ReasoningDelta(text))
                        } else {
                            emitEvent(StreamEvent.TextDelta(text))
                        }
                    }
                }
                if (usage != null) {
                    emitEvent(StreamEvent.UsageReported(usage))
                }
                emitEvent(
                    StreamEvent.Completed(
                        finishReason = candidate.finishReason?.let(::mapFinishReason) ?: FinishReason.UNKNOWN,
                        usage = usage ?: TokenUsage.unavailable()
                    )
                )
            }
        }
    }

    private fun buildGenerateRequest(request: GenerationRequest): GeminiGenerateContentRequest {
        val systemTexts = mutableListOf<String>()
        if (!request.systemPrompt.isNullOrBlank()) {
            systemTexts.add(request.systemPrompt!!)
        }

        val contents = mutableListOf<GeminiContentDto>()
        for (msg in request.messages) {
            when (msg.role) {
                MessageRole.SYSTEM -> systemTexts.add(msg.content)
                MessageRole.USER -> contents.add(
                    GeminiContentDto(role = "user", parts = listOf(GeminiPartDto(text = msg.content)))
                )
                MessageRole.ASSISTANT -> contents.add(
                    GeminiContentDto(role = "model", parts = listOf(GeminiPartDto(text = msg.content)))
                )
            }
        }

        val systemInstruction = if (systemTexts.isNotEmpty()) {
            GeminiContentDto(parts = listOf(GeminiPartDto(text = systemTexts.joinToString(separator = "\n\n"))))
        } else {
            null
        }

        val generationConfig = if (request.temperature != null || request.maxOutputTokens != null) {
            GeminiGenerationConfigDto(
                temperature = request.temperature,
                maxOutputTokens = request.maxOutputTokens
            )
        } else {
            null
        }

        return GeminiGenerateContentRequest(
            contents = contents,
            systemInstruction = systemInstruction,
            generationConfig = generationConfig
        )
    }

    private fun mapModelInfo(dto: GeminiModelDto): ModelInfo? {
        val rawId = dto.name.removePrefix("models/").trim()
        val normalizedId = normalizeAndValidateModelId(rawId) ?: return null
        val methods = dto.supportedGenerationMethods.orEmpty()
        // Filter out non-generation models (e.g., embedding-only models).
        if (methods.isNotEmpty() && "generateContent" !in methods) {
            return null
        }

        val supportsGen = "generateContent" in methods
        val supportsStream = "streamGenerateContent" in methods || supportsGen
        val supportsTemp = dto.maxTemperature != null || dto.temperature != null
        val contextTokens = dto.inputTokenLimit?.takeIf { it > 0 }

        val overrideCaps = if (methods.isEmpty()) {
            ProviderCapabilities.CONSERVATIVE_DEFAULT.copy(maxContextTokensKnown = contextTokens)
        } else {
            ProviderCapabilities(
                supportsStreaming = supportsStream,
                supportsSystemPrompt = supportsGen,
                supportsModelListing = true,
                supportsToolCalling = false,
                supportsVisionInput = false,
                reportsUsageMetadata = supportsGen,
                supportsReasoningTokens = dto.thinking == true,
                supportsTemperature = supportsTemp,
                maxContextTokensKnown = contextTokens
            )
        }

        val display = dto.displayName?.takeIf { it.isNotBlank() } ?: normalizedId
        return ModelInfo(
            id = ModelId(normalizedId),
            displayName = display,
            contextWindowTokens = contextTokens,
            capabilitiesOverride = overrideCaps
        )
    }

    private fun buildModelsUrl(baseUrl: String, pageSize: Int?, pageToken: String?): String? {
        val base = "${baseUrl.trimEnd('/')}/models".toHttpUrlOrNull() ?: return null
        return base.newBuilder().apply {
            if (pageSize != null) addQueryParameter("pageSize", pageSize.toString())
            if (pageToken != null) addQueryParameter("pageToken", pageToken)
        }.build().toString()
    }

    private fun normalizeAndValidateModelId(rawModelId: String): String? {
        val stripped = rawModelId.trim().removePrefix("models/")
        if (stripped.isEmpty() || !SAFE_MODEL_ID_REGEX.matches(stripped)) {
            return null
        }
        return stripped
    }

    private fun mapUsage(dto: GeminiUsageMetadataDto?): TokenUsage? {
        if (dto == null) return null
        if (dto.promptTokenCount == null && dto.candidatesTokenCount == null && dto.totalTokenCount == null) {
            return null
        }
        if ((dto.promptTokenCount ?: 0) < 0 || (dto.candidatesTokenCount ?: 0) < 0 || (dto.totalTokenCount ?: 0) < 0) {
            return null
        }
        // Preserve Gemini's reported totalTokenCount as-is because it may include thoughtsTokenCount.
        return TokenUsage.reported(
            inputTokens = dto.promptTokenCount,
            outputTokens = dto.candidatesTokenCount,
            totalTokens = dto.totalTokenCount
        )
    }

    private fun mapFinishReason(raw: String): FinishReason = when (raw.uppercase()) {
        "STOP" -> FinishReason.STOP
        "MAX_TOKENS" -> FinishReason.LENGTH
        "SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII",
        "IMAGE_SAFETY", "IMAGE_RECITATION" -> FinishReason.CONTENT_FILTER
        "MALFORMED_FUNCTION_CALL", "UNEXPECTED_TOOL_CALL" -> FinishReason.TOOL_CALL
        else -> FinishReason.UNKNOWN
    }

    private fun buildPromptBlockedError(
        blockReason: String,
        safetyRatings: List<GeminiSafetyRatingDto>?,
        activeSecrets: List<String>
    ): NormalizedProviderError {
        val safeReason = NetworkErrorNormalizer.sanitizeText(blockReason, activeSecrets, 60)
        val flaggedCategories = safetyRatings.orEmpty()
            .filter { it.blocked == true || it.probability?.uppercase() in setOf("MEDIUM", "HIGH") }
            .mapNotNull { it.category }
            .take(5)
            .joinToString(", ")
        val detail = if (flaggedCategories.isNotEmpty()) {
            "Prompt diblokir oleh filter keamanan Gemini ($safeReason; kategori: $flaggedCategories)."
        } else {
            "Prompt diblokir oleh filter keamanan Gemini ($safeReason)."
        }
        return NormalizedProviderError(
            category = ProviderErrorCategory.INVALID_REQUEST,
            httpStatus = 200,
            providerErrorCode = "PROMPT_BLOCKED_$safeReason",
            sanitizedMessage = NetworkErrorNormalizer.sanitizeText(detail, activeSecrets),
            retryable = false,
            recoveryHint = "Ubah isi prompt agar sesuai kebijakan keamanan provider."
        )
    }

    private fun validateConfigMatch(config: ProviderConfig): NormalizedProviderError? {
        if (config.adapterType != AdapterType.GEMINI) {
            return NormalizedProviderError(
                category = ProviderErrorCategory.INVALID_REQUEST,
                providerErrorCode = "ADAPTER_MISMATCH",
                sanitizedMessage = "Konfigurasi provider (${config.adapterType}) tidak cocok dengan GeminiProviderAdapter.",
                retryable = false,
                recoveryHint = "Gunakan adapter yang sesuai dengan tipe provider."
            )
        }
        return null
    }

    private fun invalidBaseUrlError(): NormalizedProviderError = NormalizedProviderError(
        category = ProviderErrorCategory.INVALID_REQUEST,
        providerErrorCode = "INVALID_BASE_URL",
        sanitizedMessage = "Base URL Gemini tidak valid.",
        retryable = false,
        recoveryHint = "Gunakan https://generativelanguage.googleapis.com/v1beta atau URL kompatibel yang valid."
    )

    private fun emptyResponseError(httpStatus: Int?): NormalizedProviderError = NormalizedProviderError(
        category = ProviderErrorCategory.PARSE_ERROR,
        httpStatus = httpStatus,
        providerErrorCode = "EMPTY_RESPONSE",
        sanitizedMessage = "Gemini mengembalikan respons kosong tanpa kandidat atau teks.",
        retryable = false,
        recoveryHint = "Coba ulang permintaan atau periksa konfigurasi model."
    )

    companion object {
        const val DEFAULT_BASE_URL: String = "https://generativelanguage.googleapis.com/v1beta"
        private val SAFE_MODEL_ID_REGEX = Regex("^[A-Za-z0-9._-]+$")

        val DEFAULT_CAPABILITIES: ProviderCapabilities = ProviderCapabilities(
            supportsStreaming = true,
            supportsSystemPrompt = true,
            supportsModelListing = true,
            supportsToolCalling = false,
            supportsVisionInput = false,
            reportsUsageMetadata = true,
            supportsReasoningTokens = false,
            supportsTemperature = true,
            maxContextTokensKnown = null
        )
    }
}
