package id.musenexus.app

import id.musenexus.adapters.ProviderAdapterRegistry
import id.musenexus.adapters.VaultBackedProviderClient
import id.musenexus.app.di.AppContainer
import id.musenexus.app.di.SettingsBackupGateway
import id.musenexus.app.platform.ConnectivityMonitor
import id.musenexus.data.export.ImportConflictStrategy
import id.musenexus.data.export.ImportResult
import id.musenexus.data.export.ImportSummary
import id.musenexus.domain.model.AgentId
import id.musenexus.domain.model.AgentProfile
import id.musenexus.domain.model.AppPreferences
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
import id.musenexus.domain.model.FinishReason
import id.musenexus.domain.model.MessageStatus
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.PromptPreset
import id.musenexus.domain.model.ProviderId
import id.musenexus.domain.model.TaskChainRunId
import id.musenexus.domain.model.TaskChainTemplateId
import id.musenexus.domain.model.TokenUsage
import id.musenexus.domain.provider.AdapterType
import id.musenexus.domain.provider.AuthScheme
import id.musenexus.domain.provider.CapabilityQualificationStatus
import id.musenexus.domain.provider.ConnectionTestResult
import id.musenexus.domain.provider.GenerationRequest
import id.musenexus.domain.provider.ModelInfo
import id.musenexus.domain.provider.ProviderAdapter
import id.musenexus.domain.provider.ProviderCapabilities
import id.musenexus.domain.provider.ProviderCapabilityRegistry
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.provider.StreamEvent
import id.musenexus.domain.repository.AgentProfileRepository
import id.musenexus.domain.repository.AppPreferencesRepository
import id.musenexus.domain.repository.BroadcastRepository
import id.musenexus.domain.repository.ConversationRepository
import id.musenexus.domain.repository.ExecutionEventRecord
import id.musenexus.domain.repository.ExecutionRunRepository
import id.musenexus.domain.repository.PromptPresetRepository
import id.musenexus.domain.repository.ProviderConfigRepository
import id.musenexus.domain.repository.TaskChainRepository
import id.musenexus.domain.resource.ResourceBudgetConfig
import id.musenexus.domain.security.SecretFingerprint
import id.musenexus.domain.security.SecretNotFoundException
import id.musenexus.domain.security.SecretVault
import id.musenexus.domain.taskchain.TaskChainRunState
import id.musenexus.domain.taskchain.TaskChainRunStatus
import id.musenexus.domain.taskchain.TaskChainTemplate
import id.musenexus.runtime.broadcast.BroadcastExecutor
import id.musenexus.runtime.chat.ChatExecutionEngine
import id.musenexus.runtime.recovery.StartupRecoveryCoordinator
import id.musenexus.runtime.recovery.StartupRecoveryReport
import id.musenexus.runtime.resource.ResourceBudgetManager
import id.musenexus.runtime.taskchain.TaskChainExecutor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class FakeSecretVault : SecretVault {
    private val store = mutableMapOf<CredentialRef, String>()
    private val fingerprints = mutableMapOf<CredentialRef, String>()

    override suspend fun put(credentialRef: CredentialRef, secret: CharArray) {
        val fp = SecretFingerprint.mask(secret)
        store[credentialRef] = String(secret)
        fingerprints[credentialRef] = fp
    }

    override suspend fun getFingerprint(credentialRef: CredentialRef): String? =
        fingerprints[credentialRef]

    override suspend fun <T> withSecret(
        credentialRef: CredentialRef,
        block: suspend (secret: CharArray) -> T
    ): T {
        val raw = store[credentialRef] ?: throw SecretNotFoundException(credentialRef)
        val buffer = raw.toCharArray()
        return try {
            block(buffer)
        } finally {
            buffer.fill('\u0000')
        }
    }

    override suspend fun delete(credentialRef: CredentialRef) {
        store.remove(credentialRef)
        fingerprints.remove(credentialRef)
    }

    override suspend fun exists(credentialRef: CredentialRef): Boolean = store.containsKey(credentialRef)
}

class FakeConnectivityMonitor(initialOnline: Boolean = true) : ConnectivityMonitor {
    private val _isOnline = MutableStateFlow(initialOnline)
    override val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()
    fun setOnline(online: Boolean) { _isOnline.value = online }
    override fun start() = Unit
    override fun stop() = Unit
}

class InMemoryProviderConfigRepository : ProviderConfigRepository {
    private val configs = MutableStateFlow<Map<ProviderId, ProviderConfig>>(emptyMap())
    private val models = mutableMapOf<ProviderId, List<ModelInfo>>()

