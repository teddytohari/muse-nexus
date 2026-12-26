package id.musenexus.app.ui.agents

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.musenexus.app.di.AppContainer
import id.musenexus.domain.model.AgentId
import id.musenexus.domain.model.AgentProfile
import id.musenexus.domain.model.Conversation
import id.musenexus.domain.model.ConversationId
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.PromptPreset
import id.musenexus.domain.model.ProviderId
import id.musenexus.domain.provider.ModelInfo
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.security.RedactionPolicy
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AgentListItem(
    val agent: AgentProfile,
    val providerName: String?
)

data class AgentsPresetsUiState(
    val isLoading: Boolean = true,
    val agents: List<AgentListItem> = emptyList(),
    val presets: List<PromptPreset> = emptyList(),
    val errorMessage: String? = null
)

class AgentsPresetsViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val _uiState = MutableStateFlow(AgentsPresetsUiState())
    val uiState: StateFlow<AgentsPresetsUiState> = _uiState.asStateFlow()

    init {
        observeData()
    }

    private fun observeData() {
        viewModelScope.launch {
            combine(
                container.agentProfileRepository.observeActive(),
                container.providerConfigRepository.observeAll(),
                container.promptPresetRepository.observeAll()
            ) { agents, providers, presets ->
                val providerMap = providers.associateBy { it.id }
                AgentsPresetsUiState(
                    isLoading = false,
                    agents = agents.map { agent ->
                        AgentListItem(
                            agent = agent,
                            providerName = providerMap[agent.providerId]?.displayName
                        )
                    },
                    presets = presets,
                    errorMessage = null
                )
            }
                .catch { ex ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal memuat Agent & Preset.")
                        )
                    }
                }
                .collect { state ->
                    _uiState.value = state
                }
        }
    }

    fun duplicateAgent(agent: AgentProfile) {
        viewModelScope.launch {
            try {
                val copy = agent.copy(
                    id = AgentId("agent_${UUID.randomUUID().toString().take(8)}"),
                    name = "${agent.name} (Salinan)",
                    updatedAtEpochMs = System.currentTimeMillis()
                )
                container.agentProfileRepository.upsert(copy)
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal menduplikasi Agent."))
                }
            }
        }
    }

    fun deleteAgent(agentId: AgentId) {
        viewModelScope.launch {
            try {
                container.agentProfileRepository.delete(agentId)
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal menghapus Agent."))
                }
            }
        }
    }

    fun createTestConversation(agent: AgentProfile, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                val convId = ConversationId("conv_${UUID.randomUUID().toString().take(12)}")
                container.conversationRepository.upsertConversation(
                    Conversation(
                        id = convId,
                        title = "Uji: ${agent.name}",
                        agentId = agent.id,
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now
                    )
                )
                onCreated(convId.value)
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal membuka chat uji."))
                }
            }
        }
    }

    fun savePreset(
        existingId: String?,
        title: String,
        category: String,
        bodyTemplate: String,
        onSaved: () -> Unit = {}
    ) {
        val cleanTitle = title.trim()
        val cleanCategory = category.trim().ifBlank { "Umum" }
        val cleanBody = bodyTemplate.trim()
        if (cleanTitle.isEmpty() || cleanBody.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Judul dan isi Prompt Preset wajib diisi.") }
            return
        }
        viewModelScope.launch {
            try {
                val preset = PromptPreset(
                    id = existingId?.takeIf { it.isNotBlank() } ?: "preset_${UUID.randomUUID().toString().take(8)}",
                    title = cleanTitle,
                    category = cleanCategory,
                    bodyTemplate = cleanBody,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
                container.promptPresetRepository.upsert(preset)
                _uiState.update { it.copy(errorMessage = null) }
                onSaved()
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal menyimpan preset."))
                }
            }
        }
    }

    fun deletePreset(id: String) {
        viewModelScope.launch {
            try {
                container.promptPresetRepository.delete(id)
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal menghapus preset."))
                }
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }
}

