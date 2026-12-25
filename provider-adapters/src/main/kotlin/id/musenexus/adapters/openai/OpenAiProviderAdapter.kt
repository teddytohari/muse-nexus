package id.musenexus.adapters.openai

import id.musenexus.adapters.AdapterJson
import id.musenexus.adapters.CharArrayAwareProviderAdapter
import id.musenexus.adapters.ProviderAdapterException
import id.musenexus.adapters.http.ExtractedProviderError
import id.musenexus.adapters.http.HttpCallResult
import id.musenexus.adapters.http.NetworkErrorNormalizer
import id.musenexus.adapters.http.ProviderErrorBodyExtractor
import id.musenexus.adapters.http.ProviderHttpClient
import id.musenexus.adapters.http.SseParser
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
 * Official OpenAI REST adapter using Chat Completions (`POST /chat/completions`) and
 * List Models (`GET /models`) with Bearer header authentication.
 *
 * Stateless by design: never stores API keys or response state in fields.
 */
class OpenAiProviderAdapter(
    private val httpClient: ProviderHttpClient = ProviderHttpClient(),
    private val capabilityRegistry: ProviderCapabilityRegistry = ProviderCapabilityRegistry(),
    private val modelInfoResolver: (ModelId) -> ModelInfo? = { null }
) : CharArrayAwareProviderAdapter {

    override val adapterType: AdapterType = AdapterType.OPENAI
    override val authScheme: AuthScheme = AuthScheme.BEARER_TOKEN

    override val defaultCapabilities: ProviderCapabilities = DEFAULT_CAPABILITIES

    private val errorExtractor = ProviderErrorBodyExtractor { _, rawBody ->
        runCatching {
            val env = AdapterJson.codec.decodeFromString<OpenAiErrorEnvelopeDto>(rawBody)
            env.error?.let {
                ExtractedProviderError(
                    code = it.code ?: it.type,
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
        val url = buildModelsUrl(config.baseUrl, limit = 1, after = null)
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
                    AdapterJson.codec.decodeFromString<OpenAiModelListDto>(result.body)
                } catch (ex: SerializationException) {
                    return ConnectionTestResult.Failure(NetworkErrorNormalizer.fromThrowable(ex))
                }
                val knownCount = if (dto.hasMore) null else dto.data.size
                ConnectionTestResult.Success(
                    latencyMs = result.latencyMs,
                    availableModelsCount = knownCount,
                    message = "Koneksi OpenAI berhasil."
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
        var cursor: String? = null
        val seenCursors = mutableSetOf<String>()

        repeat(httpClient.config.maxModelListPages) {
            val url = buildModelsUrl(config.baseUrl, limit = null, after = cursor)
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
                        AdapterJson.codec.decodeFromString<OpenAiModelListDto>(result.body)
                    } catch (ex: SerializationException) {
                        return Result.failure(ProviderAdapterException(NetworkErrorNormalizer.fromThrowable(ex)))
                    }

                    for (model in page.data) {
                        val trimmedId = model.id.trim()
                        if (trimmedId.isEmpty()) continue
                        val modelId = ModelId(trimmedId)
                        // OpenAI /v1/models does not report context windows or per-model parameter support.
                        discovered.putIfAbsent(
                            modelId,
                            ModelInfo(
                                id = modelId,
                                displayName = trimmedId,
                                contextWindowTokens = null,
                                capabilitiesOverride = null
                            )
                        )
                    }

                    val nextCursor = page.lastId?.takeIf { it.isNotBlank() }
                    if (!page.hasMore || nextCursor == null || !seenCursors.add(nextCursor)) {
                        return Result.success(discovered.values.toList())
                    }
                    cursor = nextCursor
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

        val url = "${config.baseUrl.trimEnd('/')}/chat/completions"
        val payload = buildChatRequest(request, effectiveCaps)
        val jsonBody = AdapterJson.codec.encodeToString(payload)
        val activeSecrets = if (secretChars != null && secretChars.isNotEmpty()) listOf(String(secretChars)) else emptyList()

        if (!request.stream) {
            emitNonStreaming(config, url, secretChars, jsonBody, activeSecrets) { send(it) }
            return@channelFlow
        }

        var startedEmitted = false
        var sawDone = false
        var sawAnyChunk = false
        var sawTerminalChoice = false
        var finalFinishReason: FinishReason? = null
        var lastUsage: TokenUsage? = null
        var streamError: NormalizedProviderError? = null

        val parseResult = httpClient.withStream(
            providerConfig = config,
            method = "POST",
            url = url,
            secretChars = secretChars,
            jsonBody = jsonBody,
            acceptHeader = "text/event-stream",
            errorExtractor = errorExtractor
        ) { openStream ->
            val requestId = openStream.headers.entries
                .firstOrNull { it.key.equals("x-request-id", ignoreCase = true) }
                ?.value
                ?.takeIf { it.isNotBlank() }
            send(StreamEvent.Started(requestId))
            startedEmitted = true

            val sseSummary = SseParser.parse(
                source = openStream.source,
                maxEventBytes = httpClient.config.maxSseEventBytes
            ) { sseEvent ->
                if (sawDone || streamError != null) return@parse false

                val data = sseEvent.data.trim()
                if (data.isEmpty()) return@parse true
                if (data == DONE_SENTINEL) {
                    sawDone = true
                    return@parse false
                }

                val chunk = try {
                    AdapterJson.codec.decodeFromString<OpenAiStreamChunkDto>(data)
                } catch (ex: SerializationException) {
                    streamError = NetworkErrorNormalizer.fromThrowable(ex, activeSecrets)
                    return@parse false
                }

                sawAnyChunk = true

                chunk.error?.let { err ->
                    val code = err.code ?: err.type
                    val message = err.message ?: "OpenAI mengembalikan error di tengah stream."
                    streamError = NormalizedProviderError(
                        category = if (code.equals("context_length_exceeded", ignoreCase = true)) {
                            ProviderErrorCategory.CONTEXT_EXCEEDED
                        } else {
                            ProviderErrorCategory.SERVER_ERROR
                        },
                        providerErrorCode = code?.let { NetworkErrorNormalizer.sanitizeText(it, activeSecrets, 80) },
                        sanitizedMessage = NetworkErrorNormalizer.sanitizeText(message, activeSecrets),
                        retryable = false,
                        recoveryHint = "Coba ulang permintaan atau periksa batas model."
                    )
                    return@parse false
                }

                val choice = chunk.choices.firstOrNull { it.index == 0 } ?: chunk.choices.firstOrNull()
                if (choice != null) {
                    val deltaText = choice.delta?.content
                    if (!deltaText.isNullOrEmpty()) {
                        send(StreamEvent.TextDelta(deltaText))
                    }
                    val refusalText = choice.delta?.refusal
                    if (!refusalText.isNullOrEmpty()) {
                        send(StreamEvent.TextDelta(refusalText))
                        if (finalFinishReason == null) {
                            finalFinishReason = FinishReason.CONTENT_FILTER
                        }
                    }
                    if (!choice.finishReason.isNullOrBlank()) {
                        finalFinishReason = mapFinishReason(choice.finishReason)
                        sawTerminalChoice = true
                    }
                }

                val mappedUsage = mapUsage(chunk.usage)
                if (mappedUsage != null) {
                    lastUsage = mappedUsage
                    send(StreamEvent.UsageReported(mappedUsage))
                }
                true
            }

            if (streamError == null && sseSummary.hadTrailingIncompleteData && !sawDone) {
                streamError = NormalizedProviderError(
                    category = ProviderErrorCategory.PARSE_ERROR,
                    providerErrorCode = "INCOMPLETE_STREAM",
                    sanitizedMessage = "Stream OpenAI terputus sebelum event selesai dikirim.",
                    retryable = true,
                    recoveryHint = "Coba ulang permintaan untuk mendapatkan respons lengkap."
                )
            }
        }

        if (parseResult != null) {
            send(StreamEvent.Failed(parseResult))
            return@channelFlow
        }

        streamError?.let {
            send(StreamEvent.Failed(it))
            return@channelFlow
        }

        if (!startedEmitted) {
            send(StreamEvent.Failed(emptyResponseError(null)))
            return@channelFlow
        }

        if (!sawAnyChunk) {
            send(StreamEvent.Failed(emptyResponseError(200)))
            return@channelFlow
        }

        if (!sawDone && !sawTerminalChoice) {
            send(
                StreamEvent.Failed(
                    NormalizedProviderError(
                        category = ProviderErrorCategory.PARSE_ERROR,
                        httpStatus = 200,
                        providerErrorCode = "INCOMPLETE_STREAM",
                        sanitizedMessage = "Stream OpenAI berakhir tanpa penanda [DONE] atau finish_reason.",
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
                    AdapterJson.codec.decodeFromString<OpenAiChatCompletionDto>(result.body)
                } catch (ex: SerializationException) {
                    emitEvent(StreamEvent.Failed(NetworkErrorNormalizer.fromThrowable(ex, activeSecrets)))
                    return
                }

                dto.error?.let { err ->
                    emitEvent(
                        StreamEvent.Failed(
                            NormalizedProviderError(
                                category = ProviderErrorCategory.SERVER_ERROR,
                                httpStatus = result.statusCode,
                                providerErrorCode = (err.code ?: err.type)?.let {
                                    NetworkErrorNormalizer.sanitizeText(it, activeSecrets, 80)
                                },
                                sanitizedMessage = NetworkErrorNormalizer.sanitizeText(
                                    err.message ?: "OpenAI mengembalikan error.",
                                    activeSecrets
                                ),
                                retryable = false,
                                recoveryHint = "Periksa permintaan dan coba ulang."
                            )
                        )
                    )
                    return
                }

                val choice = dto.choices.firstOrNull { it.index == 0 } ?: dto.choices.firstOrNull()
                if (choice == null) {
                    emitEvent(StreamEvent.Failed(emptyResponseError(result.statusCode)))
                    return
                }

                val requestId = result.headers.entries
                    .firstOrNull { it.key.equals("x-request-id", ignoreCase = true) }
                    ?.value
                    ?.takeIf { it.isNotBlank() }
                emitEvent(StreamEvent.Started(requestId))

                val content = choice.message?.content
                val refusal = choice.message?.refusal
                if (!content.isNullOrEmpty()) {
                    emitEvent(StreamEvent.TextDelta(content))
                } else if (!refusal.isNullOrEmpty()) {
                    emitEvent(StreamEvent.TextDelta(refusal))
                }

                val usage = mapUsage(dto.usage)
                if (usage != null) {
                    emitEvent(StreamEvent.UsageReported(usage))
                }

                val finishReason = when {
                    !choice.finishReason.isNullOrBlank() -> mapFinishReason(choice.finishReason)
                    !refusal.isNullOrEmpty() -> FinishReason.CONTENT_FILTER
                    else -> FinishReason.UNKNOWN
                }
                emitEvent(StreamEvent.Completed(finishReason, usage ?: TokenUsage.unavailable()))
            }
        }
    }

    private fun buildChatRequest(
        request: GenerationRequest,
        effectiveCaps: ProviderCapabilities
    ): OpenAiChatRequest {
        val messages = buildList {
            if (!request.systemPrompt.isNullOrBlank()) {
                add(OpenAiMessageDto(role = "system", content = request.systemPrompt!!))
            }
            for (msg in request.messages) {
                val role = when (msg.role) {
                    MessageRole.SYSTEM -> "system"
                    MessageRole.USER -> "user"
                    MessageRole.ASSISTANT -> "assistant"
                }
                add(OpenAiMessageDto(role = role, content = msg.content))
            }
        }

        val streamOptions = if (request.stream && effectiveCaps.reportsUsageMetadata) {
            OpenAiStreamOptionsDto(includeUsage = true)
        } else {
            null
        }

        return OpenAiChatRequest(
            model = request.modelId.value,
            messages = messages,
            temperature = request.temperature,
            maxCompletionTokens = request.maxOutputTokens,
            stream = request.stream,
            streamOptions = streamOptions
        )
    }

    private fun buildModelsUrl(baseUrl: String, limit: Int?, after: String?): String? {
        val base = "${baseUrl.trimEnd('/')}/models".toHttpUrlOrNull() ?: return null
        return base.newBuilder().apply {
            if (limit != null) addQueryParameter("limit", limit.toString())
            if (after != null) addQueryParameter("after", after)
        }.build().toString()
    }

    private fun mapUsage(dto: OpenAiUsageDto?): TokenUsage? {
        if (dto == null) return null
        if (dto.promptTokens == null && dto.completionTokens == null && dto.totalTokens == null) {
            return null
        }
        if ((dto.promptTokens ?: 0) < 0 || (dto.completionTokens ?: 0) < 0 || (dto.totalTokens ?: 0) < 0) {
            return null
        }
        return TokenUsage.reported(
            inputTokens = dto.promptTokens,
            outputTokens = dto.completionTokens,
            totalTokens = dto.totalTokens
        )
    }

    private fun mapFinishReason(raw: String): FinishReason = when (raw.lowercase()) {
        "stop" -> FinishReason.STOP
        "length" -> FinishReason.LENGTH
        "content_filter" -> FinishReason.CONTENT_FILTER
        "tool_calls", "function_call" -> FinishReason.TOOL_CALL
        else -> FinishReason.UNKNOWN
    }

    private fun validateConfigMatch(config: ProviderConfig): NormalizedProviderError? {
        if (config.adapterType != AdapterType.OPENAI) {
            return NormalizedProviderError(
                category = ProviderErrorCategory.INVALID_REQUEST,
                providerErrorCode = "ADAPTER_MISMATCH",
                sanitizedMessage = "Konfigurasi provider (${config.adapterType}) tidak cocok dengan OpenAiProviderAdapter.",
                retryable = false,
                recoveryHint = "Gunakan adapter yang sesuai dengan tipe provider."
            )
        }
        return null
    }

    private fun invalidBaseUrlError(): NormalizedProviderError = NormalizedProviderError(
        category = ProviderErrorCategory.INVALID_REQUEST,
        providerErrorCode = "INVALID_BASE_URL",
        sanitizedMessage = "Base URL OpenAI tidak valid.",
        retryable = false,
        recoveryHint = "Gunakan https://api.openai.com/v1 atau URL kompatibel yang valid."
    )

    private fun emptyResponseError(httpStatus: Int?): NormalizedProviderError = NormalizedProviderError(
        category = ProviderErrorCategory.PARSE_ERROR,
        httpStatus = httpStatus,
        providerErrorCode = "EMPTY_RESPONSE",
        sanitizedMessage = "OpenAI mengembalikan respons kosong tanpa data completion.",
        retryable = false,
        recoveryHint = "Coba ulang permintaan atau periksa konfigurasi model."
    )

    companion object {
        const val DEFAULT_BASE_URL: String = "https://api.openai.com/v1"
        private const val DONE_SENTINEL: String = "[DONE]"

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