    override fun observeAll(): Flow<List<ProviderConfig>> = configs.map { it.values.toList() }
    override suspend fun getById(id: ProviderId): ProviderConfig? = configs.value[id]
    override suspend fun upsert(config: ProviderConfig, cachedModels: List<ModelInfo>, updatedAtEpochMs: Long) {
        configs.update { it + (config.id to config) }
        models[config.id] = cachedModels
    }
    override suspend fun getCachedModels(id: ProviderId): List<ModelInfo> = models[id].orEmpty()
    override suspend fun delete(id: ProviderId) {
        configs.update { it - id }
        models.remove(id)
    }
}

class InMemoryAgentProfileRepository : AgentProfileRepository {
    private val agents = MutableStateFlow<Map<AgentId, AgentProfile>>(emptyMap())
    override fun observeActive(): Flow<List<AgentProfile>> =
        agents.map { map -> map.values.filter { !it.isArchived } }
    override fun observeAll(): Flow<List<AgentProfile>> = agents.map { it.values.toList() }
    override suspend fun getById(id: AgentId): AgentProfile? = agents.value[id]
    override suspend fun upsert(profile: AgentProfile) { agents.update { it + (profile.id to profile) } }
    override suspend fun setArchived(id: AgentId, archived: Boolean, updatedAtEpochMs: Long) {
        agents.update { map ->
            val current = map[id] ?: return@update map
            map + (id to current.copy(isArchived = archived, updatedAtEpochMs = updatedAtEpochMs))
        }
    }
    override suspend fun delete(id: AgentId) { agents.update { it - id } }
}

class InMemoryConversationRepository : ConversationRepository {
    private val conversations = MutableStateFlow<Map<ConversationId, Conversation>>(emptyMap())
    private val messages = MutableStateFlow<Map<ConversationId, List<ConversationMessage>>>(emptyMap())

    override fun observeConversations(): Flow<List<Conversation>> =
        conversations.map { map -> map.values.sortedByDescending { it.updatedAtEpochMs } }

    override fun observeMessages(conversationId: ConversationId): Flow<List<ConversationMessage>> =
        messages.map { it[conversationId].orEmpty() }

    override suspend fun getConversation(id: ConversationId): Conversation? = conversations.value[id]

    override suspend fun upsertConversation(conversation: Conversation) {
        conversations.update { it + (conversation.id to conversation) }
    }

    override suspend fun appendMessage(message: ConversationMessage, conversationUpdatedAtEpochMs: Long) {
        messages.update { map ->
            val list = map[message.conversationId].orEmpty().filterNot { it.id == message.id } + message
            map + (message.conversationId to list.sortedBy { it.createdAtEpochMs })
        }
        conversations.update { map ->
            val conv = map[message.conversationId] ?: return@update map
            map + (conv.id to conv.copy(updatedAtEpochMs = maxOf(conv.updatedAtEpochMs, conversationUpdatedAtEpochMs)))
        }
    }

    override suspend fun markInFlightMessagesInterrupted(): Int {
        var count = 0
        messages.update { map ->
            map.mapValues { (_, list) ->
                list.map { msg ->
                    if (msg.status == MessageStatus.STREAMING || msg.status == MessageStatus.PENDING) {
                        count++
                        msg.copy(status = MessageStatus.PARTIAL_INTERRUPTED)
                    } else msg
                }
            }
        }
        return count
    }

    override suspend fun deleteConversation(id: ConversationId) {
        conversations.update { it - id }
        messages.update { it - id }
    }
}

class InMemoryBroadcastRepository : BroadcastRepository {
    private val runs = MutableStateFlow<Map<BroadcastRunId, BroadcastRun>>(emptyMap())
    private val items = MutableStateFlow<Map<BroadcastRunId, List<BroadcastItem>>>(emptyMap())

    override fun observeRuns(): Flow<List<BroadcastRun>> =
        runs.map { map -> map.values.sortedByDescending { it.createdAtEpochMs } }

    override fun observeItems(runId: BroadcastRunId): Flow<List<BroadcastItem>> =
        items.map { it[runId].orEmpty().sortedBy { item -> item.sortOrder } }

    override suspend fun getRun(id: BroadcastRunId): BroadcastRun? = runs.value[id]
    override suspend fun getItems(runId: BroadcastRunId): List<BroadcastItem> =
        items.value[runId].orEmpty().sortedBy { it.sortOrder }

    override suspend fun saveRunWithItems(run: BroadcastRun, items: List<BroadcastItem>) {
        runs.update { it + (run.id to run) }
        this.items.update { it + (run.id to items) }
    }

