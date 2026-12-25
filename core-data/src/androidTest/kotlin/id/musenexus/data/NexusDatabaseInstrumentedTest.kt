package id.musenexus.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import id.musenexus.data.db.NexusDatabase
import id.musenexus.data.db.NexusMigrations
import id.musenexus.data.repository.RoomProviderConfigRepository
import id.musenexus.domain.model.ProviderId
import id.musenexus.domain.provider.AdapterType
import id.musenexus.domain.provider.AuthScheme
import id.musenexus.domain.provider.ProviderCapabilities
import id.musenexus.domain.provider.ProviderConfig
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented test exercising Room on actual Android SQLite runtime.
 * Must be executed on an Android emulator or physical device.
 */
@RunWith(AndroidJUnit4::class)
class NexusDatabaseInstrumentedTest {

    @Test
    fun roomPersistsNonSecretProviderOnAndroidSqlite() = runTest {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, NexusDatabase::class.java)
            .addMigrations(*NexusMigrations.ALL_MIGRATIONS)
            .build()
        try {
            val repo = RoomProviderConfigRepository(db)
            val config = ProviderConfig(
                id = ProviderId("inst_provider"),
                displayName = "OpenAI",
                adapterType = AdapterType.OPENAI,
                baseUrl = "https://api.openai.com/v1",
                authScheme = AuthScheme.BEARER_TOKEN,
                declaredCapabilities = ProviderCapabilities.CONSERVATIVE_DEFAULT
            )
            repo.upsert(config, updatedAtEpochMs = 1L)
            assertEquals("OpenAI", repo.getById(config.id)?.displayName)
        } finally {
            db.close()
        }
    }
}
