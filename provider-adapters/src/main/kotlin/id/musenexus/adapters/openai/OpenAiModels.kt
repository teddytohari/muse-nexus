package id.musenexus.adapters.openai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * DTOs aligned with OpenAI Chat Completions & List Models official REST API schemas.
 * Uses `max_completion_tokens` (official replacement for deprecated `max_tokens`).
 */
@Serializable
internal data class OpenAiChatRequest(
    val model: String,
    val messages: List<OpenAiMessageDto>,
    val temperature: Double? = null,
    @SerialName("max_completion_tokens")
    val maxCompletionTokens: Int? = null,
    val stream: Boolean,
    @SerialName("stream_options")
    val streamOptions: OpenAiStreamOptionsDto? = null
)

@Serializable
internal data class OpenAiMessageDto(
    val role: String,
    val content: String
)

@Serializable
internal data class OpenAiStreamOptionsDto(
    @SerialName("include_usage")
    val includeUsage: Boolean
)

@Serializable
internal data class OpenAiChatCompletionDto(
    val id: String? = null,
    val model: String? = null,
    val choices: List<OpenAiChoiceDto> = emptyList(),
    val usage: OpenAiUsageDto? = null,
    val error: OpenAiErrorBodyDto? = null
)

@Serializable
internal data class OpenAiStreamChunkDto(
    val id: String? = null,
    val model: String? = null,
    val choices: List<OpenAiChoiceDto> = emptyList(),
    val usage: OpenAiUsageDto? = null,
    val error: OpenAiErrorBodyDto? = null
)

@Serializable
internal data class OpenAiChoiceDto(
    val index: Int = 0,
    val message: OpenAiResponseMessageDto? = null,
    val delta: OpenAiDeltaDto? = null,
    @SerialName("finish_reason")
    val finishReason: String? = null
)

@Serializable
internal data class OpenAiResponseMessageDto(
    val role: String? = null,
    val content: String? = null,
    val refusal: String? = null
)

@Serializable
internal data class OpenAiDeltaDto(
    val role: String? = null,
    val content: String? = null,
    val refusal: String? = null
)

@Serializable
internal data class OpenAiUsageDto(
    @SerialName("prompt_tokens")
    val promptTokens: Int? = null,
    @SerialName("completion_tokens")
    val completionTokens: Int? = null,
    @SerialName("total_tokens")
    val totalTokens: Int? = null
)

@Serializable
internal data class OpenAiModelListDto(
    val data: List<OpenAiModelDto> = emptyList(),
    @SerialName("has_more")
    val hasMore: Boolean = false,
    @SerialName("last_id")
    val lastId: String? = null
)

@Serializable
internal data class OpenAiModelDto(
    val id: String,
    @SerialName("owned_by")
    val ownedBy: String? = null
)

@Serializable
internal data class OpenAiErrorEnvelopeDto(
    val error: OpenAiErrorBodyDto? = null
)

@Serializable
internal data class OpenAiErrorBodyDto(
    val message: String? = null,
    val type: String? = null,
    val code: String? = null,
    val param: String? = null
)