    override suspend fun upsertItem(item: BroadcastItem) {
        items.update { map ->
            val list = map[item.broadcastRunId].orEmpty().filterNot { it.id == item.id } + item
            map + (item.broadcastRunId to list.sortedBy { it.sortOrder })
        }
    }

    override suspend fun updateRunStatus(runId: BroadcastRunId, status: BroadcastRunStatus, completedAtEpochMs: Long?) {
        runs.update { map ->
            val cur = map[runId] ?: return@update map
            map + (runId to cur.copy(status = status, completedAtEpochMs = completedAtEpochMs))
        }
    }

    override suspend fun markInFlightBroadcastsInterrupted(completedAtEpochMs: Long): Int {
        var count = 0
        runs.update { map ->
            map.mapValues { (_, r) ->
                if (r.status == BroadcastRunStatus.RUNNING) {
                    count++
                    r.copy(status = BroadcastRunStatus.INTERRUPTED, completedAtEpochMs = maxOf(r.createdAtEpochMs, completedAtEpochMs))
                } else r
            }
        }
        items.update { map ->
            map.mapValues { (_, list) ->
                list.map { item ->
                    if (item.status == BroadcastItemStatus.RUNNING || item.status == BroadcastItemStatus.STREAMING) {
                        item.copy(status = BroadcastItemStatus.INTERRUPTED)
                    } else item
                }
            }
        }
        return count
    }

    override suspend fun deleteRun(id: BroadcastRunId) {
        runs.update { it - id }
        items.update { it - id }
    }
}

class InMemoryTaskChainRepository : TaskChainRepository {
    private val templates = MutableStateFlow<Map<TaskChainTemplateId, TaskChainTemplate>>(emptyMap())
    private val runs = MutableStateFlow<Map<TaskChainRunId, TaskChainRunState>>(emptyMap())

    override fun observeTemplates(): Flow<List<TaskChainTemplate>> = templates.map { it.values.toList() }
    override suspend fun getTemplate(id: TaskChainTemplateId): TaskChainTemplate? = templates.value[id]
    override suspend fun upsertTemplate(template: TaskChainTemplate) { templates.update { it + (template.id to template) } }
    override suspend fun deleteTemplate(id: TaskChainTemplateId) { templates.update { it - id } }

    override fun observeRuns(): Flow<List<TaskChainRunState>> =
        runs.map { map -> map.values.sortedByDescending { it.createdAtEpochMs } }

    override suspend fun getRun(id: TaskChainRunId): TaskChainRunState? = runs.value[id]
    override suspend fun saveRun(state: TaskChainRunState, templateId: TaskChainTemplateId?) {
        runs.update { it + (state.runId to state) }
    }

    override suspend fun markRunningChainsInterrupted(atEpochMs: Long): Int {
        var count = 0
        runs.update { map ->
            map.mapValues { (_, r) ->
                if (r.status == TaskChainRunStatus.RUNNING) {
                    count++
                    r.copy(status = TaskChainRunStatus.INTERRUPTED, completedAtEpochMs = maxOf(r.createdAtEpochMs, atEpochMs))
                } else r
            }
        }
        return count
    }

    override suspend fun deleteRun(id: TaskChainRunId) { runs.update { it - id } }
}

class InMemoryPromptPresetRepository : PromptPresetRepository {
    private val presets = MutableStateFlow<Map<String, PromptPreset>>(emptyMap())
    override fun observeAll(): Flow<List<PromptPreset>> = presets.map { it.values.toList() }
    override suspend fun getById(id: String): PromptPreset? = presets.value[id]
    override suspend fun upsert(preset: PromptPreset) { presets.update { it + (preset.id to preset) } }
    override suspend fun delete(id: String) { presets.update { it - id } }
}

class InMemoryExecutionRunRepository : ExecutionRunRepository {
    private val runs = MutableStateFlow<Map<ExecutionRunId, ExecutionRun>>(emptyMap())
    private val events = MutableStateFlow<List<ExecutionEventRecord>>(emptyList())
    private var nextEventId = 1L

    override fun observeRecent(limit: Int): Flow<List<ExecutionRun>> =
        runs.map { map -> map.values.sortedByDescending { it.startedAtEpochMs }.take(limit) }

    override fun observeEvents(executionRunId: ExecutionRunId): Flow<List<ExecutionEventRecord>> =
        events.map { list -> list.filter { it.executionRunId == executionRunId } }

    override suspend fun getById(id: ExecutionRunId): ExecutionRun? = runs.value[id]
    override suspend fun upsertRun(run: ExecutionRun) { runs.update { it + (run.id to run) } }

