package id.musenexus.domain.taskchain

sealed interface HandoffResult {
    data class Ready(
        val payload: String,
        val characterCount: Int
    ) : HandoffResult

    data class TruncationRequired(
        val fullPayload: String,
        val originalLength: Int,
        val maxAllowedChars: Int,
        val proposedTruncatedPayload: String,
        val droppedChars: Int
    ) : HandoffResult
}

data class ConfirmedHandoff(
    val payload: String,
    val approvedBy: String,
    val originalLength: Int,
    val droppedChars: Int
)

/**
 * Builds step handoff payloads using single-pass placeholder substitution
 * so untrusted agent outputs cannot trigger recursive template expansion.
 * Never truncates silently.
 */
object HandoffBuilder {
    const val PLACEHOLDER_PREV_OUTPUT: String = "{{prev_output}}"
    const val PLACEHOLDER_INITIAL_INPUT: String = "{{initial_input}}"

    private val PLACEHOLDER_REGEX = Regex("""\{\{(prev_output|initial_input)}}""")

    fun build(
        stepOrder: Int,
        instructionTemplate: String,
        initialInput: String,
        previousOutput: String?,
        maxHandoffChars: Int
    ): HandoffResult {
        require(stepOrder >= 0) { "stepOrder must be >= 0" }
        require(instructionTemplate.isNotBlank()) { "instructionTemplate must not be blank" }
        require(initialInput.isNotBlank()) { "initialInput must not be blank" }
        require(maxHandoffChars >= 1) { "maxHandoffChars must be >= 1" }
        if (stepOrder > 0) {
            require(previousOutput != null) {
                "previousOutput is required for stepOrder $stepOrder"
            }
        }

        var sawPrevPlaceholder = false
        var sawInitialPlaceholder = false
        val substituted = PLACEHOLDER_REGEX.replace(instructionTemplate) { match ->
            when (match.groupValues[1]) {
                "prev_output" -> {
                    sawPrevPlaceholder = true
                    previousOutput ?: initialInput
                }
                "initial_input" -> {
                    sawInitialPlaceholder = true
                    initialInput
                }
                else -> match.value
            }
        }

        val fullPayload = when {
            stepOrder == 0 && !sawPrevPlaceholder && !sawInitialPlaceholder ->
                "$substituted\n\n$initialInput"
            stepOrder > 0 && !sawPrevPlaceholder ->
                "$substituted\n\n--- Previous Step Output ---\n$previousOutput"
            else -> substituted
        }

        if (fullPayload.length <= maxHandoffChars) {
            return HandoffResult.Ready(
                payload = fullPayload,
                characterCount = fullPayload.length
            )
        }

        val proposed = buildTruncatedProposal(fullPayload, maxHandoffChars)
        val dropped = fullPayload.length - proposed.length
        return HandoffResult.TruncationRequired(
            fullPayload = fullPayload,
            originalLength = fullPayload.length,
            maxAllowedChars = maxHandoffChars,
            proposedTruncatedPayload = proposed,
            droppedChars = dropped
        )
    }

    fun confirmTruncation(request: HandoffResult.TruncationRequired, approvedBy: String): ConfirmedHandoff {
        require(approvedBy.isNotBlank()) { "approvedBy must not be blank" }
        return ConfirmedHandoff(
            payload = request.proposedTruncatedPayload,
            approvedBy = approvedBy,
            originalLength = request.originalLength,
            droppedChars = request.droppedChars
        )
    }

    private fun buildTruncatedProposal(fullPayload: String, maxChars: Int): String {
        val roughDropped = fullPayload.length - maxChars
        val marker = "\n...[truncated: $roughDropped chars]"
        if (maxChars <= marker.length + 1) {
            return safePrefix(fullPayload, maxChars)
        }
        val prefixBudget = maxChars - marker.length
        val prefix = safePrefix(fullPayload, prefixBudget)
        val exactDropped = fullPayload.length - prefix.length
        val exactMarker = "\n...[truncated: $exactDropped chars]"
        val finalPrefixBudget = maxChars - exactMarker.length
        return if (finalPrefixBudget > 0) {
            val finalPrefix = safePrefix(fullPayload, finalPrefixBudget)
            val finalMarker = "\n...[truncated: ${fullPayload.length - finalPrefix.length} chars]"
            if (finalPrefix.length + finalMarker.length <= maxChars) {
                finalPrefix + finalMarker
            } else {
                safePrefix(fullPayload, maxChars)
            }
        } else {
            safePrefix(fullPayload, maxChars)
        }
    }

    private fun safePrefix(text: String, maxLength: Int): String {
        if (maxLength <= 0) return ""
        if (text.length <= maxLength) return text
        var end = maxLength
        if (Character.isHighSurrogate(text[end - 1])) {
            end -= 1
        }
        return text.substring(0, end)
    }
}
