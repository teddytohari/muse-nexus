package id.musenexus.app

import id.musenexus.app.ui.agents.AgentEditorViewModel
import id.musenexus.app.ui.agents.AgentsPresetsViewModel
import id.musenexus.app.ui.chat.ChatDetailViewModel
import id.musenexus.app.ui.chat.ChatListViewModel
import id.musenexus.app.ui.multirun.BroadcastViewModel
import id.musenexus.app.ui.multirun.TaskChainViewModel
import id.musenexus.domain.model.AgentId
import id.musenexus.domain.model.AgentProfile
import id.musenexus.domain.model.BroadcastItemStatus
import id.musenexus.domain.model.CredentialRef
import id.musenexus.domain.model.FinishReason
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.ProviderId
import id.musenexus.domain.model.ProviderStatus
import id.musenexus.domain.model.TokenUsage
import id.musenexus.domain.provider.AdapterType
import id.musenexus.domain.provider.AuthScheme
import id.musenexus.domain.provider.ModelInfo
import id.musenexus.domain.provider.NormalizedProviderError
import id.musenexus.domain.provider.ProviderCapabilities
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.provider.ProviderErrorCategory
import id.musenexus.domain.provider.StreamEvent
import id.musenexus.domain.taskchain.TaskChainConstants
import id.musenexus.domain.taskchain.TaskChainRunStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatAndMultiRunViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private suspend fun seedProviderAndAgents(
        container: FakeAppContainer,
        supportsTemp: Boolean = true
    ): Pair<AgentProfile, AgentProfile> {
        val openaiRef = CredentialRef("cred_openai")
        val geminiRef = CredentialRef("cred_gemini")
        container.secretVault.put(openaiRef, ("sk-" + "fake" + "1234567890" + "123456").toCharArray())
        container.secretVault.put(geminiRef, ("AI" + "za" + "Fake" + "1234567890" + "123456").toCharArray())

        val caps = ProviderCapabilities(
            supportsStreaming = true,
            supportsSystemPrompt = true,
            supportsModelListing = true,
            supportsToolCalling = false,
            supportsVisionInput = false,
            reportsUsageMetadata = true,
            supportsReasoningTokens = false,
            supportsTemperature = supportsTemp
        )
        container.providerConfigRepository.upsert(
            ProviderConfig(
                id = ProviderId("openai"),
                displayName = "OpenAI GPT",
                adapterType = AdapterType.OPENAI,
                baseUrl = "https://api.openai.com/v1",
                authScheme = AuthScheme.BEARER_TOKEN,
                credentialRef = openaiRef,
                declaredCapabilities = caps,
                status = ProviderStatus.VERIFIED
            ),
            cachedModels = listOf(ModelInfo(ModelId("gpt-4o-mini"), "GPT-4o mini")),
            updatedAtEpochMs = 100L
        )
        container.providerConfigRepository.upsert(
            ProviderConfig(
                id = ProviderId("gemini"),
                displayName = "Google Gemini",
                adapterType = AdapterType.GEMINI,
                baseUrl = "https://generativelanguage.googleapis.com",
                authScheme = AuthScheme.GEMINI_API_KEY_HEADER,
                credentialRef = geminiRef,
                declaredCapabilities = caps,
                status = ProviderStatus.VERIFIED
            ),
            cachedModels = listOf(ModelInfo(ModelId("gemini-2.5-flash"), "Gemini 2.5 Flash")),
            updatedAtEpochMs = 100L
        )

        val agent1 = AgentProfile(
            id = AgentId("agent_openai"),
            name = "Analis OpenAI",
            roleDescription = "Analis teks",
            providerId = ProviderId("openai"),
            modelId = ModelId("gpt-4o-mini"),
            systemPrompt = "Jawab singkat.",
            updatedAtEpochMs = 100L
        )
        val agent2 = AgentProfile(
            id = AgentId("agent_gemini"),
            name = "Analis Gemini",
            roleDescription = "Peringkas",
            providerId = ProviderId("gemini"),
            modelId = ModelId("gemini-2.5-flash"),
            systemPrompt = "Ringkas jelas.",
            updatedAtEpochMs = 100L
        )
        container.agentProfileRepository.upsert(agent1)
        container.agentProfileRepository.upsert(agent2)
        return agent1 to agent2
    }

    @Test
    fun chatListAndDetailStreamResponseAndExportMarkdown() = runTest(testDispatcher) {
        val container = FakeAppContainer()
        val (agent, _) = seedProviderAndAgents(container)

        val listVm = ChatListViewModel(container)
        advanceUntilIdle()

        var createdConvId = ""
        listVm.createConversation(agent) { createdConvId = it }
        advanceUntilIdle()
        assertTrue(createdConvId.isNotBlank())

        val detailVm = ChatDetailViewModel(container, createdConvId)
        advanceUntilIdle()

        detailVm.sendMessage("Halo AI")
        advanceUntilIdle()

        val msgs = detailVm.uiState.value.messages
        assertEquals(2, msgs.size)
        assertTrue(msgs[1].content.contains("gpt-4o-mini"))
        val md = detailVm.buildMarkdownExport()
        assertTrue(md.contains("Halo AI"))
        assertTrue(md.contains("gpt-4o-mini"))
    }

    @Test
    fun agentEditorRespectsTemperatureCapabilityAndPresetsCrudWorks() = runTest(testDispatcher) {
        val container = FakeAppContainer()
        seedProviderAndAgents(container, supportsTemp = false)

        val editorVm = AgentEditorViewModel(container, editingAgentId = null)
        advanceUntilIdle()
        assertFalse(editorVm.uiState.value.supportsTemperature)

        editorVm.onNameChange("Agen Ringkas")
        editorVm.onTemperatureChange("0.9") // ignored/cleared because unsupported
        editorVm.save()
        advanceUntilIdle()
        assertTrue(editorVm.uiState.value.savedSuccessfully)

        val agentsVm = AgentsPresetsViewModel(container)
        advanceUntilIdle()
        agentsVm.savePreset(null, "Ringkas Cepat", "Produktivitas", "Ringkas teks: {{input}}")
        advanceUntilIdle()
        assertEquals(1, container.promptPresetRepository.observeAll().first().size)
    }

    @Test
    fun broadcastIsolatesFailureBetweenTargets() = runTest(testDispatcher) {
        val container = FakeAppContainer()
        val (agent1, agent2) = seedProviderAndAgents(container)

        container.geminiAdapter.streamHandler = { _, _ ->
            flow {
                emit(
                    StreamEvent.Failed(
                        NormalizedProviderError(
                            category = ProviderErrorCategory.SERVER_ERROR,
                            httpStatus = 500,
                            sanitizedMessage = "Server error",
                            retryable = true,
                            recoveryHint = "Coba lagi"
                        )
                    )
                )
            }
        }

        val vm = BroadcastViewModel(container, initialRunId = null)
        advanceUntilIdle()
        vm.onPromptChange("Bandingkan opsi arsitektur")
        vm.toggleAgentSelection(agent1.id)
        vm.toggleAgentSelection(agent2.id)
        vm.startBroadcast()
        advanceUntilIdle()

        val snapshot = vm.uiState.value.activeSnapshot
        assertNotNull(snapshot)
        assertEquals(2, snapshot!!.targets.size)
        val openaiTarget = snapshot.targets.first { it.agentId == agent1.id }
        val geminiTarget = snapshot.targets.first { it.agentId == agent2.id }
        assertEquals(BroadcastItemStatus.SUCCEEDED, openaiTarget.status)
        assertEquals(BroadcastItemStatus.FAILED, geminiTarget.status)
        assertTrue(vm.uiState.value.canRetryPersisted)

        // Regression test: reloading persisted run must strip "${runId}_" prefix so retryPersistedFailed matches targets
        var openAiCalls = 0
        container.openAiAdapter.streamHandler = { _, _ ->
            openAiCalls++
            flow {
                emit(StreamEvent.TextDelta("unexpected-rerun"))
                emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
            }
        }
        container.geminiAdapter.streamHandler = { _, _ ->
            flow {
                emit(StreamEvent.TextDelta("gemini-retry-ok"))
                emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
            }
        }

        val reloadedVm = BroadcastViewModel(container, initialRunId = snapshot.broadcastRunId.value)
        advanceUntilIdle()
        reloadedVm.retryPersistedFailed()
        advanceUntilIdle()

        val retriedSnapshot = reloadedVm.uiState.value.activeSnapshot
        assertNotNull(retriedSnapshot)
        assertEquals(0, openAiCalls)
        assertEquals(BroadcastItemStatus.SUCCEEDED, retriedSnapshot!!.targets.first { it.agentId == agent1.id }.status)
        assertEquals(BroadcastItemStatus.SUCCEEDED, retriedSnapshot.targets.first { it.agentId == agent2.id }.status)
    }

    @Test
    fun taskChainEnforcesMaxFiveStepsAndRunsSequentially() = runTest(testDispatcher) {
        val container = FakeAppContainer()
        val (agent1, agent2) = seedProviderAndAgents(container)

        val vm = TaskChainViewModel(container, initialRunId = null)
        advanceUntilIdle()

        repeat(TaskChainConstants.MAX_MVP_CHAIN_STEPS) { vm.addDraftStep() }
        assertEquals(TaskChainConstants.MAX_MVP_CHAIN_STEPS, vm.uiState.value.draftSteps.size)
        assertNotNull(vm.uiState.value.errorMessage)

        val freshVm = TaskChainViewModel(container, initialRunId = null)
        advanceUntilIdle()
        freshVm.onChainNameChange("Chain Uji")
        freshVm.onInitialInputChange("Data awal")
        freshVm.updateStepAgent(0, agent1.id)
        freshVm.addDraftStep()
        freshVm.updateStepAgent(1, agent2.id)

        container.openAiAdapter.streamHandler = { _, _ ->
            flow {
                emit(StreamEvent.TextDelta("output-step-1"))
                emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
            }
        }
        container.geminiAdapter.streamHandler = { _, req ->
            val sawPrev = req.messages.any { it.content.contains("output-step-1") }
            flow {
                emit(StreamEvent.TextDelta(if (sawPrev) "output-step-2-ok" else "missing-prev"))
                emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
            }
        }

        freshVm.startNewChain()
        advanceUntilIdle()

        val run = freshVm.uiState.value.activeRunState
        assertNotNull(run)
        assertEquals(TaskChainRunStatus.COMPLETED, run!!.status)
        assertEquals("output-step-2-ok", run.steps[1].outputText)
    }

    @Test
    fun blankConversationIdShowsSafeErrorWithoutCrashing() = runTest(testDispatcher) {
        val container = FakeAppContainer()
        val vm = ChatDetailViewModel(container, "   ")
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isLoading)
        assertNotNull(vm.uiState.value.generalError)
    }
}
