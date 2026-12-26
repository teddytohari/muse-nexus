package id.musenexus.domain.repository

import id.musenexus.domain.model.AgentId
import id.musenexus.domain.model.AgentProfile
import id.musenexus.domain.model.AppPreferences
import id.musenexus.domain.model.BroadcastItem
import id.musenexus.domain.model.BroadcastRun
import id.musenexus.domain.model.BroadcastRunId
import id.musenexus.domain.model.BroadcastRunStatus
import id.musenexus.domain.model.Conversation
import id.musenexus.domain.model.ConversationId
import id.musenexus.domain.model.ConversationMessage
import id.musenexus.domain.model.ExecutionRun
import id.musenexus.domain.model.ExecutionRunId
import id.musenexus.domain.model.PromptPreset
import id.musenexus.domain.model.ProviderId
import id.musenexus.domain.model.TaskChainRunId
import id.musenexus.domain.model.TaskChainTemplateId
import id.musenexus.domain.provider.ModelInfo
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.taskchain.TaskChainRunState
import id.musenexus.domain.taskchain.TaskChainTemplate
import kotlinx.coroutines.flow.Flow

/**
 * Non-secret provider configuration repository.
 * API keys are NEVER persisted here; only [id.musenexus.domain.model.CredentialRef] aliases.
 */
interface ProviderConfigRepository {
    fun observeAll(): Flow<List<ProviderConfig>>
    suspend fun getById(id: ProviderId): ProviderConfig?
    suspend fun upsert(config: ProviderConfig, cachedModels: List<ModelInfo> = emptyList(), updatedAtEpochMs: Long)
    suspend fun getCachedModels(id: ProviderId): List<ModelInfo>
    suspend fun delete(id: ProviderId)
}

interface AgentProfileRepository {
    fun observeActive(): Flow<List<AgentProfile>>
    fun observeAll(): Flow<List<AgentProfile>>
    suspend fun getById(id: AgentId): AgentProfile?
    suspend fun upsert(profile: AgentProfile)
    suspend fun setArchived(id: AgentId, archived: Boolean, updatedAtEpochMs: Long)
    suspend fun delete(id: AgentId)
}

interface ConversationRepository {
    fun observeConversations(): Flow<List<Conversation>>
    fun observeMessages(conversationId: ConversationId): Flow<List<ConversationMessage>>
    suspend fun getConversation(id: ConversationId): Conversation?
    suspend fun upsertConversation(conversation: Conversation)
    suspend fun appendMessage(message: ConversationMessage, conversationUpdatedAtEpochMs: Long)
    suspend fun markInFlightMessagesInterrupted(): Int
    suspend fun deleteConversation(id: ConversationId)
}

interface BroadcastRepository {
    fun observeRuns(): Flow<List<BroadcastRun>>
    fun observeItems(runId: BroadcastRunId): Flow<List<BroadcastItem>>
    suspend fun getRun(id: BroadcastRunId): BroadcastRun?
    suspend fun getItems(runId: BroadcastRunId): List<BroadcastItem>
    suspend fun saveRunWithItems(run: BroadcastRun, items: List<BroadcastItem>)
    suspend fun upsertItem(item: BroadcastItem)
    suspend fun updateRunStatus(runId: BroadcastRunId, status: BroadcastRunStatus, completedAtEpochMs: Long?)
    suspend fun markInFlightBroadcastsInterrupted(completedAtEpochMs: Long): Int
    suspend fun deleteRun(id: BroadcastRunId)
}

interface TaskChainRepository {
    fun observeTemplates(): Flow<List<TaskChainTemplate>>
    suspend fun getTemplate(id: TaskChainTemplateId): TaskChainTemplate?
    suspend fun upsertTemplate(template: TaskChainTemplate)
    suspend fun deleteTemplate(id: TaskChainTemplateId)

    fun observeRuns(): Flow<List<TaskChainRunState>>
    suspend fun getRun(id: TaskChainRunId): TaskChainRunState?
    suspend fun saveRun(state: TaskChainRunState, templateId: TaskChainTemplateId?)
    suspend fun markRunningChainsInterrupted(atEpochMs: Long): Int
    suspend fun deleteRun(id: TaskChainRunId)
}

interface PromptPresetRepository {
    fun observeAll(): Flow<List<PromptPreset>>
    suspend fun getById(id: String): PromptPreset?
    suspend fun upsert(preset: PromptPreset)
    suspend fun delete(id: String)
}

data class ExecutionEventRecord(
    val id: Long = 0L,
    val executionRunId: ExecutionRunId,
    val eventType: String,
    val detailSanitized: String,
    val timestampEpochMs: Long
)

interface ExecutionRunRepository {
    fun observeRecent(limit: Int = 50): Flow<List<ExecutionRun>>
    fun observeEvents(executionRunId: ExecutionRunId): Flow<List<ExecutionEventRecord>>
    suspend fun getById(id: ExecutionRunId): ExecutionRun?
    suspend fun upsertRun(run: ExecutionRun)
    suspend fun appendEvent(event: ExecutionEventRecord)
    suspend fun markInFlightRunsInterrupted(endedAtEpochMs: Long): Int
    suspend fun markQueuedRunsCanceled(endedAtEpochMs: Long): Int
    suspend fun deleteEventsOlderThan(cutoffEpochMs: Long): Int
}

interface AppPreferencesRepository {
    val preferences: Flow<AppPreferences>
    suspend fun update(transform: (AppPreferences) -> AppPreferences)
}
