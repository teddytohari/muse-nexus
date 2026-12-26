package id.musenexus.data.repository

import androidx.room.withTransaction
import id.musenexus.data.db.NexusDatabase
import id.musenexus.data.mapper.decodeCachedModels
import id.musenexus.data.mapper.mapTaskChainRun
import id.musenexus.data.mapper.mapTaskChainTemplate
import id.musenexus.data.mapper.toDomain
import id.musenexus.data.mapper.toEntities
import id.musenexus.data.mapper.toEntity
import id.musenexus.domain.model.AgentId
import id.musenexus.domain.model.AgentProfile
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
import id.musenexus.domain.repository.AgentProfileRepository
import id.musenexus.domain.repository.BroadcastRepository
import id.musenexus.domain.repository.ConversationRepository
import id.musenexus.domain.repository.ExecutionEventRecord
import id.musenexus.domain.repository.ExecutionRunRepository
import id.musenexus.domain.repository.PromptPresetRepository
import id.musenexus.domain.repository.ProviderConfigRepository
import id.musenexus.domain.repository.TaskChainRepository
import id.musenexus.domain.security.RedactionPolicy
import id.musenexus.domain.taskchain.TaskChainEvent
import id.musenexus.domain.taskchain.TaskChainRunState
import id.musenexus.domain.taskchain.TaskChainRunStatus
import id.musenexus.domain.taskchain.TaskChainStateMachine
import id.musenexus.domain.taskchain.TaskChainTemplate
import id.musenexus.domain.taskchain.TaskChainTransitionResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomProviderConfigRepository(
    private val database: NexusDatabase
) : ProviderConfigRepository {
    private val dao = database.providerConfigDao()

    override fun observeAll(): Flow<List<ProviderConfig>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun getById(id: ProviderId): ProviderConfig? =
        dao.getById(id.value)?.toDomain()

    override suspend fun upsert(
        config: ProviderConfig,
        cachedModels: List<ModelInfo>,
        updatedAtEpochMs: Long
    ) {
        dao.upsert(config.toEntity(cachedModels, updatedAtEpochMs))
    }

    override suspend fun getCachedModels(id: ProviderId): List<ModelInfo> =
        dao.getById(id.value)?.decodeCachedModels() ?: emptyList()

    override suspend fun delete(id: ProviderId) {
        dao.deleteById(id.value)
    }
}

class RoomAgentProfileRepository(
    private val database: NexusDatabase
) : AgentProfileRepository {
    private val dao = database.agentProfileDao()

    override fun observeActive(): Flow<List<AgentProfile>> =
        dao.observeActive().map { list -> list.map { it.toDomain() } }

    override fun observeAll(): Flow<List<AgentProfile>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun getById(id: AgentId): AgentProfile? =
        dao.getById(id.value)?.toDomain()

    override suspend fun upsert(profile: AgentProfile) {
        dao.upsert(profile.toEntity())
    }

    override suspend fun setArchived(id: AgentId, archived: Boolean, updatedAtEpochMs: Long) {
        dao.setArchived(id.value, archived, updatedAtEpochMs)
    }

    override suspend fun delete(id: AgentId) {
        dao.deleteById(id.value)
    }
}

class RoomConversationRepository(
    private val database: NexusDatabase
) : ConversationRepository {
    private val dao = database.conversationDao()

    override fun observeConversations(): Flow<List<Conversation>> =
        dao.observeConversations().map { list -> list.map { it.toDomain() } }

    override fun observeMessages(conversationId: ConversationId): Flow<List<ConversationMessage>> =
        dao.observeMessages(conversationId.value).map { list -> list.map { it.toDomain() } }

    override suspend fun getConversation(id: ConversationId): Conversation? =
        dao.getConversation(id.value)?.toDomain()

    override suspend fun upsertConversation(conversation: Conversation) {
        dao.upsertConversation(conversation.toEntity())
    }

    override suspend fun appendMessage(message: ConversationMessage, conversationUpdatedAtEpochMs: Long) {
        database.withTransaction {
            dao.insertMessage(message.toEntity())
            dao.updateTimestamp(message.conversationId.value, conversationUpdatedAtEpochMs)
        }
    }

    override suspend fun markInFlightMessagesInterrupted(): Int =
        dao.markInFlightMessagesInterrupted()

    override suspend fun deleteConversation(id: ConversationId) {
        dao.deleteConversationById(id.value)
    }
}

class RoomBroadcastRepository(
    private val database: NexusDatabase
) : BroadcastRepository {
    private val dao = database.broadcastDao()

    override fun observeRuns(): Flow<List<BroadcastRun>> =
        dao.observeRuns().map { list -> list.map { it.toDomain() } }

    override fun observeItems(runId: BroadcastRunId): Flow<List<BroadcastItem>> =
        dao.observeItems(runId.value).map { list -> list.map { it.toDomain() } }

    override suspend fun getRun(id: BroadcastRunId): BroadcastRun? =
        dao.getRun(id.value)?.toDomain()

    override suspend fun getItems(runId: BroadcastRunId): List<BroadcastItem> =
        dao.getItems(runId.value).map { it.toDomain() }

    override suspend fun saveRunWithItems(run: BroadcastRun, items: List<BroadcastItem>) {
        database.withTransaction {
            dao.upsertRun(run.toEntity())
            dao.upsertItems(items.map { it.toEntity() })
        }
    }

    override suspend fun upsertItem(item: BroadcastItem) {
        dao.upsertItem(item.toEntity())
    }

    override suspend fun updateRunStatus(
        runId: BroadcastRunId,
        status: BroadcastRunStatus,
        completedAtEpochMs: Long?
    ) {
        dao.updateRunStatus(runId.value, status.name, completedAtEpochMs)
    }

    override suspend fun markInFlightBroadcastsInterrupted(completedAtEpochMs: Long): Int =
        database.withTransaction {
            dao.markInFlightItemsInterrupted()
            dao.markInFlightRunsInterrupted(completedAtEpochMs)
        }

    override suspend fun deleteRun(id: BroadcastRunId) {
        dao.deleteRunById(id.value)
    }
}

