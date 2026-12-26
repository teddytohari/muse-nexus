package id.musenexus.app.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.musenexus.app.di.AppContainer
import id.musenexus.domain.model.AgentId
import id.musenexus.domain.model.AgentProfile
import id.musenexus.domain.model.ChatMessage
import id.musenexus.domain.model.Conversation
import id.musenexus.domain.model.ConversationId
import id.musenexus.domain.model.ConversationMessage
import id.musenexus.domain.model.ExecutionRunId
import id.musenexus.domain.model.ExecutionRunStatus
import id.musenexus.domain.model.IdempotencyKey
import id.musenexus.domain.model.MessageId
import id.musenexus.domain.model.MessageRole
import id.musenexus.domain.model.MessageStatus
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.PromptPreset
import id.musenexus.domain.model.TokenUsage
import id.musenexus.domain.model.UsageSource
import id.musenexus.domain.provider.GenerationRequest
import id.musenexus.domain.provider.ModelInfo
import id.musenexus.domain.provider.NormalizedProviderError
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.security.RedactionPolicy
import id.musenexus.runtime.chat.ActiveChatExecution
import id.musenexus.runtime.chat.ChatExecutionRequest
import id.musenexus.runtime.chat.ChatLifecycleState
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChatListItem(
    val conversation: Conversation,
    val agentName: String,
    val providerName: String?,
    val modelId: String?,
    val lastRunStatus: ExecutionRunStatus?
)

data class ChatListUiState(
    val isLoading: Boolean = true,
    val query: String = "",
    val items: List<ChatListItem> = emptyList(),
    val availableAgents: List<AgentProfile> = emptyList(),
    val errorMessage: String? = null
) {
    val filteredItems: List<ChatListItem>
        get() = if (query.isBlank()) {
            items
        } else {
            val q = query.trim().lowercase()
            items.filter {
                it.conversation.title.lowercase().contains(q) ||
                    it.agentName.lowercase().contains(q) ||
                    (it.modelId?.lowercase()?.contains(q) == true)
            }
        }
}

class ChatListViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val _uiState = MutableStateFlow(ChatListUiState())
    val uiState: StateFlow<ChatListUiState> = _uiState.asStateFlow()

    init {
        observeData()
    }

    private fun observeData() {
        viewModelScope.launch {
            combine(
                container.conversationRepository.observeConversations(),
                container.agentProfileRepository.observeActive(),
                container.providerConfigRepository.observeAll(),
                container.executionRunRepository.observeRecent(limit = 100)
            ) { conversations, agents, providers, runs ->
                val agentMap = agents.associateBy { it.id }
                val providerMap = providers.associateBy { it.id }
                val latestRunByModel = runs.groupBy { it.providerId to it.modelId }
                    .mapValues { (_, list) -> list.maxByOrNull { it.startedAtEpochMs }?.status }

                val mapped = conversations.map { conv ->
                    val agent = agentMap[conv.agentId]
                    val provider = agent?.let { providerMap[it.providerId] }
                    val lastStatus = if (agent != null) {
                        latestRunByModel[agent.providerId to agent.modelId]
                    } else null
                    ChatListItem(
                        conversation = conv,
                        agentName = agent?.name ?: conv.agentId.value,
                        providerName = provider?.displayName,
                        modelId = agent?.modelId?.value,
                        lastRunStatus = lastStatus
                    )
                }
                Triple(mapped, agents, Unit)
            }
                .catch { ex ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal memuat percakapan.")
                        )
                    }
                }
                .collect { (mapped, agents, _) ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            items = mapped,
                            availableAgents = agents,
                            errorMessage = null
                        )
                    }
                }
        }
    }

    fun onQueryChange(value: String) {
        _uiState.update { it.copy(query = value) }
    }

    fun createConversation(agent: AgentProfile, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                val convId = ConversationId("conv_${UUID.randomUUID()}")
                val conv = Conversation(
                    id = convId,
                    title = "Chat ${agent.name}",
                    agentId = agent.id,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now
                )
                container.conversationRepository.upsertConversation(conv)
                onCreated(convId.value)
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal membuat percakapan baru."))
                }
            }
        }
    }

    fun deleteConversation(id: ConversationId) {
        viewModelScope.launch {
            try {
                container.conversationRepository.deleteConversation(id)
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal menghapus percakapan."))
                }
            }
        }
    }
}

data class ChatDetailUiState(
    val isLoading: Boolean = true,
    val conversation: Conversation? = null,
    val agent: AgentProfile? = null,
    val providerConfig: ProviderConfig? = null,
    val availableModels: List<ModelInfo> = emptyList(),
    val selectedModelId: String = "",
    val messages: List<ConversationMessage> = emptyList(),
    val presets: List<PromptPreset> = emptyList(),
    val isStreaming: Boolean = false,
    val streamingText: String = "",
    val streamingUsage: TokenUsage = TokenUsage.unavailable(),
    val lastError: NormalizedProviderError? = null,
    val lastFailedUserPrompt: String? = null,
    val providerMissingWarning: Boolean = false,
    val latestReportedUsage: TokenUsage = TokenUsage.unavailable(),
    val generalError: String? = null
)

