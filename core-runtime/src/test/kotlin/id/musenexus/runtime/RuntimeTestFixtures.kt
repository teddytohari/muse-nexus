package id.musenexus.runtime

import id.musenexus.adapters.ProviderAdapterRegistry
import id.musenexus.adapters.VaultBackedProviderClient
import id.musenexus.domain.model.AgentId
import id.musenexus.domain.model.AgentProfile
import id.musenexus.domain.model.BroadcastItem
import id.musenexus.domain.model.BroadcastItemStatus
import id.musenexus.domain.model.BroadcastRun
import id.musenexus.domain.model.BroadcastRunId
import id.musenexus.domain.model.BroadcastRunStatus
import id.musenexus.domain.model.Conversation
import id.musenexus.domain.model.ConversationId
import id.musenexus.domain.model.ConversationMessage
import id.musenexus.domain.model.CredentialRef
import id.musenexus.domain.model.ExecutionRun
import id.musenexus.domain.model.ExecutionRunId
import id.musenexus.domain.model.ExecutionRunStatus
import id.musenexus.domain.model.MessageId
import id.musenexus.domain.model.MessageStatus
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.ProviderId
import id.musenexus.domain.model.TaskChainRunId
import id.musenexus.domain.model.TaskChainTemplateId
import id.musenexus.domain.provider.AdapterType
import id.musenexus.domain.provider.AuthScheme
import id.musenexus.domain.provider.CapabilityQualificationStatus
import id.musenexus.domain.provider.ConnectionTestResult
import id.musenexus.domain.provider.GenerationRequest
import id.musenexus.domain.provider.ModelInfo
import id.musenexus.domain.provider.ProviderAdapter
import id.musenexus.domain.provider.ProviderCapabilities
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.provider.StreamEvent
import id.musenexus.domain.repository.AgentProfileRepository
import id.musenexus.domain.repository.BroadcastRepository
import id.musenexus.domain.repository.ConversationRepository
import id.musenexus.domain.repository.ExecutionEventRecord
import id.musenexus.domain.repository.ExecutionRunRepository
import id.musenexus.domain.repository.ProviderConfigRepository
import id.musenexus.domain.repository.TaskChainRepository
import id.musenexus.domain.security.RedactionPolicy
import id.musenexus.domain.security.SecretNotFoundException
import id.musenexus.domain.security.SecretVault
import id.musenexus.domain.taskchain.TaskChainEvent
import id.musenexus.domain.taskchain.TaskChainRunState
import id.musenexus.domain.taskchain.TaskChainRunStatus
import id.musenexus.domain.taskchain.TaskChainStateMachine
import id.musenexus.domain.taskchain.TaskChainTemplate
import id.musenexus.domain.taskchain.TaskChainTransitionResult
import id.musenexus.runtime.common.IdGenerator
import id.musenexus.runtime.common.RuntimeClock
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class FakeRuntimeClock(startMs: Long = 10_000L) : RuntimeClock {
    private val current = AtomicLong(startMs)
    override fun nowEpochMs(): Long = current.getAndAdd(10L)
}

internal class SequentialIdGenerator : IdGenerator {
    private val seq = AtomicInteger(1)
    override fun nextId(prefix: String): String = "${prefix}_${seq.getAndIncrement()}"
}

internal class FakeSecretVault : SecretVault {
    private val secrets = mutableMapOf<String, CharArray>()
    var wipeVerifiedCount = 0

    override suspend fun put(credentialRef: CredentialRef, secret: CharArray) {
        secrets[credentialRef.value] = secret.copyOf()
        secret.fill('\u0000')
    }

    override suspend fun getFingerprint(credentialRef: CredentialRef): String? =
        if (secrets.containsKey(credentialRef.value)) "••••fake" else null

    override suspend fun <T> withSecret(credentialRef: CredentialRef, block: suspend (secret: CharArray) -> T): T {
        val raw = secrets[credentialRef.value] ?: throw SecretNotFoundException(credentialRef)
        val buffer = raw.copyOf()
        return try {
            block(buffer)
        } finally {
            buffer.fill('\u0000')
            if (buffer.all { it == '\u0000' }) {
                wipeVerifiedCount++
            }
        }
    }

    override suspend fun delete(credentialRef: CredentialRef) {
        secrets.remove(credentialRef.value)?.fill('\u0000')
    }

    override suspend fun exists(credentialRef: CredentialRef): Boolean =
        secrets.containsKey(credentialRef.value)
}

