package id.musenexus.runtime.recovery

import id.musenexus.domain.model.AgentId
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
import id.musenexus.domain.model.FinishReason
import id.musenexus.domain.model.IdempotencyKey
import id.musenexus.domain.model.MessageId
import id.musenexus.domain.model.MessageRole
import id.musenexus.domain.model.MessageStatus
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.TaskChainRunId
import id.musenexus.domain.model.TokenUsage
import id.musenexus.domain.provider.StreamEvent
import id.musenexus.domain.taskchain.TaskChainEvent
import id.musenexus.domain.taskchain.TaskChainRunState
import id.musenexus.domain.taskchain.TaskChainRunStatus
import id.musenexus.domain.taskchain.TaskChainStateMachine
import id.musenexus.domain.taskchain.TaskChainStepDefinition
import id.musenexus.domain.taskchain.TaskChainStepState
import id.musenexus.domain.taskchain.TaskChainStepStatus
import id.musenexus.domain.taskchain.TaskChainTransitionResult
import id.musenexus.runtime.FakeRuntimeClock
import id.musenexus.runtime.FakeSecretVault
import id.musenexus.runtime.InMemoryBroadcastRepository
import id.musenexus.runtime.InMemoryConversationRepository
import id.musenexus.runtime.InMemoryExecutionRunRepository
import id.musenexus.runtime.InMemoryProviderConfigRepository
import id.musenexus.runtime.InMemoryTaskChainRepository
import id.musenexus.runtime.ScriptedProviderAdapter
import id.musenexus.runtime.SequentialIdGenerator
import id.musenexus.runtime.broadcast.BroadcastExecutor
import id.musenexus.runtime.broadcast.BroadcastTarget
import id.musenexus.runtime.buildVaultClient
import id.musenexus.runtime.resource.ResourceBudgetManager
import id.musenexus.runtime.taskchain.TaskChainExecutor
import id.musenexus.runtime.taskchain.TaskChainTransitionRejectedException
import id.musenexus.runtime.testProviderConfig
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupRecoveryCoordinatorTest {

    private val dummyKey = "sk-" + "recovery-" + "secret999"

    @Test
    fun emptyDatabaseRecoveryReturnsZerosCleanly() = runBlocking {
        val execRepo = InMemoryExecutionRunRepository()
        val convRepo = InMemoryConversationRepository()
        val broadcastRepo = InMemoryBroadcastRepository(execRepo)
        val chainRepo = InMemoryTaskChainRepository(execRepo)
        val coordinator = StartupRecoveryCoordinator(
            executionRunRepository = execRepo,
            conversationRepository = convRepo,
            taskChainRepository = chainRepo,
            broadcastRepository = broadcastRepo,
            clock = FakeRuntimeClock(5_000L)
        )

        val report = coordinator.recoverOnStartup()
        assertFalse(report.hadIncompleteWork)
        assertEquals(0, report.totalRecoveredArtifacts)
    }

    @Test
    fun recoverOnStartupReconcilesAllRuntimeArtifactsIdempotentlyWithoutAutoRetry() = runBlocking {
        val vault = FakeSecretVault()
        val cfg = testProviderConfig("prov-1")
        vault.put(CredentialRef("alias_prov-1"), dummyKey.toCharArray())

        val provRepo = InMemoryProviderConfigRepository().apply { upsert(cfg, emptyList(), 1_000L) }
        val execRepo = InMemoryExecutionRunRepository()
        val convRepo = InMemoryConversationRepository()
        val broadcastRepo = InMemoryBroadcastRepository(execRepo)
        val chainRepo = InMemoryTaskChainRepository(execRepo)
        val budget = ResourceBudgetManager()

        val modelCalls = ConcurrentHashMap<String, AtomicInteger>()
        val adapter = ScriptedProviderAdapter { _, _, req ->
            modelCalls.computeIfAbsent(req.modelId.value) { AtomicInteger(0) }.incrementAndGet()
            flow {
                emit(StreamEvent.TextDelta("recovered-${req.modelId.value}:${req.messages.single().content}"))
                emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
            }
        }
        val client = buildVaultClient(vault, cfg to adapter)

        // 1. Chat ExecutionRuns + ConversationMessages
        val execChatQueued = ExecutionRunId("exec_chat_queued")
        val execChatStream = ExecutionRunId("exec_chat_stream")
        val execChatDone = ExecutionRunId("exec_chat_done")
        execRepo.upsertRun(
            ExecutionRun(execChatQueued, ExecutionKind.CHAT, cfg.id, ModelId("m-chat"), IdempotencyKey("ic1"), ExecutionRunStatus.QUEUED, startedAtEpochMs = 1_000L)
        )
        execRepo.upsertRun(
            ExecutionRun(execChatStream, ExecutionKind.CHAT, cfg.id, ModelId("m-chat"), IdempotencyKey("ic2"), ExecutionRunStatus.STREAMING, startedAtEpochMs = 1_050L)
        )
        execRepo.upsertRun(
            ExecutionRun(execChatDone, ExecutionKind.CHAT, cfg.id, ModelId("m-chat"), IdempotencyKey("ic3"), ExecutionRunStatus.SUCCEEDED, startedAtEpochMs = 900L, endedAtEpochMs = 950L)
        )

        val convId = ConversationId("conv-crash")
        convRepo.upsertConversation(Conversation(convId, "Crash Conv", AgentId("a1"), 900L, 1_050L))
        convRepo.appendMessage(ConversationMessage(MessageId("m_u"), convId, MessageRole.USER, "Hai", MessageStatus.LOCAL_USER, null, 910L), 910L)
        convRepo.appendMessage(ConversationMessage(MessageId("m_ok"), convId, MessageRole.ASSISTANT, "Selesai", MessageStatus.COMPLETE, execChatDone, 950L), 950L)
        convRepo.appendMessage(ConversationMessage(MessageId("m_q"), convId, MessageRole.ASSISTANT, "", MessageStatus.PENDING, execChatQueued, 1_000L), 1_000L)
        convRepo.appendMessage(ConversationMessage(MessageId("m_s"), convId, MessageRole.ASSISTANT, "Parsial", MessageStatus.STREAMING, execChatStream, 1_050L), 1_050L)

        // 2. BroadcastRun with 1 SUCCEEDED, 1 STREAMING, 1 QUEUED
        val execBcOk = ExecutionRunId("exec_bc_ok")
        val execBcStream = ExecutionRunId("exec_bc_stream")
        execRepo.upsertRun(ExecutionRun(execBcOk, ExecutionKind.BROADCAST_ITEM, cfg.id, ModelId("m-bc-1"), IdempotencyKey("ib1"), ExecutionRunStatus.SUCCEEDED, startedAtEpochMs = 1_000L, endedAtEpochMs = 1_020L))
        execRepo.upsertRun(ExecutionRun(execBcStream, ExecutionKind.BROADCAST_ITEM, cfg.id, ModelId("m-bc-2"), IdempotencyKey("ib2"), ExecutionRunStatus.STREAMING, startedAtEpochMs = 1_000L))

        val bcRunId = BroadcastRunId("bc-crash")
        broadcastRepo.saveRunWithItems(
            run = BroadcastRun(bcRunId, "Bandingkan", BroadcastRunStatus.RUNNING, 2, createdAtEpochMs = 1_000L),
            items = listOf(
                BroadcastItem("${bcRunId.value}_t1", bcRunId, AgentId("a1"), execBcOk, BroadcastItemStatus.SUCCEEDED, "Ok 1", sortOrder = 0),
                BroadcastItem("${bcRunId.value}_t2", bcRunId, AgentId("a2"), execBcStream, BroadcastItemStatus.STREAMING, "Sebagian 2", sortOrder = 1),
                BroadcastItem("${bcRunId.value}_t3", bcRunId, AgentId("a3"), null, BroadcastItemStatus.QUEUED, "", sortOrder = 2)
            )
        )

        // 3. TaskChains: 1 mid-step active RUNNING + 1 inter-step waiting
        val execTcDone0 = ExecutionRunId("exec_tc_d0")
        val execTcMid1 = ExecutionRunId("exec_tc_m1")
        execRepo.upsertRun(ExecutionRun(execTcDone0, ExecutionKind.TASK_CHAIN_STEP, cfg.id, ModelId("m-tc-0"), IdempotencyKey("it0"), ExecutionRunStatus.SUCCEEDED, startedAtEpochMs = 1_000L, endedAtEpochMs = 1_020L))
        execRepo.upsertRun(ExecutionRun(execTcMid1, ExecutionKind.TASK_CHAIN_STEP, cfg.id, ModelId("m-tc-1"), IdempotencyKey("it1"), ExecutionRunStatus.RUNNING, startedAtEpochMs = 1_030L))

        var midChain = TaskChainRunState(
            runId = TaskChainRunId("chain-mid"),
            templateNameSnapshot = "Mid Crash",
            initialInput = "soal",
            maxHandoffChars = 500,
            steps = listOf(
                TaskChainStepState(TaskChainStepDefinition(0, AgentId("a0"), "A0", cfg.id, ModelId("m-tc-0"), "{{initial_input}}")),
                TaskChainStepState(TaskChainStepDefinition(1, AgentId("a1"), "A1", cfg.id, ModelId("m-tc-1"), "{{prev_output}}")),
                TaskChainStepState(TaskChainStepDefinition(2, AgentId("a2"), "A2", cfg.id, ModelId("m-tc-2"), "{{prev_output}}"))
            ),
            createdAtEpochMs = 1_000L
        )
        midChain = (TaskChainStateMachine.transition(midChain, TaskChainEvent.Start(1_000L)) as TaskChainTransitionResult.Allowed).state
        midChain = (TaskChainStateMachine.transition(midChain, TaskChainEvent.StepStarted(0, "soal", execTcDone0)) as TaskChainTransitionResult.Allowed).state
        midChain = (TaskChainStateMachine.transition(midChain, TaskChainEvent.StepSucceeded(0, "cached-step0", 1_020L)) as TaskChainTransitionResult.Allowed).state
        midChain = (TaskChainStateMachine.transition(midChain, TaskChainEvent.StepStarted(1, "cached-step0", execTcMid1)) as TaskChainTransitionResult.Allowed).state
        chainRepo.saveRun(midChain, templateId = null)

        var interChain = TaskChainRunState(
            runId = TaskChainRunId("chain-inter"),
            templateNameSnapshot = "Inter Crash",
            initialInput = "soal",
            maxHandoffChars = 500,
            steps = listOf(
                TaskChainStepState(TaskChainStepDefinition(0, AgentId("a0"), "A0", cfg.id, ModelId("m-tc-0"), "{{initial_input}}")),
                TaskChainStepState(TaskChainStepDefinition(1, AgentId("a1"), "A1", cfg.id, ModelId("m-tc-inter1"), "{{prev_output}}"))
            ),
            createdAtEpochMs = 1_000L
        )
        interChain = (TaskChainStateMachine.transition(interChain, TaskChainEvent.Start(1_000L)) as TaskChainTransitionResult.Allowed).state
        interChain = (TaskChainStateMachine.transition(interChain, TaskChainEvent.StepStarted(0, "soal", execTcDone0)) as TaskChainTransitionResult.Allowed).state
        interChain = (TaskChainStateMachine.transition(interChain, TaskChainEvent.StepSucceeded(0, "cached-inter0", 1_020L)) as TaskChainTransitionResult.Allowed).state
        chainRepo.saveRun(interChain, templateId = null)

        // Execute Startup Recovery
        val coordinator = StartupRecoveryCoordinator(
            executionRunRepository = execRepo,
            conversationRepository = convRepo,
            taskChainRepository = chainRepo,
            broadcastRepository = broadcastRepo,
            clock = FakeRuntimeClock(10_000L)
        )
        val report = coordinator.recoverOnStartup()

        assertTrue(report.hadIncompleteWork)
        assertEquals(3, report.interruptedExecutionRunsCount) // execChatStream + execBcStream + execTcMid1
        assertEquals(1, report.canceledQueuedRunsCount) // execChatQueued
        assertEquals(2, report.interruptedMessagesCount) // m_q + m_s
        assertEquals(1, report.interruptedBroadcastRunsCount) // bc-crash
        assertEquals(2, report.interruptedTaskChainsCount) // chain-mid + chain-inter
        assertEquals(0, modelCalls.values.sumOf { it.get() }) // NEVER auto-retry billable provider calls!

        assertEquals(ExecutionRunStatus.CANCELED, execRepo.getById(execChatQueued)?.status)
        assertEquals(ExecutionRunStatus.INTERRUPTED, execRepo.getById(execChatStream)?.status)
        assertEquals(ExecutionRunStatus.SUCCEEDED, execRepo.getById(execChatDone)?.status)

        val msgs = convRepo.observeMessages(convId).first().associateBy { it.id.value }
        assertEquals(MessageStatus.PARTIAL_INTERRUPTED, msgs["m_q"]?.status)
        assertEquals(MessageStatus.PARTIAL_INTERRUPTED, msgs["m_s"]?.status)
        assertEquals(MessageStatus.COMPLETE, msgs["m_ok"]?.status)

        // Second invocation MUST be strictly idempotent
        val secondReport = coordinator.recoverOnStartup()
        assertFalse(secondReport.hadIncompleteWork)
        assertEquals(0, secondReport.totalRecoveredArtifacts)

        // Explicit user retry on Broadcast skips SUCCEEDED target (t1) and finishes t2 + t3
        val broadcastExecutor = BroadcastExecutor(
            providerClient = client,
            resourceBudgetManager = budget,
            broadcastRepository = broadcastRepo,
            executionRunRepository = execRepo,
            clock = FakeRuntimeClock(20_000L),
            idGenerator = SequentialIdGenerator()
        )
        val targets = listOf(
            BroadcastTarget("t1", AgentId("a1"), cfg, ModelId("m-bc-1")),
            BroadcastTarget("t2", AgentId("a2"), cfg, ModelId("m-bc-2")),
            BroadcastTarget("t3", AgentId("a3"), cfg, ModelId("m-bc-3"))
        )
        val resumedBc = broadcastExecutor.retryPersistedTargets(this, bcRunId, targets)
        assertNotNull(resumedBc)
        resumedBc!!.awaitCompletion()

        val bcSnap = resumedBc.state.value
        assertEquals(BroadcastRunStatus.COMPLETED, bcSnap.status)
        assertEquals(0, modelCalls["m-bc-1"]?.get() ?: 0) // SUCCEEDED target NEVER re-run
        assertEquals(1, modelCalls["m-bc-2"]?.get())
        assertEquals(1, modelCalls["m-bc-3"]?.get())
        assertEquals("Ok 1", bcSnap.targets.first { it.targetId == "t1" }.outputText)

        // Explicit user recovery on TaskChains: mid-step rejects auto-resume, allows retryStep; inter-step allows resumeRun
        val chainExecutor = TaskChainExecutor(
            providerClient = client,
            resourceBudgetManager = budget,
            taskChainRepository = chainRepo,
            executionRunRepository = execRepo,
            providerConfigRepository = provRepo,
            clock = FakeRuntimeClock(30_000L),
            idGenerator = SequentialIdGenerator()
        )
        var rejectedAutoResume = false
        try {
            chainExecutor.resumeRun(this, midChain.runId)
        } catch (_: TaskChainTransitionRejectedException) {
            rejectedAutoResume = true
        }
        assertTrue(rejectedAutoResume)

        val midCompleted = chainExecutor.retryStep(this, midChain.runId, 1).awaitCompletion()
        assertEquals(TaskChainRunStatus.COMPLETED, midCompleted.status)
        assertEquals(TaskChainStepStatus.SUCCEEDED, midCompleted.steps[0].status)
        assertEquals("cached-step0", midCompleted.steps[0].outputText)

        val interCompleted = chainExecutor.resumeRun(this, interChain.runId).awaitCompletion()
        assertEquals(TaskChainRunStatus.COMPLETED, interCompleted.status)

        assertEquals(0, modelCalls["m-tc-0"]?.get() ?: 0) // Step 0 NEVER re-run
        assertEquals(1, modelCalls["m-tc-1"]?.get())
        assertEquals(1, modelCalls["m-tc-2"]?.get())
        assertEquals(1, modelCalls["m-tc-inter1"]?.get())

        // Zero secret leaks across persisted execution events or messages
        assertTrue(execRepo.allEventsSnapshot().none { it.detailSanitized.contains(dummyKey) })
        assertTrue(convRepo.observeMessages(convId).first().none { it.content.contains(dummyKey) })
        assertEquals(0, budget.state.value.activeRunsCount)
    }

    @Test
    fun concurrentRecoveryCallsSerializeAndDoNotDoubleCount() = runBlocking {
        val execRepo = InMemoryExecutionRunRepository()
        val convRepo = InMemoryConversationRepository()
        val chainRepo = InMemoryTaskChainRepository(execRepo)
        val cfg = testProviderConfig()
        execRepo.upsertRun(
            ExecutionRun(
                id = ExecutionRunId("run-1"),
                kind = ExecutionKind.CHAT,
                providerId = cfg.id,
                modelId = ModelId("m1"),
                idempotencyKey = IdempotencyKey("k1"),
                status = ExecutionRunStatus.RUNNING,
                startedAtEpochMs = 1_000L
            )
        )

        val coordinator = StartupRecoveryCoordinator(
            executionRunRepository = execRepo,
            conversationRepository = convRepo,
            taskChainRepository = chainRepo,
            clock = FakeRuntimeClock(5_000L)
        )

        val results = listOf(
            async { coordinator.recoverOnStartup() },
            async { coordinator.recoverOnStartup() }
        ).awaitAll()

        assertEquals(1, results.sumOf { it.interruptedExecutionRunsCount })
    }
}
