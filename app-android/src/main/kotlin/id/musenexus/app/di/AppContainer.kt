package id.musenexus.app.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import id.musenexus.adapters.DefaultProviderRegistryFactory
import id.musenexus.adapters.ProviderAdapterRegistry
import id.musenexus.adapters.VaultBackedProviderClient
import id.musenexus.adapters.gemini.GeminiProviderAdapter
import id.musenexus.adapters.http.ProviderHttpClient
import id.musenexus.adapters.openai.OpenAiProviderAdapter
import id.musenexus.app.platform.ConnectivityMonitor
import id.musenexus.app.platform.NetworkConnectivityMonitor
import id.musenexus.data.db.NexusDatabase
import id.musenexus.data.export.ImportConflictStrategy
import id.musenexus.data.export.ImportResult
import id.musenexus.data.export.SettingsExportManager
import id.musenexus.data.preferences.DataStoreAppPreferencesRepository
import id.musenexus.data.repository.RoomAgentProfileRepository
import id.musenexus.data.repository.RoomBroadcastRepository
import id.musenexus.data.repository.RoomConversationRepository
import id.musenexus.data.repository.RoomExecutionRunRepository
import id.musenexus.data.repository.RoomPromptPresetRepository
import id.musenexus.data.repository.RoomProviderConfigRepository
import id.musenexus.data.repository.RoomTaskChainRepository
import id.musenexus.domain.model.ProviderId
import id.musenexus.domain.provider.AdapterType
import id.musenexus.domain.provider.CapabilityQualificationStatus
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.repository.AgentProfileRepository
import id.musenexus.domain.repository.AppPreferencesRepository
import id.musenexus.domain.repository.BroadcastRepository
import id.musenexus.domain.repository.ConversationRepository
import id.musenexus.domain.repository.ExecutionRunRepository
import id.musenexus.domain.repository.PromptPresetRepository
import id.musenexus.domain.repository.ProviderConfigRepository
import id.musenexus.domain.repository.TaskChainRepository
import id.musenexus.domain.resource.ResourceBudgetConfig
import id.musenexus.domain.security.SecretVault
import id.musenexus.runtime.broadcast.BroadcastExecutor
import id.musenexus.runtime.chat.ChatExecutionEngine
import id.musenexus.runtime.recovery.StartupRecoveryCoordinator
import id.musenexus.runtime.recovery.StartupRecoveryReport
import id.musenexus.runtime.resource.ResourceBudgetManager
import id.musenexus.runtime.taskchain.TaskChainExecutor
import id.musenexus.security.AndroidKeystoreSecretVault
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Context.museNexusDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "muse_nexus_prefs"
)

interface SettingsBackupGateway {
    suspend fun exportJson(exportedAtIso: String): String
    suspend fun importJson(
        rawJson: String,
        importedAtEpochMs: Long,
        conflictStrategy: ImportConflictStrategy = ImportConflictStrategy.SKIP_EXISTING
    ): ImportResult
}

interface AppContainer {
    val secretVault: SecretVault
    val providerConfigRepository: ProviderConfigRepository
    val agentProfileRepository: AgentProfileRepository
    val conversationRepository: ConversationRepository
    val broadcastRepository: BroadcastRepository
    val taskChainRepository: TaskChainRepository
    val promptPresetRepository: PromptPresetRepository
    val executionRunRepository: ExecutionRunRepository
    val appPreferencesRepository: AppPreferencesRepository
    val settingsBackupGateway: SettingsBackupGateway

    val providerAdapterRegistry: ProviderAdapterRegistry
    val providerClient: VaultBackedProviderClient
    val resourceBudgetManager: ResourceBudgetManager
    val chatExecutionEngine: ChatExecutionEngine
    val broadcastExecutor: BroadcastExecutor
    val taskChainExecutor: TaskChainExecutor
    val startupRecoveryCoordinator: StartupRecoveryCoordinator
    val connectivityMonitor: ConnectivityMonitor

    val lastRecoveryReport: StateFlow<StartupRecoveryReport?>

    suspend fun runStartupInitialization()
    suspend fun ensureAdapterRegistered(config: ProviderConfig)
    fun qualificationStatusOf(providerId: ProviderId): CapabilityQualificationStatus
    fun registerSupportedAdapterTypes(): List<AdapterType> = listOf(AdapterType.OPENAI, AdapterType.GEMINI)
}

/**
 * Lazy manual DI container wiring all real production modules for MUSE NEXUS.
 * Zero mock implementations in production code paths.
 */
