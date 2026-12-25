package id.musenexus.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "provider_configs")
data class ProviderConfigEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val adapterType: String,
    val baseUrl: String,
    val authScheme: String,
    val customAuthHeaderName: String?,
    val credentialRef: String?,
    val allowCleartextLocal: Boolean,
    val connectTimeoutMs: Long,
    val readTimeoutMs: Long,
    val status: String,
    val capabilitiesJson: String,
    val cachedModelsJson: String,
    val updatedAtEpochMs: Long
)

@Entity(
    tableName = "agent_profiles",
    foreignKeys = [
        ForeignKey(
            entity = ProviderConfigEntity::class,
            parentColumns = ["id"],
            childColumns = ["providerId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [Index("providerId")]
)
data class AgentProfileEntity(
    @PrimaryKey val id: String,
    val name: String,
    val roleDescription: String,
    val providerId: String,
    val modelId: String,
    val systemPrompt: String,
    val temperature: Double?,
    val maxOutputTokens: Int?,
    val isArchived: Boolean,
    val updatedAtEpochMs: Long
)

@Entity(
    tableName = "conversations",
    foreignKeys = [
        ForeignKey(
            entity = AgentProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["agentId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [Index("agentId"), Index("updatedAtEpochMs")]
)
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val agentId: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

@Entity(
    tableName = "execution_runs",
    foreignKeys = [
        ForeignKey(
            entity = ProviderConfigEntity::class,
            parentColumns = ["id"],
            childColumns = ["providerId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["idempotencyKey"], unique = true),
        Index("providerId"),
        Index("status"),
        Index("startedAtEpochMs")
    ]
)
data class ExecutionRunEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val providerId: String,
    val modelId: String,
    val idempotencyKey: String,
    val status: String,
    val latencyMs: Long?,
    val inputTokens: Int?,
    val outputTokens: Int?,
    val totalTokens: Int?,
    val usageSource: String,
    val errorCategory: String?,
    val errorHttpStatus: Int?,
    val errorCode: String?,
    val errorRetryable: Boolean?,
    val errorRetryAfterSeconds: Long?,
    val sanitizedErrorMessage: String?,
    val errorRecoveryHint: String?,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long?
)

@Entity(
    tableName = "execution_events",
    foreignKeys = [
        ForeignKey(
            entity = ExecutionRunEntity::class,
            parentColumns = ["id"],
            childColumns = ["executionRunId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["executionRunId", "timestampEpochMs"])]
)
data class ExecutionEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val executionRunId: String,
    val eventType: String,
    val detailSanitized: String,
    val timestampEpochMs: Long
)

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ExecutionRunEntity::class,
            parentColumns = ["id"],
            childColumns = ["executionRunId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["conversationId", "createdAtEpochMs"]),
        Index("executionRunId")
    ]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val role: String,
    val content: String,
    val status: String,
    val executionRunId: String?,
    val createdAtEpochMs: Long
)

@Entity(tableName = "broadcast_runs")
data class BroadcastRunEntity(
    @PrimaryKey val id: String,
    val prompt: String,
    val status: String,
    val maxConcurrency: Int,
    val createdAtEpochMs: Long,
    val completedAtEpochMs: Long?
)

@Entity(
    tableName = "broadcast_items",
    foreignKeys = [
        ForeignKey(
            entity = BroadcastRunEntity::class,
            parentColumns = ["id"],
            childColumns = ["broadcastRunId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = AgentProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["agentId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = ExecutionRunEntity::class,
            parentColumns = ["id"],
            childColumns = ["executionRunId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["broadcastRunId", "sortOrder"]),
        Index("agentId"),
        Index("executionRunId")
    ]
)
data class BroadcastItemEntity(
    @PrimaryKey val id: String,
    val broadcastRunId: String,
    val agentId: String,
    val executionRunId: String?,
    val status: String,
    val outputText: String,
    val errorCode: String?,
    val sortOrder: Int
)

@Entity(tableName = "task_chain_templates")
data class TaskChainTemplateEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val maxHandoffChars: Int,
    val updatedAtEpochMs: Long
)

@Entity(
    tableName = "task_chain_step_defs",
    foreignKeys = [
        ForeignKey(
            entity = TaskChainTemplateEntity::class,
            parentColumns = ["id"],
            childColumns = ["templateId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = AgentProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["agentId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["templateId", "stepOrder"], unique = true),
        Index("agentId")
    ]
)
data class TaskChainStepDefEntity(
    @PrimaryKey val id: String,
    val templateId: String,
    val stepOrder: Int,
    val agentId: String,
    val instructionTemplate: String
)

@Entity(
    tableName = "task_chain_runs",
    foreignKeys = [
        ForeignKey(
            entity = TaskChainTemplateEntity::class,
            parentColumns = ["id"],
            childColumns = ["templateId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("templateId"), Index("createdAtEpochMs")]
)
data class TaskChainRunEntity(
    @PrimaryKey val id: String,
    val templateId: String?,
    val templateNameSnapshot: String,
    val initialInput: String,
    val status: String,
    val currentStepIndex: Int,
    val maxHandoffCharsSnapshot: Int,
    val createdAtEpochMs: Long,
    val completedAtEpochMs: Long?
)

@Entity(
    tableName = "task_chain_step_runs",
    foreignKeys = [
        ForeignKey(
            entity = TaskChainRunEntity::class,
            parentColumns = ["id"],
            childColumns = ["chainRunId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ExecutionRunEntity::class,
            parentColumns = ["id"],
            childColumns = ["executionRunId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["chainRunId", "stepOrder"], unique = true),
        Index("executionRunId")
    ]
)
data class TaskChainStepRunEntity(
    @PrimaryKey val id: String,
    val chainRunId: String,
    val stepOrder: Int,
    val agentIdSnapshot: String,
    val agentNameSnapshot: String,
    val providerIdSnapshot: String,
    val modelIdSnapshot: String,
    val instructionSnapshot: String,
    val inputPayload: String?,
    val outputText: String?,
    val wasTruncated: Boolean,
    val truncationAckByUser: String?,
    val status: String,
    val executionRunId: String?,
    val errorJson: String?
)

@Entity(
    tableName = "prompt_presets",
    indices = [Index("category")]
)
data class PromptPresetEntity(
    @PrimaryKey val id: String,
    val title: String,
    val category: String,
    val bodyTemplate: String,
    val updatedAtEpochMs: Long
)
