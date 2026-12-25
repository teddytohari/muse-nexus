package id.musenexus.adapters.gemini

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * DTOs aligned with Google Gemini Developer REST API (`v1beta`) official reference schemas.
 * Authentication uses the `x-goog-api-key` header (never query string parameters).
 */
@Serializable
internal data class GeminiGenerateContentRequest(
    val contents: List<GeminiContentDto>,
    val systemInstruction: GeminiContentDto? = null,
    val generationConfig: GeminiGenerationConfigDto? = null
)

@Serializable
internal data class GeminiContentDto(
    val role: String? = null,
    val parts: List<GeminiPartDto> = emptyList()
)

@Serializable
internal data class GeminiPartDto(
    val text: String? = null,
    val thought: Boolean? = null
)

@Serializable
internal data class GeminiGenerationConfigDto(
    val temperature: Double? = null,
    val maxOutputTokens: Int? = null
)

@Serializable
internal data class GeminiGenerateContentResponse(
    val candidates: List<GeminiCandidateDto>? = null,
    val promptFeedback: GeminiPromptFeedbackDto? = null,
    val usageMetadata: GeminiUsageMetadataDto? = null,
    val modelVersion: String? = null,
    val responseId: String? = null
)

@Serializable
internal data class GeminiCandidateDto(
    val content: GeminiContentDto? = null,
    val finishReason: String? = null,
    val safetyRatings: List<GeminiSafetyRatingDto>? = null,
    val index: Int? = null
)

@Serializable
internal data class GeminiPromptFeedbackDto(
    val blockReason: String? = null,
    val safetyRatings: List<GeminiSafetyRatingDto>? = null
)

@Serializable
internal data class GeminiSafetyRatingDto(
    val category: String? = null,
    val probability: String? = null,
    val blocked: Boolean? = null
)

@Serializable
internal data class GeminiUsageMetadataDto(
    val promptTokenCount: Int? = null,
    val candidatesTokenCount: Int? = null,
    val totalTokenCount: Int? = null,
    val thoughtsTokenCount: Int? = null
)

@Serializable
internal data class GeminiModelListDto(
    val models: List<GeminiModelDto>? = null,
    val nextPageToken: String? = null
)

@Serializable
internal data class GeminiModelDto(
    val name: String,
    val baseModelId: String? = null,
    val displayName: String? = null,
    val inputTokenLimit: Int? = null,
    val outputTokenLimit: Int? = null,
    val supportedGenerationMethods: List<String>? = null,
    val temperature: Double? = null,
    val maxTemperature: Double? = null,
    val thinking: Boolean? = null
)

@Serializable
internal data class GeminiErrorEnvelopeDto(
    val error: GeminiErrorBodyDto? = null
)

@Serializable
internal data class GeminiErrorBodyDto(
    val code: Int? = null,
    val message: String? = null,
    val status: String? = null
)