class DefaultAppContainer(
    private val context: Context
) : AppContainer {

    private val appContext: Context = context.applicationContext
    private val initMutex = Mutex()
    private val registryMutex = Mutex()
    private var startupCompleted = false

    private val _lastRecoveryReport = MutableStateFlow<StartupRecoveryReport?>(null)
    override val lastRecoveryReport: StateFlow<StartupRecoveryReport?> = _lastRecoveryReport.asStateFlow()

    val database: NexusDatabase by lazy { NexusDatabase.build(appContext) }
    private val httpClient: ProviderHttpClient by lazy { ProviderHttpClient() }

    override val secretVault: SecretVault by lazy { AndroidKeystoreSecretVault.create(appContext) }

    override val providerConfigRepository: ProviderConfigRepository by lazy { RoomProviderConfigRepository(database) }
    override val agentProfileRepository: AgentProfileRepository by lazy { RoomAgentProfileRepository(database) }
    override val conversationRepository: ConversationRepository by lazy { RoomConversationRepository(database) }
    override val broadcastRepository: BroadcastRepository by lazy { RoomBroadcastRepository(database) }
    override val taskChainRepository: TaskChainRepository by lazy { RoomTaskChainRepository(database) }
    override val promptPresetRepository: PromptPresetRepository by lazy { RoomPromptPresetRepository(database) }
    override val executionRunRepository: ExecutionRunRepository by lazy { RoomExecutionRunRepository(database) }
    override val appPreferencesRepository: AppPreferencesRepository by lazy {
        DataStoreAppPreferencesRepository(appContext.museNexusDataStore)
    }

    private val exportManager: SettingsExportManager by lazy { SettingsExportManager(database) }
    override val settingsBackupGateway: SettingsBackupGateway by lazy {
        object : SettingsBackupGateway {
            override suspend fun exportJson(exportedAtIso: String): String =
                exportManager.exportJson(exportedAtIso)

            override suspend fun importJson(
                rawJson: String,
                importedAtEpochMs: Long,
                conflictStrategy: ImportConflictStrategy
            ): ImportResult {
                val res = exportManager.importJson(rawJson, importedAtEpochMs, conflictStrategy)
                if (res is ImportResult.Success) {
                    val allProviders = providerConfigRepository.observeAll().first()
                    allProviders.forEach { ensureAdapterRegistered(it) }
                }
                return res
            }
        }
    }

    override val providerAdapterRegistry: ProviderAdapterRegistry by lazy {
        DefaultProviderRegistryFactory.create(
            httpClient = httpClient,
            qualificationStatus = CapabilityQualificationStatus.UNQUALIFIED
        )
    }

    override val providerClient: VaultBackedProviderClient by lazy {
        VaultBackedProviderClient(providerAdapterRegistry, secretVault)
    }

    override val resourceBudgetManager: ResourceBudgetManager by lazy {
        ResourceBudgetManager(initialConfig = ResourceBudgetConfig())
    }

    override val chatExecutionEngine: ChatExecutionEngine by lazy {
        ChatExecutionEngine(
            providerClient = providerClient,
            resourceBudgetManager = resourceBudgetManager,
            executionRunRepository = executionRunRepository,
            conversationRepository = conversationRepository
        )
    }

    override val broadcastExecutor: BroadcastExecutor by lazy {
        BroadcastExecutor(
            providerClient = providerClient,
            resourceBudgetManager = resourceBudgetManager,
            broadcastRepository = broadcastRepository,
            executionRunRepository = executionRunRepository
        )
    }

    override val taskChainExecutor: TaskChainExecutor by lazy {
        TaskChainExecutor(
            providerClient = providerClient,
            resourceBudgetManager = resourceBudgetManager,
            taskChainRepository = taskChainRepository,
            executionRunRepository = executionRunRepository,
            providerConfigRepository = providerConfigRepository,
            agentProfileRepository = agentProfileRepository
        )
    }

    override val startupRecoveryCoordinator: StartupRecoveryCoordinator by lazy {
        StartupRecoveryCoordinator(
            executionRunRepository = executionRunRepository,
            conversationRepository = conversationRepository,
            taskChainRepository = taskChainRepository,
            broadcastRepository = broadcastRepository
        )
    }

    override val connectivityMonitor: ConnectivityMonitor by lazy {
        NetworkConnectivityMonitor(appContext)
    }

    override suspend fun runStartupInitialization() {
        initMutex.withLock {
            if (startupCompleted) return

            // 1. Reconcile any orphaned in-flight executions safely without auto-retrying billable calls
            val report = startupRecoveryCoordinator.recoverOnStartup()
            _lastRecoveryReport.value = report

            // 2. Sync default concurrency from DataStore preferences into ResourceBudgetManager
            val prefs = appPreferencesRepository.preferences.first()
            resourceBudgetManager.updateConfig(
                ResourceBudgetConfig(userMaxConcurrency = prefs.defaultMaxConcurrency)
            )

            // 3. Register adapters + restore cached models for all persisted providers
            val persistedProviders = providerConfigRepository.observeAll().first()
            for (cfg in persistedProviders) {
                ensureAdapterRegistered(cfg)
            }
            startupCompleted = true
        }
    }

    override suspend fun ensureAdapterRegistered(config: ProviderConfig) {
        registryMutex.withLock {
            if (providerAdapterRegistry.get(config.id) == null) {
                val capRegistry = providerAdapterRegistry.capabilityRegistry
                val adapter = when (config.adapterType) {
                    AdapterType.GEMINI -> GeminiProviderAdapter(
                        httpClient = httpClient,
                        capabilityRegistry = capRegistry,
                        modelInfoResolver = { modelId -> providerAdapterRegistry.getModel(config.id, modelId) }
                    )
                    AdapterType.OPENAI -> OpenAiProviderAdapter(
                        httpClient = httpClient,
                        capabilityRegistry = capRegistry,
                        modelInfoResolver = { modelId -> providerAdapterRegistry.getModel(config.id, modelId) }
                    )
                    else -> return@withLock
                }
                providerAdapterRegistry.register(
                    providerId = config.id,
                    adapter = adapter,
                    displayName = config.displayName,
                    qualificationStatus = CapabilityQualificationStatus.UNQUALIFIED
                )
            }
            val cachedModels = providerConfigRepository.getCachedModels(config.id)
            if (cachedModels.isNotEmpty()) {
                providerAdapterRegistry.mergeDiscoveredModels(config.id, cachedModels)
            }
        }
    }

    override fun qualificationStatusOf(providerId: ProviderId): CapabilityQualificationStatus =
        providerAdapterRegistry.get(providerId)?.qualificationStatus
            ?: CapabilityQualificationStatus.UNQUALIFIED
}