internal class ScriptedProviderAdapter(
    override val adapterType: AdapterType = AdapterType.OPENAI,
    override val authScheme: AuthScheme = AuthScheme.BEARER_TOKEN,
    private val onStream: (ProviderConfig, String?, GenerationRequest) -> Flow<StreamEvent>
) : ProviderAdapter {

    override val defaultCapabilities: ProviderCapabilities = ProviderCapabilities(
        supportsStreaming = true,
        supportsSystemPrompt = true,
        supportsModelListing = true,
        supportsToolCalling = false,
        supportsVisionInput = false,
        reportsUsageMetadata = true,
        supportsReasoningTokens = true,
        supportsTemperature = true,
        maxContextTokensKnown = 128_000
    )

    override suspend fun testConnection(config: ProviderConfig, apiKey: String?): ConnectionTestResult =
        ConnectionTestResult.Success(10L, 1, "OK")

    override suspend fun listModels(config: ProviderConfig, apiKey: String?): Result<List<ModelInfo>> =
        Result.success(listOf(ModelInfo(ModelId("mock-model"), "Mock Model")))

    override fun streamChat(
        config: ProviderConfig,
        apiKey: String?,
        request: GenerationRequest
    ): Flow<StreamEvent> = onStream(config, apiKey, request)
}

internal class InMemoryExecutionRunRepository : ExecutionRunRepository {
    private val mutex = Mutex()
    private val runs = linkedMapOf<ExecutionRunId, ExecutionRun>()
    private val events = mutableMapOf<ExecutionRunId, MutableList<ExecutionEventRecord>>()
    private val runsFlow = MutableStateFlow<List<ExecutionRun>>(emptyList())
    private val nextEventId = AtomicLong(1L)

    override fun observeRecent(limit: Int): Flow<List<ExecutionRun>> =
        runsFlow.map { it.sortedByDescending { r -> r.startedAtEpochMs }.take(limit) }

    override fun observeEvents(executionRunId: ExecutionRunId): Flow<List<ExecutionEventRecord>> =
        runsFlow.map { events[executionRunId].orEmpty().toList() }

    override suspend fun getById(id: ExecutionRunId): ExecutionRun? = mutex.withLock { runs[id] }

    override suspend fun upsertRun(run: ExecutionRun) {
        mutex.withLock {
            val existingByIdem = runs.values.firstOrNull { it.idempotencyKey == run.idempotencyKey && it.id != run.id }
            require(existingByIdem == null) { "Duplicate idempotencyKey: ${run.idempotencyKey.value}" }
            runs[run.id] = run
            runsFlow.value = runs.values.toList()
        }
    }

    override suspend fun appendEvent(event: ExecutionEventRecord) {
        mutex.withLock {
            require(runs.containsKey(event.executionRunId)) {
                "FK violation: missing ExecutionRun ${event.executionRunId.value}"
            }
            val list = events.getOrPut(event.executionRunId) { mutableListOf() }
            list.add(
                event.copy(
                    id = nextEventId.getAndIncrement(),
                    detailSanitized = RedactionPolicy.redact(event.detailSanitized)
                )
            )
            runsFlow.value = runs.values.toList()
        }
    }

    override suspend fun markInFlightRunsInterrupted(endedAtEpochMs: Long): Int = mutex.withLock {
        var count = 0
        for ((id, run) in runs.entries.toList()) {
            if (run.status == ExecutionRunStatus.RUNNING || run.status == ExecutionRunStatus.STREAMING) {
                runs[id] = run.copy(
                    status = ExecutionRunStatus.INTERRUPTED,
                    endedAtEpochMs = maxOf(endedAtEpochMs, run.startedAtEpochMs)
                )
                count++
            }
        }
        runsFlow.value = runs.values.toList()
        count
    }

    override suspend fun markQueuedRunsCanceled(endedAtEpochMs: Long): Int = mutex.withLock {
        var count = 0
        for ((id, run) in runs.entries.toList()) {
            if (run.status == ExecutionRunStatus.QUEUED) {
                runs[id] = run.copy(
                    status = ExecutionRunStatus.CANCELED,
                    endedAtEpochMs = maxOf(endedAtEpochMs, run.startedAtEpochMs)
                )
                count++
            }
        }
        runsFlow.value = runs.values.toList()
        count
    }

    override suspend fun deleteEventsOlderThan(cutoffEpochMs: Long): Int = mutex.withLock {
        var deleted = 0
        for (list in events.values) {
            val before = list.size
            list.removeAll { it.timestampEpochMs < cutoffEpochMs }
            deleted += before - list.size
        }
        deleted
    }

