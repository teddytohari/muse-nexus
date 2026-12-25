package id.musenexus.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ProviderConfigDao {
    @Query("SELECT * FROM provider_configs ORDER BY displayName ASC")
    fun observeAll(): Flow<List<ProviderConfigEntity>>

    @Query("SELECT * FROM provider_configs WHERE id = :id")
    suspend fun getById(id: String): ProviderConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ProviderConfigEntity)

    @Query("DELETE FROM provider_configs WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface AgentProfileDao {
    @Query("SELECT * FROM agent_profiles WHERE isArchived = 0 ORDER BY name ASC")
    fun observeActive(): Flow<List<AgentProfileEntity>>

    @Query("SELECT * FROM agent_profiles ORDER BY name ASC")
    fun observeAll(): Flow<List<AgentProfileEntity>>

    @Query("SELECT * FROM agent_profiles WHERE id = :id")
    suspend fun getById(id: String): AgentProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AgentProfileEntity)

    @Query("UPDATE agent_profiles SET isArchived = :archived, updatedAtEpochMs = :updatedAtEpochMs WHERE id = :id")
    suspend fun setArchived(id: String, archived: Boolean, updatedAtEpochMs: Long)

    @Query("DELETE FROM agent_profiles WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations ORDER BY updatedAtEpochMs DESC")
    fun observeConversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE id = :id")
    suspend fun getConversation(id: String): ConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversation(entity: ConversationEntity)

    @Query("UPDATE conversations SET updatedAtEpochMs = :updatedAtEpochMs WHERE id = :id")
    suspend fun updateTimestamp(id: String, updatedAtEpochMs: Long)

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAtEpochMs ASC")
    fun observeMessages(conversationId: String): Flow<List<MessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: MessageEntity)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversationById(id: String)
}

@Dao
interface BroadcastDao {
    @Query("SELECT * FROM broadcast_runs ORDER BY createdAtEpochMs DESC")
    fun observeRuns(): Flow<List<BroadcastRunEntity>>

    @Query("SELECT * FROM broadcast_items WHERE broadcastRunId = :runId ORDER BY sortOrder ASC")
    fun observeItems(runId: String): Flow<List<BroadcastItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRun(run: BroadcastRunEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItems(items: List<BroadcastItemEntity>)

    @Query("DELETE FROM broadcast_runs WHERE id = :id")
    suspend fun deleteRunById(id: String)
}

@Dao
interface TaskChainDao {
    @Query("SELECT * FROM task_chain_templates ORDER BY updatedAtEpochMs DESC")
    fun observeTemplates(): Flow<List<TaskChainTemplateEntity>>

    @Query("SELECT * FROM task_chain_templates WHERE id = :id")
    suspend fun getTemplate(id: String): TaskChainTemplateEntity?

    @Query("SELECT * FROM task_chain_step_defs WHERE templateId = :templateId ORDER BY stepOrder ASC")
    suspend fun getTemplateSteps(templateId: String): List<TaskChainStepDefEntity>

    @Query("SELECT * FROM task_chain_step_defs WHERE templateId IN (:templateIds) ORDER BY stepOrder ASC")
    fun observeStepsForTemplates(templateIds: List<String>): Flow<List<TaskChainStepDefEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTemplate(template: TaskChainTemplateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTemplateSteps(steps: List<TaskChainStepDefEntity>)

    @Query("DELETE FROM task_chain_step_defs WHERE templateId = :templateId")
    suspend fun deleteTemplateSteps(templateId: String)

    @Query("DELETE FROM task_chain_templates WHERE id = :id")
    suspend fun deleteTemplateById(id: String)

    @Transaction
    suspend fun replaceTemplate(template: TaskChainTemplateEntity, steps: List<TaskChainStepDefEntity>) {
        upsertTemplate(template)
        deleteTemplateSteps(template.id)
        insertTemplateSteps(steps)
    }

    @Query("SELECT * FROM task_chain_runs ORDER BY createdAtEpochMs DESC")
    fun observeRuns(): Flow<List<TaskChainRunEntity>>

    @Query("SELECT * FROM task_chain_runs WHERE id = :id")
    suspend fun getRun(id: String): TaskChainRunEntity?

    @Query("SELECT * FROM task_chain_step_runs WHERE chainRunId = :chainRunId ORDER BY stepOrder ASC")
    suspend fun getRunSteps(chainRunId: String): List<TaskChainStepRunEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRun(run: TaskChainRunEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRunSteps(steps: List<TaskChainStepRunEntity>)

    @Query("DELETE FROM task_chain_step_runs WHERE chainRunId = :chainRunId")
    suspend fun deleteRunSteps(chainRunId: String)

    @Query("DELETE FROM task_chain_runs WHERE id = :id")
    suspend fun deleteRunById(id: String)

    @Transaction
    suspend fun replaceRun(run: TaskChainRunEntity, steps: List<TaskChainStepRunEntity>) {
        upsertRun(run)
        deleteRunSteps(run.id)
        insertRunSteps(steps)
    }
}

@Dao
interface PromptPresetDao {
    @Query("SELECT * FROM prompt_presets ORDER BY category ASC, title ASC")
    fun observeAll(): Flow<List<PromptPresetEntity>>

    @Query("SELECT * FROM prompt_presets WHERE id = :id")
    suspend fun getById(id: String): PromptPresetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PromptPresetEntity)

    @Query("DELETE FROM prompt_presets WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ExecutionRunDao {
    @Query("SELECT * FROM execution_runs ORDER BY startedAtEpochMs DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<ExecutionRunEntity>>

    @Query("SELECT * FROM execution_runs WHERE id = :id")
    suspend fun getById(id: String): ExecutionRunEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ExecutionRunEntity)

    @Query("SELECT * FROM execution_events WHERE executionRunId = :runId ORDER BY timestampEpochMs ASC, id ASC")
    fun observeEvents(runId: String): Flow<List<ExecutionEventEntity>>

    @Insert
    suspend fun insertEvent(event: ExecutionEventEntity)

    @Query(
        "UPDATE execution_runs SET status = 'INTERRUPTED', endedAtEpochMs = :endedAtEpochMs " +
            "WHERE status IN ('RUNNING', 'STREAMING')"
    )
    suspend fun markInFlightRunsInterrupted(endedAtEpochMs: Long): Int

    @Query("DELETE FROM execution_events WHERE timestampEpochMs < :cutoffEpochMs")
    suspend fun deleteEventsOlderThan(cutoffEpochMs: Long): Int
}
