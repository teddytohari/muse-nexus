package id.musenexus.adapters

import id.musenexus.adapters.gemini.GeminiProviderAdapter
import id.musenexus.adapters.http.ProviderHttpClient
import id.musenexus.adapters.openai.OpenAiProviderAdapter
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.ProviderId
import id.musenexus.domain.provider.AdapterCapabilityEntry
import id.musenexus.domain.provider.AdapterType
import id.musenexus.domain.provider.CapabilityQualificationStatus
import id.musenexus.domain.provider.ModelInfo
import id.musenexus.domain.provider.ProviderAdapter
import id.musenexus.domain.provider.ProviderCapabilities
import id.musenexus.domain.provider.ProviderCapabilityRegistry
import id.musenexus.domain.provider.ProviderConfig

data class RegisteredProvider(
    val providerId: ProviderId,
    val adapter: ProviderAdapter,
    val qualificationStatus: CapabilityQualificationStatus,
    val liveVerifiedAtEpochMs: Long? = null,
    val liveVerifiedModelId: ModelId? = null
) {
    init {
        if (qualificationStatus == CapabilityQualificationStatus.VERIFIED_LIVE) {
            require(liveVerifiedAtEpochMs != null && liveVerifiedAtEpochMs >= 0L) {
                "VERIFIED_LIVE requires a non-negative liveVerifiedAtEpochMs timestamp"
            }
            require(liveVerifiedModelId != null) {
                "VERIFIED_LIVE requires liveVerifiedModelId"
            }
        }
    }
}

data class ModelDiscoveryResult(
    val discovered: List<ModelInfo>,
    val catalogSnapshot: List<ModelInfo>,
    val addedCount: Int,
    val retainedCount: Int
)

/**
 * Registry connecting concrete [ProviderAdapter] instances, [ProviderCapabilityRegistry],
 * honest qualification states, and non-destructive per-provider model catalogs.
 */
