package id.musenexus.app.ui.providers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.musenexus.app.di.AppContainer
import id.musenexus.domain.model.CredentialRef
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.ProviderId
import id.musenexus.domain.model.ProviderStatus
import id.musenexus.domain.provider.AdapterType
import id.musenexus.domain.provider.AuthScheme
import id.musenexus.domain.provider.CapabilityQualificationStatus
import id.musenexus.domain.provider.ConnectionTestResult
import id.musenexus.domain.provider.ModelInfo
import id.musenexus.domain.provider.ProviderCapabilities
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.provider.ProviderErrorCategory
import id.musenexus.domain.security.RedactionPolicy
import id.musenexus.domain.security.UrlSafetyPolicy
import id.musenexus.domain.security.UrlValidationResult
import id.musenexus.domain.security.VaultOperationException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProviderListItem(
    val config: ProviderConfig,
    val maskedFingerprint: String?,
    val cachedModelsCount: Int,
    val qualificationStatus: CapabilityQualificationStatus
)

data class ProviderRegistryUiState(
    val isLoading: Boolean = true,
    val items: List<ProviderListItem> = emptyList(),
    val errorMessage: String? = null
)

class ProviderRegistryViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProviderRegistryUiState())
    val uiState: StateFlow<ProviderRegistryUiState> = _uiState.asStateFlow()

    init {
        observeProviders()
    }

    private fun observeProviders() {
        viewModelScope.launch {
            container.providerConfigRepository.observeAll()
                .catch { ex ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal memuat daftar provider.")
                        )
                    }
                }
                .collect { configs ->
                    val mapped = configs.map { cfg ->
                        val fingerprint = cfg.credentialRef?.let { ref ->
                            try {
                                container.secretVault.getFingerprint(ref)
                            } catch (_: VaultOperationException) {
                                null
                            }
                        }
                        val modelsCount = container.providerConfigRepository.getCachedModels(cfg.id).size
                        ProviderListItem(
                            config = cfg,
                            maskedFingerprint = fingerprint,
                            cachedModelsCount = modelsCount,
                            qualificationStatus = container.qualificationStatusOf(cfg.id)
                        )
                    }
                    _uiState.value = ProviderRegistryUiState(
                        isLoading = false,
                        items = mapped,
                        errorMessage = null
                    )
                }
        }
    }
}

/**
 * Immutable UI state for SCR-10 Provider Editor.
 * SECURITY INVARIANT: Raw API key strings are NEVER stored in this class or in ViewModel fields.
 */
data class ProviderEditorUiState(
    val isLoading: Boolean = false,
    val isEditingExisting: Boolean = false,
    val providerId: String = "openai",
    val displayName: String = "OpenAI GPT",
    val adapterType: AdapterType = AdapterType.OPENAI,
    val baseUrl: String = DEFAULT_OPENAI_BASE_URL,
    val status: ProviderStatus = ProviderStatus.CUSTOM_UNVERIFIED,
    val qualificationStatus: CapabilityQualificationStatus = CapabilityQualificationStatus.UNQUALIFIED,
    val maskedFingerprint: String? = null,
    val cachedModels: List<ModelInfo> = emptyList(),
    val isSaving: Boolean = false,
    val isTesting: Boolean = false,
    val isFetchingModels: Boolean = false,
    val feedbackMessage: String? = null,
    val feedbackIsError: Boolean = false,
    val savedSuccessfully: Boolean = false,
    val deletedSuccessfully: Boolean = false
) {
    companion object {
        const val DEFAULT_OPENAI_BASE_URL = "https://api.openai.com/v1"
        const val DEFAULT_GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
    }
}