    override suspend fun appendEvent(event: ExecutionEventRecord) {
        events.update { it + event.copy(id = nextEventId++) }
    }

    override suspend fun markInFlightRunsInterrupted(endedAtEpochMs: Long): Int {
        var count = 0
        runs.update { map ->
            map.mapValues { (_, r) ->
                if (r.status == ExecutionRunStatus.RUNNING || r.status == ExecutionRunStatus.STREAMING) {
                    count++
                    r.copy(status = ExecutionRunStatus.INTERRUPTED, endedAtEpochMs = maxOf(r.startedAtEpochMs, endedAtEpochMs))
                } else r
            }
        }
        return count
    }

    override suspend fun markQueuedRunsCanceled(endedAtEpochMs: Long): Int {
        var count = 0
        runs.update { map ->
            map.mapValues { (_, r) ->
                if (r.status == ExecutionRunStatus.QUEUED) {
                    count++
                    r.copy(status = ExecutionRunStatus.CANCELED, endedAtEpochMs = maxOf(r.startedAtEpochMs, endedAtEpochMs))
                } else r
            }
        }
        return count
    }

    override suspend fun deleteEventsOlderThan(cutoffEpochMs: Long): Int {
        var removed = 0
        events.update { list ->
            val kept = list.filter { it.timestampEpochMs >= cutoffEpochMs }
            removed = list.size - kept.size
            kept
        }
        return removed
    }
}

class InMemoryAppPreferencesRepository(initial: AppPreferences = AppPreferences()) : AppPreferencesRepository {
    private val _prefs = MutableStateFlow(initial)
    override val preferences: Flow<AppPreferences> = _prefs.asStateFlow()
    override suspend fun update(transform: (AppPreferences) -> AppPreferences) {
        _prefs.update(transform)
    }
}

class ScriptedProviderAdapter(
    override val adapterType: AdapterType = AdapterType.OPENAI,
    override val authScheme: AuthScheme = AuthScheme.BEARER_TOKEN,
    override val defaultCapabilities: ProviderCapabilities = ProviderCapabilities(
        supportsStreaming = true,
        supportsSystemPrompt = true,
        supportsModelListing = true,
        supportsToolCalling = false,
        supportsVisionInput = false,
        reportsUsageMetadata = true,
        supportsReasoningTokens = false,
        supportsTemperature = true
    ),
    var connectionResult: ConnectionTestResult = ConnectionTestResult.Success(
        latencyMs = 42L,
        availableModelsCount = 2,
        message = "OK"
    ),
    var models: List<ModelInfo> = listOf(
        ModelInfo(ModelId("gpt-4o-mini"), "GPT-4o mini"),
        ModelInfo(ModelId("gpt-4.1-mini"), "GPT-4.1 mini")
    ),
    var streamHandler: (ProviderConfig, GenerationRequest) -> Flow<StreamEvent> = { _, req ->
        flow {
            emit(StreamEvent.Started("req_test"))
            emit(StreamEvent.TextDelta("Halo dari ${req.modelId.value}"))
            emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
        }
    }
) : ProviderAdapter {
    override suspend fun testConnection(config: ProviderConfig, apiKey: String?): ConnectionTestResult = connectionResult
    override suspend fun listModels(config: ProviderConfig, apiKey: String?): Result<List<ModelInfo>> = Result.success(models)
    override fun streamChat(config: ProviderConfig, apiKey: String?, request: GenerationRequest): Flow<StreamEvent> =
        streamHandler(config, request)
}

class FakeSettingsBackupGateway(
    var exportPayload: String = """{"schemaVersion":1,"app":"muse-nexus","exportedAt":"2026-12-26T00:00:00Z","providers":[],"agents":[],"presets":[],"taskChainTemplates":[]}""",
    var importResult: ImportResult = ImportResult.Success(ImportSummary(1, 0, 0, 0, 0, 0, 0, 0))
) : SettingsBackupGateway {
    var lastConflictStrategy: ImportConflictStrategy? = null
    override suspend fun exportJson(exportedAtIso: String): String = exportPayload
    override suspend fun importJson(
        rawJson: String,
        importedAtEpochMs: Long,
        conflictStrategy: ImportConflictStrategy
    ): ImportResult {
        lastConflictStrategy = conflictStrategy
        return importResult
    }
}