    suspend fun allEventsSnapshot(): List<ExecutionEventRecord> = mutex.withLock {
        events.values.flatten()
    }
}

internal class InMemoryConversationRepository : ConversationRepository {
    private val mutex = Mutex()
    private val conversations = linkedMapOf<ConversationId, Conversation>()
    private val messages = mutableMapOf<ConversationId, LinkedHashMap<MessageId, ConversationMessage>>()
    private val convFlow = MutableStateFlow<List<Conversation>>(emptyList())
    private val msgFlow = MutableStateFlow<Map<ConversationId, List<ConversationMessage>>>(emptyMap())

    override fun observeConversations(): Flow<List<Conversation>> = convFlow

    override fun observeMessages(conversationId: ConversationId): Flow<List<ConversationMessage>> =
        msgFlow.map { it[conversationId].orEmpty() }

    override suspend fun getConversation(id: ConversationId): Conversation? = mutex.withLock { conversations[id] }

    override suspend fun upsertConversation(conversation: Conversation) {
        mutex.withLock {
            conversations[conversation.id] = conversation
            convFlow.value = conversations.values.sortedByDescending { it.updatedAtEpochMs }
        }
    }

    override suspend fun appendMessage(message: ConversationMessage, conversationUpdatedAtEpochMs: Long) {
        mutex.withLock {
            val conv = conversations[message.conversationId]
                ?: error("FK violation: missing Conversation ${message.conversationId.value}")
            val map = messages.getOrPut(message.conversationId) { linkedMapOf() }
            map[message.id] = message
            conversations[message.conversationId] = conv.copy(updatedAtEpochMs = conversationUpdatedAtEpochMs)
            convFlow.value = conversations.values.sortedByDescending { it.updatedAtEpochMs }
            msgFlow.value = messages.mapValues { (_, m) -> m.values.sortedBy { it.createdAtEpochMs } }
        }
    }

    override suspend fun markInFlightMessagesInterrupted(): Int = mutex.withLock {
        var count = 0
        for ((convId, map) in messages) {
            for ((msgId, msg) in map.entries.toList()) {
                if (msg.status == MessageStatus.PENDING || msg.status == MessageStatus.STREAMING) {
                    map[msgId] = msg.copy(status = MessageStatus.PARTIAL_INTERRUPTED)
                    count++
                }
            }
        }
        msgFlow.value = messages.mapValues { (_, m) -> m.values.sortedBy { it.createdAtEpochMs } }
        count
    }

    override suspend fun deleteConversation(id: ConversationId) {
        mutex.withLock {
            conversations.remove(id)
            messages.remove(id)
            convFlow.value = conversations.values.toList()
            msgFlow.value = messages.mapValues { (_, m) -> m.values.sortedBy { it.createdAtEpochMs } }
        }
    }
}