class ProviderEditorViewModel(
    private val container: AppContainer,
    private val existingProviderId: String?
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProviderEditorUiState(isLoading = existingProviderId != null))
    val uiState: StateFlow<ProviderEditorUiState> = _uiState.asStateFlow()

    private var existingCredentialRef: CredentialRef? = null

    init {
        if (!existingProviderId.isNullOrBlank()) {
            loadExisting(existingProviderId)
        }
    }

    private fun loadExisting(idValue: String) {
        viewModelScope.launch {
            val cfg = container.providerConfigRepository.getById(ProviderId(idValue))
            if (cfg == null) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        feedbackMessage = "Provider '$idValue' tidak ditemukan.",
                        feedbackIsError = true
                    )
                }
                return@launch
            }
            existingCredentialRef = cfg.credentialRef
            val fingerprint = cfg.credentialRef?.let { ref ->
                try {
                    container.secretVault.getFingerprint(ref)
                } catch (_: VaultOperationException) {
                    null
                }
            }
            val models = container.providerConfigRepository.getCachedModels(cfg.id)
            _uiState.value = ProviderEditorUiState(
                isLoading = false,
                isEditingExisting = true,
                providerId = cfg.id.value,
                displayName = cfg.displayName,
                adapterType = cfg.adapterType,
                baseUrl = cfg.baseUrl,
                status = cfg.status,
                qualificationStatus = container.qualificationStatusOf(cfg.id),
                maskedFingerprint = fingerprint,
                cachedModels = models
            )
        }
    }

    fun onProviderIdChange(value: String) {
        if (_uiState.value.isEditingExisting) return
        _uiState.update { it.copy(providerId = value.trim(), feedbackMessage = null) }
    }

    fun onDisplayNameChange(value: String) {
        _uiState.update { it.copy(displayName = value, feedbackMessage = null) }
    }

    fun onAdapterTypeSelected(type: AdapterType) {
        val (defaultId, defaultName, defaultUrl) = when (type) {
            AdapterType.GEMINI -> Triple("gemini", "Google Gemini", ProviderEditorUiState.DEFAULT_GEMINI_BASE_URL)
            else -> Triple("openai", "OpenAI GPT", ProviderEditorUiState.DEFAULT_OPENAI_BASE_URL)
        }
        _uiState.update { cur ->
            cur.copy(
                adapterType = type,
                providerId = if (cur.isEditingExisting) cur.providerId else defaultId,
                displayName = if (cur.isEditingExisting) cur.displayName else defaultName,
                baseUrl = defaultUrl,
                feedbackMessage = null
            )
        }
    }

    fun onBaseUrlChange(value: String) {
        _uiState.update { it.copy(baseUrl = value.trim(), feedbackMessage = null) }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(feedbackMessage = null, feedbackIsError = false) }
    }

    /**
     * Saves provider metadata into Room and writes [apiKeyChars] (if non-empty) exclusively
     * into [id.musenexus.domain.security.SecretVault]. Always zeroes [apiKeyChars] in `finally`.
     */
    fun save(apiKeyChars: CharArray?, navigateBackOnSuccess: Boolean = false) {
        if (_uiState.value.isSaving) {
            apiKeyChars?.fill('\u0000')
            return
        }
        val snapshot = _uiState.value
        val localSecretCopy = apiKeyChars?.copyOf()
        apiKeyChars?.fill('\u0000')
        _uiState.update { it.copy(isSaving = true, feedbackMessage = null, feedbackIsError = false) }

        viewModelScope.launch {
            try {
                val cleanId = snapshot.providerId.trim()
                val cleanName = snapshot.displayName.trim()
                val cleanUrl = snapshot.baseUrl.trim()

                if (cleanId.isBlank() || cleanName.isBlank()) {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            feedbackMessage = "ID provider dan nama tampilan wajib diisi.",
                            feedbackIsError = true
                        )
                    }
                    return@launch
                }

                val urlValidation = UrlSafetyPolicy.validateBaseUrl(cleanUrl, allowCleartextLocal = false)
                if (urlValidation is UrlValidationResult.Invalid) {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            feedbackMessage = "URL tidak valid: ${urlValidation.reason}",
                            feedbackIsError = true
                        )
                    }
                    return@launch
                }

                val existingCfg = container.providerConfigRepository.getById(ProviderId(cleanId))
                if (!snapshot.isEditingExisting && existingCfg != null) {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            feedbackMessage = "Provider ID '$cleanId' sudah terdaftar. Ubah provider yang ada atau gunakan ID lain.",
                            feedbackIsError = true
                        )
                    }
                    return@launch
                }
                val keyReplaced = localSecretCopy != null && localSecretCopy.isNotEmpty()
                val urlChanged = existingCfg != null && existingCfg.baseUrl != cleanUrl

                val credRef = existingCredentialRef ?: CredentialRef(buildSafeCredentialAlias(cleanId))
                var finalCredRef: CredentialRef? = existingCredentialRef

                if (keyReplaced) {
                    container.secretVault.put(credRef, localSecretCopy!!)
                    finalCredRef = credRef
                    existingCredentialRef = credRef
                }

                val nextStatus = if (keyReplaced || urlChanged || existingCfg == null) {
                    ProviderStatus.CUSTOM_UNVERIFIED
                } else {
                    snapshot.status
                }

                val authScheme = when (snapshot.adapterType) {
                    AdapterType.GEMINI -> AuthScheme.GEMINI_API_KEY_HEADER
                    else -> AuthScheme.BEARER_TOKEN
                }
                val capabilities = defaultCapabilitiesFor(snapshot.adapterType)
                val config = ProviderConfig(
                    id = ProviderId(cleanId),
                    displayName = cleanName,
                    adapterType = snapshot.adapterType,
                    baseUrl = cleanUrl,
                    authScheme = authScheme,
                    credentialRef = finalCredRef,
                    allowCleartextLocal = false,
                    declaredCapabilities = capabilities,
                    status = nextStatus
                )

                val existingModels = container.providerConfigRepository.getCachedModels(config.id)
                container.providerConfigRepository.upsert(
                    config = config,
                    cachedModels = existingModels,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
                container.ensureAdapterRegistered(config)
                if (keyReplaced || urlChanged) {
                    container.providerAdapterRegistry.resetQualification(config.id)
                }

                val fingerprint = finalCredRef?.let { ref ->
                    try {
                        container.secretVault.getFingerprint(ref)
                    } catch (_: VaultOperationException) {
                        null
                    }
                }
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        isEditingExisting = true,
                        status = nextStatus,
                        qualificationStatus = container.qualificationStatusOf(config.id),
                        maskedFingerprint = fingerprint,
                        cachedModels = existingModels,
                        feedbackMessage = "Konfigurasi tersimpan aman di perangkat.",
                        feedbackIsError = false,
                        savedSuccessfully = navigateBackOnSuccess
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        feedbackMessage = RedactionPolicy.redact(ex.message ?: "Gagal menyimpan provider."),
                        feedbackIsError = true
                    )
                }
            } finally {
                localSecretCopy?.fill('\u0000')
            }
        }
    }

    fun testConnection() {
        if (_uiState.value.isTesting) return
        _uiState.update { it.copy(isTesting = true, feedbackMessage = null, feedbackIsError = false) }
        viewModelScope.launch {
            try {
                val snapshot = _uiState.value
                val config = container.providerConfigRepository.getById(ProviderId(snapshot.providerId))
                if (config == null) {
                    _uiState.update {
                        it.copy(
                            isTesting = false,
                            feedbackMessage = "Simpan konfigurasi provider terlebih dahulu sebelum tes koneksi.",
                            feedbackIsError = true
                        )
                    }
                    return@launch
                }

                container.ensureAdapterRegistered(config)
                when (val result = container.providerClient.testConnection(config)) {
                    is ConnectionTestResult.Success -> {
                        val models = container.providerConfigRepository.getCachedModels(config.id)
                        val updatedStatus = ProviderStatus.VERIFIED
                        container.providerConfigRepository.upsert(
                            config = config.copy(status = updatedStatus),
                            cachedModels = models,
                            updatedAtEpochMs = System.currentTimeMillis()
                        )
                        // Honest qualification rule: GET /models verifies connectivity/auth only,
                        // NOT live model generation — keep qualificationStatus unchanged (UNQUALIFIED).
                        _uiState.update {
                            it.copy(
                                isTesting = false,
                                status = updatedStatus,
                                qualificationStatus = container.qualificationStatusOf(config.id),
                                feedbackMessage = "Koneksi & autentikasi berhasil (${result.latencyMs} ms). Generasi live model belum diuji (UNQUALIFIED).",
                                feedbackIsError = false
                            )
                        }
                    }
                    is ConnectionTestResult.Failure -> {
                        val err = result.error
                        val updatedStatus = when (err.category) {
                            ProviderErrorCategory.AUTHENTICATION,
                            ProviderErrorCategory.AUTHORIZATION -> ProviderStatus.AUTH_INVALID
                            else -> ProviderStatus.DEGRADED
                        }
                        val models = container.providerConfigRepository.getCachedModels(config.id)
                        container.providerConfigRepository.upsert(
                            config = config.copy(status = updatedStatus),
                            cachedModels = models,
                            updatedAtEpochMs = System.currentTimeMillis()
                        )
                        _uiState.update {
                            it.copy(
                                isTesting = false,
                                status = updatedStatus,
                                feedbackMessage = "${RedactionPolicy.redact(err.sanitizedMessage)} — ${RedactionPolicy.redact(err.recoveryHint)}",
                                feedbackIsError = true
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(
                        isTesting = false,
                        feedbackMessage = RedactionPolicy.redact(ex.message ?: "Tes koneksi gagal."),
                        feedbackIsError = true
                    )
                }
            }
        }
    }

    fun fetchModels() {
        if (_uiState.value.isFetchingModels) return
        _uiState.update { it.copy(isFetchingModels = true, feedbackMessage = null, feedbackIsError = false) }
        viewModelScope.launch {
            try {
                val snapshot = _uiState.value
                val config = container.providerConfigRepository.getById(ProviderId(snapshot.providerId))
                if (config == null) {
                    _uiState.update {
                        it.copy(
                            isFetchingModels = false,
                            feedbackMessage = "Simpan konfigurasi provider terlebih dahulu.",
                            feedbackIsError = true
                        )
                    }
                    return@launch
                }
                container.ensureAdapterRegistered(config)
                val discovery = container.providerClient.listAndMergeModels(config)
                discovery.onSuccess { res ->
                    container.providerConfigRepository.upsert(
                        config = config,
                        cachedModels = res.catalogSnapshot,
                        updatedAtEpochMs = System.currentTimeMillis()
                    )
                    _uiState.update {
                        it.copy(
                            isFetchingModels = false,
                            cachedModels = res.catalogSnapshot,
                            feedbackMessage = "Ditemukan ${res.discovered.size} model (baru: ${res.addedCount}, disimpan: ${res.retainedCount}).",
                            feedbackIsError = false
                        )
                    }
                }.onFailure { ex ->
                    _uiState.update {
                        it.copy(
                            isFetchingModels = false,
                            feedbackMessage = RedactionPolicy.redact(ex.message ?: "Gagal mengambil daftar model."),
                            feedbackIsError = true
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(
                        isFetchingModels = false,
                        feedbackMessage = RedactionPolicy.redact(ex.message ?: "Gagal mengambil daftar model."),
                        feedbackIsError = true
                    )
                }
            }
        }
    }

    fun deleteKey() {
        val ref = existingCredentialRef ?: return
        viewModelScope.launch {
            try {
                val providerId = ProviderId(_uiState.value.providerId)
                val cfg = container.providerConfigRepository.getById(providerId)
                if (cfg != null) {
                    val models = container.providerConfigRepository.getCachedModels(cfg.id)
                    container.providerConfigRepository.upsert(
                        config = cfg.copy(credentialRef = null, status = ProviderStatus.CUSTOM_UNVERIFIED),
                        cachedModels = models,
                        updatedAtEpochMs = System.currentTimeMillis()
                    )
                }
                container.secretVault.delete(ref)
                container.providerAdapterRegistry.resetQualification(providerId)
                existingCredentialRef = null
                _uiState.update {
                    it.copy(
                        maskedFingerprint = null,
                        status = ProviderStatus.CUSTOM_UNVERIFIED,
                        qualificationStatus = CapabilityQualificationStatus.UNQUALIFIED,
                        feedbackMessage = "API key dihapus dari Vault.",
                        feedbackIsError = false
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(
                        feedbackMessage = RedactionPolicy.redact(ex.message ?: "Gagal menghapus API key."),
                        feedbackIsError = true
                    )
                }
            }
        }
    }

    fun deleteProvider() {
        val id = _uiState.value.providerId
        viewModelScope.launch {
            try {
                val providerId = ProviderId(id)
                val refToDelete = container.providerConfigRepository.getById(providerId)?.credentialRef
                    ?: existingCredentialRef
                // Delete DB row FIRST so FK RESTRICT failure never wipes the user's Vault credential.
                container.providerConfigRepository.delete(providerId)
                refToDelete?.let { ref ->
                    container.secretVault.delete(ref)
                }
                container.providerAdapterRegistry.unregister(providerId)
                _uiState.update { it.copy(deletedSuccessfully = true) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                val rawMsg = ex.message.orEmpty()
                val friendly = if (rawMsg.contains("FOREIGN KEY", ignoreCase = true) ||
                    ex.javaClass.simpleName.contains("Constraint", ignoreCase = true)
                ) {
                    "Provider tidak dapat dihapus karena masih digunakan oleh Agent atau riwayat eksekusi."
                } else {
                    RedactionPolicy.redact(rawMsg.ifBlank { "Gagal menghapus provider." })
                }
                _uiState.update {
                    it.copy(
                        feedbackMessage = friendly,
                        feedbackIsError = true
                    )
                }
            }
        }
    }

    private fun buildSafeCredentialAlias(providerId: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(providerId.toByteArray(Charsets.UTF_8))
        val hashSuffix = digest.take(4).joinToString("") { String.format(java.util.Locale.ROOT, "%02x", it) }
        val safe = providerId.lowercase(java.util.Locale.ROOT).replace(Regex("[^a-z0-9_-]"), "_").take(40).ifEmpty { "provider" }
        return "key_${safe}_$hashSuffix"
    }

    private fun defaultCapabilitiesFor(type: AdapterType): ProviderCapabilities =
        when (type) {
            AdapterType.OPENAI -> ProviderCapabilities(
                supportsStreaming = true,
                supportsSystemPrompt = true,
                supportsModelListing = true,
                supportsToolCalling = false,
                supportsVisionInput = false,
                reportsUsageMetadata = true,
                supportsReasoningTokens = true,
                supportsTemperature = true,
                maxContextTokensKnown = null
            )
            AdapterType.GEMINI -> ProviderCapabilities(
                supportsStreaming = true,
                supportsSystemPrompt = true,
                supportsModelListing = true,
                supportsToolCalling = false,
                supportsVisionInput = false,
                reportsUsageMetadata = true,
                supportsReasoningTokens = false,
                supportsTemperature = true,
                maxContextTokensKnown = null
            )
            else -> ProviderCapabilities.CONSERVATIVE_DEFAULT
        }
}
