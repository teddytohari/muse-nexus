package id.musenexus.data

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import id.musenexus.data.db.NexusDatabase
import id.musenexus.data.db.NexusMigrations
import id.musenexus.data.export.SettingsExportManager
import id.musenexus.data.repository.RoomAgentProfileRepository
import id.musenexus.data.repository.RoomProviderConfigRepository
import id.musenexus.domain.model.AgentId
import id.musenexus.domain.model.AgentProfile
import id.musenexus.domain.model.CredentialRef
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.ProviderId
import id.musenexus.domain.provider.AdapterType
import id.musenexus.domain.provider.AuthScheme
import id.musenexus.domain.provider.ProviderCapabilities
import id.musenexus.domain.provider.ProviderConfig
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented test exercising Room on actual Android SQLite runtime.
 * Must be executed on an Android emulator or physical device.
 * NOTE: CI only compiles this test (:core-data:compileDebugAndroidTestKotlin);
 * runtime execution requires a physical device or emulator.
 */
@RunWith(AndroidJUnit4::class)
class NexusDatabaseInstrumentedTest {

    @Test
    fun roomPersistsEnforcesForeignKeysAndExcludesCredentialRefFromExport() = runTest {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, NexusDatabase::class.java)
            .addMigrations(*NexusMigrations.ALL_MIGRATIONS)
            .build()
        try {
            val providerRepo = RoomProviderConfigRepository(db)
            val agentRepo = RoomAgentProfileRepository(db)
            val exportManager = SettingsExportManager(db)

            val config = ProviderConfig(
                id = ProviderId("inst_provider"),
                displayName = "OpenAI",
                adapterType = AdapterType.OPENAI,
                baseUrl = "https://api.openai.com/v1",
                authScheme = AuthScheme.BEARER_TOKEN,
                credentialRef = CredentialRef("inst_secret_alias"),
                declaredCapabilities = ProviderCapabilities.CONSERVATIVE_DEFAULT
            )
            providerRepo.upsert(config, updatedAtEpochMs = 1L)
            assertEquals("OpenAI", providerRepo.getById(config.id)?.displayName)

            val agent = AgentProfile(
                id = AgentId("inst_agent"),
                name = "Agent Uji",
                roleDescription = "Tester",
                providerId = config.id,
                modelId = ModelId("gpt-test"),
                systemPrompt = "Halo",
                updatedAtEpochMs = 2L
            )
            agentRepo.upsert(agent)

            // Deleting referenced provider must fail with FK RESTRICT
            val fkBlocked = try {
                providerRepo.delete(config.id)
                false
            } catch (_: SQLiteConstraintException) {
                true
            }
            assertTrue(fkBlocked)

            // Export must exclude credentialRef alias
            val exported = exportManager.exportJson("2026-12-26T00:00:00Z")
            assertFalse(exported.contains("inst_secret_alias"))
            assertFalse(exported.contains("credentialRef"))
        } finally {
            db.close()
        }
    }
}
