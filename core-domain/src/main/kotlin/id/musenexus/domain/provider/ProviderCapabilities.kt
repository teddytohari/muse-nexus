package id.musenexus.domain.provider

data class ProviderCapabilities(
    val supportsStreaming: Boolean,
    val supportsSystemPrompt: Boolean,
    val supportsModelListing: Boolean,
    val supportsToolCalling: Boolean,
    val supportsVisionInput: Boolean,
    val reportsUsageMetadata: Boolean,
    val supportsReasoningTokens: Boolean,
    val supportsTemperature: Boolean,
    val maxContextTokensKnown: Int? = null
) {
    init {
        if (maxContextTokensKnown != null) {
            require(maxContextTokensKnown > 0) { "maxContextTokensKnown must be > 0" }
        }
    }

    companion object {
        val CONSERVATIVE_DEFAULT = ProviderCapabilities(
            supportsStreaming = false,
            supportsSystemPrompt = true,
            supportsModelListing = false,
            supportsToolCalling = false,
            supportsVisionInput = false,
            reportsUsageMetadata = false,
            supportsReasoningTokens = false,
            supportsTemperature = false,
            maxContextTokensKnown = null
        )
    }
}

enum class CapabilityQualificationStatus {
    UNQUALIFIED,
    MOCK_CONFORMANT,
    VERIFIED_LIVE
}

data class AdapterCapabilityEntry(
    val adapterType: AdapterType,
    val displayName: String,
    val qualificationStatus: CapabilityQualificationStatus,
    val defaultCapabilities: ProviderCapabilities
) {
    init {
        require(displayName.isNotBlank()) { "AdapterCapabilityEntry displayName must not be blank" }
    }
}

enum class CapabilityMismatch {
    STREAMING_NOT_SUPPORTED,
    SYSTEM_PROMPT_NOT_SUPPORTED,
    TEMPERATURE_NOT_SUPPORTED
}

sealed interface RequestValidationResult {
    data object Valid : RequestValidationResult
    data class Unsupported(val reasons: List<CapabilityMismatch>) : RequestValidationResult
}

/**
 * Explicit registry of declared and verified provider capabilities.
 * Does not assume unverified providers are qualified or support every feature.
 */
class ProviderCapabilityRegistry {
    private val entries = mutableMapOf<AdapterType, AdapterCapabilityEntry>()

    fun register(entry: AdapterCapabilityEntry) {
        require(!entries.containsKey(entry.adapterType)) {
            "Capability entry already registered for ${entry.adapterType}"
        }
        entries[entry.adapterType] = entry
    }

    fun registerOrReplace(entry: AdapterCapabilityEntry) {
        entries[entry.adapterType] = entry
    }

    fun get(adapterType: AdapterType): AdapterCapabilityEntry? = entries[adapterType]

    fun listAll(): List<AdapterCapabilityEntry> = entries.values.toList()

    /**
     * Resolves effective runtime capabilities by intersecting provider-declared capabilities
     * with an optional model-specific override so a model cannot enable features the adapter lacks.
     */
    fun resolveEffectiveCapabilities(
        config: ProviderConfig,
        modelInfo: ModelInfo? = null
    ): ProviderCapabilities {
        val base = config.declaredCapabilities
        val override = modelInfo?.capabilitiesOverride ?: return base.copy(
            maxContextTokensKnown = modelInfo?.contextWindowTokens ?: base.maxContextTokensKnown
        )
        val resolvedContext = listOfNotNull(
            base.maxContextTokensKnown,
            modelInfo.contextWindowTokens,
            override.maxContextTokensKnown
        ).minOrNull()

        return ProviderCapabilities(
            supportsStreaming = base.supportsStreaming && override.supportsStreaming,
            supportsSystemPrompt = base.supportsSystemPrompt && override.supportsSystemPrompt,
            supportsModelListing = base.supportsModelListing && override.supportsModelListing,
            supportsToolCalling = base.supportsToolCalling && override.supportsToolCalling,
            supportsVisionInput = base.supportsVisionInput && override.supportsVisionInput,
            reportsUsageMetadata = base.reportsUsageMetadata && override.reportsUsageMetadata,
            supportsReasoningTokens = base.supportsReasoningTokens && override.supportsReasoningTokens,
            supportsTemperature = base.supportsTemperature && override.supportsTemperature,
            maxContextTokensKnown = resolvedContext
        )
    }

    fun validateRequest(
        capabilities: ProviderCapabilities,
        request: GenerationRequest
    ): RequestValidationResult {
        val mismatches = buildList {
            if (request.stream && !capabilities.supportsStreaming) {
                add(CapabilityMismatch.STREAMING_NOT_SUPPORTED)
            }
            if (!request.systemPrompt.isNullOrBlank() && !capabilities.supportsSystemPrompt) {
                add(CapabilityMismatch.SYSTEM_PROMPT_NOT_SUPPORTED)
            }
            if (request.temperature != null && !capabilities.supportsTemperature) {
                add(CapabilityMismatch.TEMPERATURE_NOT_SUPPORTED)
            }
        }
        return if (mismatches.isEmpty()) {
            RequestValidationResult.Valid
        } else {
            RequestValidationResult.Unsupported(mismatches)
        }
    }
}
