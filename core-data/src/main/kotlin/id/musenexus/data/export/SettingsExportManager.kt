package id.musenexus.data.export

import androidx.room.withTransaction
import id.musenexus.data.db.NexusDatabase
import id.musenexus.data.mapper.CapabilitiesDto
import id.musenexus.data.mapper.mapTaskChainTemplate
import id.musenexus.data.mapper.nexusJson
import id.musenexus.data.mapper.toDomain
import id.musenexus.data.mapper.toEntities
import id.musenexus.data.mapper.toEntity
import id.musenexus.domain.model.AgentId
import id.musenexus.domain.model.AgentProfile
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.PromptPreset
import id.musenexus.domain.model.ProviderId
import id.musenexus.domain.model.ProviderStatus
import id.musenexus.domain.model.TaskChainTemplateId
import id.musenexus.domain.provider.AdapterType
import id.musenexus.domain.provider.AuthScheme
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.taskchain.TaskChainTemplate
import id.musenexus.domain.taskchain.TaskChainTemplateStep
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class SettingsExportEnvelope(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAt: String,
    val app: String = EXPECTED_APP_ID,
    val excluded: List<String> = DEFAULT_EXCLUDED_CATEGORIES,
    val providers: List<ExportedProviderDto> = emptyList(),
    val agents: List<ExportedAgentDto> = emptyList(),
    val presets: List<ExportedPresetDto> = emptyList(),
    val taskChainTemplates: List<ExportedTaskChainTemplateDto> = emptyList()
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        const val EXPECTED_APP_ID = "muse-nexus"
        val DEFAULT_EXCLUDED_CATEGORIES = listOf(
            "apiKeys",
            "credentials",
            "tokens",
            "sessions",
            "conversations"
        )
    }
}

@Serializable
data class ExportedProviderDto(
    val id: String,
    val displayName: String,
    val adapterType: String,
    val baseUrl: String,
    val authScheme: String,
    val customAuthHeaderName: String? = null,
    val allowCleartextLocal: Boolean = false,
    val connectTimeoutMs: Long = ProviderConfig.DEFAULT_CONNECT_TIMEOUT_MS,
    val readTimeoutMs: Long = ProviderConfig.DEFAULT_READ_TIMEOUT_MS,
    val declaredCapabilities: CapabilitiesDto
)

@Serializable
data class ExportedAgentDto(
    val id: String,
    val name: String,
    val roleDescription: String,
    val providerId: String,
    val modelId: String,
    val systemPrompt: String,
    val temperature: Double? = null,
    val maxOutputTokens: Int? = null,
    val isArchived: Boolean = false
)

@Serializable
data class ExportedPresetDto(
    val id: String,
    val title: String,
    val category: String,
    val bodyTemplate: String
)

@Serializable
data class ExportedTaskChainStepDto(
    val id: String,
    val stepOrder: Int,
    val agentId: String,
    val instructionTemplate: String
)

@Serializable
data class ExportedTaskChainTemplateDto(
    val id: String,
    val name: String,
    val description: String,
    val maxHandoffChars: Int,
    val steps: List<ExportedTaskChainStepDto>
)

enum class ImportConflictStrategy {
    /** Safe default: keeps existing user records untouched and imports only new IDs. */
    SKIP_EXISTING,

    /** Replaces existing records only when caller passes explicit user confirmation. */
    REPLACE_EXISTING
}

data class ImportSummary(
    val providersImported: Int,
    val providersSkipped: Int,
    val agentsImported: Int,
    val agentsSkipped: Int,
    val presetsImported: Int,
    val presetsSkipped: Int,
    val templatesImported: Int,
    val templatesSkipped: Int
)

sealed interface ImportResult {
    data class Success(val summary: ImportSummary) : ImportResult
    data class Invalid(val reason: String) : ImportResult
}

/**
 * Safe versioned non-secret settings exporter/importer.
 * - Export strips all API keys AND vault credentialRef aliases.
 * - Import rejects malformed JSON, unsupported schema versions, and forbidden secret fields.
 * - Import runs inside a single atomic Room transaction with safe [ImportConflictStrategy.SKIP_EXISTING] default.
 */
