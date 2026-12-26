package id.musenexus.app

import id.musenexus.app.ui.providers.ProviderEditorViewModel
import id.musenexus.app.ui.settings.AnalyticsViewModel
import id.musenexus.app.ui.settings.SettingsViewModel
import id.musenexus.data.export.ImportConflictStrategy
import id.musenexus.domain.model.ExecutionKind
import id.musenexus.domain.model.ExecutionRun
import id.musenexus.domain.model.ExecutionRunId
import id.musenexus.domain.model.ExecutionRunStatus
import id.musenexus.domain.model.IdempotencyKey
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.ProviderId
import id.musenexus.domain.model.TokenUsage
import id.musenexus.domain.provider.AdapterType
import id.musenexus.domain.provider.CapabilityQualificationStatus
import id.musenexus.domain.provider.ModelInfo
import id.musenexus.domain.provider.NormalizedProviderError
import id.musenexus.domain.provider.ProviderErrorCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProviderAndSettingsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun providerEditorSavesKeyToVaultZeroesCallerBufferAndTracksHonestQualification() = runTest(testDispatcher) {
        val container = FakeAppContainer()
        val vm = ProviderEditorViewModel(container, existingProviderId = null)
        advanceUntilIdle()

        vm.onAdapterTypeSelected(AdapterType.OPENAI)
        vm.onProviderIdChange("openai")
        vm.onDisplayNameChange("OpenAI Test")
        vm.onBaseUrlChange("https://api.openai.com/v1")

        val fakeKey = ("sk-" + "TestKey" + "1234567890" + "AbCdEf").toCharArray()
        vm.save(fakeKey, navigateBackOnSuccess = false)
        advanceUntilIdle()

        // Caller buffer zeroed
        assertTrue(fakeKey.all { it == '\u0000' })

        // Never leaked into UI state
        val stateAfterSave = vm.uiState.value
        assertNotNull(stateAfterSave.maskedFingerprint)
        assertTrue(stateAfterSave.maskedFingerprint!!.startsWith("••••"))
        assertFalse(stateAfterSave.toString().contains("TestKey1234567890"))

        // Before fetchModels, testConnection must NOT mark VERIFIED_LIVE if no cached model exists
        container.openAiAdapter.models = listOf(ModelInfo(ModelId("gpt-4o-mini"), "GPT-4o mini"))
        vm.testConnection()
        advanceUntilIdle()
        assertEquals(CapabilityQualificationStatus.UNQUALIFIED, container.qualificationStatusOf(ProviderId("openai")))

        // Fetch models then test connection -> connectivity VERIFIED, model generation still honestly UNQUALIFIED
        vm.fetchModels()
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.cachedModels.size)

        vm.testConnection()
        advanceUntilIdle()
        assertEquals(CapabilityQualificationStatus.UNQUALIFIED, container.qualificationStatusOf(ProviderId("openai")))

        // Delete key clears vault fingerprint and keeps qualification UNQUALIFIED
        vm.deleteKey()
        advanceUntilIdle()
        assertNull(vm.uiState.value.maskedFingerprint)
        assertEquals(CapabilityQualificationStatus.UNQUALIFIED, container.qualificationStatusOf(ProviderId("openai")))
    }

    @Test
    fun analyticsCountsUnavailableTokensHonestlyWithoutFabrication() = runTest(testDispatcher) {
        val now = 1_766_700_000_000L
        val container = FakeAppContainer()
        container.executionRunRepository.upsertRun(
            ExecutionRun(
                id = ExecutionRunId("run_1"),
                kind = ExecutionKind.CHAT,
                providerId = ProviderId("openai"),
                modelId = ModelId("gpt-4o-mini"),
                idempotencyKey = IdempotencyKey("k1"),
                status = ExecutionRunStatus.SUCCEEDED,
                latencyMs = 100L,
                usage = TokenUsage.reported(inputTokens = 10, outputTokens = 20, totalTokens = 30),
                startedAtEpochMs = now - 1000L,
                endedAtEpochMs = now - 900L
            )
        )
        container.executionRunRepository.upsertRun(
            ExecutionRun(
                id = ExecutionRunId("run_2"),
                kind = ExecutionKind.CHAT,
                providerId = ProviderId("gemini"),
                modelId = ModelId("gemini-2.5-flash"),
                idempotencyKey = IdempotencyKey("k2"),
                status = ExecutionRunStatus.FAILED,
                latencyMs = 300L,
                usage = TokenUsage.unavailable(),
                error = NormalizedProviderError(
                    category = ProviderErrorCategory.TIMEOUT,
                    sanitizedMessage = "Timeout",
                    retryable = true,
                    recoveryHint = "Coba lagi"
                ),
                startedAtEpochMs = now - 500L,
                endedAtEpochMs = now - 200L
            )
        )

        val vm = AnalyticsViewModel(container, clockNowMs = { now })
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(2, state.totalRuns)
        assertEquals(1, state.succeededRuns)
        assertEquals(1, state.failedRuns)
        assertEquals(200L, state.avgLatencyMs)
        assertEquals(30L, state.reportedTotalTokens)
        assertEquals(1, state.unavailableTokensCount)

        vm.onErrorsOnlyToggle(true)
        assertEquals(1, vm.uiState.value.filteredRuns.size)
        assertEquals("run_2", vm.uiState.value.filteredRuns.first().id.value)
    }

    @Test
    fun settingsRejectsSecretFieldsInImportAndSyncsConcurrency() = runTest(testDispatcher) {
        val container = FakeAppContainer()
        val vm = SettingsViewModel(container, clockNowMs = { 1_766_700_000_000L }, parseDispatcher = testDispatcher)
        advanceUntilIdle()

        // Secret rejection (async on Dispatchers.Default)
        vm.onImportInputChange("""{"schemaVersion":1,"app":"muse-nexus","providers":[{"id":"x","apiKey":"forbidden"}]}""")
        vm.previewImport()
        advanceUntilIdle()
        assertNull(vm.uiState.value.pendingImportPreview)
        assertTrue(vm.uiState.value.errorMessage?.contains("apiKey", ignoreCase = true) == true)

        // Valid preview + safe default SKIP_EXISTING import
        val validJson = """{"schemaVersion":1,"app":"muse-nexus","providers":[],"agents":[],"presets":[],"taskChainTemplates":[]}"""
        vm.onImportInputChange(validJson)
        vm.previewImport()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.pendingImportPreview)

        vm.confirmImport(ImportConflictStrategy.SKIP_EXISTING)
        advanceUntilIdle()
        assertEquals(ImportConflictStrategy.SKIP_EXISTING, container.backupGateway.lastConflictStrategy)
        assertNotNull(vm.uiState.value.lastImportSummary)

        // Concurrency synced to ResourceBudgetManager
        vm.updateDefaultConcurrency(3)
        advanceUntilIdle()
        assertEquals(3, container.appPreferencesRepository.preferences.first().defaultMaxConcurrency)
        assertEquals(3, container.resourceBudgetManager.state.value.config.userMaxConcurrency)
    }

    @Test
    fun duplicateProviderIdRejectedWithoutOverwritingVaultRefAndDistinctIdsHashSeparately() = runTest(testDispatcher) {
        val container = FakeAppContainer()

        // Create first provider with key
        val firstVm = ProviderEditorViewModel(container, existingProviderId = null)
        advanceUntilIdle()
        firstVm.onProviderIdChange("my.openai")
        firstVm.onDisplayNameChange("First OpenAI")
        firstVm.onBaseUrlChange("https://api.openai.com/v1")
        firstVm.save(("sk-" + "FirstKey" + "1234567890" + "AAAA").toCharArray(), navigateBackOnSuccess = false)
        advanceUntilIdle()
        val firstRef = container.providerConfigRepository.getById(ProviderId("my.openai"))!!.credentialRef!!
        assertTrue(container.secretVault.exists(firstRef))

        // Attempt creating a "new" provider with same ID and no key -> MUST be rejected cleanly
        val dupVm = ProviderEditorViewModel(container, existingProviderId = null)
        advanceUntilIdle()
        dupVm.onProviderIdChange("my.openai")
        dupVm.onDisplayNameChange("Should Fail")
        dupVm.onBaseUrlChange("https://api.openai.com/v1")
        dupVm.save(null, navigateBackOnSuccess = false)
        advanceUntilIdle()
        assertTrue(dupVm.uiState.value.feedbackIsError)
        assertEquals(firstRef, container.providerConfigRepository.getById(ProviderId("my.openai"))!!.credentialRef)

        // Create second provider differing only in punctuation -> distinct SHA-256 Vault alias!
        val secondVm = ProviderEditorViewModel(container, existingProviderId = null)
        advanceUntilIdle()
        secondVm.onProviderIdChange("my_openai")
        secondVm.onDisplayNameChange("Second OpenAI")
        secondVm.onBaseUrlChange("https://api.openai.com/v1")
        secondVm.save(("sk-" + "SecondKey" + "1234567890" + "BBBB").toCharArray(), navigateBackOnSuccess = false)
        advanceUntilIdle()
        val secondRef = container.providerConfigRepository.getById(ProviderId("my_openai"))!!.credentialRef!!

        assertTrue(firstRef != secondRef)
        assertEquals("••••AAAA", container.secretVault.getFingerprint(firstRef))
        assertEquals("••••BBBB", container.secretVault.getFingerprint(secondRef))
    }
}
