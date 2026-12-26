package id.musenexus.app.ui.multirun

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.musenexus.app.di.AppContainer
import id.musenexus.domain.model.AgentId
import id.musenexus.domain.model.AgentProfile
import id.musenexus.domain.model.BroadcastItemStatus
import id.musenexus.domain.model.BroadcastRun
import id.musenexus.domain.model.BroadcastRunId
import id.musenexus.domain.model.BroadcastRunStatus
import id.musenexus.domain.model.ExecutionRun
import id.musenexus.domain.model.ExecutionRunStatus
import id.musenexus.domain.model.TaskChainRunId
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.resource.ResourceBudgetConfig
import id.musenexus.domain.security.RedactionPolicy
import id.musenexus.domain.taskchain.HandoffResult
import id.musenexus.domain.taskchain.TaskChainConstants
import id.musenexus.domain.taskchain.TaskChainRunState
import id.musenexus.domain.taskchain.TaskChainRunStatus
import id.musenexus.domain.taskchain.TaskChainStepDefinition
import id.musenexus.domain.taskchain.TaskChainStepState
import id.musenexus.runtime.broadcast.ActiveBroadcastExecution
import id.musenexus.runtime.broadcast.BroadcastRequest
import id.musenexus.runtime.broadcast.BroadcastSnapshot
import id.musenexus.runtime.broadcast.BroadcastTarget
import id.musenexus.runtime.broadcast.BroadcastTargetSnapshot
import id.musenexus.runtime.taskchain.ActiveTaskChainExecution
import id.musenexus.runtime.taskchain.TaskChainPauseOutcome
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MultiRunHubUiState(
    val isLoading: Boolean = true,
    val broadcastRuns: List<BroadcastRun> = emptyList(),
    val taskChainRuns: List<TaskChainRunState> = emptyList(),
    val recentExecutions: List<ExecutionRun> = emptyList(),
    val interruptedCount: Int = 0,
    val errorMessage: String? = null
)

class MultiRunHubViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val _uiState = MutableStateFlow(MultiRunHubUiState())
    val uiState: StateFlow<MultiRunHubUiState> = _uiState.asStateFlow()

    init {
        observeAll()
    }

    private fun observeAll() {
        viewModelScope.launch {
            combine(
                container.broadcastRepository.observeRuns(),
                container.taskChainRepository.observeRuns(),
                container.executionRunRepository.observeRecent(limit = 50)
            ) { broadcasts, chains, executions ->
                val interrupted =
                    broadcasts.count { it.status == BroadcastRunStatus.INTERRUPTED } +
                        chains.count { it.status == TaskChainRunStatus.INTERRUPTED } +
                        executions.count { it.status == ExecutionRunStatus.INTERRUPTED }
                MultiRunHubUiState(
                    isLoading = false,
                    broadcastRuns = broadcasts,
                    taskChainRuns = chains,
                    recentExecutions = executions,
                    interruptedCount = interrupted,
                    errorMessage = null
                )
            }
                .catch { ex ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal memuat Multi-Run Hub.")
                        )
                    }
                }
                .collect { state ->
                    _uiState.value = state
                }
        }
    }

    fun deleteBroadcast(runId: BroadcastRunId) {
        viewModelScope.launch {
            try {
                container.broadcastRepository.deleteRun(runId)
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _uiState.update { it.copy(errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal menghapus Broadcast.")) }
            }
        }
    }

    fun deleteTaskChain(runId: TaskChainRunId) {
        viewModelScope.launch {
            try {
                container.taskChainRepository.deleteRun(runId)
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _uiState.update { it.copy(errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal menghapus TaskChain.")) }
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }
}

data class BroadcastUiState(
    val isLoading: Boolean = true,
    val prompt: String = "",
    val availableAgents: List<AgentProfile> = emptyList(),
    val selectedAgentIds: Set<AgentId> = emptySet(),
    val maxConcurrency: Int = ResourceBudgetConfig.DEFAULT_CONCURRENCY,
    val activeSnapshot: BroadcastSnapshot? = null,
    val isRunning: Boolean = false,
    val canRetryPersisted: Boolean = false,
    val errorMessage: String? = null
)

class BroadcastViewModel(
    private val container: AppContainer,
    private val initialRunId: String?
) : ViewModel() {

    private val _uiState = MutableStateFlow(BroadcastUiState())
    val uiState: StateFlow<BroadcastUiState> = _uiState.asStateFlow()

    private var providersMap: Map<String, ProviderConfig> = emptyMap()
    private var activeExecution: ActiveBroadcastExecution? = null
    private var stateCollectJob: Job? = null

    init {
        loadInitial()
    }

    private fun loadInitial() {
        viewModelScope.launch {
            try {
                val prefs = container.appPreferencesRepository.preferences.first()
                val agents = container.agentProfileRepository.observeActive().first()
                val providers = container.providerConfigRepository.observeAll().first()
                providersMap = providers.associateBy { it.id.value }

                var loadedSnapshot: BroadcastSnapshot? = null
                var initialPrompt = ""
                var selectedIds = emptySet<AgentId>()
                var retryable = false

                if (!initialRunId.isNullOrBlank()) {
                    val runId = BroadcastRunId(initialRunId)
                    val run = container.broadcastRepository.getRun(runId)
                    val items = container.broadcastRepository.getItems(runId).sortedBy { it.sortOrder }
                    if (run != null) {
                        initialPrompt = run.prompt
                        selectedIds = items.map { it.agentId }.toSet()
                        val itemPrefix = "${run.id.value}_"
                        val targetSnapshots = items.map { item ->
                            val agent = agents.firstOrNull { it.id == item.agentId }
                            val rawTargetId = item.id.removePrefix(itemPrefix).ifBlank { item.id }
                            BroadcastTargetSnapshot(
                                targetId = rawTargetId,
                                agentId = item.agentId,
                                providerId = agent?.providerId?.value ?: "unknown",
                                modelId = agent?.modelId?.value ?: "unknown",
                                sortOrder = item.sortOrder,
                                executionRunId = item.executionRunId,
                                status = item.status,
                                outputText = item.outputText,
                                persistedErrorCode = item.errorCode,
                                persistedItemId = item.id
                            )
                        }
                        retryable = items.any {
                            it.status == BroadcastItemStatus.FAILED ||
                                it.status == BroadcastItemStatus.INTERRUPTED ||
                                it.status == BroadcastItemStatus.CANCELED
                        }
                        loadedSnapshot = BroadcastSnapshot(
                            broadcastRunId = run.id,
                            prompt = run.prompt,
                            status = run.status,
                            maxConcurrency = run.maxConcurrency,
                            targets = targetSnapshots,
                            createdAtEpochMs = run.createdAtEpochMs,
                            completedAtEpochMs = run.completedAtEpochMs
                        )
                    }
                }

                _uiState.value = BroadcastUiState(
                    isLoading = false,
                    prompt = initialPrompt,
                    availableAgents = agents,
                    selectedAgentIds = selectedIds,
                    maxConcurrency = loadedSnapshot?.maxConcurrency ?: prefs.defaultMaxConcurrency,
                    activeSnapshot = loadedSnapshot,
                    isRunning = false,
                    canRetryPersisted = retryable
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal memuat Broadcast.")
                    )
                }
            }
        }
    }

    fun onPromptChange(value: String) {
        _uiState.update { it.copy(prompt = value, errorMessage = null) }
    }

    fun toggleAgentSelection(agentId: AgentId) {
        val maxAllowed = container.resourceBudgetManager.state.value.config.maxActiveBroadcastAgents
        _uiState.update { state ->
            if (agentId in state.selectedAgentIds) {
                state.copy(selectedAgentIds = state.selectedAgentIds - agentId, errorMessage = null)
            } else if (state.selectedAgentIds.size >= maxAllowed) {
                state.copy(errorMessage = "Maksimum $maxAllowed agent per Broadcast.")
            } else {
                state.copy(selectedAgentIds = state.selectedAgentIds + agentId, errorMessage = null)
            }
        }
    }

    fun onConcurrencyChange(value: Int) {
        val bounded = value.coerceIn(ResourceBudgetConfig.MIN_CONCURRENCY, ResourceBudgetConfig.MAX_CONCURRENCY)
        _uiState.update { it.copy(maxConcurrency = bounded) }
    }

    fun startBroadcast() {
        val state = _uiState.value
        if (state.isRunning) return
        val prompt = state.prompt.trim()
        if (prompt.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Prompt Broadcast wajib diisi.") }
            return
        }
        val selectedAgents = state.availableAgents.filter { it.id in state.selectedAgentIds }
        if (selectedAgents.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Pilih minimal 1 Agent untuk Broadcast.") }
            return
        }
        _uiState.update { it.copy(isRunning = true, errorMessage = null) }

        viewModelScope.launch {
            try {
                val targets = buildTargets(selectedAgents)
                val runId = BroadcastRunId("bc_${UUID.randomUUID().toString().take(12)}")
                val execution = container.broadcastExecutor.start(
                    scope = viewModelScope,
                    request = BroadcastRequest(
                        broadcastRunId = runId,
                        prompt = prompt,
                        targets = targets,
                        maxConcurrency = state.maxConcurrency
                    )
                )
                observeExecution(execution)
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(
                        isRunning = false,
                        errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal memulai Broadcast.")
                    )
                }
            }
        }
    }

    fun retryPersistedFailed() {
        if (_uiState.value.isRunning) return
        val snapshot = _uiState.value.activeSnapshot ?: return
        val agentsById = _uiState.value.availableAgents.associateBy { it.id }
        _uiState.update { it.copy(isRunning = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                val targets = snapshot.targets.mapNotNull { t ->
                    val agent = agentsById[t.agentId] ?: return@mapNotNull null
                    val provider = providersMap[agent.providerId.value] ?: return@mapNotNull null
                    container.ensureAdapterRegistered(provider)
                    buildSingleTarget(t.targetId, agent, provider)
                }
                if (targets.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isRunning = false,
                            errorMessage = "Agent atau provider asli tidak lagi tersedia."
                        )
                    }
                    return@launch
                }
                val execution = container.broadcastExecutor.retryPersistedTargets(
                    scope = viewModelScope,
                    broadcastRunId = snapshot.broadcastRunId,
                    targets = targets,
                    maxConcurrency = _uiState.value.maxConcurrency
                )
                if (execution != null) {
                    observeExecution(execution)
                } else {
                    _uiState.update { it.copy(isRunning = false) }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(
                        isRunning = false,
                        errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal mengulangi target.")
                    )
                }
            }
        }
    }

    private suspend fun buildTargets(agents: List<AgentProfile>): List<BroadcastTarget> {
        val latestProviders = container.providerConfigRepository.observeAll().first()
        providersMap = latestProviders.associateBy { it.id.value }
        return agents.mapIndexed { index, agent ->
            val provider = providersMap[agent.providerId.value]
                ?: throw IllegalStateException("Provider '${agent.providerId.value}' untuk Agent '${agent.name}' tidak ditemukan.")
            container.ensureAdapterRegistered(provider)
            buildSingleTarget("t_${index}_${agent.id.value}", agent, provider)
        }
    }

    private fun buildSingleTarget(
        targetId: String,
        agent: AgentProfile,
        provider: ProviderConfig
    ): BroadcastTarget {
        val effectiveCaps = container.providerAdapterRegistry.resolveModelCapabilities(
            providerId = provider.id,
            config = provider,
            modelId = agent.modelId
        )
        return BroadcastTarget(
            targetId = targetId,
            agentId = agent.id,
            providerConfig = provider,
            modelId = agent.modelId,
            systemPrompt = if (effectiveCaps.supportsSystemPrompt) agent.systemPrompt.takeIf { it.isNotBlank() } else null,
            temperature = if (effectiveCaps.supportsTemperature) agent.temperature else null,
            maxOutputTokens = agent.maxOutputTokens,
            stream = effectiveCaps.supportsStreaming
        )
    }

    private fun observeExecution(execution: ActiveBroadcastExecution) {
        activeExecution = execution
        stateCollectJob?.cancel()
        stateCollectJob = viewModelScope.launch {
            execution.state.collect { snapshot ->
                val running = snapshot.status == BroadcastRunStatus.RUNNING || snapshot.status == BroadcastRunStatus.PENDING
                val retryable = !running && snapshot.targets.any {
                    it.status == BroadcastItemStatus.FAILED ||
                        it.status == BroadcastItemStatus.INTERRUPTED ||
                        it.status == BroadcastItemStatus.CANCELED
                }
                _uiState.update {
                    it.copy(
                        activeSnapshot = snapshot,
                        isRunning = running,
                        canRetryPersisted = retryable,
                        errorMessage = null
                    )
                }
            }
        }
    }

    fun cancelTarget(targetId: String) {
        val execution = activeExecution ?: return
        viewModelScope.launch {
            execution.cancelTarget(targetId)
        }
    }

    fun retryTarget(targetId: String) {
        val execution = activeExecution
        if (execution == null) {
            retryPersistedFailed()
            return
        }
        viewModelScope.launch {
            try {
                execution.retryTarget(targetId)
            } catch (ex: Exception) {
                _uiState.update { it.copy(errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal mengulangi target.")) }
            }
        }
    }

    fun cancelAll() {
        val execution = activeExecution ?: return
        viewModelScope.launch {
            execution.cancelAll()
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }
}

data class TaskChainDraftStep(
    val localId: String = UUID.randomUUID().toString().take(8),
    val agentId: AgentId? = null,
    val instructionTemplate: String = "{{prev_output}}"
)

data class TaskChainUiState(
    val isLoading: Boolean = true,
    val chainName: String = "Alur Kerja Baru",
    val initialInput: String = "",
    val maxHandoffChars: Int = TaskChainConstants.DEFAULT_MAX_HANDOFF_CHARS,
    val availableAgents: List<AgentProfile> = emptyList(),
    val draftSteps: List<TaskChainDraftStep> = listOf(
        TaskChainDraftStep(instructionTemplate = "Analisis permintaan berikut:\n{{initial_input}}")
    ),
    val activeRunState: TaskChainRunState? = null,
    val activeStepStreamingText: String = "",
    val pendingTruncation: HandoffResult.TruncationRequired? = null,
    val isPauseDeferred: Boolean = false,
    val isStarting: Boolean = false,
    val inspectedStep: TaskChainStepState? = null,
    val statusNotice: String? = null,
    val errorMessage: String? = null
)

class TaskChainViewModel(
    private val container: AppContainer,
    private val initialRunId: String?
) : ViewModel() {

    private val _uiState = MutableStateFlow(TaskChainUiState())
    val uiState: StateFlow<TaskChainUiState> = _uiState.asStateFlow()

    private var activeExecution: ActiveTaskChainExecution? = null
    private var stateCollectJob: Job? = null

    init {
        loadInitial()
    }

    private fun loadInitial() {
        viewModelScope.launch {
            try {
                val prefs = container.appPreferencesRepository.preferences.first()
                val agents = container.agentProfileRepository.observeActive().first()
                val loadedRun = initialRunId?.takeIf { it.isNotBlank() }?.let {
                    container.taskChainRepository.getRun(TaskChainRunId(it))
                }
                val defaultAgentId = agents.firstOrNull()?.id
                _uiState.value = TaskChainUiState(
                    isLoading = false,
                    chainName = loadedRun?.templateNameSnapshot ?: "Alur Kerja Baru",
                    initialInput = loadedRun?.initialInput.orEmpty(),
                    maxHandoffChars = loadedRun?.maxHandoffChars ?: prefs.defaultMaxHandoffChars,
                    availableAgents = agents,
                    draftSteps = listOf(
                        TaskChainDraftStep(
                            agentId = defaultAgentId,
                            instructionTemplate = "Kerjakan tugas berikut:\n{{initial_input}}"
                        )
                    ),
                    activeRunState = loadedRun
                )
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal memuat TaskChain.")
                    )
                }
            }
        }
    }

    fun onChainNameChange(value: String) {
        _uiState.update { it.copy(chainName = value, errorMessage = null) }
    }

    fun onInitialInputChange(value: String) {
        _uiState.update { it.copy(initialInput = value, errorMessage = null) }
    }

    fun addDraftStep() {
        _uiState.update { state ->
            if (state.draftSteps.size >= TaskChainConstants.MAX_MVP_CHAIN_STEPS) {
                state.copy(errorMessage = "Batas MVP: maksimum ${TaskChainConstants.MAX_MVP_CHAIN_STEPS} langkah per TaskChain.")
            } else {
                val nextTemplate = if (state.draftSteps.isEmpty()) {
                    "Kerjakan tugas berikut:\n{{initial_input}}"
                } else {
                    "Tinjau dan kembangkan hasil sebelumnya:\n{{prev_output}}"
                }
                state.copy(
                    draftSteps = state.draftSteps + TaskChainDraftStep(
                        agentId = state.availableAgents.firstOrNull()?.id,
                        instructionTemplate = nextTemplate
                    ),
                    errorMessage = null
                )
            }
        }
    }

    fun removeDraftStep(index: Int) {
        _uiState.update { state ->
            if (state.draftSteps.size <= 1 || index !in state.draftSteps.indices) return@update state
            state.copy(draftSteps = state.draftSteps.filterIndexed { i, _ -> i != index })
        }
    }

    fun moveStepUp(index: Int) {
        _uiState.update { state ->
            if (index <= 0 || index >= state.draftSteps.size) return@update state
            val mutable = state.draftSteps.toMutableList()
            val item = mutable.removeAt(index)
            mutable.add(index - 1, item)
            state.copy(draftSteps = mutable)
        }
    }

    fun moveStepDown(index: Int) {
        _uiState.update { state ->
            if (index < 0 || index >= state.draftSteps.lastIndex) return@update state
            val mutable = state.draftSteps.toMutableList()
            val item = mutable.removeAt(index)
            mutable.add(index + 1, item)
            state.copy(draftSteps = mutable)
        }
    }

    fun updateStepAgent(index: Int, agentId: AgentId) {
        _uiState.update { state ->
            if (index !in state.draftSteps.indices) return@update state
            val updated = state.draftSteps.mapIndexed { i, s ->
                if (i == index) s.copy(agentId = agentId) else s
            }
            state.copy(draftSteps = updated, errorMessage = null)
        }
    }

    fun updateStepInstruction(index: Int, template: String) {
        _uiState.update { state ->
            if (index !in state.draftSteps.indices) return@update state
            val updated = state.draftSteps.mapIndexed { i, s ->
                if (i == index) s.copy(instructionTemplate = template) else s
            }
            state.copy(draftSteps = updated, errorMessage = null)
        }
    }

    fun startNewChain() {
        val state = _uiState.value
        if (state.isStarting) return
        val name = state.chainName.trim()
        val initialInput = state.initialInput.trim()
        if (name.isEmpty() || initialInput.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Nama TaskChain dan input awal wajib diisi.") }
            return
        }
        if (state.draftSteps.isEmpty() || state.draftSteps.size > TaskChainConstants.MAX_MVP_CHAIN_STEPS) {
            _uiState.update { it.copy(errorMessage = "Jumlah langkah harus 1 sampai ${TaskChainConstants.MAX_MVP_CHAIN_STEPS}.") }
            return
        }

        val agentsById = state.availableAgents.associateBy { it.id }
        val stepDefs = try {
            state.draftSteps.mapIndexed { idx, draft ->
                val agent = draft.agentId?.let { agentsById[it] }
                    ?: throw IllegalArgumentException("Pilih Agent untuk langkah ${idx + 1}.")
                if (draft.instructionTemplate.isBlank()) {
                    throw IllegalArgumentException("Instruksi langkah ${idx + 1} tidak boleh kosong.")
                }
                TaskChainStepDefinition(
                    stepOrder = idx,
                    agentId = agent.id,
                    agentNameSnapshot = agent.name,
                    providerId = agent.providerId,
                    modelId = agent.modelId,
                    instructionTemplate = draft.instructionTemplate.trim()
                )
            }
        } catch (ex: IllegalArgumentException) {
            _uiState.update { it.copy(errorMessage = ex.message) }
            return
        }

        _uiState.update { it.copy(isStarting = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                val providers = container.providerConfigRepository.observeAll().first()
                for (def in stepDefs) {
                    val cfg = providers.firstOrNull { it.id == def.providerId }
                    if (cfg != null) container.ensureAdapterRegistered(cfg)
                }
                val created = container.taskChainExecutor.createRun(
                    templateNameSnapshot = name,
                    initialInput = initialInput,
                    steps = stepDefs,
                    maxHandoffChars = state.maxHandoffChars
                )
                val exec = container.taskChainExecutor.startRun(viewModelScope, created.runId)
                _uiState.update { it.copy(isStarting = false) }
                observeExecution(exec)
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(
                        isStarting = false,
                        errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal menjalankan TaskChain.")
                    )
                }
            }
        }
    }

    fun requestPause() {
        val runId = _uiState.value.activeRunState?.runId ?: return
        viewModelScope.launch {
            when (val outcome = container.taskChainExecutor.requestPause(runId)) {
                is TaskChainPauseOutcome.PausedImmediately -> {
                    _uiState.update {
                        it.copy(
                            activeRunState = outcome.state,
                            isPauseDeferred = false,
                            statusNotice = "TaskChain dijeda."
                        )
                    }
                }
                is TaskChainPauseOutcome.PauseDeferredAfterCurrentStep -> {
                    _uiState.update {
                        it.copy(
                            isPauseDeferred = true,
                            statusNotice = "Jeda dijadwalkan setelah langkah aktif selesai."
                        )
                    }
                }
                is TaskChainPauseOutcome.Rejected -> {
                    _uiState.update { it.copy(errorMessage = outcome.reason) }
                }
            }
        }
    }

    fun startExistingChain() {
        val runId = _uiState.value.activeRunState?.runId ?: return
        if (_uiState.value.isStarting) return
        _uiState.update { it.copy(isStarting = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                ensureProvidersForActiveRun()
                val exec = container.taskChainExecutor.startRun(viewModelScope, runId)
                _uiState.update { it.copy(isStarting = false) }
                observeExecution(exec)
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(
                        isStarting = false,
                        errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal memulai TaskChain.")
                    )
                }
            }
        }
    }

    fun resumeChain() {
        val runId = _uiState.value.activeRunState?.runId ?: return
        viewModelScope.launch {
            try {
                ensureProvidersForActiveRun()
                val exec = container.taskChainExecutor.resumeRun(viewModelScope, runId)
                observeExecution(exec)
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal melanjutkan TaskChain."))
                }
            }
        }
    }

    fun retryStep(stepIndex: Int) {
        val runId = _uiState.value.activeRunState?.runId ?: return
        viewModelScope.launch {
            try {
                ensureProvidersForActiveRun()
                val exec = container.taskChainExecutor.retryStep(viewModelScope, runId, stepIndex)
                observeExecution(exec)
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal mengulangi langkah."))
                }
            }
        }
    }

    fun approveTruncation() {
        val runId = _uiState.value.activeRunState?.runId ?: return
        viewModelScope.launch {
            try {
                ensureProvidersForActiveRun()
                val exec = container.taskChainExecutor.approveTruncation(
                    scope = viewModelScope,
                    runId = runId,
                    approvedBy = "user"
                )
                observeExecution(exec)
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal menyetujui pemotongan."))
                }
            }
        }
    }

    fun rejectTruncation() {
        val runId = _uiState.value.activeRunState?.runId ?: return
        viewModelScope.launch {
            try {
                val updated = container.taskChainExecutor.rejectTruncation(runId)
                _uiState.update {
                    it.copy(
                        activeRunState = updated,
                        pendingTruncation = null,
                        statusNotice = "TaskChain dibatalkan karena pemotongan konteks ditolak."
                    )
                }
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal membatalkan TaskChain."))
                }
            }
        }
    }

    fun cancelChain() {
        val runId = _uiState.value.activeRunState?.runId ?: return
        viewModelScope.launch {
            try {
                val updated = container.taskChainExecutor.cancelRun(runId)
                if (updated != null) {
                    _uiState.update {
                        it.copy(
                            activeRunState = updated,
                            pendingTruncation = null,
                            isPauseDeferred = false,
                            activeStepStreamingText = "",
                            statusNotice = "TaskChain dibatalkan."
                        )
                    }
                }
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal membatalkan TaskChain."))
                }
            }
        }
    }

    fun inspectStep(step: TaskChainStepState?) {
        _uiState.update { it.copy(inspectedStep = step) }
    }

    fun resetToBuilder() {
        stateCollectJob?.cancel()
        activeExecution = null
        _uiState.update {
            it.copy(
                activeRunState = null,
                pendingTruncation = null,
                isPauseDeferred = false,
                activeStepStreamingText = "",
                statusNotice = null,
                errorMessage = null
            )
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    private suspend fun ensureProvidersForActiveRun() {
        val run = _uiState.value.activeRunState ?: return
        val providers = container.providerConfigRepository.observeAll().first()
        run.steps.forEach { step ->
            providers.firstOrNull { it.id == step.definition.providerId }?.let {
                container.ensureAdapterRegistered(it)
            }
        }
    }

    private fun observeExecution(execution: ActiveTaskChainExecution) {
        activeExecution = execution
        stateCollectJob?.cancel()
        stateCollectJob = viewModelScope.launch {
            execution.state.collect { snapshot ->
                _uiState.update {
                    it.copy(
                        activeRunState = snapshot.runState,
                        activeStepStreamingText = snapshot.activeStepStreamingText,
                        pendingTruncation = snapshot.pendingTruncation,
                        isPauseDeferred = snapshot.isPauseDeferred,
                        errorMessage = null
                    )
                }
            }
        }
    }
}
