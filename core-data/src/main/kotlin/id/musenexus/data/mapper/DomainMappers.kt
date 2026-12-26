package id.musenexus.data.mapper

import id.musenexus.data.db.AgentProfileEntity
import id.musenexus.data.db.BroadcastItemEntity
import id.musenexus.data.db.BroadcastRunEntity
import id.musenexus.data.db.ConversationEntity
import id.musenexus.data.db.ExecutionEventEntity
import id.musenexus.data.db.ExecutionRunEntity
import id.musenexus.data.db.MessageEntity
import id.musenexus.data.db.PromptPresetEntity
import id.musenexus.data.db.ProviderConfigEntity
import id.musenexus.data.db.TaskChainRunEntity
import id.musenexus.data.db.TaskChainStepDefEntity
import id.musenexus.data.db.TaskChainStepRunEntity
import id.musenexus.data.db.TaskChainTemplateEntity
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
import id.musenexus.domain.model.ExecutionKind
import id.musenexus.domain.model.ExecutionRun
import id.musenexus.domain.model.ExecutionRunId
import id.musenexus.domain.model.ExecutionRunStatus
import id.musenexus.domain.model.IdempotencyKey
import id.musenexus.domain.model.MessageId
import id.musenexus.domain.model.MessageRole
import id.musenexus.domain.model.MessageStatus
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.PromptPreset
import id.musenexus.domain.model.ProviderId
import id.musenexus.domain.model.ProviderStatus
import id.musenexus.domain.model.TaskChainRunId
import id.musenexus.domain.model.TaskChainTemplateId
import id.musenexus.domain.model.TokenUsage
import id.musenexus.domain.model.UsageSource
import id.musenexus.domain.provider.AdapterType
import id.musenexus.domain.provider.AuthScheme
import id.musenexus.domain.provider.ModelInfo
import id.musenexus.domain.provider.NormalizedProviderError
import id.musenexus.domain.provider.ProviderCapabilities
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.provider.ProviderErrorCategory
import id.musenexus.domain.repository.ExecutionEventRecord
import id.musenexus.domain.taskchain.TaskChainRunState
import id.musenexus.domain.taskchain.TaskChainRunStatus
import id.musenexus.domain.taskchain.TaskChainStepDefinition
import id.musenexus.domain.taskchain.TaskChainStepState
import id.musenexus.domain.taskchain.TaskChainStepStatus
import id.musenexus.domain.taskchain.TaskChainTemplate
import id.musenexus.domain.taskchain.TaskChainTemplateStep
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal val nexusJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

@Serializable
data class CapabilitiesDto(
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
    fun toDomain(): ProviderCapabilities = ProviderCapabilities(
        supportsStreaming = supportsStreaming,
        supportsSystemPrompt = supportsSystemPrompt,
        supportsModelListing = supportsModelListing,
        supportsToolCalling = supportsToolCalling,
        supportsVisionInput = supportsVisionInput,
        reportsUsageMetadata = reportsUsageMetadata,
        supportsReasoningTokens = supportsReasoningTokens,
        supportsTemperature = supportsTemperature,
        maxContextTokensKnown = maxContextTokensKnown
    )

    companion object {
        fun fromDomain(c: ProviderCapabilities): CapabilitiesDto = CapabilitiesDto(
            supportsStreaming = c.supportsStreaming,
            supportsSystemPrompt = c.supportsSystemPrompt,
            supportsModelListing = c.supportsModelListing,
            supportsToolCalling = c.supportsToolCalling,
            supportsVisionInput = c.supportsVisionInput,
            reportsUsageMetadata = c.reportsUsageMetadata,
            supportsReasoningTokens = c.supportsReasoningTokens,
            supportsTemperature = c.supportsTemperature,
            maxContextTokensKnown = c.maxContextTokensKnown
        )
    }
}

@Serializable
internal data class ModelInfoDto(
    val id: String,
    val displayName: String,
    val contextWindowTokens: Int? = null,
    val capabilitiesOverride: CapabilitiesDto? = null
) {
    fun toDomain(): ModelInfo = ModelInfo(
        id = ModelId(id),
        displayName = displayName,
        contextWindowTokens = contextWindowTokens,
        capabilitiesOverride = capabilitiesOverride?.toDomain()
    )

    companion object {
        fun fromDomain(m: ModelInfo): ModelInfoDto = ModelInfoDto(
            id = m.id.value,
            displayName = m.displayName,
            contextWindowTokens = m.contextWindowTokens,
            capabilitiesOverride = m.capabilitiesOverride?.let { CapabilitiesDto.fromDomain(it) }
        )
    }
}