class SettingsExportManager(
    private val database: NexusDatabase
) {
    suspend fun exportJson(exportedAtIso: String): String {
        val providers = database.providerConfigDao().observeAll().first().map { entity ->
            val domain = entity.toDomain()
            ExportedProviderDto(
                id = domain.id.value,
                displayName = domain.displayName,
                adapterType = domain.adapterType.name,
                baseUrl = domain.baseUrl,
                authScheme = domain.authScheme.name,
                customAuthHeaderName = domain.customAuthHeaderName,
                allowCleartextLocal = domain.allowCleartextLocal,
                connectTimeoutMs = domain.connectTimeoutMs,
                readTimeoutMs = domain.readTimeoutMs,
                declaredCapabilities = CapabilitiesDto.fromDomain(domain.declaredCapabilities)
            )
        }
        val agents = database.agentProfileDao().observeAll().first().map { entity ->
            val domain = entity.toDomain()
            ExportedAgentDto(
                id = domain.id.value,
                name = domain.name,
                roleDescription = domain.roleDescription,
                providerId = domain.providerId.value,
                modelId = domain.modelId.value,
                systemPrompt = domain.systemPrompt,
                temperature = domain.temperature,
                maxOutputTokens = domain.maxOutputTokens,
                isArchived = domain.isArchived
            )
        }
        val presets = database.promptPresetDao().observeAll().first().map { entity ->
            val domain = entity.toDomain()
            ExportedPresetDto(
                id = domain.id,
                title = domain.title,
                category = domain.category,
                bodyTemplate = domain.bodyTemplate
            )
        }
        val templates = database.taskChainDao().observeTemplates().first().map { entity ->
            val steps = database.taskChainDao().getTemplateSteps(entity.id)
            val domain = mapTaskChainTemplate(entity, steps)
            ExportedTaskChainTemplateDto(
                id = domain.id.value,
                name = domain.name,
                description = domain.description,
                maxHandoffChars = domain.maxHandoffChars,
                steps = domain.steps.map { step ->
                    ExportedTaskChainStepDto(
                        id = step.id,
                        stepOrder = step.stepOrder,
                        agentId = step.agentId.value,
                        instructionTemplate = step.instructionTemplate
                    )
                }
            )
        }

        val envelope = SettingsExportEnvelope(
            exportedAt = exportedAtIso,
            providers = providers,
            agents = agents,
            presets = presets,
            taskChainTemplates = templates
        )
        return nexusJson.encodeToString(envelope)
    }

    suspend fun importJson(
        rawJson: String,
        importedAtEpochMs: Long,
        conflictStrategy: ImportConflictStrategy = ImportConflictStrategy.SKIP_EXISTING
    ): ImportResult {
        val rootElement = try {
            nexusJson.parseToJsonElement(rawJson)
        } catch (_: Exception) {
            return ImportResult.Invalid("Invalid JSON syntax")
        }
        val rootObject = rootElement as? JsonObject
            ?: return ImportResult.Invalid("Export payload must be a JSON object")

        val secretKey = findForbiddenSecretKey(rootObject)
        if (secretKey != null) {
            return ImportResult.Invalid("Import rejected: forbidden secret field '$secretKey' found")
        }

        val appId = runCatching { rootObject["app"]?.jsonPrimitive?.content }.getOrNull()
        if (appId != SettingsExportEnvelope.EXPECTED_APP_ID) {
            return ImportResult.Invalid("Import rejected: unrecognized app identifier")
        }

        val schemaVersion = runCatching { rootObject["schemaVersion"]?.jsonPrimitive?.intOrNull }.getOrNull()
            ?: return ImportResult.Invalid("Import rejected: missing or invalid schemaVersion")
        if (schemaVersion != SettingsExportEnvelope.CURRENT_SCHEMA_VERSION) {
            return ImportResult.Invalid("Import rejected: unsupported schemaVersion $schemaVersion")
        }

        val envelope = try {
            nexusJson.decodeFromString<SettingsExportEnvelope>(rawJson)
        } catch (ex: Exception) {
            return ImportResult.Invalid("Import rejected: schema mismatch (${ex.message ?: "invalid fields"})")
        }

        val domainProviders: List<ProviderConfig>
        val domainAgents: List<AgentProfile>
        val domainPresets: List<PromptPreset>
        val domainTemplates: List<TaskChainTemplate>
        try {
            domainProviders = envelope.providers.map { dto ->
                ProviderConfig(
                    id = ProviderId(dto.id),
                    displayName = dto.displayName,
                    adapterType = AdapterType.valueOf(dto.adapterType),
                    baseUrl = dto.baseUrl,
                    authScheme = AuthScheme.valueOf(dto.authScheme),
                    customAuthHeaderName = dto.customAuthHeaderName,
                    credentialRef = null, // Never import credentials; user re-adds API key in SecretVault.
                    allowCleartextLocal = dto.allowCleartextLocal,
                    connectTimeoutMs = dto.connectTimeoutMs,
                    readTimeoutMs = dto.readTimeoutMs,
                    declaredCapabilities = dto.declaredCapabilities.toDomain(),
                    status = ProviderStatus.CUSTOM_UNVERIFIED
                )
            }
            domainAgents = envelope.agents.map { dto ->
                AgentProfile(
                    id = AgentId(dto.id),
                    name = dto.name,
                    roleDescription = dto.roleDescription,
                    providerId = ProviderId(dto.providerId),
                    modelId = ModelId(dto.modelId),
                    systemPrompt = dto.systemPrompt,
                    temperature = dto.temperature,
                    maxOutputTokens = dto.maxOutputTokens,
                    isArchived = dto.isArchived,
                    updatedAtEpochMs = importedAtEpochMs
                )
            }
            domainPresets = envelope.presets.map { dto ->
                PromptPreset(
                    id = dto.id,
                    title = dto.title,
                    category = dto.category,
                    bodyTemplate = dto.bodyTemplate,
                    updatedAtEpochMs = importedAtEpochMs
                )
            }
            domainTemplates = envelope.taskChainTemplates.map { dto ->
                TaskChainTemplate(
                    id = TaskChainTemplateId(dto.id),
                    name = dto.name,
                    description = dto.description,
                    maxHandoffChars = dto.maxHandoffChars,
                    steps = dto.steps.sortedBy { it.stepOrder }.map { step ->
                        TaskChainTemplateStep(
                            id = step.id,
                            stepOrder = step.stepOrder,
                            agentId = AgentId(step.agentId),
                            instructionTemplate = step.instructionTemplate
                        )
                    },
                    updatedAtEpochMs = importedAtEpochMs
                )
            }
        } catch (ex: Exception) {
            return ImportResult.Invalid("Import rejected: invalid domain data (${ex.message ?: "validation failed"})")
        }

        val duplicateIssue = checkInternalDuplicates(domainProviders, domainAgents, domainPresets, domainTemplates)
        if (duplicateIssue != null) {
            return ImportResult.Invalid(duplicateIssue)
        }

        val summary = try {
            database.withTransaction {
                var pImported = 0
                var pSkipped = 0
                for (provider in domainProviders) {
                    val exists = database.providerConfigDao().getById(provider.id.value) != null
                    if (exists && conflictStrategy == ImportConflictStrategy.SKIP_EXISTING) {
                        pSkipped++
                    } else {
                        database.providerConfigDao().upsert(provider.toEntity(emptyList(), importedAtEpochMs))
                        pImported++
                    }
                }

                var aImported = 0
                var aSkipped = 0
                for (agent in domainAgents) {
                    val exists = database.agentProfileDao().getById(agent.id.value) != null
                    if (exists && conflictStrategy == ImportConflictStrategy.SKIP_EXISTING) {
                        aSkipped++
                    } else {
                        database.agentProfileDao().upsert(agent.toEntity())
                        aImported++
                    }
                }

                var prImported = 0
                var prSkipped = 0
                for (preset in domainPresets) {
                    val exists = database.promptPresetDao().getById(preset.id) != null
                    if (exists && conflictStrategy == ImportConflictStrategy.SKIP_EXISTING) {
                        prSkipped++
                    } else {
                        database.promptPresetDao().upsert(preset.toEntity())
                        prImported++
                    }
                }

                var tImported = 0
                var tSkipped = 0
                for (template in domainTemplates) {
                    val exists = database.taskChainDao().getTemplate(template.id.value) != null
                    if (exists && conflictStrategy == ImportConflictStrategy.SKIP_EXISTING) {
                        tSkipped++
                    } else {
                        val (parent, children) = template.toEntities()
                        database.taskChainDao().replaceTemplate(parent, children)
                        tImported++
                    }
                }

                ImportSummary(
                    providersImported = pImported,
                    providersSkipped = pSkipped,
                    agentsImported = aImported,
                    agentsSkipped = aSkipped,
                    presetsImported = prImported,
                    presetsSkipped = prSkipped,
                    templatesImported = tImported,
                    templatesSkipped = tSkipped
                )
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (ex: Exception) {
            return ImportResult.Invalid("Import failed transactionally (${ex.message ?: "database constraint error"})")
        }

        return ImportResult.Success(summary)
    }

    private fun checkInternalDuplicates(
        providers: List<ProviderConfig>,
        agents: List<AgentProfile>,
        presets: List<PromptPreset>,
        templates: List<TaskChainTemplate>
    ): String? {
        if (providers.map { it.id.value }.distinct().size != providers.size) {
            return "Import rejected: duplicate provider IDs inside export file"
        }
        if (agents.map { it.id.value }.distinct().size != agents.size) {
            return "Import rejected: duplicate agent IDs inside export file"
        }
        if (presets.map { it.id }.distinct().size != presets.size) {
            return "Import rejected: duplicate preset IDs inside export file"
        }
        if (templates.map { it.id.value }.distinct().size != templates.size) {
            return "Import rejected: duplicate task chain template IDs inside export file"
        }
        return null
    }

    private fun findForbiddenSecretKey(element: JsonElement): String? {
        when (element) {
            is JsonObject -> {
                for ((key, value) in element) {
                    val normalized = key.lowercase().replace("-", "").replace("_", "")
                    if (normalized in FORBIDDEN_SECRET_KEYS) {
                        return key
                    }
                    val nested = findForbiddenSecretKey(value)
                    if (nested != null) return nested
                }
            }
            is JsonArray -> {
                for (item in element) {
                    val nested = findForbiddenSecretKey(item)
                    if (nested != null) return nested
                }
            }
            else -> Unit
        }
        return null
    }

    companion object {
        private val FORBIDDEN_SECRET_KEYS = setOf(
            "apikey",
            "apisecret",
            "secret",
            "token",
            "accesstoken",
            "cookie",
            "password",
            "authorization",
            "credentialref"
        )
    }
}