class RoomTaskChainRepository(
    private val database: NexusDatabase
) : TaskChainRepository {
    private val dao = database.taskChainDao()

    override fun observeTemplates(): Flow<List<TaskChainTemplate>> =
        dao.observeTemplates().map { entities ->
            database.withTransaction {
                entities.mapNotNull { entity ->
                    val steps = dao.getTemplateSteps(entity.id)
                    if (steps.isEmpty()) null else mapTaskChainTemplate(entity, steps)
                }
            }
        }

    override suspend fun getTemplate(id: TaskChainTemplateId): TaskChainTemplate? =
        database.withTransaction {
            val entity = dao.getTemplate(id.value) ?: return@withTransaction null
            val steps = dao.getTemplateSteps(entity.id)
            mapTaskChainTemplate(entity, steps)
        }

    override suspend fun upsertTemplate(template: TaskChainTemplate) {
        val (parent, children) = template.toEntities()
        dao.replaceTemplate(parent, children)
    }

    override suspend fun deleteTemplate(id: TaskChainTemplateId) {
        dao.deleteTemplateById(id.value)
    }

    override fun observeRuns(): Flow<List<TaskChainRunState>> =
        dao.observeRuns().map { entities ->
            database.withTransaction {
                entities.mapNotNull { entity ->
                    val steps = dao.getRunSteps(entity.id)
                    if (steps.isEmpty()) null else mapTaskChainRun(entity, steps)
                }
            }
        }

    override suspend fun getRun(id: TaskChainRunId): TaskChainRunState? =
        database.withTransaction {
            val entity = dao.getRun(id.value) ?: return@withTransaction null
            val steps = dao.getRunSteps(entity.id)
            mapTaskChainRun(entity, steps)
        }

    override suspend fun saveRun(state: TaskChainRunState, templateId: TaskChainTemplateId?) {
        database.withTransaction {
            val resolvedTemplateId = templateId ?: dao.getRun(state.runId.value)?.templateId?.let(::TaskChainTemplateId)
            val (parent, children) = state.toEntities(resolvedTemplateId)
            dao.replaceRun(parent, children)
        }
    }

    override suspend fun markRunningChainsInterrupted(atEpochMs: Long): Int =
        database.withTransaction {
            val runningRuns = dao.getRunsByStatus(TaskChainRunStatus.RUNNING.name)
            var recoveredCount = 0
            for (entity in runningRuns) {
                val steps = dao.getRunSteps(entity.id)
                val state = mapTaskChainRun(entity, steps)
                val safeTimestamp = maxOf(atEpochMs, state.createdAtEpochMs)
                val result = TaskChainStateMachine.transition(state, TaskChainEvent.MarkInterrupted(safeTimestamp))
                if (result is TaskChainTransitionResult.Allowed) {
                    val templateId = entity.templateId?.let(::TaskChainTemplateId)
                    val (updatedParent, updatedChildren) = result.state.toEntities(templateId)
                    dao.replaceRun(updatedParent, updatedChildren)
                    recoveredCount++
                }
            }
            recoveredCount
        }

    override suspend fun deleteRun(id: TaskChainRunId) {
        dao.deleteRunById(id.value)
    }
}

class RoomPromptPresetRepository(
    private val database: NexusDatabase
) : PromptPresetRepository {
    private val dao = database.promptPresetDao()

    override fun observeAll(): Flow<List<PromptPreset>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun getById(id: String): PromptPreset? =
        dao.getById(id)?.toDomain()

    override suspend fun upsert(preset: PromptPreset) {
        dao.upsert(preset.toEntity())
    }

    override suspend fun delete(id: String) {
        dao.deleteById(id)
    }
}

class RoomExecutionRunRepository(
    private val database: NexusDatabase
) : ExecutionRunRepository {
    private val dao = database.executionRunDao()

    override fun observeRecent(limit: Int): Flow<List<ExecutionRun>> {
        require(limit in 1..500) { "limit must be within 1..500" }
        return dao.observeRecent(limit).map { list -> list.map { it.toDomain() } }
    }

    override fun observeEvents(executionRunId: ExecutionRunId): Flow<List<ExecutionEventRecord>> =
        dao.observeEvents(executionRunId.value).map { list -> list.map { it.toDomain() } }

    override suspend fun getById(id: ExecutionRunId): ExecutionRun? =
        dao.getById(id.value)?.toDomain()

    override suspend fun upsertRun(run: ExecutionRun) {
        dao.upsert(run.toEntity())
    }

    override suspend fun appendEvent(event: ExecutionEventRecord) {
        val sanitized = event.copy(detailSanitized = RedactionPolicy.redact(event.detailSanitized))
        dao.insertEvent(sanitized.toEntity())
    }

    override suspend fun markInFlightRunsInterrupted(endedAtEpochMs: Long): Int =
        dao.markInFlightRunsInterrupted(endedAtEpochMs)

    override suspend fun markQueuedRunsCanceled(endedAtEpochMs: Long): Int =
        dao.markQueuedRunsCanceled(endedAtEpochMs)

    override suspend fun deleteEventsOlderThan(cutoffEpochMs: Long): Int =
        dao.deleteEventsOlderThan(cutoffEpochMs)
}
