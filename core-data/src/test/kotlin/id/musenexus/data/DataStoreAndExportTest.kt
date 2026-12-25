package id.musenexus.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import id.musenexus.data.db.NexusDatabase
import id.musenexus.data.export.ImportConflictStrategy
import id.musenexus.data.export.ImportResult
import id.musenexus.data.export.SettingsExportManager
import id.musenexus.data.preferences.DataStoreAppPreferencesRepository
import id.musenexus.data.repository.RoomAgentProfileRepository
import id.musenexus.data.repository.RoomPromptPresetRepository
import id.musenexus.data.repository.RoomProviderConfigRepository
import id.musenexus.data.repository.RoomTaskChainRepository
import id.musenexus.domain.model.AgentId
import id.musenexus.domain.model.AgentProfile
import id.musenexus.domain.model.CredentialRef
import id.musenexus.domain.model.LocalePreference
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.PromptPreset
import id.musenexus.domain.model.ProviderId
import id.musenexus.domain.model.TaskChainTemplateId
import id.musenexus.domain.model.ThemePreference
import id.musenexus.domain.provider.AdapterType
import id.musenexus.domain.provider.AuthScheme
import id.musenexus.domain.provider.ProviderCapabilities
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.taskchain.TaskChainTemplate
import id.musenexus.domain.taskchain.TaskChainTemplateStep
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DataStoreAndExportTest {

    private lateinit var db: NexusDatabase
    private lateinit var exportManager: SettingsExportManager
    private lateinit var providerRepo: RoomProviderConfigRepository
    private lateinit var agentRepo: RoomAgentProfileRepository
    private lateinit var presetRepo: RoomPromptPresetRepository
    private lateinit var chainRepo: RoomTaskChainRepository
    private lateinit var tempDir: File

    private val caps = ProviderCapabilities(
        supportsStreaming = true,
        supportsSystemPrompt = true,
        supportsModelListing = true,
        supportsToolCalling = false,
        supportsVisionInput = false,
        reportsUsageMetadata = true,
        supportsReasoningTokens = false,
        supportsTemperature = true,
        maxContextTokensKnown = 128_000
    )

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, NexusDatabase::class.java).build()
        exportManager = SettingsExportManager(db)
        providerRepo = RoomProviderConfigRepository(db)
        agentRepo = RoomAgentProfileRepository(db)
        presetRepo = RoomPromptPresetRepository(db)
        chainRepo = RoomTaskChainRepository(db)
        tempDir = Files.createTempDirectory("muse-nexus-ds-test").toFile()
    }

    @After
    fun tearDown() {
        db.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun dataStorePersistsPreferencesAndClampsCorruptedBounds() = runTest {
        val dsScope = TestScope(UnconfinedTestDispatcher(testScheduler) + Job())
        try {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = dsScope,
                produceFile = { File(tempDir, "prefs.preferences_pb") }
            )
            val repo = DataStoreAppPreferencesRepository(dataStore)

            val defaults = repo.preferences.first()
            assertEquals(2, defaults.defaultMaxConcurrency)
            assertEquals(LocalePreference.INDONESIAN, defaults.preferredLocale)
            assertTrue(defaults.redactDebugLogs)

            repo.update {
                it.copy(
                    defaultMaxConcurrency = 3,
                    preferredTheme = ThemePreference.DARK,
                    preferredLocale = LocalePreference.ENGLISH,
                    defaultMaxHandoffChars = 8000,
                    hasCompletedOnboarding = true
                )
            }
            val updated = repo.preferences.first()
            assertEquals(3, updated.defaultMaxConcurrency)
            assertEquals(ThemePreference.DARK, updated.preferredTheme)
            assertEquals(LocalePreference.ENGLISH, updated.preferredLocale)
            assertEquals(8000, updated.defaultMaxHandoffChars)
            assertTrue(updated.hasCompletedOnboarding)

            // Simulate corrupted out-of-range values on disk -> must clamp safely
            dataStore.edit {
                it[DataStoreAppPreferencesRepository.KEY_DEFAULT_MAX_CONCURRENCY] = 99
                it[DataStoreAppPreferencesRepository.KEY_DEFAULT_MAX_HANDOFF_CHARS] = -10
            }
            val clamped = repo.preferences.first()
            assertEquals(3, clamped.defaultMaxConcurrency)
            assertEquals(1, clamped.defaultMaxHandoffChars)
        } finally {
            dsScope.cancel()
        }
    }

    @Test
    fun exportExcludesSecretsAndCredentialRefsAndImportsSafelyWithSkipExistingDefault() = runTest {
        val provider = ProviderConfig(
            id = ProviderId("gemini_main"),
            displayName = "Google Gemini",
            adapterType = AdapterType.GEMINI,
            baseUrl = "https://generativelanguage.googleapis.com",
            authScheme = AuthScheme.GEMINI_API_KEY_HEADER,
            credentialRef = CredentialRef("gemini_secret_alias"),
            declaredCapabilities = caps
        )
        val agent = AgentProfile(
            id = AgentId("ag_1"),
            name = "Analis",
            roleDescription = "Analisa dokumen",
            providerId = provider.id,
            modelId = ModelId("gemini-test"),
            systemPrompt = "Analisis tajam.",
            temperature = 0.5,
            maxOutputTokens = 2048,
            updatedAtEpochMs = 1000L
        )
        val preset = PromptPreset("pr_1", "Review", "Kode", "Review: {{input}}", 1000L)
        val template = TaskChainTemplate(
            id = TaskChainTemplateId("tpl_1"),
            name = "Audit",
            description = "Audit 1 langkah",
            maxHandoffChars = 12_000,
            steps = listOf(TaskChainTemplateStep("st_0", 0, agent.id, "Audit: {{initial_input}}")),
            updatedAtEpochMs = 1000L
        )
        providerRepo.upsert(provider, updatedAtEpochMs = 1000L)
        agentRepo.upsert(agent)
        presetRepo.upsert(preset)
        chainRepo.upsertTemplate(template)

        val exported = exportManager.exportJson("2026-12-25T12:00:00Z")
        assertFalse(exported.contains("gemini_secret_alias"))
        assertFalse(exported.contains("credentialRef"))
        assertTrue(exported.contains("\"apiKeys\""))

        // Import into fresh DB
        val targetContext = ApplicationProvider.getApplicationContext<Context>()
        val targetDb = Room.inMemoryDatabaseBuilder(targetContext, NexusDatabase::class.java).build()
        try {
            val targetExporter = SettingsExportManager(targetDb)
            val result = targetExporter.importJson(exported, importedAtEpochMs = 2000L)
            assertTrue("Expected Success, got $result", result is ImportResult.Success)
            val summary = (result as ImportResult.Success).summary
            assertEquals(1, summary.providersImported)
            assertEquals(1, summary.agentsImported)
            assertEquals(1, summary.presetsImported)
            assertEquals(1, summary.templatesImported)

            val importedProvider = RoomProviderConfigRepository(targetDb).getById(provider.id)!!
            assertNull(importedProvider.credentialRef)
            assertTrue(importedProvider.needsApiKey)

            // Re-import with SKIP_EXISTING default must NOT overwrite existing records
            val modifiedName = exported.replace("Google Gemini", "Tampered Display Name")
            val skipResult = targetExporter.importJson(
                modifiedName,
                importedAtEpochMs = 3000L,
                conflictStrategy = ImportConflictStrategy.SKIP_EXISTING
            )
            assertTrue("Expected Success on skip, got $skipResult", skipResult is ImportResult.Success)
            assertEquals(1, (skipResult as ImportResult.Success).summary.providersSkipped)
            assertEquals("Google Gemini", RoomProviderConfigRepository(targetDb).getById(provider.id)?.displayName)

            // Explicit REPLACE_EXISTING updates record without violating foreign keys
            val replaceResult = targetExporter.importJson(
                modifiedName,
                importedAtEpochMs = 4000L,
                conflictStrategy = ImportConflictStrategy.REPLACE_EXISTING
            )
            assertTrue("Expected Success on replace, got $replaceResult", replaceResult is ImportResult.Success)
            assertEquals("Tampered Display Name", RoomProviderConfigRepository(targetDb).getById(provider.id)?.displayName)
            assertEquals(1, RoomAgentProfileRepository(targetDb).observeAll().first().size)
        } finally {
            targetDb.close()
        }
    }

    @Test
    fun importRejectsMalformedJsonWrongVersionSecretFieldsAndDuplicates() = runTest {
        // Malformed JSON
        assertTrue(exportManager.importJson("{not json", 1000L) is ImportResult.Invalid)

        // Wrong app ID
        assertTrue(
            exportManager.importJson("""{"app":"other-app","schemaVersion":1,"exportedAt":"t"}""", 1000L)
                is ImportResult.Invalid
        )

        // Unsupported schema version
        assertTrue(
            exportManager.importJson("""{"app":"muse-nexus","schemaVersion":99,"exportedAt":"t"}""", 1000L)
                is ImportResult.Invalid
        )

        // Secret field smuggling rejected
        val withApiKey = """{"app":"muse-nexus","schemaVersion":1,"exportedAt":"t","providers":[{"id":"p1","apiKey":"bad"}]}"""
        val secretReject = exportManager.importJson(withApiKey, 1000L)
        assertTrue(secretReject is ImportResult.Invalid)
        assertTrue((secretReject as ImportResult.Invalid).reason.contains("apiKey"))

        val withCredentialRef = """{"app":"muse-nexus","schemaVersion":1,"exportedAt":"t","providers":[{"id":"p1","credentialRef":"alias"}]}"""
        assertTrue(exportManager.importJson(withCredentialRef, 1000L) is ImportResult.Invalid)

        // Duplicate internal preset IDs rejected
        val withDupPresets = """
            {
              "app": "muse-nexus",
              "schemaVersion": 1,
              "exportedAt": "t",
              "presets": [
                {"id":"dup","title":"A","category":"C","bodyTemplate":"X"},
                {"id":"dup","title":"B","category":"C","bodyTemplate":"Y"}
              ]
            }
        """.trimIndent()
        assertTrue(exportManager.importJson(withDupPresets, 1000L) is ImportResult.Invalid)
    }

    @Test
    fun importRollsBackAtomicallyOnForeignKeyConstraintFailure() = runTest {
        val orphanAgentExport = """
            {
              "app": "muse-nexus",
              "schemaVersion": 1,
              "exportedAt": "2026-12-25T12:00:00Z",
              "providers": [
                {
                  "id": "p_valid",
                  "displayName": "Valid Provider",
                  "adapterType": "OPENAI",
                  "baseUrl": "https://api.openai.com/v1",
                  "authScheme": "BEARER_TOKEN",
                  "allowCleartextLocal": false,
                  "declaredCapabilities": {
                    "supportsStreaming": true,
                    "supportsSystemPrompt": true,
                    "supportsModelListing": true,
                    "supportsToolCalling": false,
                    "supportsVisionInput": false,
                    "reportsUsageMetadata": true,
                    "supportsReasoningTokens": false,
                    "supportsTemperature": true
                  }
                }
              ],
              "agents": [
                {
                  "id": "a_orphan",
                  "name": "Orphan",
                  "roleDescription": "Bad FK",
                  "providerId": "missing_provider",
                  "modelId": "m1",
                  "systemPrompt": "Hi"
                }
              ]
            }
        """.trimIndent()

        val result = exportManager.importJson(orphanAgentExport, 1000L)
        assertTrue(result is ImportResult.Invalid)
        // Atomic rollback: p_valid must NOT have been committed!
        assertTrue(providerRepo.observeAll().first().isEmpty())
    }
}