@Serializable
internal data class ProviderErrorDto(
    val category: String,
    val httpStatus: Int? = null,
    val providerErrorCode: String? = null,
    val sanitizedMessage: String,
    val retryable: Boolean,
    val retryAfterSeconds: Long? = null,
    val recoveryHint: String
) {
    fun toDomain(): NormalizedProviderError = NormalizedProviderError(
        category = ProviderErrorCategory.valueOf(category),
        httpStatus = httpStatus,
        providerErrorCode = providerErrorCode,
        sanitizedMessage = sanitizedMessage,
        retryable = retryable,
        retryAfterSeconds = retryAfterSeconds,
        recoveryHint = recoveryHint
    )

    companion object {
        fun fromDomain(e: NormalizedProviderError): ProviderErrorDto = ProviderErrorDto(
            category = e.category.name,
            httpStatus = e.httpStatus,
            providerErrorCode = e.providerErrorCode,
            sanitizedMessage = e.sanitizedMessage,
            retryable = e.retryable,
            retryAfterSeconds = e.retryAfterSeconds,
            recoveryHint = e.recoveryHint
        )
    }
}

internal fun ProviderConfig.toEntity(
    cachedModels: List<ModelInfo>,
    updatedAtEpochMs: Long
): ProviderConfigEntity = ProviderConfigEntity(
    id = id.value,
    displayName = displayName,
    adapterType = adapterType.name,
    baseUrl = baseUrl,
    authScheme = authScheme.name,
    customAuthHeaderName = customAuthHeaderName,
    credentialRef = credentialRef?.value,
    allowCleartextLocal = allowCleartextLocal,
    connectTimeoutMs = connectTimeoutMs,
    readTimeoutMs = readTimeoutMs,
    status = status.name,
    capabilitiesJson = nexusJson.encodeToString(CapabilitiesDto.fromDomain(declaredCapabilities)),
    cachedModelsJson = nexusJson.encodeToString(cachedModels.map { ModelInfoDto.fromDomain(it) }),
    updatedAtEpochMs = updatedAtEpochMs
)

internal fun ProviderConfigEntity.toDomain(): ProviderConfig = ProviderConfig(
    id = ProviderId(id),
    displayName = displayName,
    adapterType = AdapterType.valueOf(adapterType),
    baseUrl = baseUrl,
    authScheme = AuthScheme.valueOf(authScheme),
    customAuthHeaderName = customAuthHeaderName,
    credentialRef = credentialRef?.let { CredentialRef(it) },
    allowCleartextLocal = allowCleartextLocal,
    connectTimeoutMs = connectTimeoutMs,
    readTimeoutMs = readTimeoutMs,
    declaredCapabilities = nexusJson.decodeFromString<CapabilitiesDto>(capabilitiesJson).toDomain(),
    status = ProviderStatus.valueOf(status)
)

internal fun ProviderConfigEntity.decodeCachedModels(): List<ModelInfo> =
    if (cachedModelsJson.isBlank()) {
        emptyList()
    } else {
        nexusJson.decodeFromString<List<ModelInfoDto>>(cachedModelsJson).map { it.toDomain() }
    }

internal fun AgentProfile.toEntity(): AgentProfileEntity = AgentProfileEntity(
    id = id.value,
    name = name,
    roleDescription = roleDescription,
    providerId = providerId.value,
    modelId = modelId.value,
    systemPrompt = systemPrompt,
    temperature = temperature,
    maxOutputTokens = maxOutputTokens,
    isArchived = isArchived,
    updatedAtEpochMs = updatedAtEpochMs
)

internal fun AgentProfileEntity.toDomain(): AgentProfile = AgentProfile(
    id = AgentId(id),
    name = name,
    roleDescription = roleDescription,
    providerId = ProviderId(providerId),
    modelId = ModelId(modelId),
    systemPrompt = systemPrompt,
    temperature = temperature,
    maxOutputTokens = maxOutputTokens,
    isArchived = isArchived,
    updatedAtEpochMs = updatedAtEpochMs
)