data class AgentEditorUiState(
    val isLoading: Boolean = true,
    val isEditingExisting: Boolean = false,
    val agentId: String = "",
    val name: String = "",
    val roleDescription: String = "",
    val selectedProviderId: String = "",
    val modelId: String = "",
    val systemPrompt: String = "",
    val temperatureText: String = "",
    val maxOutputTokensText: String = "",
    val availableProviders: List<ProviderConfig> = emptyList(),
    val availableModels: List<ModelInfo> = emptyList(),
    val supportsTemperature: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val savedSuccessfully: Boolean = false,
    val deletedSuccessfully: Boolean = false
)

class AgentEditorViewModel(
    private val container: AppContainer,
    private val editingAgentId: String?
) : ViewModel() {

    private val _uiState = MutableStateFlow(AgentEditorUiState())
    val uiState: StateFlow<AgentEditorUiState> = _uiState.asStateFlow()

    private val modelsCache = mutableMapOf<ProviderId, List<ModelInfo>>()

    init {
        loadInitialData()
    }

    private fun loadInitialData() {
        viewModelScope.launch {
            try {
                container.providerConfigRepository.observeAll().collect { providers ->
                    providers.forEach { cfg ->
                        modelsCache[cfg.id] = container.providerConfigRepository.getCachedModels(cfg.id)
                    }
                    val currentState = _uiState.value
                    if (currentState.isLoading) {
                        val existing = editingAgentId?.takeIf { it.isNotBlank() }?.let {
                            container.agentProfileRepository.getById(AgentId(it))
                        }
                        if (existing != null) {
                            val provider = providers.firstOrNull { it.id == existing.providerId }
                            val models = modelsCache[existing.providerId].orEmpty()
                            val supportsTemp = computeSupportsTemperature(provider, models, existing.modelId.value)
                            _uiState.value = AgentEditorUiState(
                                isLoading = false,
                                isEditingExisting = true,
                                agentId = existing.id.value,
                                name = existing.name,
                                roleDescription = existing.roleDescription,
                                selectedProviderId = existing.providerId.value,
                                modelId = existing.modelId.value,
                                systemPrompt = existing.systemPrompt,
                                temperatureText = existing.temperature?.toString().orEmpty(),
                                maxOutputTokensText = existing.maxOutputTokens?.toString().orEmpty(),
                                availableProviders = providers,
                                availableModels = models,
                                supportsTemperature = supportsTemp
                            )
                        } else {
                            val defaultProvider = providers.firstOrNull()
                            val models = defaultProvider?.let { modelsCache[it.id] }.orEmpty()
                            val defaultModelId = models.firstOrNull()?.id?.value.orEmpty()
                            val supportsTemp = computeSupportsTemperature(defaultProvider, models, defaultModelId)
                            _uiState.value = AgentEditorUiState(
                                isLoading = false,
                                isEditingExisting = false,
                                agentId = "agent_${UUID.randomUUID().toString().take(8)}",
                                selectedProviderId = defaultProvider?.id?.value.orEmpty(),
                                modelId = defaultModelId,
                                availableProviders = providers,
                                availableModels = models,
                                supportsTemperature = supportsTemp
                            )
                        }
                    } else {
                        val selectedProvider = providers.firstOrNull { it.id.value == currentState.selectedProviderId }
                        val models = selectedProvider?.let { modelsCache[it.id] }.orEmpty()
                        _uiState.update {
                            it.copy(
                                availableProviders = providers,
                                availableModels = models,
                                supportsTemperature = computeSupportsTemperature(selectedProvider, models, it.modelId)
                            )
                        }
                    }
                }
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal memuat data Agent.")
                    )
                }
            }
        }
    }

    private fun computeSupportsTemperature(
        provider: ProviderConfig?,
        models: List<ModelInfo>,
        modelIdValue: String
    ): Boolean {
        if (provider == null) return false
        val modelInfo = models.firstOrNull { it.id.value == modelIdValue.trim() }
        return container.providerAdapterRegistry.capabilityRegistry
            .resolveEffectiveCapabilities(provider, modelInfo)
            .supportsTemperature
    }

    fun onNameChange(value: String) {
        _uiState.update { it.copy(name = value, errorMessage = null, savedSuccessfully = false) }
    }

    fun onRoleChange(value: String) {
        _uiState.update { it.copy(roleDescription = value, errorMessage = null, savedSuccessfully = false) }
    }

    fun onProviderSelected(providerId: String) {
        val state = _uiState.value
        val provider = state.availableProviders.firstOrNull { it.id.value == providerId } ?: return
        val models = modelsCache[provider.id].orEmpty()
        val nextModel = if (models.any { it.id.value == state.modelId }) {
            state.modelId
        } else {
            models.firstOrNull()?.id?.value.orEmpty()
        }
        val supportsTemp = computeSupportsTemperature(provider, models, nextModel)
        _uiState.update {
            it.copy(
                selectedProviderId = providerId,
                availableModels = models,
                modelId = nextModel,
                supportsTemperature = supportsTemp,
                temperatureText = if (supportsTemp) it.temperatureText else "",
                errorMessage = null,
                savedSuccessfully = false
            )
        }
    }

    fun onModelIdChange(value: String) {
        _uiState.update { state ->
            val provider = state.availableProviders.firstOrNull { it.id.value == state.selectedProviderId }
            val supportsTemp = computeSupportsTemperature(provider, state.availableModels, value)
            state.copy(
                modelId = value,
                supportsTemperature = supportsTemp,
                temperatureText = if (supportsTemp) state.temperatureText else "",
                errorMessage = null,
                savedSuccessfully = false
            )
        }
    }

    fun onSystemPromptChange(value: String) {
        _uiState.update { it.copy(systemPrompt = value, errorMessage = null, savedSuccessfully = false) }
    }

    fun onTemperatureChange(value: String) {
        _uiState.update { it.copy(temperatureText = value, errorMessage = null, savedSuccessfully = false) }
    }

    fun onMaxOutputTokensChange(value: String) {
        _uiState.update { it.copy(maxOutputTokensText = value, errorMessage = null, savedSuccessfully = false) }
    }

    fun save(onSaved: () -> Unit = {}) {
        val state = _uiState.value
        val name = state.name.trim()
        val providerIdText = state.selectedProviderId.trim()
        val modelIdText = state.modelId.trim()
        if (name.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Nama Agent wajib diisi.") }
            return
        }
        if (providerIdText.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Pilih provider terlebih dahulu.") }
            return
        }
        if (modelIdText.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Model ID wajib diisi atau dipilih.") }
            return
        }

        val parsedTemp: Double? = if (!state.supportsTemperature || state.temperatureText.isBlank()) {
            null
        } else {
            val value = state.temperatureText.trim().replace(',', '.').toDoubleOrNull()
            if (value == null || !value.isFinite() || value !in 0.0..2.0) {
                _uiState.update { it.copy(errorMessage = "Temperature harus angka antara 0.0 sampai 2.0.") }
                return
            }
            value
        }

        val parsedMaxTokens: Int? = if (state.maxOutputTokensText.isBlank()) {
            null
        } else {
            val value = state.maxOutputTokensText.trim().toIntOrNull()
            if (value == null || value <= 0) {
                _uiState.update { it.copy(errorMessage = "Max Output Tokens harus bilangan bulat > 0.") }
                return
            }
            value
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            try {
                val profile = AgentProfile(
                    id = AgentId(state.agentId.ifBlank { "agent_${UUID.randomUUID().toString().take(8)}" }),
                    name = name,
                    roleDescription = state.roleDescription.trim(),
                    providerId = ProviderId(providerIdText),
                    modelId = ModelId(modelIdText),
                    systemPrompt = state.systemPrompt.trim(),
                    temperature = parsedTemp,
                    maxOutputTokens = parsedMaxTokens,
                    isArchived = false,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
                container.agentProfileRepository.upsert(profile)
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        isEditingExisting = true,
                        savedSuccessfully = true,
                        errorMessage = null
                    )
                }
                onSaved()
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal menyimpan profil Agent.")
                    )
                }
            }
        }
    }

    fun delete(onDeleted: () -> Unit = {}) {
        val state = _uiState.value
        if (!state.isEditingExisting || state.agentId.isBlank()) return
        viewModelScope.launch {
            try {
                container.agentProfileRepository.delete(AgentId(state.agentId))
                _uiState.update { it.copy(deletedSuccessfully = true) }
                onDeleted()
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal menghapus Agent."))
                }
            }
        }
    }
}
