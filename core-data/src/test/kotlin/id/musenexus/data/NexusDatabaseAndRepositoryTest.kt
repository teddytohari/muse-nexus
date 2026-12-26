package id.musenexus.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import id.musenexus.data.db.NexusDatabase
import id.musenexus.data.db.NexusMigrations
import id.musenexus.data.repository.RoomAgentProfileRepository
import id.musenexus.data.repository.RoomBroadcastRepository
import id.musenexus.data.repository.RoomConversationRepository
import id.musenexus.data.repository.RoomExecutionRunRepository
import id.musenexus.data.repository.RoomPromptPresetRepository
import id.musenexus.data.repository.RoomProviderConfigRepository
import id.musenexus.data.repository.RoomTaskChainRepository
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
import kotlinx.coroutines.flow.first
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NexusDatabaseAndRepositoryTest {

    private lateinit var db: NexusDatabase
    private lateinit var providerRepo: RoomProviderConfigRepository
    private lateinit var agentRepo: RoomAgentProfileRepository
    private lateinit var conversationRepo: RoomConversationRepository
    private lateinit var taskChainRepo: RoomTaskChainRepository
    private lateinit var presetRepo: RoomPromptPresetRepository
    private lateinit var executionRepo: RoomExecutionRunRepository
    private lateinit var broadcastRepo: RoomBroadcastRepository

    private val defaultCaps = ProviderCapabilities(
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
        db = Room.inMemoryDatabaseBuilder(context, NexusDatabase::class.java)
            .addMigrations(*NexusMigrations.ALL_MIGRATIONS)
            .build()
        providerRepo = RoomProviderConfigRepository(db)
        agentRepo = RoomAgentProfileRepository(db)
        conversationRepo = RoomConversationRepository(db)
        taskChainRepo = RoomTaskChainRepository(db)
        presetRepo = RoomPromptPresetRepository(db)
        executionRepo = RoomExecutionRunRepository(db)
        broadcastRepo = RoomBroadcastRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun seedProviderAndAgent(
        providerId: String = "openai_1",
        agentId: String = "agent_1"
    ): Pair<ProviderConfig, AgentProfile> {
        val provider = ProviderConfig(
            id = ProviderId(providerId),
            displayName = "OpenAI Official",
            adapterType = AdapterType.OPENAI,
            baseUrl = "https://api.openai.com/v1",
            authScheme = AuthScheme.BEARER_TOKEN,
            credentialRef = CredentialRef("openai_alias_1"),
            declaredCapabilities = defaultCaps,
            status = ProviderStatus.CUSTOM_UNVERIFIED
        )
        val models = listOf(ModelInfo(ModelId("gpt-test"), "GPT Test", 64_000))
        providerRepo.upsert(provider, cachedModels = models, updatedAtEpochMs = 1000L)

        val agent = AgentProfile(
            id = AgentId(agentId),
            name = "Arsitek",
            roleDescription = "Desain sistem",
            providerId = provider.id,
            modelId = ModelId("gpt-test"),
            systemPrompt = "Jawab ringkas dan jujur.",
            temperature = 0.4,
            maxOutputTokens = 1024,
            isArchived = false,
            updatedAtEpochMs = 1000L
        )
        agentRepo.upsert(agent)
        return provider to agent
    }

    @Test
    fun providerAgentAndConversationRepositoriesSupportFlowAndNoSecretColumn() = runTest {
        val (provider, agent) = seedProviderAndAgent()

        val observedProviders = providerRepo.observeAll().first()
        assertEquals(1, observedProviders.size)
        assertEquals(provider.credentialRef, observedProviders.first().credentialRef)
        assertEquals(1, providerRepo.getCachedModels(provider.id).size)

        // Confirm provider_configs schema has NO apiKey/secret/password column
        val cursor = db.openHelper.readableDatabase.query("PRAGMA table_info(provider_configs)")
        val columns = mutableListOf<String>()
        cursor.use {
            val nameIdx = it.getColumnIndex("name")
            while (it.moveToNext()) columns += it.getString(nameIdx).lowercase()
        }
        assertFalse(columns.any { it.contains("apikey") || it.contains("secret") || it.contains("password") })

        // Archive filters observeActive() while keeping observeAll()
        agentRepo.setArchived(agent.id, archived = true, updatedAtEpochMs = 1100L)
        assertTrue(agentRepo.observeActive().first().isEmpty())
        assertEquals(1, agentRepo.observeAll().first().size)

        val conv = Conversation(
            id = ConversationId("conv_1"),
            title = "Diskusi Batch 2",
            agentId = agent.id,
            createdAtEpochMs = 1000L,
            updatedAtEpochMs = 1000L
        )
        conversationRepo.upsertConversation(conv)
        val msg = ConversationMessage(
            id = MessageId("msg_1"),
            conversationId = conv.id,
            role = MessageRole.USER,
            content = "Halo MUSE NEXUS",
            status = MessageStatus.LOCAL_USER,
            createdAtEpochMs = 1200L
        )
        conversationRepo.appendMessage(msg, conversationUpdatedAtEpochMs = 1200L)

        assertEquals(1200L, conversationRepo.getConversation(conv.id)?.updatedAtEpochMs)
        assertEquals(listOf(msg), conversationRepo.observeMessages(conv.id).first())

        conversationRepo.deleteConversation(conv.id)
        assertNull(conversationRepo.getConversation(conv.id))
        assertTrue(conversationRepo.observeMessages(conv.id).first().isEmpty())
    }

    @Test
    fun executionRunPreservesUnavailableUsageRedactsEventsAndRecoversInFlightRuns() = runTest {
        val (provider, _) = seedProviderAndAgent()
        val runningRun = ExecutionRun(
            id = ExecutionRunId("run_running"),
            kind = ExecutionKind.CHAT,
            providerId = provider.id,
            modelId = ModelId("gpt-test"),
            idempotencyKey = IdempotencyKey("idem_running"),
            status = ExecutionRunStatus.RUNNING,
            usage = TokenUsage.unavailable(),
            startedAtEpochMs = 1000L
        )
        val failedRun = ExecutionRun(
            id = ExecutionRunId("run_failed"),
            kind = ExecutionKind.CHAT,
            providerId = provider.id,
            modelId = ModelId("gpt-test"),
            idempotencyKey = IdempotencyKey("idem_failed"),
            status = ExecutionRunStatus.FAILED,
            latencyMs = 500L,
            usage = TokenUsage.reported(inputTokens = 10, outputTokens = 20),
            error = NormalizedProviderError(
                category = ProviderErrorCategory.RATE_LIMITED,
                httpStatus = 429,
                sanitizedMessage = "Rate limited",
                retryable = true,
                retryAfterSeconds = 5L,
                recoveryHint = "Tunggu 5 detik."
            ),
            startedAtEpochMs = 2000L,
            endedAtEpochMs = 2500L
        )
        executionRepo.upsertRun(runningRun)
        executionRepo.upsertRun(failedRun)

        val fetchedRunning = executionRepo.getById(runningRun.id)!!
        assertEquals(UsageSource.UNAVAILABLE, fetchedRunning.usage.source)
        assertNull(fetchedRunning.usage.inputTokens)

        val fetchedFailed = executionRepo.getById(failedRun.id)!!
        assertEquals(30, fetchedFailed.usage.totalTokens)
        assertEquals(ProviderErrorCategory.RATE_LIMITED, fetchedFailed.error?.category)

        // Append event containing secret header -> must be redacted before persisting
        val fakeBearer = "superSecretHeaderVal999"
        executionRepo.appendEvent(
            ExecutionEventRecord(
                executionRunId = runningRun.id,
                eventType = "AUTH_ERROR",
                detailSanitized = "Authorization: Bearer $fakeBearer",
                timestampEpochMs = 1500L
            )
        )
        val events = executionRepo.observeEvents(runningRun.id).first()
        assertEquals(1, events.size)
        assertFalse(events.first().detailSanitized.contains(fakeBearer))
        assertTrue(events.first().detailSanitized.contains("[REDACTED]"))

        // Startup recovery marks RUNNING/STREAMING as INTERRUPTED without touching FAILED
        val affected = executionRepo.markInFlightRunsInterrupted(endedAtEpochMs = 3000L)
        assertEquals(1, affected)
        assertEquals(ExecutionRunStatus.INTERRUPTED, executionRepo.getById(runningRun.id)?.status)
        assertEquals(ExecutionRunStatus.FAILED, executionRepo.getById(failedRun.id)?.status)

        // Cleanup old events
        assertEquals(1, executionRepo.deleteEventsOlderThan(cutoffEpochMs = 2000L))
        assertTrue(executionRepo.observeEvents(runningRun.id).first().isEmpty())
    }

    @Test
    fun taskChainTemplateAndRunPersistAtomicallyWithSnapshotIntegrity() = runTest {
        val (provider, agent) = seedProviderAndAgent()
        val template = TaskChainTemplate(
            id = TaskChainTemplateId("tpl_1"),
            name = "Riset -> Ringkas",
            description = "Pipeline 2 langkah",
            maxHandoffChars = 4000,
            steps = listOf(
                TaskChainTemplateStep("s0", 0, agent.id, "Riset: {{initial_input}}"),
                TaskChainTemplateStep("s1", 1, agent.id, "Ringkas: {{prev_output}}")
            ),
            updatedAtEpochMs = 1000L
        )
        taskChainRepo.upsertTemplate(template)
        assertEquals(template, taskChainRepo.getTemplate(template.id))

        val runState = TaskChainRunState(
            runId = TaskChainRunId("chain_1"),
            templateNameSnapshot = "Riset -> Ringkas",
            initialInput = "Topik AI",
            maxHandoffChars = 4000,
            status = TaskChainRunStatus.RUNNING,
            currentStepIndex = 1,
            steps = listOf(
                TaskChainStepState(
                    definition = TaskChainStepDefinition(0, agent.id, "Arsitek", provider.id, ModelId("gpt-test"), "Riset"),
                    status = TaskChainStepStatus.SUCCEEDED,
                    inputPayload = "Topik AI",
                    outputText = "Hasil riset"
                ),
                TaskChainStepState(
                    definition = TaskChainStepDefinition(1, agent.id, "Arsitek", provider.id, ModelId("gpt-test"), "Ringkas"),
                    status = TaskChainStepStatus.PENDING
                )
            ),
            createdAtEpochMs = 1000L
        )
        taskChainRepo.saveRun(runState, templateId = template.id)

        // Delete template -> run snapshot MUST remain intact (ON DELETE SET NULL)
        taskChainRepo.deleteTemplate(template.id)
        assertNull(taskChainRepo.getTemplate(template.id))
        val persistedRun = taskChainRepo.getRun(runState.runId)!!
        assertEquals(runState, persistedRun)

        // PromptPreset CRUD
        val preset = PromptPreset("p1", "Ringkas Cepat", "Umum", "Ringkas:\n{{input}}", 500L)
        presetRepo.upsert(preset)
        assertEquals(listOf(preset), presetRepo.observeAll().first())
        presetRepo.delete(preset.id)
        assertTrue(presetRepo.observeAll().first().isEmpty())
    }

    @Test
    fun upsertPreservesChildMessagesAndExecutionEventsInsteadOfCascadeDeleting() = runTest {
        val (provider, agent) = seedProviderAndAgent()
        val conv = Conversation(ConversationId("conv_upsert"), "Judul Awal", agent.id, 100L, 100L)
        conversationRepo.upsertConversation(conv)
        val msg = ConversationMessage(MessageId("msg_keep"), conv.id, MessageRole.USER, "Pesan penting", MessageStatus.LOCAL_USER, null, 150L)
        conversationRepo.appendMessage(msg, 150L)

        // Update provider, agent, and conversation title -> child records MUST stay intact
        providerRepo.upsert(provider.copy(displayName = "OpenAI Updated"), updatedAtEpochMs = 200L)
        agentRepo.upsert(agent.copy(name = "Arsitek v2", updatedAtEpochMs = 200L))
        conversationRepo.upsertConversation(conv.copy(title = "Judul Baru", updatedAtEpochMs = 200L))

        assertEquals("OpenAI Updated", providerRepo.getById(provider.id)?.displayName)
        assertEquals("Judul Baru", conversationRepo.getConversation(conv.id)?.title)
        assertEquals(listOf(msg), conversationRepo.observeMessages(conv.id).first())

        val run = ExecutionRun(
            id = ExecutionRunId("run_keep"),
            kind = ExecutionKind.CHAT,
            providerId = provider.id,
            modelId = ModelId("gpt-test"),
            idempotencyKey = IdempotencyKey("idem_keep"),
            status = ExecutionRunStatus.RUNNING,
            startedAtEpochMs = 100L
        )
        executionRepo.upsertRun(run)
        executionRepo.appendEvent(ExecutionEventRecord(executionRunId = run.id, eventType = "STARTED", detailSanitized = "ok", timestampEpochMs = 110L))

        executionRepo.upsertRun(run.copy(status = ExecutionRunStatus.SUCCEEDED, endedAtEpochMs = 300L, latencyMs = 200L))
        assertEquals(ExecutionRunStatus.SUCCEEDED, executionRepo.getById(run.id)?.status)
        assertEquals(1, executionRepo.observeEvents(run.id).first().size)
    }

    @Test
    fun broadcastAndRuntimeRecoveryMethodsWorkAtomicallyAcrossRepositories() = runTest {
        val (provider, agent) = seedProviderAndAgent()
        val agent2 = agent.copy(id = AgentId("agent_2"), name = "Kritikus")
        agentRepo.upsert(agent2)

        val execRunning = ExecutionRun(
            id = ExecutionRunId("exec_bc_running"),
            kind = ExecutionKind.BROADCAST_ITEM,
            providerId = provider.id,
            modelId = ModelId("gpt-test"),
            idempotencyKey = IdempotencyKey("idem_bc_run"),
            status = ExecutionRunStatus.STREAMING,
            startedAtEpochMs = 1000L
        )
        val execQueued = ExecutionRun(
            id = ExecutionRunId("exec_chat_queued"),
            kind = ExecutionKind.CHAT,
            providerId = provider.id,
            modelId = ModelId("gpt-test"),
            idempotencyKey = IdempotencyKey("idem_chat_q"),
            status = ExecutionRunStatus.QUEUED,
            startedAtEpochMs = 1100L
        )
        executionRepo.upsertRun(execRunning)
        executionRepo.upsertRun(execQueued)

        val conv = Conversation(ConversationId("conv_rec"), "Recovery Test", agent.id, 1000L, 1000L)
        conversationRepo.upsertConversation(conv)
        conversationRepo.appendMessage(
            ConversationMessage(
                id = MessageId("msg_streaming"),
                conversationId = conv.id,
                role = MessageRole.ASSISTANT,
                content = "Sebagian...",
                status = MessageStatus.STREAMING,
                executionRunId = execRunning.id,
                createdAtEpochMs = 1050L
            ),
            1050L
        )

        val bcRun = BroadcastRun(
            id = BroadcastRunId("bc_1"),
            prompt = "Bandingkan",
            status = BroadcastRunStatus.RUNNING,
            maxConcurrency = 2,
            createdAtEpochMs = 1000L
        )
        val items = listOf(
            BroadcastItem("bi_1", bcRun.id, agent.id, execRunning.id, BroadcastItemStatus.STREAMING, "parsial", null, 0),
            BroadcastItem("bi_2", bcRun.id, agent2.id, null, BroadcastItemStatus.SUCCEEDED, "lengkap", null, 1)
        )
        broadcastRepo.saveRunWithItems(bcRun, items)
        assertEquals(bcRun, broadcastRepo.getRun(bcRun.id))
        assertEquals(items, broadcastRepo.getItems(bcRun.id))

        val chain = TaskChainRunState(
            runId = TaskChainRunId("chain_rec"),
            templateNameSnapshot = "Chain Recovery",
            initialInput = "Input",
            maxHandoffChars = 4000,
            status = TaskChainRunStatus.RUNNING,
            currentStepIndex = 1,
            steps = listOf(
                TaskChainStepState(
                    definition = TaskChainStepDefinition(0, agent.id, "A1", provider.id, ModelId("gpt-test"), "S0"),
                    status = TaskChainStepStatus.SUCCEEDED,
                    inputPayload = "Input",
                    outputText = "S0 done"
                ),
                TaskChainStepState(
                    definition = TaskChainStepDefinition(1, agent2.id, "A2", provider.id, ModelId("gpt-test"), "S1"),
                    status = TaskChainStepStatus.RUNNING,
                    inputPayload = "S0 done",
                    executionRunId = execRunning.id
                )
            ),
            createdAtEpochMs = 1000L
        )
        taskChainRepo.saveRun(chain, templateId = null)

        // Execute recovery primitives
        assertEquals(1, executionRepo.markInFlightRunsInterrupted(2000L))
        assertEquals(1, executionRepo.markQueuedRunsCanceled(2000L))
        assertEquals(1, conversationRepo.markInFlightMessagesInterrupted())
        assertEquals(1, broadcastRepo.markInFlightBroadcastsInterrupted(2000L))
        assertEquals(1, taskChainRepo.markRunningChainsInterrupted(2000L))

        assertEquals(ExecutionRunStatus.INTERRUPTED, executionRepo.getById(execRunning.id)?.status)
        assertEquals(ExecutionRunStatus.CANCELED, executionRepo.getById(execQueued.id)?.status)
        assertEquals(MessageStatus.PARTIAL_INTERRUPTED, conversationRepo.observeMessages(conv.id).first().single().status)

        val recoveredBc = broadcastRepo.getRun(bcRun.id)!!
        assertEquals(BroadcastRunStatus.INTERRUPTED, recoveredBc.status)
        val recoveredItems = broadcastRepo.getItems(bcRun.id)
        assertEquals(BroadcastItemStatus.INTERRUPTED, recoveredItems[0].status)
        assertEquals(BroadcastItemStatus.SUCCEEDED, recoveredItems[1].status)

        val recoveredChain = taskChainRepo.getRun(chain.runId)!!
        assertEquals(TaskChainRunStatus.INTERRUPTED, recoveredChain.status)
        assertEquals(TaskChainStepStatus.SUCCEEDED, recoveredChain.steps[0].status)
        assertEquals(TaskChainStepStatus.INTERRUPTED, recoveredChain.steps[1].status)
    }

    @Test
    fun recoveryClampsBackwardsClockSkewWithoutViolatingDomainInvariants() = runTest {
        val (provider, agent) = seedProviderAndAgent(providerId = "skew_p", agentId = "skew_a")
        val skewExecRunning = ExecutionRun(
            id = ExecutionRunId("exec_skew_r"),
            kind = ExecutionKind.CHAT,
            providerId = provider.id,
            modelId = ModelId("gpt-test"),
            idempotencyKey = IdempotencyKey("idem_skew_r"),
            status = ExecutionRunStatus.STREAMING,
            startedAtEpochMs = 5_000L
        )
        val skewExecQueued = ExecutionRun(
            id = ExecutionRunId("exec_skew_q"),
            kind = ExecutionKind.CHAT,
            providerId = provider.id,
            modelId = ModelId("gpt-test"),
            idempotencyKey = IdempotencyKey("idem_skew_q"),
            status = ExecutionRunStatus.QUEUED,
            startedAtEpochMs = 5_200L
        )
        executionRepo.upsertRun(skewExecRunning)
        executionRepo.upsertRun(skewExecQueued)

        val skewBc = BroadcastRun(
            id = BroadcastRunId("bc_skew"),
            prompt = "Clock skew",
            status = BroadcastRunStatus.RUNNING,
            maxConcurrency = 2,
            createdAtEpochMs = 6_000L
        )
        broadcastRepo.saveRunWithItems(
            skewBc,
            listOf(BroadcastItem("bi_skew", skewBc.id, agent.id, skewExecRunning.id, BroadcastItemStatus.STREAMING, "", null, 0))
        )

        // Simulate backwards reboot clock earlier than createdAt/startedAt
        assertEquals(1, executionRepo.markInFlightRunsInterrupted(1_000L))
        assertEquals(1, executionRepo.markQueuedRunsCanceled(1_000L))
        assertEquals(1, broadcastRepo.markInFlightBroadcastsInterrupted(1_000L))

        val readExecRunning = executionRepo.getById(skewExecRunning.id)!!
        val readExecQueued = executionRepo.getById(skewExecQueued.id)!!
        val readBc = broadcastRepo.getRun(skewBc.id)!!
        assertEquals(5_000L, readExecRunning.endedAtEpochMs)
        assertEquals(5_200L, readExecQueued.endedAtEpochMs)
        assertEquals(6_000L, readBc.completedAtEpochMs)
    }

    @Test
    fun queuedBroadcastItemsAreMarkedInterruptedDuringRecovery() = runTest {
        val (_, agent) = seedProviderAndAgent()
        val bc = BroadcastRun(
            id = BroadcastRunId("bc_queued_recovery"),
            prompt = "Multi target",
            status = BroadcastRunStatus.RUNNING,
            maxConcurrency = 1,
            createdAtEpochMs = 7_000L
        )
        broadcastRepo.saveRunWithItems(
            bc,
            listOf(
                BroadcastItem("bi_done", bc.id, agent.id, null, BroadcastItemStatus.SUCCEEDED, "ok", null, 0),
                BroadcastItem("bi_queued", bc.id, agent.id, null, BroadcastItemStatus.QUEUED, "", null, 1)
            )
        )

        assertEquals(1, broadcastRepo.markInFlightBroadcastsInterrupted(8_000L))
        val items = broadcastRepo.getItems(bc.id)
        assertEquals(BroadcastItemStatus.SUCCEEDED, items.first { it.id == "bi_done" }.status)
        assertEquals(BroadcastItemStatus.INTERRUPTED, items.first { it.id == "bi_queued" }.status)
    }

    @Test
    fun databaseVersionIsExplicitAndHasNoDestructiveFallbackMigrationRegistry() {
        assertEquals(1, NexusDatabase.SCHEMA_VERSION)
        assertEquals(0, NexusMigrations.ALL_MIGRATIONS.size)
    }
}