class ProviderAdapterRegistry(
    val capabilityRegistry: ProviderCapabilityRegistry = ProviderCapabilityRegistry()
) {
    private val lock = Any()
    private val providers = linkedMapOf<ProviderId, RegisteredProvider>()
    private val modelCatalogs = mutableMapOf<ProviderId, LinkedHashMap<ModelId, ModelInfo>>()

    fun register(
        providerId: ProviderId,
        adapter: ProviderAdapter,
        displayName: String,
        qualificationStatus: CapabilityQualificationStatus = CapabilityQualificationStatus.UNQUALIFIED,
        liveVerifiedAtEpochMs: Long? = null,
        liveVerifiedModelId: ModelId? = null,
        initialModels: List<ModelInfo> = emptyList()
    ) = synchronized(lock) {
        require(!providers.containsKey(providerId)) {
            "Provider ID '${providerId.value}' is already registered"
        }

        val registered = RegisteredProvider(
            providerId = providerId,
            adapter = adapter,
            qualificationStatus = qualificationStatus,
            liveVerifiedAtEpochMs = liveVerifiedAtEpochMs,
            liveVerifiedModelId = liveVerifiedModelId
        )
        providers[providerId] = registered

        capabilityRegistry.registerOrReplace(
            AdapterCapabilityEntry(
                adapterType = adapter.adapterType,
                displayName = displayName,
                qualificationStatus = qualificationStatus,
                defaultCapabilities = adapter.defaultCapabilities
            )
        )

        val catalog = linkedMapOf<ModelId, ModelInfo>()
        for (model in initialModels) {
            catalog[model.id] = model
        }
        modelCatalogs[providerId] = catalog
    }

    fun get(providerId: ProviderId): RegisteredProvider? = synchronized(lock) { providers[providerId] }

    fun getByAdapterType(adapterType: AdapterType): RegisteredProvider? = synchronized(lock) {
        providers.values.firstOrNull { it.adapter.adapterType == adapterType }
    }

    fun listAll(): List<RegisteredProvider> = synchronized(lock) { providers.values.toList() }

    fun markVerifiedLive(
        providerId: ProviderId,
        verifiedAtEpochMs: Long,
        verifiedModelId: ModelId
    ) = synchronized(lock) {
        val existing = providers[providerId]
            ?: throw IllegalArgumentException("Unknown provider ID '${providerId.value}'")
        val updated = existing.copy(
            qualificationStatus = CapabilityQualificationStatus.VERIFIED_LIVE,
            liveVerifiedAtEpochMs = verifiedAtEpochMs,
            liveVerifiedModelId = verifiedModelId
        )
        providers[providerId] = updated

        val currentEntry = capabilityRegistry.get(existing.adapter.adapterType)
        if (currentEntry != null) {
            capabilityRegistry.registerOrReplace(
                currentEntry.copy(qualificationStatus = CapabilityQualificationStatus.VERIFIED_LIVE)
            )
        }
    }

    fun resetQualification(providerId: ProviderId) = synchronized(lock) {
        val existing = providers[providerId] ?: return@synchronized
        val updated = existing.copy(
            qualificationStatus = CapabilityQualificationStatus.UNQUALIFIED,
            liveVerifiedAtEpochMs = null,
            liveVerifiedModelId = null
        )
        providers[providerId] = updated
        recomputeAdapterCapabilityStatusLocked(existing.adapter.adapterType)
    }

    fun unregister(providerId: ProviderId) = synchronized(lock) {
        val removed = providers.remove(providerId) ?: return@synchronized
        modelCatalogs.remove(providerId)
        recomputeAdapterCapabilityStatusLocked(removed.adapter.adapterType)
    }

    private fun recomputeAdapterCapabilityStatusLocked(adapterType: AdapterType) {
        val currentEntry = capabilityRegistry.get(adapterType) ?: return
        val highestRemaining = providers.values
            .filter { it.adapter.adapterType == adapterType }
            .maxOfOrNull { it.qualificationStatus }
            ?: CapabilityQualificationStatus.UNQUALIFIED
        capabilityRegistry.registerOrReplace(
            currentEntry.copy(qualificationStatus = highestRemaining)
        )
    }

    fun getCatalog(providerId: ProviderId): List<ModelInfo> = synchronized(lock) {
        modelCatalogs[providerId]?.values?.toList().orEmpty()
    }

    fun getModel(providerId: ProviderId, modelId: ModelId): ModelInfo? = synchronized(lock) {
        modelCatalogs[providerId]?.get(modelId)
    }

    /**
     * Merges newly discovered models into the provider catalog without deleting existing entries.
     * Existing explicit metadata (displayName, contextWindowTokens, capabilitiesOverride) is
     * preserved when the discovery payload omits those values.
     */
    fun mergeDiscoveredModels(
        providerId: ProviderId,
        discovered: List<ModelInfo>
    ): ModelDiscoveryResult = synchronized(lock) {
        val catalog = modelCatalogs[providerId]
            ?: throw IllegalArgumentException("Unknown provider ID '${providerId.value}'")

        val discoveredIds = mutableSetOf<ModelId>()
        var addedCount = 0

        for (incoming in discovered) {
            discoveredIds.add(incoming.id)
            val existing = catalog[incoming.id]
            if (existing == null) {
                catalog[incoming.id] = incoming
                addedCount++
            } else {
                catalog[incoming.id] = existing.copy(
                    displayName = incoming.displayName.ifBlank { existing.displayName },
                    contextWindowTokens = incoming.contextWindowTokens ?: existing.contextWindowTokens,
                    capabilitiesOverride = existing.capabilitiesOverride ?: incoming.capabilitiesOverride
                )
            }
        }

        val retainedCount = catalog.keys.count { it !in discoveredIds }
        ModelDiscoveryResult(
            discovered = discovered,
            catalogSnapshot = catalog.values.toList(),
            addedCount = addedCount,
            retainedCount = retainedCount
        )
    }

    /**
     * Resolves effective capabilities strictly:
     * - If [modelId] is registered/discovered in the provider catalog, intersects config capabilities
     *   with the model's explicit override.
     * - If [modelId] is unknown (never registered or discovered), returns conservative defaults
     *   intersected with [config.declaredCapabilities] so unknown models never receive fake capabilities.
     */
    fun resolveModelCapabilities(
        providerId: ProviderId,
        config: ProviderConfig,
        modelId: ModelId
    ): ProviderCapabilities {
        val known = getModel(providerId, modelId)
        return if (known != null) {
            capabilityRegistry.resolveEffectiveCapabilities(config, known)
        } else {
            val base = config.declaredCapabilities
            val conservative = ProviderCapabilities.CONSERVATIVE_DEFAULT
            ProviderCapabilities(
                supportsStreaming = base.supportsStreaming && conservative.supportsStreaming,
                supportsSystemPrompt = base.supportsSystemPrompt && conservative.supportsSystemPrompt,
                supportsModelListing = base.supportsModelListing && conservative.supportsModelListing,
                supportsToolCalling = false,
                supportsVisionInput = false,
                reportsUsageMetadata = false,
                supportsReasoningTokens = false,
                supportsTemperature = false,
                maxContextTokensKnown = null
            )
        }
    }
}

/**
 * Factory creating the Batch 3 MVP provider registry (OpenAI + Google Gemini).
 *
 * Qualification status defaults to [CapabilityQualificationStatus.UNQUALIFIED] until
 * conformance or live verification is explicitly recorded by the caller or test suite.
 */
object DefaultProviderRegistryFactory {
    val OPENAI_PROVIDER_ID: ProviderId = ProviderId("openai")
    val GEMINI_PROVIDER_ID: ProviderId = ProviderId("gemini")

    fun create(
        httpClient: ProviderHttpClient = ProviderHttpClient(),
        qualificationStatus: CapabilityQualificationStatus = CapabilityQualificationStatus.UNQUALIFIED
    ): ProviderAdapterRegistry {
        val capabilityRegistry = ProviderCapabilityRegistry()
        val registry = ProviderAdapterRegistry(capabilityRegistry)

        val openAiAdapter = OpenAiProviderAdapter(
            httpClient = httpClient,
            capabilityRegistry = capabilityRegistry,
            modelInfoResolver = { modelId -> registry.getModel(OPENAI_PROVIDER_ID, modelId) }
        )
        registry.register(
            providerId = OPENAI_PROVIDER_ID,
            adapter = openAiAdapter,
            displayName = "OpenAI GPT",
            qualificationStatus = qualificationStatus
        )

        val geminiAdapter = GeminiProviderAdapter(
            httpClient = httpClient,
            capabilityRegistry = capabilityRegistry,
            modelInfoResolver = { modelId -> registry.getModel(GEMINI_PROVIDER_ID, modelId) }
        )
        registry.register(
            providerId = GEMINI_PROVIDER_ID,
            adapter = geminiAdapter,
            displayName = "Google Gemini",
            qualificationStatus = qualificationStatus
        )

        return registry
    }
}