class ChatDetailViewModel(
    private val container: AppContainer,
    private val conversationIdValue: String
) : ViewModel() {

    private val conversationId: ConversationId? =
        conversationIdValue.trim().takeIf { it.isNotEmpty() }?.let(::ConversationId)
    private val _uiState = MutableStateFlow(ChatDetailUiState())
    val uiState: StateFlow<ChatDetailUiState> = _uiState.asStateFlow()

    private var activeExecution: ActiveChatExecution? = null
    private var activeObserverJob: Job? = null

    init {
        if (conversationId == null) {
            _uiState.update {
                it.copy(isLoading = false, generalError = "ID percakapan tidak valid.")
            }
        } else {
            loadContextAndObserve()
        }
    }

    private fun loadContextAndObserve() {
        val convId = conversationId ?: return
        viewModelScope.launch {
            try {
                val conv = container.conversationRepository.getConversation(convId)
                if (conv == null) {
                    _uiState.update { it.copy(isLoading = false, generalError = "Percakapan tidak ditemukan.") }
                    return@launch
                }
                val initialAgent = container.agentProfileRepository.getById(conv.agentId)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        conversation = conv,
                        agent = initialAgent,
                        selectedModelId = initialAgent?.modelId?.value.orEmpty()
                    )
                }

                launch {
                    combine(
                        container.agentProfileRepository.observeActive(),
                        container.providerConfigRepository.observeAll()
                    ) { agents, providers ->
                        val agent = agents.firstOrNull { it.id == conv.agentId } ?: initialAgent
                        val providerCfg = agent?.let { a -> providers.firstOrNull { it.id == a.providerId } }
                        Triple(agent, providerCfg, Unit)
                    }
                        .catch { ex ->
                            _uiState.update {
                                it.copy(generalError = RedactionPolicy.redact(ex.message ?: "Gagal memuat konfigurasi provider."))
                            }
                        }
                        .collect { (agent, providerCfg, _) ->
                            val models = providerCfg?.let { container.providerConfigRepository.getCachedModels(it.id) }.orEmpty()
                            if (providerCfg != null) {
                                container.ensureAdapterRegistered(providerCfg)
                            }
                            val keyExists = providerCfg?.credentialRef?.let { ref ->
                                try {
                                    container.secretVault.exists(ref)
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (_: Exception) {
                                    false
                                }
                            } ?: false
                            _uiState.update { current ->
                                current.copy(
                                    agent = agent,
                                    providerConfig = providerCfg,
                                    availableModels = models,
                                    selectedModelId = current.selectedModelId.ifBlank {
                                        agent?.modelId?.value ?: models.firstOrNull()?.id?.value.orEmpty()
                                    },
                                    providerMissingWarning = providerCfg == null || !keyExists
                                )
                            }
                        }
                }

                launch {
                    container.conversationRepository.observeMessages(convId)
                        .catch { ex ->
                            _uiState.update {
                                it.copy(generalError = RedactionPolicy.redact(ex.message ?: "Gagal memuat pesan."))
                            }
                        }
                        .collect { msgs ->
                            _uiState.update { it.copy(messages = msgs) }
                        }
                }

                launch {
                    container.promptPresetRepository.observeAll()
                        .catch { /* Keep previous presets if read fails transiently */ }
                        .collect { presets ->
                            _uiState.update { it.copy(presets = presets) }
                        }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        generalError = RedactionPolicy.redact(ex.message ?: "Gagal memuat percakapan.")
                    )
                }
            }
        }
    }

    fun selectModel(modelId: String) {
        if (_uiState.value.isStreaming) return
        _uiState.update { it.copy(selectedModelId = modelId.trim()) }
    }

    fun sendMessage(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty() || _uiState.value.isStreaming) return
        executePrompt(text, persistUserMessage = true)
    }

    fun retryLastFailed() {
        val prompt = _uiState.value.lastFailedUserPrompt ?: return
        if (_uiState.value.isStreaming) return
        executePrompt(prompt, persistUserMessage = false)
    }

    fun stopGeneration() {
        activeExecution?.cancel()
    }

    fun clearError() {
        _uiState.update { it.copy(lastError = null, generalError = null) }
    }

    fun buildMarkdownExport(): String {
        val state = _uiState.value
        val title = state.conversation?.title ?: "MUSE NEXUS Chat"
        val agentName = state.agent?.name ?: "Agent"
        val sb = StringBuilder()
        sb.append("# ").append(title).append("\n\n")
        sb.append("_Agent: ").append(agentName)
        if (state.selectedModelId.isNotBlank()) {
            sb.append(" · Model: ").append(state.selectedModelId)
        }
        sb.append("_\n\n")
        for (msg in state.messages) {
            val roleLabel = when (msg.role) {
                MessageRole.USER -> "**User**"
                MessageRole.ASSISTANT -> "**$agentName**"
                MessageRole.SYSTEM -> "**System**"
            }
            sb.append(roleLabel).append("\n\n")
            sb.append(msg.content).append("\n\n")
            if (msg.status == MessageStatus.PARTIAL_CANCELED) {
                sb.append("_[Partial · Stopped]_\n\n")
            } else if (msg.status == MessageStatus.PARTIAL_INTERRUPTED) {
                sb.append("_[Partial · Interrupted]_\n\n")
            }
        }
        return sb.toString().trimEnd()
    }

    private fun executePrompt(userText: String, persistUserMessage: Boolean) {
        val state = _uiState.value
        val agent = state.agent
        val providerCfg = state.providerConfig
        val modelIdStr = state.selectedModelId.ifBlank { agent?.modelId?.value.orEmpty() }

        if (providerCfg == null || modelIdStr.isBlank()) {
            _uiState.update {
                it.copy(
                    providerMissingWarning = true,
                    generalError = "Provider atau model belum dikonfigurasi."
                )
            }
            return
        }

        // Build bounded chat context from persisted messages (last 20 non-empty messages)
        val historyMessages = state.messages
            .filter { it.content.isNotBlank() && it.role != MessageRole.SYSTEM }
            .takeLast(20)
            .map { ChatMessage(it.role, it.content) }
            .toMutableList()

        val convId = conversationId ?: return
        val lastMsg = historyMessages.lastOrNull()
        val alreadyHasUserPrompt = lastMsg != null &&
            lastMsg.role == MessageRole.USER &&
            lastMsg.content == userText
        if (persistUserMessage || !alreadyHasUserPrompt) {
            historyMessages.add(ChatMessage(MessageRole.USER, userText))
        }

        _uiState.update {
            it.copy(
                isStreaming = true,
                streamingText = "",
                streamingUsage = TokenUsage.unavailable(),
                lastError = null,
                generalError = null,
                lastFailedUserPrompt = userText
            )
        }

        // Launch inside viewModelScope so leaving the screen cancels the HTTP call cleanly
        viewModelScope.launch {
            try {
                container.ensureAdapterRegistered(providerCfg)
                val effectiveCaps = container.providerAdapterRegistry.resolveModelCapabilities(
                    providerId = providerCfg.id,
                    config = providerCfg,
                    modelId = ModelId(modelIdStr)
                )
                val execRunId = ExecutionRunId("chat_${UUID.randomUUID()}")
                val idemKey = IdempotencyKey("idem_${UUID.randomUUID()}")
                val request = ChatExecutionRequest(
                    executionRunId = execRunId,
                    idempotencyKey = idemKey,
                    providerConfig = providerCfg,
                    generationRequest = GenerationRequest(
                        idempotencyKey = idemKey,
                        modelId = ModelId(modelIdStr),
                        messages = historyMessages,
                        systemPrompt = if (effectiveCaps.supportsSystemPrompt) agent?.systemPrompt?.takeIf { it.isNotBlank() } else null,
                        temperature = if (effectiveCaps.supportsTemperature) agent?.temperature else null,
                        maxOutputTokens = agent?.maxOutputTokens,
                        stream = effectiveCaps.supportsStreaming
                    ),
                    conversationId = convId,
                    userMessageId = if (persistUserMessage) MessageId("msg_u_${UUID.randomUUID()}") else null,
                    assistantMessageId = MessageId("msg_a_${UUID.randomUUID()}"),
                    userPromptToPersist = if (persistUserMessage) userText else null
                )
                val exec = container.chatExecutionEngine.start(viewModelScope, request)
                activeExecution = exec
                activeObserverJob?.cancel()
                activeObserverJob = launch {
                    exec.state.collect { runState ->
                        val streamingActive = runState.lifecycleState == ChatLifecycleState.QUEUED ||
                            runState.lifecycleState == ChatLifecycleState.RUNNING ||
                            runState.lifecycleState == ChatLifecycleState.STREAMING

                        val reportedUsage = if (runState.usage.source == UsageSource.REPORTED_BY_PROVIDER) {
                            runState.usage
                        } else {
                            _uiState.value.latestReportedUsage
                        }

                        _uiState.update { cur ->
                            cur.copy(
                                isStreaming = streamingActive,
                                streamingText = if (streamingActive) runState.outputText else "",
                                streamingUsage = runState.usage,
                                latestReportedUsage = reportedUsage,
                                lastError = runState.error?.let { err ->
                                    err.copy(
                                        sanitizedMessage = RedactionPolicy.redact(err.sanitizedMessage),
                                        recoveryHint = RedactionPolicy.redact(err.recoveryHint)
                                    )
                                },
                                lastFailedUserPrompt = if (runState.lifecycleState == ChatLifecycleState.COMPLETED) {
                                    null
                                } else {
                                    cur.lastFailedUserPrompt
                                }
                            )
                        }
                    }
                }
                exec.awaitCompletion()
                activeExecution = null
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                activeExecution = null
                _uiState.update {
                    it.copy(
                        isStreaming = false,
                        generalError = RedactionPolicy.redact(ex.message ?: "Gagal memulai pengiriman pesan.")
                    )
                }
            }
        }
    }

    override fun onCleared() {
        activeExecution?.cancel()
        activeObserverJob?.cancel()
        super.onCleared()
    }
}