internal class InMemoryBroadcastRepository(
    private val executionRepo: InMemoryExecutionRunRepository? = null
) : BroadcastRepository {
    private val mutex = Mutex()
    private val runs = linkedMapOf<BroadcastRunId, BroadcastRun>()
    private val items = mutableMapOf<BroadcastRunId, LinkedHashMap<String, BroadcastItem>>()
    private val runsFlow = MutableStateFlow<List<BroadcastRun>>(emptyList())
    private val itemsFlow = MutableStateFlow<Map<BroadcastRunId, List<BroadcastItem>>>(emptyMap())

    override fun observeRuns(): Flow<List<BroadcastRun>> = runsFlow

    override fun observeItems(runId: BroadcastRunId): Flow<List<BroadcastItem>> =
        itemsFlow.map { it[runId].orEmpty() }

    override suspend fun getRun(id: BroadcastRunId): BroadcastRun? = mutex.withLock { runs[id] }

    override suspend fun getItems(runId: BroadcastRunId): List<BroadcastItem> = mutex.withLock {
        items[runId]?.values?.sortedBy { it.sortOrder }.orEmpty()
    }

    override suspend fun saveRunWithItems(run: BroadcastRun, items: List<BroadcastItem>) {
        mutex.withLock {
            for (item in items) {
                val execId = item.executionRunId
                if (execId != null && executionRepo != null) {
                    require(executionRepo.getById(execId) != null) {
                        "FK violation: missing ExecutionRun ${execId.value}"
                    }
                }
            }
            runs[run.id] = run
            val map = linkedMapOf<String, BroadcastItem>()
            for (item in items.sortedBy { it.sortOrder }) {
                map[item.id] = item
            }
            this.items[run.id] = map
            publishLocked()
        }
    }

    override suspend fun upsertItem(item: BroadcastItem) {
        mutex.withLock {
            require(runs.containsKey(item.broadcastRunId)) {
                "FK violation: missing BroadcastRun ${item.broadcastRunId.value}"
            }
            val execId = item.executionRunId
            if (execId != null && executionRepo != null) {
                require(executionRepo.getById(execId) != null) {
                    "FK violation: missing ExecutionRun ${execId.value}"
                }
            }
            val map = items.getOrPut(item.broadcastRunId) { linkedMapOf() }
            map[item.id] = item
            publishLocked()
        }
    }

    override suspend fun updateRunStatus(
        runId: BroadcastRunId,
        status: BroadcastRunStatus,
        completedAtEpochMs: Long?
    ) {
        mutex.withLock {
            val current = runs[runId] ?: return
            runs[runId] = current.copy(status = status, completedAtEpochMs = completedAtEpochMs)
            publishLocked()
        }
    }

    override suspend fun markInFlightBroadcastsInterrupted(completedAtEpochMs: Long): Int = mutex.withLock {
        var runsCount = 0
        for ((_, map) in items) {
            for ((itemId, item) in map.entries.toList()) {
                if (item.status == BroadcastItemStatus.RUNNING || item.status == BroadcastItemStatus.STREAMING) {
                    map[itemId] = item.copy(status = BroadcastItemStatus.INTERRUPTED)
                }
            }
        }
        for ((runId, run) in runs.entries.toList()) {
            if (run.status == BroadcastRunStatus.PENDING || run.status == BroadcastRunStatus.RUNNING) {
                runs[runId] = run.copy(
                    status = BroadcastRunStatus.INTERRUPTED,
                    completedAtEpochMs = maxOf(completedAtEpochMs, run.createdAtEpochMs)
                )
                runsCount++
            }
        }
        publishLocked()
        runsCount
    }

    override suspend fun deleteRun(id: BroadcastRunId) {
        mutex.withLock {
            runs.remove(id)
            items.remove(id)
            publishLocked()
        }
    }

    private fun publishLocked() {
        runsFlow.value = runs.values.sortedByDescending { it.createdAtEpochMs }
        itemsFlow.value = items.mapValues { (_, map) -> map.values.sortedBy { it.sortOrder } }
    }
}

internal class InMemoryTaskChainRepository(
    private val executionRepo: InMemoryExecutionRunRepository? = null
) : TaskChainRepository {
    private val mutex = Mutex()
    private val templates = linkedMapOf<TaskChainTemplateId, TaskChainTemplate>()
    private val runs = linkedMapOf<TaskChainRunId, Pair<TaskChainRunState, TaskChainTemplateId?>>()
    private val templatesFlow = MutableStateFlow<List<TaskChainTemplate>>(emptyList())
    private val runsFlow = MutableStateFlow<List<TaskChainRunState>>(emptyList())

    override fun observeTemplates(): Flow<List<TaskChainTemplate>> = templatesFlow

    override suspend fun getTemplate(id: TaskChainTemplateId): TaskChainTemplate? =
        mutex.withLock { templates[id] }

    override suspend fun upsertTemplate(template: TaskChainTemplate) {
        mutex.withLock {
            templates[template.id] = template
            templatesFlow.value = templates.values.sortedByDescending { it.updatedAtEpochMs }
        }
    }

    override suspend fun deleteTemplate(id: TaskChainTemplateId) {
        mutex.withLock {
            templates.remove(id)
            for ((runId, pair) in runs.entries.toList()) {
                if (pair.second == id) {
                    runs[runId] = pair.first to null
                }
            }
            templatesFlow.value = templates.values.sortedByDescending { it.updatedAtEpochMs }
        }
    }

    override fun observeRuns(): Flow<List<TaskChainRunState>> = runsFlow

    override suspend fun getRun(id: TaskChainRunId): TaskChainRunState? =
        mutex.withLock { runs[id]?.first }

    suspend fun getTemplateIdForRun(id: TaskChainRunId): TaskChainTemplateId? =
        mutex.withLock { runs[id]?.second }

    override suspend fun saveRun(state: TaskChainRunState, templateId: TaskChainTemplateId?) {
        mutex.withLock {
            if (executionRepo != null) {
                for (step in state.steps) {
                    val execId = step.executionRunId
                    if (execId != null) {
                        require(executionRepo.getById(execId) != null) {
                            "FK violation: missing ExecutionRun ${execId.value}"
                        }
                    }
                }
            }
            val effectiveTemplateId = templateId ?: runs[state.runId]?.second
            runs[state.runId] = state to effectiveTemplateId
            runsFlow.value = runs.values.map { it.first }.sortedByDescending { it.createdAtEpochMs }
        }
    }

    override suspend fun markRunningChainsInterrupted(atEpochMs: Long): Int = mutex.withLock {
        var recovered = 0
        for ((runId, pair) in runs.entries.toList()) {
            val state = pair.first
            if (state.status == TaskChainRunStatus.RUNNING) {
                val safeTs = maxOf(atEpochMs, state.createdAtEpochMs)
                val res = TaskChainStateMachine.transition(state, TaskChainEvent.MarkInterrupted(safeTs))
                if (res is TaskChainTransitionResult.Allowed) {
                    runs[runId] = res.state to pair.second
                    recovered++
                }
            }
        }
        runsFlow.value = runs.values.map { it.first }.sortedByDescending { it.createdAtEpochMs }
        recovered
    }

    override suspend fun deleteRun(id: TaskChainRunId) {
        mutex.withLock {
            runs.remove(id)
            runsFlow.value = runs.values.map { it.first }.sortedByDescending { it.createdAtEpochMs }
        }
    }
}