internal fun Conversation.toEntity(): ConversationEntity = ConversationEntity(
    id = id.value,
    title = title,
    agentId = agentId.value,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

internal fun ConversationEntity.toDomain(): Conversation = Conversation(
    id = ConversationId(id),
    title = title,
    agentId = AgentId(agentId),
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

internal fun ConversationMessage.toEntity(): MessageEntity = MessageEntity(
    id = id.value,
    conversationId = conversationId.value,
    role = role.name,
    content = content,
    status = status.name,
    executionRunId = executionRunId?.value,
    createdAtEpochMs = createdAtEpochMs
)

internal fun MessageEntity.toDomain(): ConversationMessage = ConversationMessage(
    id = MessageId(id),
    conversationId = ConversationId(conversationId),
    role = MessageRole.valueOf(role),
    content = content,
    status = MessageStatus.valueOf(status),
    executionRunId = executionRunId?.let { ExecutionRunId(it) },
    createdAtEpochMs = createdAtEpochMs
)

internal fun PromptPreset.toEntity(): PromptPresetEntity = PromptPresetEntity(
    id = id,
    title = title,
    category = category,
    bodyTemplate = bodyTemplate,
    updatedAtEpochMs = updatedAtEpochMs
)

internal fun PromptPresetEntity.toDomain(): PromptPreset = PromptPreset(
    id = id,
    title = title,
    category = category,
    bodyTemplate = bodyTemplate,
    updatedAtEpochMs = updatedAtEpochMs
)

internal fun ExecutionRun.toEntity(): ExecutionRunEntity = ExecutionRunEntity(
    id = id.value,
    kind = kind.name,
    providerId = providerId.value,
    modelId = modelId.value,
    idempotencyKey = idempotencyKey.value,
    status = status.name,
    latencyMs = latencyMs,
    inputTokens = usage.inputTokens,
    outputTokens = usage.outputTokens,
    totalTokens = usage.totalTokens,
    usageSource = usage.source.name,
    errorCategory = error?.category?.name,
    errorHttpStatus = error?.httpStatus,
    errorCode = error?.providerErrorCode,
    errorRetryable = error?.retryable,
    errorRetryAfterSeconds = error?.retryAfterSeconds,
    sanitizedErrorMessage = error?.sanitizedMessage,
    errorRecoveryHint = error?.recoveryHint,
    startedAtEpochMs = startedAtEpochMs,
    endedAtEpochMs = endedAtEpochMs
)

internal fun ExecutionRunEntity.toDomain(): ExecutionRun {
    val parsedUsage = when (UsageSource.valueOf(usageSource)) {
        UsageSource.UNAVAILABLE -> TokenUsage.unavailable()
        UsageSource.REPORTED_BY_PROVIDER -> TokenUsage(
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            totalTokens = totalTokens,
            source = UsageSource.REPORTED_BY_PROVIDER
        )
    }
    val parsedError = if (errorCategory != null && sanitizedErrorMessage != null && errorRecoveryHint != null) {
        NormalizedProviderError(
            category = ProviderErrorCategory.valueOf(errorCategory),
            httpStatus = errorHttpStatus,
            providerErrorCode = errorCode,
            sanitizedMessage = sanitizedErrorMessage,
            retryable = errorRetryable ?: false,
            retryAfterSeconds = errorRetryAfterSeconds,
            recoveryHint = errorRecoveryHint
        )
    } else {
        null
    }
    return ExecutionRun(
        id = ExecutionRunId(id),
        kind = ExecutionKind.valueOf(kind),
        providerId = ProviderId(providerId),
        modelId = ModelId(modelId),
        idempotencyKey = IdempotencyKey(idempotencyKey),
        status = ExecutionRunStatus.valueOf(status),
        latencyMs = latencyMs,
        usage = parsedUsage,
        error = parsedError,
        startedAtEpochMs = startedAtEpochMs,
        endedAtEpochMs = endedAtEpochMs
    )
}

internal fun ExecutionEventRecord.toEntity(): ExecutionEventEntity = ExecutionEventEntity(
    id = id,
    executionRunId = executionRunId.value,
    eventType = eventType,
    detailSanitized = detailSanitized,
    timestampEpochMs = timestampEpochMs
)

internal fun ExecutionEventEntity.toDomain(): ExecutionEventRecord = ExecutionEventRecord(
    id = id,
    executionRunId = ExecutionRunId(executionRunId),
    eventType = eventType,
    detailSanitized = detailSanitized,
    timestampEpochMs = timestampEpochMs
)

internal fun TaskChainTemplate.toEntities(): Pair<TaskChainTemplateEntity, List<TaskChainStepDefEntity>> {
    val parent = TaskChainTemplateEntity(
        id = id.value,
        name = name,
        description = description,
        maxHandoffChars = maxHandoffChars,
        updatedAtEpochMs = updatedAtEpochMs
    )
    val children = steps.map { step ->
        TaskChainStepDefEntity(
            id = step.id,
            templateId = id.value,
            stepOrder = step.stepOrder,
            agentId = step.agentId.value,
            instructionTemplate = step.instructionTemplate
        )
    }
    return parent to children
}

internal fun mapTaskChainTemplate(
    entity: TaskChainTemplateEntity,
    steps: List<TaskChainStepDefEntity>
): TaskChainTemplate = TaskChainTemplate(
    id = TaskChainTemplateId(entity.id),
    name = entity.name,
    description = entity.description,
    maxHandoffChars = entity.maxHandoffChars,
    steps = steps.sortedBy { it.stepOrder }.map {
        TaskChainTemplateStep(
            id = it.id,
            stepOrder = it.stepOrder,
            agentId = AgentId(it.agentId),
            instructionTemplate = it.instructionTemplate
        )
    },
    updatedAtEpochMs = entity.updatedAtEpochMs
)

internal fun TaskChainRunState.toEntities(
    templateId: TaskChainTemplateId?
): Pair<TaskChainRunEntity, List<TaskChainStepRunEntity>> {
    val parent = TaskChainRunEntity(
        id = runId.value,
        templateId = templateId?.value,
        templateNameSnapshot = templateNameSnapshot,
        initialInput = initialInput,
        status = status.name,
        currentStepIndex = currentStepIndex,
        maxHandoffCharsSnapshot = maxHandoffChars,
        createdAtEpochMs = createdAtEpochMs,
        completedAtEpochMs = completedAtEpochMs
    )
    val children = steps.map { step ->
        TaskChainStepRunEntity(
            id = "${runId.value}_step_${step.definition.stepOrder}",
            chainRunId = runId.value,
            stepOrder = step.definition.stepOrder,
            agentIdSnapshot = step.definition.agentId.value,
            agentNameSnapshot = step.definition.agentNameSnapshot,
            providerIdSnapshot = step.definition.providerId.value,
            modelIdSnapshot = step.definition.modelId.value,
            instructionSnapshot = step.definition.instructionTemplate,
            inputPayload = step.inputPayload,
            outputText = step.outputText,
            wasTruncated = step.wasTruncated,
            truncationAckByUser = step.truncationApprovedByUser,
            status = step.status.name,
            executionRunId = step.executionRunId?.value,
            errorJson = step.error?.let { nexusJson.encodeToString(ProviderErrorDto.fromDomain(it)) }
        )
    }
    return parent to children
}

internal fun mapTaskChainRun(
    entity: TaskChainRunEntity,
    steps: List<TaskChainStepRunEntity>
): TaskChainRunState = TaskChainRunState(
    runId = TaskChainRunId(entity.id),
    templateNameSnapshot = entity.templateNameSnapshot,
    initialInput = entity.initialInput,
    maxHandoffChars = entity.maxHandoffCharsSnapshot,
    status = TaskChainRunStatus.valueOf(entity.status),
    currentStepIndex = entity.currentStepIndex,
    steps = steps.sortedBy { it.stepOrder }.map { step ->
        TaskChainStepState(
            definition = TaskChainStepDefinition(
                stepOrder = step.stepOrder,
                agentId = AgentId(step.agentIdSnapshot),
                agentNameSnapshot = step.agentNameSnapshot,
                providerId = ProviderId(step.providerIdSnapshot),
                modelId = ModelId(step.modelIdSnapshot),
                instructionTemplate = step.instructionSnapshot
            ),
            status = TaskChainStepStatus.valueOf(step.status),
            inputPayload = step.inputPayload,
            outputText = step.outputText,
            wasTruncated = step.wasTruncated,
            truncationApprovedByUser = step.truncationAckByUser,
            executionRunId = step.executionRunId?.let { ExecutionRunId(it) },
            error = step.errorJson?.let { nexusJson.decodeFromString<ProviderErrorDto>(it).toDomain() }
        )
    },
    createdAtEpochMs = entity.createdAtEpochMs,
    completedAtEpochMs = entity.completedAtEpochMs
)

internal fun BroadcastRun.toEntity(): BroadcastRunEntity = BroadcastRunEntity(
    id = id.value,
    prompt = prompt,
    status = status.name,
    maxConcurrency = maxConcurrency,
    createdAtEpochMs = createdAtEpochMs,
    completedAtEpochMs = completedAtEpochMs
)

internal fun BroadcastRunEntity.toDomain(): BroadcastRun = BroadcastRun(
    id = BroadcastRunId(id),
    prompt = prompt,
    status = BroadcastRunStatus.valueOf(status),
    maxConcurrency = maxConcurrency,
    createdAtEpochMs = createdAtEpochMs,
    completedAtEpochMs = completedAtEpochMs
)

internal fun BroadcastItem.toEntity(): BroadcastItemEntity = BroadcastItemEntity(
    id = id,
    broadcastRunId = broadcastRunId.value,
    agentId = agentId.value,
    executionRunId = executionRunId?.value,
    status = status.name,
    outputText = outputText,
    errorCode = errorCode,
    sortOrder = sortOrder
)

internal fun BroadcastItemEntity.toDomain(): BroadcastItem = BroadcastItem(
    id = id,
    broadcastRunId = BroadcastRunId(broadcastRunId),
    agentId = AgentId(agentId),
    executionRunId = executionRunId?.let { ExecutionRunId(it) },
    status = BroadcastItemStatus.valueOf(status),
    outputText = outputText,
    errorCode = errorCode,
    sortOrder = sortOrder
)
