package id.musenexus.domain.model

/**
 * Honest token usage record.
 * When [source] is [UsageSource.UNAVAILABLE], all numeric counts must be null (never fabricated zeroes).
 */
data class TokenUsage(
    val inputTokens: Int?,
    val outputTokens: Int?,
    val totalTokens: Int?,
    val source: UsageSource
) {
    init {
        when (source) {
            UsageSource.UNAVAILABLE -> {
                require(inputTokens == null && outputTokens == null && totalTokens == null) {
                    "Token counts must be null when usage source is UNAVAILABLE"
                }
            }
            UsageSource.REPORTED_BY_PROVIDER -> {
                require(inputTokens != null || outputTokens != null || totalTokens != null) {
                    "At least one token count must be non-null when source is REPORTED_BY_PROVIDER"
                }
                if (inputTokens != null) require(inputTokens >= 0) { "inputTokens must be >= 0" }
                if (outputTokens != null) require(outputTokens >= 0) { "outputTokens must be >= 0" }
                if (totalTokens != null) require(totalTokens >= 0) { "totalTokens must be >= 0" }
            }
        }
    }

    companion object {
        fun unavailable(): TokenUsage = TokenUsage(
            inputTokens = null,
            outputTokens = null,
            totalTokens = null,
            source = UsageSource.UNAVAILABLE
        )

        fun reported(
            inputTokens: Int?,
            outputTokens: Int?,
            totalTokens: Int? = if (inputTokens != null && outputTokens != null) inputTokens + outputTokens else null
        ): TokenUsage = TokenUsage(
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            totalTokens = totalTokens,
            source = UsageSource.REPORTED_BY_PROVIDER
        )
    }
}