internal class InMemoryProviderConfigRepository : ProviderConfigRepository {
    private val map = linkedMapOf<ProviderId, ProviderConfig>()
    private val flow = MutableStateFlow<List<ProviderConfig>>(emptyList())

    override fun observeAll(): Flow<List<ProviderConfig>> = flow
    override suspend fun getById(id: ProviderId): ProviderConfig? = map[id]
    override suspend fun upsert(config: ProviderConfig, cachedModels: List<ModelInfo>, updatedAtEpochMs: Long) {
        map[config.id] = config
        flow.value = map.values.toList()
    }
    override suspend fun getCachedModels(id: ProviderId): List<ModelInfo> = emptyList()
    override suspend fun delete(id: ProviderId) {
        map.remove(id)
        flow.value = map.values.toList()
    }
}

internal class InMemoryAgentProfileRepository : AgentProfileRepository {
    private val map = linkedMapOf<AgentId, AgentProfile>()
    private val flow = MutableStateFlow<List<AgentProfile>>(emptyList())

    override fun observeActive(): Flow<List<AgentProfile>> = flow.map { it.filterNot { a -> a.isArchived } }
    override fun observeAll(): Flow<List<AgentProfile>> = flow
    override suspend fun getById(id: AgentId): AgentProfile? = map[id]
    override suspend fun upsert(profile: AgentProfile) {
        map[profile.id] = profile
        flow.value = map.values.toList()
    }
    override suspend fun setArchived(id: AgentId, archived: Boolean, updatedAtEpochMs: Long) {
        map[id]?.let { map[id] = it.copy(isArchived = archived, updatedAtEpochMs = updatedAtEpochMs) }
        flow.value = map.values.toList()
    }
    override suspend fun delete(id: AgentId) {
        map.remove(id)
        flow.value = map.values.toList()
    }
}

internal fun testCapabilities(): ProviderCapabilities = ProviderCapabilities(
    supportsStreaming = true,
    supportsSystemPrompt = true,
    supportsModelListing = true,
    supportsToolCalling = false,
    supportsVisionInput = false,
    reportsUsageMetadata = true,
    supportsReasoningTokens = true,
    supportsTemperature = true,
    maxContextTokensKnown = 128_000
)

internal fun testProviderConfig(
    id: String = "prov-1",
    adapterType: AdapterType = AdapterType.OPENAI,
    credentialRef: String? = "alias_$id"
): ProviderConfig = ProviderConfig(
    id = ProviderId(id),
    displayName = "Provider $id",
    adapterType = adapterType,
    baseUrl = "https://api.example.com/v1",
    authScheme = AuthScheme.BEARER_TOKEN,
    credentialRef = credentialRef?.let(::CredentialRef),
    declaredCapabilities = testCapabilities()
)

internal fun buildVaultClient(
    vault: FakeSecretVault,
    vararg pairs: Pair<ProviderConfig, ProviderAdapter>
): VaultBackedProviderClient {
    val registry = ProviderAdapterRegistry()
    for ((cfg, adapter) in pairs) {
        registry.register(
            providerId = cfg.id,
            adapter = adapter,
            displayName = cfg.displayName,
            qualificationStatus = CapabilityQualificationStatus.MOCK_CONFORMANT
        )
    }
    return VaultBackedProviderClient(registry, vault)
}
