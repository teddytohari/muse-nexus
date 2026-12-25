package id.musenexus.domain.model

import id.musenexus.domain.provider.NormalizedProviderError
import id.musenexus.domain.resource.ResourceBudgetConfig

data class ChatMessage(
    val role: MessageRole,
    val content: String
) {
    init {
        require(content.isNotBlank()) { "ChatMessage content must not be blank" }
    }
}

data class AgentProfile(
    val id: AgentId,
    val name: String,
    val roleDescription: String,
    val providerId: ProviderId,
    val modelId: ModelId,
    val systemPrompt: String,
    val temperature: Double? = null,
    val maxOutputTokens: Int? = null,
    val isArchived: Boolean = false,
    val updatedAtEpochMs: Long
) {
    init {
        require(name.isNotBlank()) { "AgentProfile name must not be blank" }
        if (temperature != null) {
            require(temperature.isFinite() && temperature in 0.0..2.0) {
                "temperature must be finite and within 0.0..2.0"
            }
        }
        if (maxOutputTokens != null) {
            require(maxOutputTokens > 0) { "maxOutputTokens must be > 0" }
        }
        require(updatedAtEpochMs >= 0L) { "updatedAtEpochMs must be >= 0" }
    }
}

data class Conversation(
    val id: ConversationId,
    val title: String,
    val agentId: AgentId,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
) {
    init {
        require(title.isNotBlank()) { "Conversation title must not be blank" }
        require(createdAtEpochMs >= 0L) { "createdAtEpochMs must be >= 0" }
        require(updatedAtEpochMs >= createdAtEpochMs) { "updatedAtEpochMs must be >= createdAtEpochMs" }
    }
}

data class ConversationMessage(
    val id: MessageId,
    val conversationId: ConversationId,
    val role: MessageRole,
    val content: String,
    val status: MessageStatus,
    val executionRunId: ExecutionRunId? = null,
    val createdAtEpochMs: Long
) {
    init {
        require(createdAtEpochMs >= 0L) { "createdAtEpochMs must be >= 0" }
    }
}

data class PromptPreset(
    val id: String,
    val title: String,
    val category: String,
    val bodyTemplate: String,
    val updatedAtEpochMs: Long
) {
    init {
        require(id.isNotBlank()) { "PromptPreset id must not be blank" }
        require(title.isNotBlank()) { "PromptPreset title must not be blank" }
        require(category.isNotBlank()) { "PromptPreset category must not be blank" }
        require(bodyTemplate.isNotBlank()) { "PromptPreset bodyTemplate must not be blank" }
        require(updatedAtEpochMs >= 0L) { "updatedAtEpochMs must be >= 0" }
    }
}

data class ExecutionRun(
    val id: ExecutionRunId,
    val kind: ExecutionKind,
    val providerId: ProviderId,
    val modelId: ModelId,
    val idempotencyKey: IdempotencyKey,
    val status: ExecutionRunStatus,
    val latencyMs: Long? = null,
    val usage: TokenUsage = TokenUsage.unavailable(),
    val error: NormalizedProviderError? = null,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long? = null
) {
    init {
        require(startedAtEpochMs >= 0L) { "startedAtEpochMs must be >= 0" }
        if (latencyMs != null) require(latencyMs >= 0L) { "latencyMs must be >= 0" }
        if (endedAtEpochMs != null) {
            require(endedAtEpochMs >= startedAtEpochMs) { "endedAtEpochMs must be >= startedAtEpochMs" }
        }
        if (status == ExecutionRunStatus.FAILED) {
            require(error != null) { "ExecutionRun with FAILED status must include a NormalizedProviderError" }
        }
    }
}

data class BroadcastRun(
    val id: BroadcastRunId,
    val prompt: String,
    val status: BroadcastRunStatus,
    val maxConcurrency: Int,
    val createdAtEpochMs: Long,
    val completedAtEpochMs: Long? = null
) {
    init {
        require(prompt.isNotBlank()) { "BroadcastRun prompt must not be blank" }
        require(maxConcurrency in ResourceBudgetConfig.MIN_CONCURRENCY..ResourceBudgetConfig.MAX_CONCURRENCY) {
            "maxConcurrency must be within ${ResourceBudgetConfig.MIN_CONCURRENCY}..${ResourceBudgetConfig.MAX_CONCURRENCY}"
        }
        require(createdAtEpochMs >= 0L) { "createdAtEpochMs must be >= 0" }
        if (completedAtEpochMs != null) {
            require(completedAtEpochMs >= createdAtEpochMs) { "completedAtEpochMs must be >= createdAtEpochMs" }
        }
    }
}

data class BroadcastItem(
    val id: String,
    val broadcastRunId: BroadcastRunId,
    val agentId: AgentId,
    val executionRunId: ExecutionRunId? = null,
    val status: BroadcastItemStatus,
    val outputText: String = "",
    val errorCode: String? = null,
    val sortOrder: Int
) {
    init {
        require(id.isNotBlank()) { "BroadcastItem id must not be blank" }
        require(sortOrder >= 0) { "BroadcastItem sortOrder must be >= 0" }
    }
}
