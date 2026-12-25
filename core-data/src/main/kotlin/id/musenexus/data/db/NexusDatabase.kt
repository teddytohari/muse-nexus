package id.musenexus.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

/**
 * Primary local-first SQLite database for MUSE NEXUS.
 *
 * Security & Migration Rules:
 * - Zero API keys or plaintext secrets are stored in any table.
 * - `fallbackToDestructiveMigration()` is intentionally NOT enabled so user data is never wiped
 *   silently if a migration fails or is missing.
 */
@Database(
    entities = [
        ProviderConfigEntity::class,
        AgentProfileEntity::class,
        ConversationEntity::class,
        ExecutionRunEntity::class,
        ExecutionEventEntity::class,
        MessageEntity::class,
        BroadcastRunEntity::class,
        BroadcastItemEntity::class,
        TaskChainTemplateEntity::class,
        TaskChainStepDefEntity::class,
        TaskChainRunEntity::class,
        TaskChainStepRunEntity::class,
        PromptPresetEntity::class
    ],
    version = NexusDatabase.SCHEMA_VERSION,
    exportSchema = true
)
abstract class NexusDatabase : RoomDatabase() {
    abstract fun providerConfigDao(): ProviderConfigDao
    abstract fun agentProfileDao(): AgentProfileDao
    abstract fun conversationDao(): ConversationDao
    abstract fun broadcastDao(): BroadcastDao
    abstract fun taskChainDao(): TaskChainDao
    abstract fun promptPresetDao(): PromptPresetDao
    abstract fun executionRunDao(): ExecutionRunDao

    companion object {
        const val DATABASE_NAME = "muse_nexus.db"
        const val SCHEMA_VERSION = 1

        fun build(context: Context): NexusDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                NexusDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(*NexusMigrations.ALL_MIGRATIONS)
                .build()
    }
}

/**
 * Registry of explicit, tested Room migrations.
 * Never add destructive fallbacks; every schema bump MUST append a tested Migration here.
 */
object NexusMigrations {
    val ALL_MIGRATIONS: Array<Migration> = emptyArray()
}
