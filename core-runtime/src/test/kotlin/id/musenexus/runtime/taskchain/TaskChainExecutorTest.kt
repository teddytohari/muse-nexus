package id.musenexus.runtime.taskchain

import id.musenexus.domain.model.AgentId
import id.musenexus.domain.model.AgentProfile
import id.musenexus.domain.model.CredentialRef
import id.musenexus.domain.model.ExecutionKind
import id.musenexus.domain.model.ExecutionRunId
import id.musenexus.domain.model.ExecutionRunStatus
import id.musenexus.domain.model.FinishReason
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.ProviderId
import id.musenexus.domain.model.TaskChainRunId
import id.musenexus.domain.model.TaskChainTemplateId
import id.musenexus.domain.model.TokenUsage
import id.musenexus.domain.model.UsageSource
import id.musenexus.domain.provider.NormalizedProviderError
import id.musenexus.domain.provider.ProviderErrorCategory
import id.musenexus.domain.provider.StreamEvent
import id.musenexus.domain.taskchain.TaskChainConstants
import id.musenexus.domain.taskchain.TaskChainEvent
import id.musenexus.domain.taskchain.TaskChainRunStatus
import id.musenexus.domain.taskchain.TaskChainStateMachine
import id.musenexus.domain.taskchain.TaskChainStepDefinition
import id.musenexus.domain.taskchain.TaskChainStepStatus
import id.musenexus.domain.taskchain.TaskChainTemplate
import id.musenexus.domain.taskchain.TaskChainTemplateStep
import id.musenexus.domain.taskchain.TaskChainTransitionResult
import id.musenexus.runtime.FakeRuntimeClock
import id.musenexus.runtime.FakeSecretVault
import id.musenexus.runtime.InMemoryAgentProfileRepository
import id.musenexus.runtime.InMemoryExecutionRunRepository
import id.musenexus.runtime.InMemoryProviderConfigRepository
import id.musenexus.runtime.InMemoryTaskChainRepository
import id.musenexus.runtime.ScriptedProviderAdapter
import id.musenexus.runtime.SequentialIdGenerator
import id.musenexus.runtime.buildVaultClient
import id.musenexus.runtime.common.RetryPolicy
import id.musenexus.runtime.resource.ResourceBudgetManager
import id.musenexus.runtime.testProviderConfig
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskChainExecutorTest {

    private val dummyKey = "sk-" + "chain-secret-" + "key00001"

    private suspend fun setupBaseEnv(): TestEnv {
        val vault = FakeSecretVault()
        val cfg = testProviderConfig("prov-1")
        vault.put(CredentialRef("alias_prov-1"), dummyKey.toCharArray())
        val provRepo = InMemoryProviderConfigRepository().apply {
            upsert(cfg, emptyList(), 1_000L)
        }
        val execRepo = InMemoryExecutionRunRepository()
        val chainRepo = InMemoryTaskChainRepository(execRepo)
        val agentRepo = InMemoryAgentProfileRepository()
        val budget = ResourceBudgetManager()
        return TestEnv(vault, cfg, provRepo, execRepo, chainRepo, agentRepo, budget)
    }

    private data class TestEnv(
        val vault: FakeSecretVault,
        val cfg: id.musenexus.domain.provider.ProviderConfig,
        val provRepo: InMemoryProviderConfigRepository,
        val execRepo: InMemoryExecutionRunRepository,
        val chainRepo: InMemoryTaskChainRepository,
        val agentRepo: InMemoryAgentProfileRepository,
        val budget: ResourceBudgetManager
    )

    @Test
    fun fiveStepTemplateChainExecutesSequentiallyPassingHandoffsAndEnforcesFiveStepCap() = runBlocking {
        val env = setupBaseEnv()
        val recordedInputs = mutableListOf<Pair<String?, String>>()
        val stepCalls = AtomicInteger(0)

        val adapter = ScriptedProviderAdapter { _, _, req ->
            val callIdx = stepCalls.getAndIncrement()
            recordedInputs.add(req.systemPrompt to req.messages.single().content)
            flow {
                emit(StreamEvent.Started("req-$callIdx"))
                emit(StreamEvent.TextDelta("out-$callIdx"))
                emit(
                    StreamEvent.Completed(
                        finishReason = FinishReason.STOP,
                        usage = TokenUsage(10, 5, 15, UsageSource.REPORTED_BY_PROVIDER)
                    )
                )
            }
        }
        val client = buildVaultClient(env.vault, env.cfg to adapter)

        val templateSteps = (0 until TaskChainConstants.MAX_MVP_CHAIN_STEPS).map { idx ->
            val agentId = AgentId("agent-$idx")
            env.agentRepo.upsert(
                AgentProfile(
                    id = agentId,
                    name = "Agent $idx",
                    roleDescription = "Peran $idx",
                    providerId = env.cfg.id,
                    modelId = ModelId("model-$idx"),
                    systemPrompt = "SYS-$idx",
                    updatedAtEpochMs = 1_000L
                )
            )
            TaskChainTemplateStep(
                id = "tstep-$idx",
                stepOrder = idx,
                agentId = agentId,
                instructionTemplate = if (idx == 0) {
                    "S0={{initial_input}}"
                } else {
                    "S$idx={{prev_output}}|INIT={{initial_input}}"
                }
            )
        }
        val templateId = TaskChainTemplateId("tpl-5")
        env.chainRepo.upsertTemplate(
            TaskChainTemplate(
                id = templateId,
                name = "Lima Langkah",
                description = "Alur 5 tahap",
                maxHandoffChars = 1_000,
                steps = templateSteps,
                updatedAtEpochMs = 1_000L
            )
        )

        // Reject > 5 steps strictly on both TaskChainTemplate and TaskChainExecutor.createRun
        var templateSixRejected = false
        try {
            TaskChainTemplate(
                id = TaskChainTemplateId("tpl-6"),
                name = "Enam Langkah",
                description = "Melebihi batas",
                maxHandoffChars = 1_000,
                steps = templateSteps + TaskChainTemplateStep("tstep-5", 5, AgentId("agent-5"), "{{prev_output}}"),
                updatedAtEpochMs = 1_000L
            )
        } catch (_: IllegalArgumentException) {
            templateSixRejected = true
        }
        assertTrue("Expected >5 steps TaskChainTemplate to be rejected", templateSixRejected)

        val executor = TaskChainExecutor(
            providerClient = client,
            resourceBudgetManager = env.budget,
            taskChainRepository = env.chainRepo,
            executionRunRepository = env.execRepo,
            providerConfigRepository = env.provRepo,
            agentProfileRepository = env.agentRepo,
            options = TaskChainExecutionOptions(retryPolicy = RetryPolicy.NO_RETRY),
            clock = FakeRuntimeClock(),
            idGenerator = SequentialIdGenerator()
        )

        var createRunSixRejected = false
        try {
            val sixDefs = (0..TaskChainConstants.MAX_MVP_CHAIN_STEPS).map { idx ->
                TaskChainStepDefinition(idx, AgentId("agent-$idx"), "Agent $idx", env.cfg.id, ModelId("m-$idx"), "Run")
            }
            executor.createRun("Enam Langkah", "Topik", sixDefs)
        } catch (_: IllegalArgumentException) {
            createRunSixRejected = true
        }
        assertTrue("Expected >5 steps executor.createRun to be rejected", createRunSixRejected)

        val runState = executor.createRunFromTemplate(
            templateId = templateId,
            initialInput = "Topik-Uji",
            runId = TaskChainRunId("chain-5")
        )
        assertEquals(TaskChainRunStatus.PENDING, runState.status)
        assertEquals(5, runState.steps.size)

        val handle = executor.startRun(this, runState.runId)
        val finalState = handle.awaitCompletion()

        assertEquals(TaskChainRunStatus.COMPLETED, finalState.status)
        assertEquals(5, stepCalls.get())
        assertTrue(finalState.steps.all { it.status == TaskChainStepStatus.SUCCEEDED })
        assertEquals("SYS-0" to "S0=Topik-Uji", recordedInputs[0])
        assertEquals("SYS-1" to "S1=out-0|INIT=Topik-Uji", recordedInputs[1])
        assertEquals("SYS-4" to "S4=out-3|INIT=Topik-Uji", recordedInputs[4])

        finalState.steps.forEach { step ->
            val exec = env.execRepo.getById(step.executionRunId!!)
            assertNotNull(exec)
            assertEquals(ExecutionKind.TASK_CHAIN_STEP, exec!!.kind)
            assertEquals(ExecutionRunStatus.SUCCEEDED, exec.status)
        }
        assertEquals(0, env.budget.state.value.activeRunsCount)
        assertEquals(5, env.vault.wipeVerifiedCount)
    }

    @Test
    fun stepFailureBlocksDownstreamAndRetryStepDoesNotReRunCompletedStep() = runBlocking {
        val env = setupBaseEnv()
        val step0Calls = AtomicInteger(0)
        val step1Calls = AtomicInteger(0)
        val step2Calls = AtomicInteger(0)
        val failStep1 = AtomicBoolean(true)

        val adapter = ScriptedProviderAdapter { _, _, req ->
            when (req.modelId.value) {
                "m0" -> {
                    step0Calls.incrementAndGet()
                    flow {
                        emit(StreamEvent.TextDelta("hasil-0"))
                        emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
                    }
                }
                "m1" -> {
                    step1Calls.incrementAndGet()
                    flow {
                        if (failStep1.get()) {
                            emit(
                                StreamEvent.Failed(
                                    NormalizedProviderError(
                                        category = ProviderErrorCategory.INVALID_REQUEST,
                                        httpStatus = 400,
                                        sanitizedMessage = "Bad request $dummyKey",
                                        retryable = false,
                                        recoveryHint = "Perbaiki input"
                                    )
                                )
                            )
                        } else {
                            emit(StreamEvent.TextDelta("hasil-1"))
                            emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
                        }
                    }
                }
                else -> {
                    step2Calls.incrementAndGet()
                    flow {
                        emit(StreamEvent.TextDelta("hasil-2:${req.messages.single().content}"))
                        emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
                    }
                }
            }
        }
        val executor = TaskChainExecutor(
            providerClient = buildVaultClient(env.vault, env.cfg to adapter),
            resourceBudgetManager = env.budget,
            taskChainRepository = env.chainRepo,
            executionRunRepository = env.execRepo,
            providerConfigRepository = env.provRepo,
            options = TaskChainExecutionOptions(retryPolicy = RetryPolicy.CONTROLLED_DEFAULT),
            clock = FakeRuntimeClock(),
            idGenerator = SequentialIdGenerator()
        )

        val run = executor.createRun(
            templateNameSnapshot = "Fail & Retry",
            initialInput = "mulai",
            steps = listOf(
                TaskChainStepDefinition(0, AgentId("a0"), "A0", env.cfg.id, ModelId("m0"), "{{initial_input}}"),
                TaskChainStepDefinition(1, AgentId("a1"), "A1", env.cfg.id, ModelId("m1"), "s1:{{prev_output}}"),
                TaskChainStepDefinition(2, AgentId("a2"), "A2", env.cfg.id, ModelId("m2"), "s2:{{prev_output}}")
            ),
            runId = TaskChainRunId("chain-fail-retry")
        )

        val failedState = executor.startRun(this, run.runId).awaitCompletion()
        assertEquals(TaskChainRunStatus.FAILED, failedState.status)
        assertEquals(TaskChainStepStatus.SUCCEEDED, failedState.steps[0].status)
        assertEquals(TaskChainStepStatus.FAILED, failedState.steps[1].status)
        assertEquals(TaskChainStepStatus.BLOCKED, failedState.steps[2].status)
        assertFalse(failedState.steps[1].error!!.sanitizedMessage.contains(dummyKey))
        assertEquals(1, step0Calls.get())
        assertEquals(1, step1Calls.get())
        assertEquals(0, step2Calls.get())

        val firstAttemptExecId = failedState.steps[1].executionRunId!!

        // Fix step 1 and retry ONLY step 1
        failStep1.set(false)
        val retried = executor.retryStep(this, run.runId, stepIndex = 1).awaitCompletion()

        assertEquals(TaskChainRunStatus.COMPLETED, retried.status)
        assertEquals(1, step0Calls.get()) // Step 0 MUST NEVER re-run
        assertEquals(2, step1Calls.get())
        assertEquals(1, step2Calls.get())
        assertNotEquals(firstAttemptExecId, retried.steps[1].executionRunId)
        assertEquals("hasil-2:s2:hasil-1", retried.steps[2].outputText)
    }

    @Test
    fun oversizedHandoffPausesForExplicitConsentSurvivesRestartAndSupportsRejectOrApprove() = runBlocking {
        val env = setupBaseEnv()
        val step1Calls = AtomicInteger(0)

        val adapter = ScriptedProviderAdapter { _, _, req ->
            if (req.modelId.value == "m0") {
                flow {
                    emit(StreamEvent.TextDelta("X".repeat(120)))
                    emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
                }
            } else {
                step1Calls.incrementAndGet()
                flow {
                    emit(StreamEvent.TextDelta("ringkasan(${req.messages.single().content.length})"))
                    emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
                }
            }
        }
        val client = buildVaultClient(env.vault, env.cfg to adapter)

        val executor1 = TaskChainExecutor(
            providerClient = client,
            resourceBudgetManager = env.budget,
            taskChainRepository = env.chainRepo,
            executionRunRepository = env.execRepo,
            providerConfigRepository = env.provRepo,
            clock = FakeRuntimeClock(),
            idGenerator = SequentialIdGenerator()
        )

        val steps = listOf(
            TaskChainStepDefinition(0, AgentId("a0"), "A0", env.cfg.id, ModelId("m0"), "{{initial_input}}"),
            TaskChainStepDefinition(1, AgentId("a1"), "A1", env.cfg.id, ModelId("m1"), "P:{{prev_output}}")
        )

        // Branch A: Reject truncation
        val rejectRun = executor1.createRun("Reject Truncation", "go", steps, runId = TaskChainRunId("chain-trunc-reject"), maxHandoffChars = 40)
        val pausedReject = executor1.startRun(this, rejectRun.runId).awaitCompletion()
        assertEquals(TaskChainRunStatus.AWAITING_TRUNCATION_APPROVAL, pausedReject.status)
        assertEquals(TaskChainStepStatus.AWAITING_TRUNCATION_APPROVAL, pausedReject.steps[1].status)
        assertEquals(0, step1Calls.get())

        val rejected = executor1.rejectTruncation(rejectRun.runId)
        assertEquals(TaskChainRunStatus.CANCELED, rejected.status)
        assertEquals(TaskChainStepStatus.CANCELED, rejected.steps[1].status)
        assertEquals(0, step1Calls.get())

        // Branch B: Approve truncation using a fresh executor instance simulating restart recovery
        val approveRun = executor1.createRun("Approve Truncation", "go", steps, runId = TaskChainRunId("chain-trunc-approve"), maxHandoffChars = 40)
        val awaiting = executor1.startRun(this, approveRun.runId).awaitCompletion()
        assertEquals(TaskChainRunStatus.AWAITING_TRUNCATION_APPROVAL, awaiting.status)
        assertEquals(0, step1Calls.get())

        val executorAfterRestart = TaskChainExecutor(
            providerClient = client,
            resourceBudgetManager = env.budget,
            taskChainRepository = env.chainRepo,
            executionRunRepository = env.execRepo,
            providerConfigRepository = env.provRepo,
            clock = FakeRuntimeClock(),
            idGenerator = SequentialIdGenerator()
        )
        val completed = executorAfterRestart.approveTruncation(this, approveRun.runId, "teddy").awaitCompletion()
        assertEquals(TaskChainRunStatus.COMPLETED, completed.status)
        assertEquals(1, step1Calls.get())
        assertTrue(completed.steps[1].wasTruncated)
        assertEquals("teddy", completed.steps[1].truncationApprovedByUser)
        assertTrue(completed.steps[1].inputPayload!!.length <= 40)
    }

    @Test
    fun pauseDuringActiveStepDefersCleanlyUntilStepCommitsAndResumeSkipsCompletedStep() = runBlocking {
        val env = setupBaseEnv()
        val step0Entered = CompletableDeferred<Unit>()
        val allowStep0Finish = CompletableDeferred<Unit>()
        val step0Calls = AtomicInteger(0)
        val step1Calls = AtomicInteger(0)

        val adapter = ScriptedProviderAdapter { _, _, req ->
            if (req.modelId.value == "m0") {
                step0Calls.incrementAndGet()
                channelFlow {
                    step0Entered.complete(Unit)
                    allowStep0Finish.await()
                    send(StreamEvent.TextDelta("step0-ok"))
                    send(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
                }
            } else {
                step1Calls.incrementAndGet()
                flow {
                    emit(StreamEvent.TextDelta("step1-ok:${req.messages.single().content}"))
                    emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
                }
            }
        }
        val executor = TaskChainExecutor(
            providerClient = buildVaultClient(env.vault, env.cfg to adapter),
            resourceBudgetManager = env.budget,
            taskChainRepository = env.chainRepo,
            executionRunRepository = env.execRepo,
            providerConfigRepository = env.provRepo,
            clock = FakeRuntimeClock(),
            idGenerator = SequentialIdGenerator()
        )

        val run = executor.createRun(
            templateNameSnapshot = "Pause/Resume",
            initialInput = "start",
            steps = listOf(
                TaskChainStepDefinition(0, AgentId("a0"), "A0", env.cfg.id, ModelId("m0"), "{{initial_input}}"),
                TaskChainStepDefinition(1, AgentId("a1"), "A1", env.cfg.id, ModelId("m1"), "{{prev_output}}")
            ),
            runId = TaskChainRunId("chain-pause")
        )
        val handle = executor.startRun(this, run.runId)
        step0Entered.await()

        val pauseOutcome = handle.requestPause()
        assertTrue(pauseOutcome is TaskChainPauseOutcome.PauseDeferredAfterCurrentStep)
        assertTrue(handle.state.value.isPauseDeferred)
        assertEquals(0, step1Calls.get())

        allowStep0Finish.complete(Unit)
        val pausedState = handle.awaitCompletion()
        assertEquals(TaskChainRunStatus.PAUSED, pausedState.status)
        assertEquals(1, pausedState.currentStepIndex)
        assertEquals(TaskChainStepStatus.SUCCEEDED, pausedState.steps[0].status)
        assertEquals(TaskChainStepStatus.PENDING, pausedState.steps[1].status)
        assertEquals(0, step1Calls.get())

        val resumed = executor.resumeRun(this, run.runId).awaitCompletion()
        assertEquals(TaskChainRunStatus.COMPLETED, resumed.status)
        assertEquals(1, step0Calls.get())
        assertEquals(1, step1Calls.get())
        assertEquals("step1-ok:step0-ok", resumed.steps[1].outputText)
    }

    @Test
    fun interruptionRecoveryBlocksAutoResumeForUncertainStepWhileAllowingSafeInterStepResume() = runBlocking {
        val env = setupBaseEnv()
        val step0Calls = AtomicInteger(0)
        val step1Calls = AtomicInteger(0)

        val adapter = ScriptedProviderAdapter { _, _, req ->
            if (req.modelId.value == "m0") {
                step0Calls.incrementAndGet()
                flow {
                    emit(StreamEvent.TextDelta("out-0"))
                    emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
                }
            } else {
                step1Calls.incrementAndGet()
                flow {
                    emit(StreamEvent.TextDelta("out-1:${req.messages.single().content}"))
                    emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
                }
            }
        }
        val executor = TaskChainExecutor(
            providerClient = buildVaultClient(env.vault, env.cfg to adapter),
            resourceBudgetManager = env.budget,
            taskChainRepository = env.chainRepo,
            executionRunRepository = env.execRepo,
            providerConfigRepository = env.provRepo,
            clock = FakeRuntimeClock(),
            idGenerator = SequentialIdGenerator()
        )

        // Scenario A: Mid-step crash (Step 0 SUCCEEDED, Step 1 RUNNING at crash -> INTERRUPTED)
        val step0RunId = ExecutionRunId("exec_crash_0")
        val step1RunId = ExecutionRunId("exec_crash_1")
        env.execRepo.upsertRun(
            id.musenexus.domain.model.ExecutionRun(
                id = step0RunId,
                kind = ExecutionKind.TASK_CHAIN_STEP,
                providerId = env.cfg.id,
                modelId = ModelId("m0"),
                idempotencyKey = id.musenexus.domain.model.IdempotencyKey("idem-c0"),
                status = ExecutionRunStatus.SUCCEEDED,
                startedAtEpochMs = 1_000L,
                endedAtEpochMs = 1_100L
            )
        )
        env.execRepo.upsertRun(
            id.musenexus.domain.model.ExecutionRun(
                id = step1RunId,
                kind = ExecutionKind.TASK_CHAIN_STEP,
                providerId = env.cfg.id,
                modelId = ModelId("m1"),
                idempotencyKey = id.musenexus.domain.model.IdempotencyKey("idem-c1"),
                status = ExecutionRunStatus.RUNNING,
                startedAtEpochMs = 1_110L
            )
        )

        var midStepCrash = executor.createRun(
            templateNameSnapshot = "Mid Crash",
            initialInput = "hi",
            steps = listOf(
                TaskChainStepDefinition(0, AgentId("a0"), "A0", env.cfg.id, ModelId("m0"), "{{initial_input}}"),
                TaskChainStepDefinition(1, AgentId("a1"), "A1", env.cfg.id, ModelId("m1"), "{{prev_output}}")
            ),
            runId = TaskChainRunId("chain-mid-crash")
        )
        val midTs = midStepCrash.createdAtEpochMs
        midStepCrash = (TaskChainStateMachine.transition(midStepCrash, TaskChainEvent.Start(midTs)) as TaskChainTransitionResult.Allowed).state
        midStepCrash = (TaskChainStateMachine.transition(midStepCrash, TaskChainEvent.StepStarted(0, "hi", step0RunId)) as TaskChainTransitionResult.Allowed).state
        midStepCrash = (TaskChainStateMachine.transition(midStepCrash, TaskChainEvent.StepSucceeded(0, "cached-out-0", midTs + 100L)) as TaskChainTransitionResult.Allowed).state
        midStepCrash = (TaskChainStateMachine.transition(midStepCrash, TaskChainEvent.StepStarted(1, "cached-out-0", step1RunId)) as TaskChainTransitionResult.Allowed).state
        env.chainRepo.saveRun(midStepCrash, templateId = null)
        env.chainRepo.markRunningChainsInterrupted(midTs + 200L)

        var autoResumeRejected = false
        try {
            executor.resumeRun(this, midStepCrash.runId)
        } catch (_: TaskChainTransitionRejectedException) {
            autoResumeRejected = true
        }
        assertTrue("Uncertain mid-step interrupted run MUST reject auto-resume", autoResumeRejected)
        assertEquals(0, step0Calls.get())
        assertEquals(0, step1Calls.get())

        val recoveredMid = executor.retryStep(this, midStepCrash.runId, 1).awaitCompletion()
        assertEquals(TaskChainRunStatus.COMPLETED, recoveredMid.status)
        assertNotEquals(step1RunId, recoveredMid.steps[1].executionRunId)
        assertEquals(0, step0Calls.get())
        assertEquals(1, step1Calls.get())

        // Scenario B: Clean inter-step crash (Step 0 SUCCEEDED, Step 1 still PENDING) -> resumeRun allowed
        val interCrash = executor.createRun(
            templateNameSnapshot = "Inter Crash",
            initialInput = "hi",
            steps = listOf(
                TaskChainStepDefinition(0, AgentId("a0"), "A0", env.cfg.id, ModelId("m0"), "{{initial_input}}"),
                TaskChainStepDefinition(1, AgentId("a1"), "A1", env.cfg.id, ModelId("m1"), "{{prev_output}}")
            ),
            runId = TaskChainRunId("chain-inter-crash")
        )
        val interTs = interCrash.createdAtEpochMs
        var s = (TaskChainStateMachine.transition(interCrash, TaskChainEvent.Start(interTs)) as TaskChainTransitionResult.Allowed).state
        s = (TaskChainStateMachine.transition(s, TaskChainEvent.StepStarted(0, "hi", step0RunId)) as TaskChainTransitionResult.Allowed).state
        s = (TaskChainStateMachine.transition(s, TaskChainEvent.StepSucceeded(0, "cached-inter-0", interTs + 100L)) as TaskChainTransitionResult.Allowed).state
        env.chainRepo.saveRun(s, templateId = null)
        env.chainRepo.markRunningChainsInterrupted(interTs + 200L)

        val resumedInter = executor.resumeRun(this, interCrash.runId).awaitCompletion()
        assertEquals(TaskChainRunStatus.COMPLETED, resumedInter.status)
        assertEquals(0, step0Calls.get())
        assertEquals(2, step1Calls.get())
        assertEquals("out-1:cached-inter-0", resumedInter.steps[1].outputText)
    }

    @Test
    fun cancelRunStopsUpstreamStreamReleasesBudgetAndPreventsDoubleExecution() = runBlocking {
        val env = setupBaseEnv()
        val entered = CompletableDeferred<Unit>()
        val upstreamClosed = AtomicBoolean(false)
        val step1Called = AtomicBoolean(false)

        val adapter = ScriptedProviderAdapter { _, _, req ->
            if (req.modelId.value == "m0") {
                channelFlow {
                    entered.complete(Unit)
                    awaitClose { upstreamClosed.set(true) }
                }
            } else {
                step1Called.set(true)
                flow { emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable())) }
            }
        }
        val executor = TaskChainExecutor(
            providerClient = buildVaultClient(env.vault, env.cfg to adapter),
            resourceBudgetManager = env.budget,
            taskChainRepository = env.chainRepo,
            executionRunRepository = env.execRepo,
            providerConfigRepository = env.provRepo,
            clock = FakeRuntimeClock(),
            idGenerator = SequentialIdGenerator()
        )

        val run = executor.createRun(
            templateNameSnapshot = "Cancel Chain",
            initialInput = "go",
            steps = listOf(
                TaskChainStepDefinition(0, AgentId("a0"), "A0", env.cfg.id, ModelId("m0"), "{{initial_input}}"),
                TaskChainStepDefinition(1, AgentId("a1"), "A1", env.cfg.id, ModelId("m1"), "{{prev_output}}")
            ),
            runId = TaskChainRunId("chain-cancel")
        )
        val handle = executor.startRun(this, run.runId)
        entered.await()

        // Duplicate startRun while active MUST be rejected
        var duplicateStartRejected = false
        try {
            executor.startRun(this, run.runId)
        } catch (_: IllegalStateException) {
            duplicateStartRejected = true
        }
        assertTrue(duplicateStartRejected)

        val canceledState = handle.cancel()
        assertNotNull(canceledState)
        assertEquals(TaskChainRunStatus.CANCELED, canceledState!!.status)
        assertEquals(TaskChainStepStatus.CANCELED, canceledState.steps[0].status)
        assertEquals(TaskChainStepStatus.BLOCKED, canceledState.steps[1].status)
        assertTrue(upstreamClosed.get())
        assertFalse(step1Called.get())
        assertEquals(0, env.budget.state.value.activeRunsCount)
        assertEquals(
            ExecutionRunStatus.CANCELED,
            env.execRepo.getById(canceledState.steps[0].executionRunId!!)!!.status
        )
    }

    @Test
    fun missingProviderConfigFailsStepCleanlyWithoutCrash() = runBlocking {
        val env = setupBaseEnv()
        val executor = TaskChainExecutor(
            providerClient = buildVaultClient(env.vault),
            resourceBudgetManager = env.budget,
            taskChainRepository = env.chainRepo,
            executionRunRepository = env.execRepo,
            providerConfigRepository = env.provRepo,
            clock = FakeRuntimeClock(),
            idGenerator = SequentialIdGenerator()
        )

        val run = executor.createRun(
            templateNameSnapshot = "Missing Provider",
            initialInput = "go",
            steps = listOf(
                TaskChainStepDefinition(0, AgentId("a0"), "A0", ProviderId("missing-prov"), ModelId("m0"), "{{initial_input}}")
            ),
            runId = TaskChainRunId("chain-missing-prov")
        )
        val result = executor.startRun(this, run.runId).awaitCompletion()
        assertEquals(TaskChainRunStatus.FAILED, result.status)
        assertEquals(TaskChainStepStatus.FAILED, result.steps[0].status)
        assertEquals("PROVIDER_CONFIG_NOT_FOUND", result.steps[0].error?.providerErrorCode)
    }

    @Test
    fun immediateCancelBeforeLoopDispatchAndEventDrivenTruncationApproveWorkWithoutRace() = runBlocking {
        val env = setupBaseEnv()
        val adapter = ScriptedProviderAdapter { _, _, req ->
            if (req.modelId.value == "m0") {
                flow {
                    emit(StreamEvent.TextDelta("Z".repeat(80)))
                    emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
                }
            } else {
                flow {
                    emit(StreamEvent.TextDelta("done:${req.messages.single().content.length}"))
                    emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
                }
            }
        }
        val executor = TaskChainExecutor(
            providerClient = buildVaultClient(env.vault, env.cfg to adapter),
            resourceBudgetManager = env.budget,
            taskChainRepository = env.chainRepo,
            executionRunRepository = env.execRepo,
            providerConfigRepository = env.provRepo,
            clock = FakeRuntimeClock(),
            idGenerator = SequentialIdGenerator()
        )

        // 1. Pre-dispatch immediate cancel right after startRun
        val preCancelRun = executor.createRun(
            templateNameSnapshot = "PreCancel",
            initialInput = "go",
            steps = listOf(
                TaskChainStepDefinition(0, AgentId("a0"), "A0", env.cfg.id, ModelId("m0"), "{{initial_input}}")
            ),
            runId = TaskChainRunId("chain-precancel")
        )
        val preHandle = executor.startRun(this, preCancelRun.runId)
        val canceledImmediate = preHandle.cancel()
        assertNotNull(canceledImmediate)
        assertEquals(TaskChainRunStatus.CANCELED, canceledImmediate!!.status)

        // 2. React immediately to TruncationApprovalRequired event without hitting activeJob teardown race
        val raceRun = executor.createRun(
            templateNameSnapshot = "EventRace",
            initialInput = "go",
            steps = listOf(
                TaskChainStepDefinition(0, AgentId("a0"), "A0", env.cfg.id, ModelId("m0"), "{{initial_input}}"),
                TaskChainStepDefinition(1, AgentId("a1"), "A1", env.cfg.id, ModelId("m1"), "{{prev_output}}")
            ),
            runId = TaskChainRunId("chain-event-race"),
            maxHandoffChars = 30
        )
        val truncDeferred = async(start = CoroutineStart.UNDISPATCHED) {
            executor.events.first {
                it is TaskChainRuntimeEvent.TruncationApprovalRequired && it.runId == raceRun.runId
            }
        }
        executor.startRun(this, raceRun.runId)
        truncDeferred.await()

        val completed = executor.approveTruncation(this, raceRun.runId, "teddy").awaitCompletion()
        assertEquals(TaskChainRunStatus.COMPLETED, completed.status)
        assertEquals(0, env.budget.state.value.activeRunsCount)
    }
}