class FakeAppContainer(
    initialPreferences: AppPreferences = AppPreferences(),
    val openAiAdapter: ScriptedProviderAdapter = ScriptedProviderAdapter(adapterType = AdapterType.OPENAI),
    val geminiAdapter: ScriptedProviderAdapter = ScriptedProviderAdapter(
        adapterType = AdapterType.GEMINI,
        authScheme = AuthScheme.GEMINI_API_KEY_HEADER,
        models = listOf(ModelInfo(ModelId("gemini-2.5-flash"), "Gemini 2.5 Flash"))
    ),
    val backupGateway: FakeSettingsBackupGateway = FakeSettingsBackupGateway()
) : AppContainer {
    override val secretVault: FakeSecretVault = FakeSecretVault()
    override val providerConfigRepository: InMemoryProviderConfigRepository = InMemoryProviderConfigRepository()
    override val agentProfileRepository: InMemoryAgentProfileRepository = InMemoryAgentProfileRepository()
    override val conversationRepository: InMemoryConversationRepository = InMemoryConversationRepository()
    override val broadcastRepository: InMemoryBroadcastRepository = InMemoryBroadcastRepository()
    override val taskChainRepository: InMemoryTaskChainRepository = InMemoryTaskChainRepository()
    override val promptPresetRepository: InMemoryPromptPresetRepository = InMemoryPromptPresetRepository()
    override val executionRunRepository: InMemoryExecutionRunRepository = InMemoryExecutionRunRepository()
    override val appPreferencesRepository: InMemoryAppPreferencesRepository = InMemoryAppPreferencesRepository(initialPreferences)
    override val settingsBackupGateway: SettingsBackupGateway = backupGateway

    val capabilityRegistry = ProviderCapabilityRegistry()
    override val providerAdapterRegistry: ProviderAdapterRegistry = ProviderAdapterRegistry(capabilityRegistry).apply {
        register(ProviderId("openai"), openAiAdapter, "OpenAI GPT", CapabilityQualificationStatus.UNQUALIFIED)
        register(ProviderId("gemini"), geminiAdapter, "Google Gemini", CapabilityQualificationStatus.UNQUALIFIED)
    }

    override val providerClient: VaultBackedProviderClient = VaultBackedProviderClient(providerAdapterRegistry, secretVault)
    override val resourceBudgetManager: ResourceBudgetManager = ResourceBudgetManager(
        ResourceBudgetConfig(userMaxConcurrency = initialPreferences.defaultMaxConcurrency)
    )
    override val chatExecutionEngine: ChatExecutionEngine = ChatExecutionEngine(
        providerClient = providerClient,
        resourceBudgetManager = resourceBudgetManager,
        executionRunRepository = executionRunRepository,
        conversationRepository = conversationRepository
    )
    override val broadcastExecutor: BroadcastExecutor = BroadcastExecutor(
        providerClient = providerClient,
        resourceBudgetManager = resourceBudgetManager,
        broadcastRepository = broadcastRepository,
        executionRunRepository = executionRunRepository
    )
    override val taskChainExecutor: TaskChainExecutor = TaskChainExecutor(
        providerClient = providerClient,
        resourceBudgetManager = resourceBudgetManager,
        taskChainRepository = taskChainRepository,
        executionRunRepository = executionRunRepository,
        providerConfigRepository = providerConfigRepository,
        agentProfileRepository = agentProfileRepository
    )
    override val startupRecoveryCoordinator: StartupRecoveryCoordinator = StartupRecoveryCoordinator(
        executionRunRepository = executionRunRepository,
        conversationRepository = conversationRepository,
        taskChainRepository = taskChainRepository,
        broadcastRepository = broadcastRepository
    )
    override val connectivityMonitor: FakeConnectivityMonitor = FakeConnectivityMonitor(true)
    override val lastRecoveryReport: StateFlow<StartupRecoveryReport?> = MutableStateFlow(null)

    override suspend fun runStartupInitialization() = Unit
    override suspend fun ensureAdapterRegistered(config: ProviderConfig) {
        if (providerAdapterRegistry.get(config.id) == null) {
            val adapter = if (config.adapterType == AdapterType.GEMINI) geminiAdapter else openAiAdapter
            providerAdapterRegistry.register(config.id, adapter, config.displayName, CapabilityQualificationStatus.UNQUALIFIED)
        }
        val cached = providerConfigRepository.getCachedModels(config.id)
        if (cached.isNotEmpty()) providerAdapterRegistry.mergeDiscoveredModels(config.id, cached)
    }

    override fun qualificationStatusOf(providerId: ProviderId): CapabilityQualificationStatus =
        providerAdapterRegistry.get(providerId)?.qualificationStatus ?: CapabilityQualificationStatus.UNQUALIFIED
}
