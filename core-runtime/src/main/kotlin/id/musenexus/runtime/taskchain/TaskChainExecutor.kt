package id.musenexus.runtime.taskchain

import id.musenexus.adapters.VaultBackedProviderClient
import id.musenexus.domain.model.ChatMessage
import id.musenexus.domain.model.ExecutionKind
import id.musenexus.domain.model.ExecutionRun
import id.musenexus.domain.model.ExecutionRunId
import id.musenexus.domain.model.ExecutionRunStatus
import id.musenexus.domain.model.IdempotencyKey
import id.musenexus.domain.model.MessageRole
import id.musenexus.domain.model.TaskChainRunId
import id.musenexus.domain.model.TaskChainTemplateId
import id.musenexus.domain.model.TokenUsage
import id.musenexus.domain.provider.GenerationRequest
import id.musenexus.domain.provider.NormalizedProviderError
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.provider.ProviderErrorCategory
import id.musenexus.domain.provider.StreamEvent
import id.musenexus.domain.repository.AgentProfileRepository
import id.musenexus.domain.repository.ExecutionEventRecord
import id.musenexus.domain.repository.ExecutionRunRepository
import id.musenexus.domain.repository.ProviderConfigRepository
import id.musenexus.domain.repository.TaskChainRepository
import id.musenexus.domain.security.RedactionPolicy
import id.musenexus.domain.taskchain.HandoffBuilder
import id.musenexus.domain.taskchain.HandoffResult
import id.musenexus.domain.taskchain.TaskChainConstants
import id.musenexus.domain.taskchain.TaskChainEvent
import id.musenexus.domain.taskchain.TaskChainRunState
import id.musenexus.domain.taskchain.TaskChainRunStatus
import id.musenexus.domain.taskchain.TaskChainStateMachine
import id.musenexus.domain.taskchain.TaskChainStepDefinition
import id.musenexus.domain.taskchain.TaskChainStepState
import id.musenexus.domain.taskchain.TaskChainStepStatus
import id.musenexus.domain.taskchain.TaskChainTransitionResult
import id.musenexus.runtime.common.BoundedTextAccumulator
import id.musenexus.runtime.common.IdGenerator
import id.musenexus.runtime.common.RetryPolicy
import id.musenexus.runtime.common.RuntimeClock
import id.musenexus.runtime.common.SystemRuntimeClock
import id.musenexus.runtime.common.UuidIdGenerator
import id.musenexus.runtime.resource.ResourceBudgetManager
import id.musenexus.runtime.resource.ResourceQueueFullException
import id.musenexus.runtime.resource.SlotPermit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class TaskChainExecutionOptions(
    val streamSteps: Boolean = true,
    val retryPolicy: RetryPolicy = RetryPolicy.CONTROLLED_DEFAULT,
    val maxPersistedStepOutputChars: Int = BoundedTextAccumulator.DEFAULT_MAX_PERSISTED_CHARS
) {
    init {
        require(maxPersistedStepOutputChars >= 1) { "maxPersistedStepOutputChars must be >= 1" }
    }
}

class TaskChainTransitionRejectedException(
    val reason: String,
    val currentStatus: TaskChainRunStatus
) : IllegalStateException("Transisi TaskChain ditolak ($currentStatus): $reason")

data class TaskChainExecutionSnapshot(
    val runState: TaskChainRunState,
    val pendingTruncation: HandoffResult.TruncationRequired? = null,
    val isPauseDeferred: Boolean = false,
    val activeStepStreamingText: String = ""
)

sealed interface TaskChainPauseOutcome {
    data class PausedImmediately(val state: TaskChainRunState) : TaskChainPauseOutcome
    data class PauseDeferredAfterCurrentStep(val state: TaskChainRunState) : TaskChainPauseOutcome
    data class Rejected(val reason: String, val currentStatus: TaskChainRunStatus) : TaskChainPauseOutcome
}

sealed interface TaskChainRuntimeEvent {
    val runId: TaskChainRunId

    data class ChainStarted(override val runId: TaskChainRunId, val totalSteps: Int) : TaskChainRuntimeEvent
    data class StepStarted(
        override val runId: TaskChainRunId,
        val stepIndex: Int,
        val executionRunId: ExecutionRunId
    ) : TaskChainRuntimeEvent
    data class StepTextDelta(
        override val runId: TaskChainRunId,
        val stepIndex: Int,
        val delta: String
    ) : TaskChainRuntimeEvent
    data class StepRetrying(
        override val runId: TaskChainRunId,
        val stepIndex: Int,
        val nextAttempt: Int,
        val delayMs: Long,
        val error: NormalizedProviderError
    ) : TaskChainRuntimeEvent
    data class StepCompleted(
        override val runId: TaskChainRunId,
        val stepIndex: Int,
        val executionRunId: ExecutionRunId
    ) : TaskChainRuntimeEvent
    data class StepFailed(
        override val runId: TaskChainRunId,
        val stepIndex: Int,
        val error: NormalizedProviderError
    ) : TaskChainRuntimeEvent
    data class TruncationApprovalRequired(
        override val runId: TaskChainRunId,
        val stepIndex: Int,
        val truncation: HandoffResult.TruncationRequired
    ) : TaskChainRuntimeEvent
    data class PauseDeferred(override val runId: TaskChainRunId, val activeStepIndex: Int) : TaskChainRuntimeEvent
    data class Paused(override val runId: TaskChainRunId, val nextStepIndex: Int) : TaskChainRuntimeEvent
    data class Resumed(override val runId: TaskChainRunId, val currentStepIndex: Int) : TaskChainRuntimeEvent
    data class Completed(override val runId: TaskChainRunId) : TaskChainRuntimeEvent
    data class Canceled(override val runId: TaskChainRunId, val stepIndex: Int) : TaskChainRuntimeEvent
}

interface ActiveTaskChainExecution {
    val runId: TaskChainRunId
    val state: StateFlow<TaskChainExecutionSnapshot>
    suspend fun requestPause(): TaskChainPauseOutcome
    suspend fun cancel(): TaskChainRunState?
    suspend fun awaitCompletion(): TaskChainRunState
}

/**
 * Durable sequential TaskChain orchestrator with persistent step checkpoints, explicit
 * truncation consent, safe pause/resume, explicit-only recovery, and duplicate-execution protection.
 *
 * Guarantees:
 * - Maximum [TaskChainConstants.MAX_MVP_CHAIN_STEPS] (5) steps enforced on creation.
 * - Completed steps (`SUCCEEDED`) are NEVER re-executed on resume, retry, or restart recovery.
 * - Uncertain in-flight interrupted steps reject automatic `resumeRun` and require explicit
 *   `retryStep` with a fresh [ExecutionRunId] + [IdempotencyKey].
 * - Room FK order strictly honored (`ExecutionRun` upserted before referencing `TaskChainStepState`).
 * - Per-chain [Mutex] protects short state transitions only and is never held across provider I/O.
 */
class TaskChainExecutor(
    private val providerClient: VaultBackedProviderClient,
    private val resourceBudgetManager: ResourceBudgetManager,
    private val taskChainRepository: TaskChainRepository,
    private val executionRunRepository: ExecutionRunRepository,
    private val providerConfigRepository: ProviderConfigRepository,
    private val agentProfileRepository: AgentProfileRepository? = null,
    private val options: TaskChainExecutionOptions = TaskChainExecutionOptions(),
    private val clock: RuntimeClock = SystemRuntimeClock,
    private val idGenerator: IdGenerator = UuidIdGenerator
) {

    private val registryMutex = Mutex()
    private val controls = mutableMapOf<TaskChainRunId, ChainControl>()

    private val _events = MutableSharedFlow<TaskChainRuntimeEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<TaskChainRuntimeEvent> = _events.asSharedFlow()

    suspend fun createRunFromTemplate(
        templateId: TaskChainTemplateId,
        initialInput: String,
        runId: TaskChainRunId = TaskChainRunId(idGenerator.nextId("chain")),
        maxHandoffCharsOverride: Int? = null
    ): TaskChainRunState {
        require(initialInput.isNotBlank()) { "initialInput must not be blank" }
        val agentRepo = agentProfileRepository
            ?: error("AgentProfileRepository required to create TaskChain run from template")
        val template = taskChainRepository.getTemplate(templateId)
            ?: throw IllegalArgumentException("Template TaskChain '${templateId.value}' tidak ditemukan.")

        val sortedSteps = template.steps.sortedBy { it.stepOrder }
        require(sortedSteps.size in 1..TaskChainConstants.MAX_MVP_CHAIN_STEPS) {
            "TaskChain mendukung 1..${TaskChainConstants.MAX_MVP_CHAIN_STEPS} langkah, ditemukan ${sortedSteps.size}."
        }
        val definitions = sortedSteps.mapIndexed { expectedOrder, templateStep ->
            require(templateStep.stepOrder == expectedOrder) {
                "Urutan langkah template tidak berurutan pada indeks $expectedOrder"
            }
            val agent = agentRepo.getById(templateStep.agentId)
                ?: throw IllegalArgumentException("Agent '${templateStep.agentId.value}' tidak ditemukan.")
            TaskChainStepDefinition(
                stepOrder = expectedOrder,
                agentId = agent.id,
                agentNameSnapshot = agent.name,
                providerId = agent.providerId,
                modelId = agent.modelId,
                instructionTemplate = templateStep.instructionTemplate
            )
        }

        return createRun(
            runId = runId,
            templateNameSnapshot = template.name,
            initialInput = initialInput,
            steps = definitions,
            maxHandoffChars = maxHandoffCharsOverride ?: template.maxHandoffChars,
            templateId = template.id
        )
    }

    suspend fun createRun(
        templateNameSnapshot: String,
        initialInput: String,
        steps: List<TaskChainStepDefinition>,
        runId: TaskChainRunId = TaskChainRunId(idGenerator.nextId("chain")),
        maxHandoffChars: Int = TaskChainConstants.DEFAULT_MAX_HANDOFF_CHARS,
        templateId: TaskChainTemplateId? = null
    ): TaskChainRunState {
        require(steps.size in 1..TaskChainConstants.MAX_MVP_CHAIN_STEPS) {
            "TaskChain mendukung 1..${TaskChainConstants.MAX_MVP_CHAIN_STEPS} langkah, ditemukan ${steps.size}."
        }
        val stepStates = steps.map { TaskChainStepState(definition = it) }
        val state = TaskChainRunState(
            runId = runId,
            templateNameSnapshot = templateNameSnapshot,
            initialInput = initialInput,
            maxHandoffChars = maxHandoffChars,
            status = TaskChainRunStatus.PENDING,
            currentStepIndex = 0,
            steps = stepStates,
            createdAtEpochMs = clock.nowEpochMs(),
            completedAtEpochMs = null
        )
        taskChainRepository.saveRun(state, templateId = templateId)
        val control = getOrCreateControl(runId, state)
        control.mutex.withLock {
            control.publishLocked(state)
        }
        return state
    }

    suspend fun startRun(
        scope: CoroutineScope,
        runId: TaskChainRunId
    ): ActiveTaskChainExecution = withIdleChainLock(runId) { control, current ->
        val now = maxOf(clock.nowEpochMs(), current.createdAtEpochMs)
        val started = requireAllowedTransition(
            TaskChainStateMachine.transition(current, TaskChainEvent.Start(now))
        )
        taskChainRepository.saveRun(started, templateId = null)

        control.pauseRequested = false
        control.cancelRequested = false
        control.pendingTruncation = null
        control.resetCompletionDeferredLocked()
        control.publishLocked(started, isPauseDeferred = false, pendingTruncation = null, streamingText = "")

        emitEvent(TaskChainRuntimeEvent.ChainStarted(runId, started.steps.size))
        launchExecutionLoopLocked(scope, control, runId)
        control.handle
    }

    suspend fun resumeRun(
        scope: CoroutineScope,
        runId: TaskChainRunId
    ): ActiveTaskChainExecution = withIdleChainLock(runId) { control, current ->
        val now = maxOf(clock.nowEpochMs(), current.createdAtEpochMs)
        val resumed = requireAllowedTransition(
            TaskChainStateMachine.transition(current, TaskChainEvent.Resume(now))
        )
        taskChainRepository.saveRun(resumed, templateId = null)

        control.pauseRequested = false
        control.cancelRequested = false
        control.pendingTruncation = null
        control.resetCompletionDeferredLocked()
        control.publishLocked(resumed, isPauseDeferred = false, pendingTruncation = null, streamingText = "")

        emitEvent(TaskChainRuntimeEvent.Resumed(runId, resumed.currentStepIndex))
        launchExecutionLoopLocked(scope, control, runId)
        control.handle
    }

    suspend fun approveTruncation(
        scope: CoroutineScope,
        runId: TaskChainRunId,
        approvedBy: String
    ): ActiveTaskChainExecution {
        require(approvedBy.isNotBlank()) { "approvedBy must not be blank" }
        return withIdleChainLock(runId) { control, current ->
            if (current.status != TaskChainRunStatus.AWAITING_TRUNCATION_APPROVAL) {
                throw TaskChainTransitionRejectedException(
                    reason = "Chain tidak menunggu persetujuan pemotongan handoff.",
                    currentStatus = current.status
                )
            }

            val stepIdx = current.currentStepIndex
            val truncationReq = resolveTruncationRequestForStep(current, stepIdx, control)
            val confirmed = HandoffBuilder.confirmTruncation(truncationReq, approvedBy)
            val now = maxOf(clock.nowEpochMs(), current.createdAtEpochMs)

            val approvedState = requireAllowedTransition(
                TaskChainStateMachine.transition(
                    current,
                    TaskChainEvent.ApproveTruncation(
                        stepIndex = stepIdx,
                        truncatedPayload = confirmed.payload,
                        approvedBy = confirmed.approvedBy,
                        atEpochMs = now
                    )
                )
            )
            taskChainRepository.saveRun(approvedState, templateId = null)

            control.pendingTruncation = null
            control.pauseRequested = false
            control.cancelRequested = false
            control.resetCompletionDeferredLocked()
            control.publishLocked(approvedState, isPauseDeferred = false, pendingTruncation = null, streamingText = "")

            launchExecutionLoopLocked(scope, control, runId)
            control.handle
        }
    }

    suspend fun rejectTruncation(runId: TaskChainRunId): TaskChainRunState =
        withIdleChainLock(runId) { control, current ->
            val stepIdx = current.currentStepIndex
            val now = maxOf(clock.nowEpochMs(), current.createdAtEpochMs)
            val canceled = requireAllowedTransition(
                TaskChainStateMachine.transition(
                    current,
                    TaskChainEvent.RejectTruncation(stepIndex = stepIdx, atEpochMs = now)
                )
            )
            taskChainRepository.saveRun(canceled, templateId = null)
            control.pendingTruncation = null
            control.pauseRequested = false
            control.isLoopExecuting = false
            control.publishLocked(canceled, isPauseDeferred = false, pendingTruncation = null, streamingText = "")
            control.completeWithLocked(canceled)
            emitEvent(TaskChainRuntimeEvent.Canceled(runId, stepIdx))
            canceled
        }

    suspend fun retryStep(
        scope: CoroutineScope,
        runId: TaskChainRunId,
        stepIndex: Int
    ): ActiveTaskChainExecution = withIdleChainLock(runId) { control, current ->
        val newExecRunId = ExecutionRunId(idGenerator.nextId("exec_chain"))
        val retryState = requireAllowedTransition(
            TaskChainStateMachine.transition(
                current,
                TaskChainEvent.RetryStep(stepIndex = stepIndex, newExecutionRunId = newExecRunId)
            )
        )

        // Defensive fallback if an externally synthesized failed/interrupted step lacked inputPayload
        val targetStep = retryState.steps[stepIndex]
        val finalState = if (targetStep.inputPayload != null) {
            retryState
        } else {
            val rebuilt = buildHandoffForStep(retryState, stepIndex)
            val payload = when (rebuilt) {
                is HandoffResult.Ready -> rebuilt.payload
                is HandoffResult.TruncationRequired -> rebuilt.proposedTruncatedPayload
            }
            val updatedSteps = retryState.steps.mapIndexed { idx, s ->
                if (idx == stepIndex) s.copy(inputPayload = payload) else s
            }
            retryState.copy(steps = updatedSteps)
        }

        // FK order: ExecutionRun MUST exist before TaskChainRepository references it.
        val retryNow = maxOf(clock.nowEpochMs(), finalState.createdAtEpochMs)
        val newIdemKey = IdempotencyKey(idGenerator.nextId("idem_chain"))
        executionRunRepository.upsertRun(
            ExecutionRun(
                id = newExecRunId,
                kind = ExecutionKind.TASK_CHAIN_STEP,
                providerId = targetStep.definition.providerId,
                modelId = targetStep.definition.modelId,
                idempotencyKey = newIdemKey,
                status = ExecutionRunStatus.QUEUED,
                usage = TokenUsage.unavailable(),
                startedAtEpochMs = retryNow
            )
        )
        executionRunRepository.appendEvent(
            ExecutionEventRecord(
                executionRunId = newExecRunId,
                eventType = "QUEUED",
                detailSanitized = "chain=${runId.value} stepIndex=$stepIndex retry=true",
                timestampEpochMs = retryNow
            )
        )
        taskChainRepository.saveRun(finalState, templateId = null)

        control.pauseRequested = false
        control.cancelRequested = false
        control.pendingTruncation = null
        control.resetCompletionDeferredLocked()
        control.publishLocked(finalState, isPauseDeferred = false, pendingTruncation = null, streamingText = "")

        launchExecutionLoopLocked(scope, control, runId)
        control.handle
    }

    suspend fun requestPause(runId: TaskChainRunId): TaskChainPauseOutcome {
        val persisted = taskChainRepository.getRun(runId)
            ?: return TaskChainPauseOutcome.Rejected("TaskChain tidak ditemukan", TaskChainRunStatus.FAILED)
        val control = getOrCreateControl(runId, persisted)

        return control.mutex.withLock {
            val current = taskChainRepository.getRun(runId)
                ?: return@withLock TaskChainPauseOutcome.Rejected(
                    "TaskChain tidak ditemukan",
                    TaskChainRunStatus.FAILED
                )
            val now = maxOf(clock.nowEpochMs(), current.createdAtEpochMs)
            when (val res = TaskChainStateMachine.transition(current, TaskChainEvent.Pause(now))) {
                is TaskChainTransitionResult.Allowed -> {
                    taskChainRepository.saveRun(res.state, templateId = null)
                    control.pauseRequested = false
                    control.isLoopExecuting = false
                    control.publishLocked(res.state, isPauseDeferred = false)
                    control.completeWithLocked(res.state)
                    emitEvent(TaskChainRuntimeEvent.Paused(runId, res.state.currentStepIndex))
                    TaskChainPauseOutcome.PausedImmediately(res.state)
                }
                is TaskChainTransitionResult.Rejected -> {
                    val activeStep = current.steps.getOrNull(current.currentStepIndex)
                    if (current.status == TaskChainRunStatus.RUNNING &&
                        activeStep?.status == TaskChainStepStatus.RUNNING &&
                        control.isLoopExecuting
                    ) {
                        control.pauseRequested = true
                        control.publishLocked(current, isPauseDeferred = true)
                        emitEvent(TaskChainRuntimeEvent.PauseDeferred(runId, current.currentStepIndex))
                        TaskChainPauseOutcome.PauseDeferredAfterCurrentStep(current)
                    } else {
                        TaskChainPauseOutcome.Rejected(res.reason, res.currentStatus)
                    }
                }
            }
        }
    }

    suspend fun cancelRun(runId: TaskChainRunId): TaskChainRunState? {
        val persisted = taskChainRepository.getRun(runId) ?: return null
        val control = getOrCreateControl(runId, persisted)

        var runningJob: Job? = null
        var immediateResult: TaskChainRunState? = null
        var shouldEvict = false

        control.mutex.withLock {
            control.cancelRequested = true
            val current = taskChainRepository.getRun(runId) ?: return null
            val active = control.activeJob
            if (active != null && active.isActive) {
                runningJob = active
                control.currentStepJob?.cancel()
                active.cancel()
            } else {
                val now = maxOf(clock.nowEpochMs(), current.createdAtEpochMs)
                when (val res = TaskChainStateMachine.transition(current, TaskChainEvent.Cancel(now))) {
                    is TaskChainTransitionResult.Allowed -> {
                        val activeStep = current.steps.getOrNull(current.currentStepIndex)
                        cancelInFlightExecutionRunIfNeeded(activeStep?.executionRunId, now)
                        taskChainRepository.saveRun(res.state, templateId = null)
                        control.pendingTruncation = null
                        control.pauseRequested = false
                        control.isLoopExecuting = false
                        control.publishLocked(res.state, isPauseDeferred = false, pendingTruncation = null)
                        control.completeWithLocked(res.state)
                        emitEvent(TaskChainRuntimeEvent.Canceled(runId, current.currentStepIndex))
                        immediateResult = res.state
                        shouldEvict = true
                    }
                    is TaskChainTransitionResult.Rejected -> {
                        immediateResult = current
                    }
                }
            }
        }

        // Suspend cleanly outside mutex so activeJob's NonCancellable cleanup (or pre-try cancel fallback) can run
        if (runningJob != null) {
            runningJob!!.join()
            var postCancelResult: TaskChainRunState? = null
            var evictAfterJoin = false
            control.mutex.withLock {
                if (control.activeJob === runningJob) {
                    control.isLoopExecuting = false
                    control.activeJob = null
                }
                val latest = taskChainRepository.getRun(runId)
                if (latest != null && (
                        latest.status == TaskChainRunStatus.RUNNING ||
                            latest.status == TaskChainRunStatus.PENDING ||
                            latest.status == TaskChainRunStatus.PAUSED ||
                            latest.status == TaskChainRunStatus.AWAITING_TRUNCATION_APPROVAL
                        )
                ) {
                    finalizeCanceledLocked(control, runId)
                    postCancelResult = taskChainRepository.getRun(runId)
                    evictAfterJoin = true
                } else {
                    postCancelResult = latest
                }
            }
            if (evictAfterJoin) {
                evictControlIfMatch(runId, control)
            }
            return postCancelResult
        }
        if (shouldEvict) {
            evictControlIfMatch(runId, control)
        }
        return immediateResult
    }

    suspend fun observeRunSnapshot(runId: TaskChainRunId): StateFlow<TaskChainExecutionSnapshot>? {
        val existing = registryMutex.withLock { controls[runId] }
        if (existing != null) return existing.snapshotFlow
        val persisted = taskChainRepository.getRun(runId) ?: return null
        return getOrCreateControl(runId, persisted).snapshotFlow
    }

    private fun launchExecutionLoopLocked(
        scope: CoroutineScope,
        control: ChainControl,
        runId: TaskChainRunId
    ) {
        control.isLoopExecuting = true
        control.activeJob = scope.launch {
            val selfJob = currentCoroutineContext()[Job]
            try {
                supervisorScope {
                    executeChainLoop(control, runId)
                }
            } catch (ex: CancellationException) {
                withContext(NonCancellable) {
                    finalizeCanceledUnderLock(control, runId)
                }
                throw ex
            } finally {
                withContext(NonCancellable) {
                    val shouldEvict = control.mutex.withLock {
                        if (control.activeJob === selfJob) {
                            control.isLoopExecuting = false
                            control.activeJob = null
                        }
                        val status = control.snapshotFlow.value.runState.status
                        control.activeJob == null && (
                            status == TaskChainRunStatus.COMPLETED ||
                                status == TaskChainRunStatus.CANCELED
                            )
                    }
                    if (shouldEvict) {
                        evictControlIfMatch(runId, control)
                    }
                }
            }
        }
    }

    private suspend fun executeChainLoop(
        control: ChainControl,
        runId: TaskChainRunId
    ) {
        while (true) {
            val stepPlan: StepExecutionPlan? = control.mutex.withLock {
                if (control.cancelRequested) {
                    finalizeCanceledLocked(control, runId)
                    return@withLock null
                }

                val current = taskChainRepository.getRun(runId)
                    ?: throw IllegalStateException("TaskChain '${runId.value}' menghilang selama eksekusi.")

                if (current.status != TaskChainRunStatus.RUNNING) {
                    control.isLoopExecuting = false
                    control.completeWithLocked(current)
                    return@withLock null
                }

                // Deferred pause check right before starting the next step (never inside active step)
                if (control.pauseRequested) {
                    val activeStep = current.steps.getOrNull(current.currentStepIndex)
                    if (activeStep == null || activeStep.status == TaskChainStepStatus.PENDING) {
                        val pauseNow = maxOf(clock.nowEpochMs(), current.createdAtEpochMs)
                        val pausedRes = TaskChainStateMachine.transition(current, TaskChainEvent.Pause(pauseNow))
                        if (pausedRes is TaskChainTransitionResult.Allowed) {
                            taskChainRepository.saveRun(pausedRes.state, templateId = null)
                            control.pauseRequested = false
                            control.isLoopExecuting = false
                            control.publishLocked(pausedRes.state, isPauseDeferred = false)
                            control.completeWithLocked(pausedRes.state)
                            emitEvent(TaskChainRuntimeEvent.Paused(runId, pausedRes.state.currentStepIndex))
                            return@withLock null
                        }
                    }
                }

                val stepIndex = current.currentStepIndex
                val step = current.steps[stepIndex]

                // Critical idempotency & durability guard: SUCCEEDED step must NEVER re-run
                if (step.status == TaskChainStepStatus.SUCCEEDED) {
                    control.isLoopExecuting = false
                    throw IllegalStateException(
                        "Invariant violation: step $stepIndex already SUCCEEDED for chain ${runId.value}"
                    )
                }

                when (step.status) {
                    TaskChainStepStatus.PENDING -> preparePendingStepLocked(control, current, stepIndex)
                    TaskChainStepStatus.RUNNING -> prepareResumedRetryStepLocked(control, current, stepIndex)
                    else -> {
                        control.isLoopExecuting = false
                        throw IllegalStateException(
                            "Cannot execute step $stepIndex in unexpected status ${step.status}"
                        )
                    }
                }
            }

            if (stepPlan == null) {
                return
            }

            val shouldContinue = executeSingleStep(control, stepPlan)
            if (!shouldContinue) {
                control.mutex.withLock {
                    control.isLoopExecuting = false
                }
                return
            }
        }
    }

    private suspend fun preparePendingStepLocked(
        control: ChainControl,
        current: TaskChainRunState,
        stepIndex: Int
    ): StepExecutionPlan? {
        val step = current.steps[stepIndex]

        val resolvedPayload: String = if (
            step.wasTruncated &&
            step.truncationApprovedByUser != null &&
            !step.inputPayload.isNullOrBlank()
        ) {
            step.inputPayload!!
        } else {
            when (val handoff = buildHandoffForStep(current, stepIndex)) {
                is HandoffResult.Ready -> handoff.payload
                is HandoffResult.TruncationRequired -> {
                    val reqState = requireAllowedTransition(
                        TaskChainStateMachine.transition(
                            current,
                            TaskChainEvent.RequestTruncationApproval(stepIndex, handoff.originalLength)
                        )
                    )
                    taskChainRepository.saveRun(reqState, templateId = null)
                    control.pendingTruncation = PendingTruncationState(stepIndex, handoff)
                    control.isLoopExecuting = false
                    control.publishLocked(
                        state = reqState,
                        isPauseDeferred = false,
                        pendingTruncation = handoff
                    )
                    emitEvent(
                        TaskChainRuntimeEvent.TruncationApprovalRequired(
                            runId = current.runId,
                            stepIndex = stepIndex,
                            truncation = handoff
                        )
                    )
                    control.completeWithLocked(reqState)
                    return null
                }
            }
        }

        val execRunId = ExecutionRunId(idGenerator.nextId("exec_chain"))
        val idemKey = IdempotencyKey(idGenerator.nextId("idem_chain"))
        val now = maxOf(clock.nowEpochMs(), current.createdAtEpochMs)

        // Room FK order: ExecutionRun MUST be persisted BEFORE TaskChainRunState references execRunId
        executionRunRepository.upsertRun(
            ExecutionRun(
                id = execRunId,
                kind = ExecutionKind.TASK_CHAIN_STEP,
                providerId = step.definition.providerId,
                modelId = step.definition.modelId,
                idempotencyKey = idemKey,
                status = ExecutionRunStatus.QUEUED,
                usage = TokenUsage.unavailable(),
                startedAtEpochMs = now
            )
        )
        executionRunRepository.appendEvent(
            ExecutionEventRecord(
                executionRunId = execRunId,
                eventType = "QUEUED",
                detailSanitized = "chain=${current.runId.value} stepIndex=$stepIndex",
                timestampEpochMs = now
            )
        )

        val startedState = requireAllowedTransition(
            TaskChainStateMachine.transition(
                current,
                TaskChainEvent.StepStarted(
                    stepIndex = stepIndex,
                    inputPayload = resolvedPayload,
                    executionRunId = execRunId
                )
            )
        )
        taskChainRepository.saveRun(startedState, templateId = null)
        control.publishLocked(startedState, streamingText = "")
        emitEvent(TaskChainRuntimeEvent.StepStarted(current.runId, stepIndex, execRunId))

        return StepExecutionPlan(
            runId = current.runId,
            chainCreatedAtEpochMs = startedState.createdAtEpochMs,
            stepIndex = stepIndex,
            definition = step.definition,
            inputPayload = resolvedPayload,
            executionRunId = execRunId,
            idempotencyKey = idemKey,
            execStartedAtEpochMs = now
        )
    }

    private suspend fun prepareResumedRetryStepLocked(
        control: ChainControl,
        current: TaskChainRunState,
        stepIndex: Int
    ): StepExecutionPlan? {
        val step = current.steps[stepIndex]
        val execRunId = step.executionRunId
            ?: throw IllegalStateException("Retry step $stepIndex missing executionRunId")
        val inputPayload = step.inputPayload ?: run {
            when (val handoff = buildHandoffForStep(current, stepIndex)) {
                is HandoffResult.Ready -> handoff.payload
                is HandoffResult.TruncationRequired -> handoff.proposedTruncatedPayload
            }
        }
        val existingExec = executionRunRepository.getById(execRunId)
        val startedAt = existingExec?.startedAtEpochMs ?: maxOf(clock.nowEpochMs(), current.createdAtEpochMs)
        val idemKey = existingExec?.idempotencyKey ?: IdempotencyKey(idGenerator.nextId("idem_chain"))

        if (existingExec == null) {
            executionRunRepository.upsertRun(
                ExecutionRun(
                    id = execRunId,
                    kind = ExecutionKind.TASK_CHAIN_STEP,
                    providerId = step.definition.providerId,
                    modelId = step.definition.modelId,
                    idempotencyKey = idemKey,
                    status = ExecutionRunStatus.QUEUED,
                    usage = TokenUsage.unavailable(),
                    startedAtEpochMs = startedAt
                )
            )
        }

        control.publishLocked(current, streamingText = "")
        emitEvent(TaskChainRuntimeEvent.StepStarted(current.runId, stepIndex, execRunId))

        return StepExecutionPlan(
            runId = current.runId,
            chainCreatedAtEpochMs = current.createdAtEpochMs,
            stepIndex = stepIndex,
            definition = step.definition,
            inputPayload = inputPayload,
            executionRunId = execRunId,
            idempotencyKey = idemKey,
            execStartedAtEpochMs = startedAt
        )
    }

    private suspend fun executeSingleStep(
        control: ChainControl,
        plan: StepExecutionPlan
    ): Boolean {
        val providerConfig = providerConfigRepository.getById(plan.definition.providerId)
        if (providerConfig == null) {
            markExecutionRunRunningIfQueued(plan)
            val missingErr = NormalizedProviderError(
                category = ProviderErrorCategory.INVALID_REQUEST,
                providerErrorCode = "PROVIDER_CONFIG_NOT_FOUND",
                sanitizedMessage = "Konfigurasi provider '${plan.definition.providerId.value}' tidak ditemukan.",
                retryable = false,
                recoveryHint = "Periksa konfigurasi provider pada pengaturan."
            )
            persistStepFailure(control, plan, missingErr, TokenUsage.unavailable())
            return false
        }

        val agentProfile = agentProfileRepository?.getById(plan.definition.agentId)
        var permit: SlotPermit? = null
        val stepJob = currentCoroutineContext()[Job]
        control.mutex.withLock {
            control.currentStepJob = stepJob
        }

        val outputAccum = BoundedTextAccumulator(options.maxPersistedStepOutputChars)
        var latestUsage = TokenUsage.unavailable()
        var hasReceivedOutput = false
        var terminalPersisted = false

        try {
            permit = try {
                resourceBudgetManager.acquire()
            } catch (ex: ResourceQueueFullException) {
                markExecutionRunRunningIfQueued(plan)
                val queueErr = NormalizedProviderError(
                    category = ProviderErrorCategory.RATE_LIMITED,
                    providerErrorCode = "RUNTIME_QUEUE_FULL",
                    sanitizedMessage = RedactionPolicy.redact(ex.message ?: "Antrean eksekusi penuh."),
                    retryable = true,
                    recoveryHint = "Tunggu hingga eksekusi lain selesai lalu coba ulang langkah."
                )
                persistStepFailure(control, plan, queueErr, latestUsage)
                terminalPersisted = true
                return false
            }

            if (control.cancelRequested) {
                throw CancellationException("TaskChain canceled prior to provider call")
            }

            val runningNow = maxOf(clock.nowEpochMs(), plan.execStartedAtEpochMs)
            var currentExec = ExecutionRun(
                id = plan.executionRunId,
                kind = ExecutionKind.TASK_CHAIN_STEP,
                providerId = providerConfig.id,
                modelId = plan.definition.modelId,
                idempotencyKey = plan.idempotencyKey,
                status = ExecutionRunStatus.RUNNING,
                usage = TokenUsage.unavailable(),
                startedAtEpochMs = plan.execStartedAtEpochMs
            )
            executionRunRepository.upsertRun(currentExec)
            executionRunRepository.appendEvent(
                ExecutionEventRecord(
                    executionRunId = plan.executionRunId,
                    eventType = "RUNNING",
                    detailSanitized = "chain=${plan.runId.value} stepIndex=${plan.stepIndex}",
                    timestampEpochMs = runningNow
                )
            )

            val genRequest = GenerationRequest(
                idempotencyKey = plan.idempotencyKey,
                modelId = plan.definition.modelId,
                messages = listOf(ChatMessage(MessageRole.USER, plan.inputPayload)),
                systemPrompt = agentProfile?.systemPrompt,
                temperature = agentProfile?.temperature,
                maxOutputTokens = agentProfile?.maxOutputTokens,
                stream = options.streamSteps
            )

            var attempt = 1
            while (attempt <= options.retryPolicy.maxAttempts) {
                var retryErr: NormalizedProviderError? = null
                var attemptDone = false

                providerClient.streamChat(providerConfig, genRequest).collect { ev ->
                    when (ev) {
                        is StreamEvent.Started -> Unit
                        is StreamEvent.TextDelta -> {
                            if (ev.text.isNotEmpty()) {
                                if (!hasReceivedOutput && currentExec.status == ExecutionRunStatus.RUNNING) {
                                    currentExec = currentExec.copy(status = ExecutionRunStatus.STREAMING)
                                    executionRunRepository.upsertRun(currentExec)
                                }
                                hasReceivedOutput = true
                                outputAccum.append(ev.text)
                                control.publishStreamingTextIfMatch(plan.runId, outputAccum.snapshot())
                                emitEvent(
                                    TaskChainRuntimeEvent.StepTextDelta(
                                        runId = plan.runId,
                                        stepIndex = plan.stepIndex,
                                        delta = ev.text
                                    )
                                )
                            }
                        }
                        is StreamEvent.ReasoningDelta -> {
                            if (ev.text.isNotEmpty()) {
                                hasReceivedOutput = true
                            }
                        }
                        is StreamEvent.UsageReported -> {
                            latestUsage = ev.usage
                        }
                        is StreamEvent.Completed -> {
                            latestUsage = ev.usage
                            val completedAt = maxOf(clock.nowEpochMs(), plan.execStartedAtEpochMs, plan.chainCreatedAtEpochMs)
                            val latencyMs = (completedAt - plan.execStartedAtEpochMs).coerceAtLeast(0L)
                            val finalOutput = outputAccum.snapshot()

                            withContext(NonCancellable) {
                                executionRunRepository.upsertRun(
                                    currentExec.copy(
                                        status = ExecutionRunStatus.SUCCEEDED,
                                        latencyMs = latencyMs,
                                        usage = latestUsage,
                                        error = null,
                                        endedAtEpochMs = completedAt
                                    )
                                )
                                executionRunRepository.appendEvent(
                                    ExecutionEventRecord(
                                        executionRunId = plan.executionRunId,
                                        eventType = "SUCCEEDED",
                                        detailSanitized = "chain=${plan.runId.value} stepIndex=${plan.stepIndex} chars=${finalOutput.length}",
                                        timestampEpochMs = completedAt
                                    )
                                )

                                persistStepSuccess(control, plan, finalOutput, completedAt)
                                terminalPersisted = true
                            }
                            attemptDone = true
                        }
                        is StreamEvent.Failed -> {
                            val sanitized = ev.error.sanitize()
                            if (options.retryPolicy.shouldRetry(sanitized, attempt, hasReceivedOutput)) {
                                retryErr = sanitized
                            } else {
                                persistStepFailure(control, plan, sanitized, latestUsage)
                                terminalPersisted = true
                                attemptDone = true
                            }
                        }
                    }
                }

                if (attemptDone) {
                    return terminalPersisted && isChainStillRunning(control, plan.runId)
                }

                val pendingRetry = retryErr
                if (pendingRetry != null) {
                    val delayMs = options.retryPolicy.computeBackoffMs(pendingRetry, attempt)
                    val retryTs = maxOf(clock.nowEpochMs(), plan.execStartedAtEpochMs)
                    executionRunRepository.appendEvent(
                        ExecutionEventRecord(
                            executionRunId = plan.executionRunId,
                            eventType = "RETRY_SCHEDULED",
                            detailSanitized = "stepIndex=${plan.stepIndex} nextAttempt=${attempt + 1} delayMs=$delayMs category=${pendingRetry.category}",
                            timestampEpochMs = retryTs
                        )
                    )
                    emitEvent(
                        TaskChainRuntimeEvent.StepRetrying(
                            runId = plan.runId,
                            stepIndex = plan.stepIndex,
                            nextAttempt = attempt + 1,
                            delayMs = delayMs,
                            error = pendingRetry
                        )
                    )
                    if (delayMs > 0L) delay(delayMs)
                    attempt++
                    continue
                }

                val incompleteErr = NormalizedProviderError(
                    category = ProviderErrorCategory.PARSE_ERROR,
                    providerErrorCode = "INCOMPLETE_PROVIDER_FLOW",
                    sanitizedMessage = "Stream langkah berakhir tanpa status selesai atau gagal.",
                    retryable = false,
                    recoveryHint = "Coba ulangi langkah ini."
                )
                persistStepFailure(control, plan, incompleteErr, latestUsage)
                terminalPersisted = true
                return false
            }

            return false
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Throwable) {
            if (!terminalPersisted) {
                val unexpected = NormalizedProviderError(
                    category = ProviderErrorCategory.UNKNOWN,
                    providerErrorCode = "UNEXPECTED_RUNTIME_ERROR",
                    sanitizedMessage = RedactionPolicy.redact(
                        "${ex::class.simpleName ?: "Exception"}: ${ex.message ?: "Terjadi kesalahan runtime tak terduga."}"
                    ),
                    retryable = false,
                    recoveryHint = "Periksa log diagnostik ter-redaksi lalu ulangi langkah."
                )
                persistStepFailure(control, plan, unexpected, latestUsage)
            }
            return false
        } finally {
            outputAccum.clear()
            withContext(NonCancellable) {
                control.mutex.withLock {
                    if (control.currentStepJob === stepJob) {
                        control.currentStepJob = null
                    }
                }
                permit?.release()
            }
        }
    }

    private suspend fun markExecutionRunRunningIfQueued(plan: StepExecutionPlan) {
        val existing = executionRunRepository.getById(plan.executionRunId) ?: return
        if (existing.status == ExecutionRunStatus.QUEUED) {
            executionRunRepository.upsertRun(existing.copy(status = ExecutionRunStatus.RUNNING))
        }
    }

    private suspend fun persistStepSuccess(
        control: ChainControl,
        plan: StepExecutionPlan,
        outputText: String,
        completedAt: Long
    ): Boolean {
        val nextState = control.mutex.withLock {
            val current = taskChainRepository.getRun(plan.runId)
                ?: throw IllegalStateException("TaskChain '${plan.runId.value}' menghilang saat menyimpan langkah.")
            val transitioned = requireAllowedTransition(
                TaskChainStateMachine.transition(
                    current,
                    TaskChainEvent.StepSucceeded(
                        stepIndex = plan.stepIndex,
                        outputText = outputText,
                        atEpochMs = maxOf(completedAt, current.createdAtEpochMs)
                    )
                )
            )
            taskChainRepository.saveRun(transitioned, templateId = null)
            if (transitioned.status == TaskChainRunStatus.COMPLETED) {
                control.isLoopExecuting = false
                control.publishLocked(transitioned, isPauseDeferred = false, streamingText = "")
                control.completeWithLocked(transitioned)
            } else {
                control.publishLocked(transitioned, streamingText = "")
            }
            transitioned
        }

        emitEvent(TaskChainRuntimeEvent.StepCompleted(plan.runId, plan.stepIndex, plan.executionRunId))
        if (nextState.status == TaskChainRunStatus.COMPLETED) {
            emitEvent(TaskChainRuntimeEvent.Completed(plan.runId))
            return true
        }
        return false
    }

    private suspend fun persistStepFailure(
        control: ChainControl,
        plan: StepExecutionPlan,
        error: NormalizedProviderError,
        latestUsage: TokenUsage
    ) {
        val safeError = error.sanitize()
        withContext(NonCancellable) {
            val failedAt = maxOf(clock.nowEpochMs(), plan.execStartedAtEpochMs, plan.chainCreatedAtEpochMs)
            val latencyMs = (failedAt - plan.execStartedAtEpochMs).coerceAtLeast(0L)

            executionRunRepository.upsertRun(
                ExecutionRun(
                    id = plan.executionRunId,
                    kind = ExecutionKind.TASK_CHAIN_STEP,
                    providerId = plan.definition.providerId,
                    modelId = plan.definition.modelId,
                    idempotencyKey = plan.idempotencyKey,
                    status = ExecutionRunStatus.FAILED,
                    latencyMs = latencyMs,
                    usage = latestUsage,
                    error = safeError,
                    startedAtEpochMs = plan.execStartedAtEpochMs,
                    endedAtEpochMs = failedAt
                )
            )
            executionRunRepository.appendEvent(
                ExecutionEventRecord(
                    executionRunId = plan.executionRunId,
                    eventType = "FAILED",
                    detailSanitized = "chain=${plan.runId.value} stepIndex=${plan.stepIndex} category=${safeError.category}",
                    timestampEpochMs = failedAt
                )
            )

            control.mutex.withLock {
                val current = taskChainRepository.getRun(plan.runId) ?: return@withLock
                val res = TaskChainStateMachine.transition(
                    current,
                    TaskChainEvent.StepFailed(
                        stepIndex = plan.stepIndex,
                        error = safeError,
                        atEpochMs = maxOf(failedAt, current.createdAtEpochMs)
                    )
                )
                if (res is TaskChainTransitionResult.Allowed) {
                    taskChainRepository.saveRun(res.state, templateId = null)
                    control.isLoopExecuting = false
                    control.pauseRequested = false
                    control.publishLocked(res.state, isPauseDeferred = false, streamingText = "")
                    control.completeWithLocked(res.state)
                }
            }
        }
        emitEvent(TaskChainRuntimeEvent.StepFailed(plan.runId, plan.stepIndex, safeError))
    }

    private suspend fun isChainStillRunning(control: ChainControl, runId: TaskChainRunId): Boolean =
        control.mutex.withLock {
            taskChainRepository.getRun(runId)?.status == TaskChainRunStatus.RUNNING
        }

    private suspend fun finalizeCanceledUnderLock(control: ChainControl, runId: TaskChainRunId) {
        control.mutex.withLock {
            finalizeCanceledLocked(control, runId)
        }
    }

    private suspend fun finalizeCanceledLocked(control: ChainControl, runId: TaskChainRunId) {
        val current = taskChainRepository.getRun(runId) ?: return
        val activeStep = current.steps.getOrNull(current.currentStepIndex)
        val now = maxOf(clock.nowEpochMs(), current.createdAtEpochMs)

        cancelInFlightExecutionRunIfNeeded(activeStep?.executionRunId, now)

        val res = TaskChainStateMachine.transition(current, TaskChainEvent.Cancel(now))
        if (res is TaskChainTransitionResult.Allowed) {
            taskChainRepository.saveRun(res.state, templateId = null)
            control.pendingTruncation = null
            control.pauseRequested = false
            control.isLoopExecuting = false
            control.publishLocked(res.state, isPauseDeferred = false, pendingTruncation = null, streamingText = "")
            control.completeWithLocked(res.state)
            emitEvent(TaskChainRuntimeEvent.Canceled(runId, current.currentStepIndex))
        } else {
            control.isLoopExecuting = false
            control.completeWithLocked(current)
        }
    }

    private suspend fun cancelInFlightExecutionRunIfNeeded(
        execRunId: ExecutionRunId?,
        canceledAtEpochMs: Long
    ) {
        if (execRunId == null) return
        val existing = executionRunRepository.getById(execRunId) ?: return
        if (existing.status == ExecutionRunStatus.QUEUED ||
            existing.status == ExecutionRunStatus.RUNNING ||
            existing.status == ExecutionRunStatus.STREAMING
        ) {
            val endTs = maxOf(canceledAtEpochMs, existing.startedAtEpochMs)
            val latencyMs = (endTs - existing.startedAtEpochMs).coerceAtLeast(0L)
            executionRunRepository.upsertRun(
                existing.copy(
                    status = ExecutionRunStatus.CANCELED,
                    latencyMs = latencyMs,
                    endedAtEpochMs = endTs
                )
            )
            executionRunRepository.appendEvent(
                ExecutionEventRecord(
                    executionRunId = execRunId,
                    eventType = "CANCELED",
                    detailSanitized = "TaskChain step canceled",
                    timestampEpochMs = endTs
                )
            )
        }
    }

    private fun resolveTruncationRequestForStep(
        state: TaskChainRunState,
        stepIndex: Int,
        control: ChainControl
    ): HandoffResult.TruncationRequired {
        val inMemory = control.pendingTruncation
        if (inMemory != null && inMemory.stepIndex == stepIndex) {
            return inMemory.request
        }
        return when (val rebuilt = buildHandoffForStep(state, stepIndex)) {
            is HandoffResult.TruncationRequired -> rebuilt
            is HandoffResult.Ready -> {
                throw IllegalStateException(
                    "Persisted handoff step $stepIndex no longer exceeds maxHandoffChars=${state.maxHandoffChars}"
                )
            }
        }
    }

    private fun buildHandoffForStep(
        state: TaskChainRunState,
        stepIndex: Int
    ): HandoffResult {
        val step = state.steps[stepIndex]
        val prevOutput = if (stepIndex == 0) {
            null
        } else {
            val prev = state.steps[stepIndex - 1]
            require(prev.status == TaskChainStepStatus.SUCCEEDED && prev.outputText != null) {
                "Langkah ${stepIndex - 1} belum selesai atau tidak memiliki output."
            }
            prev.outputText
        }
        return HandoffBuilder.build(
            stepOrder = stepIndex,
            instructionTemplate = step.definition.instructionTemplate,
            initialInput = state.initialInput,
            previousOutput = prevOutput,
            maxHandoffChars = state.maxHandoffChars
        )
    }

    private fun NormalizedProviderError.sanitize(): NormalizedProviderError =
        copy(
            sanitizedMessage = RedactionPolicy.redact(sanitizedMessage),
            recoveryHint = RedactionPolicy.redact(recoveryHint)
        )

    private fun requireAllowedTransition(result: TaskChainTransitionResult): TaskChainRunState =
        when (result) {
            is TaskChainTransitionResult.Allowed -> result.state
            is TaskChainTransitionResult.Rejected -> {
                throw TaskChainTransitionRejectedException(result.reason, result.currentStatus)
            }
        }

    private suspend fun <T> withIdleChainLock(
        runId: TaskChainRunId,
        block: suspend (ChainControl, TaskChainRunState) -> T
    ): T {
        while (true) {
            val persisted = taskChainRepository.getRun(runId)
                ?: throw IllegalArgumentException("TaskChainRun '${runId.value}' tidak ditemukan.")
            val control = getOrCreateControl(runId, persisted)
            val jobToDrain: Job? = control.mutex.withLock {
                if (control.isLoopExecuting) {
                    throw IllegalStateException("TaskChain '${runId.value}' sedang aktif berjalan.")
                }
                val prev = control.activeJob
                if (prev != null && prev.isActive) {
                    prev
                } else {
                    val current = taskChainRepository.getRun(runId)
                        ?: throw IllegalArgumentException("TaskChainRun '${runId.value}' tidak ditemukan.")
                    return block(control, current)
                }
            }
            jobToDrain?.join()
        }
    }

    private suspend fun getOrCreateControl(
        runId: TaskChainRunId,
        initialState: TaskChainRunState
    ): ChainControl = registryMutex.withLock {
        controls.getOrPut(runId) { ChainControl(this, initialState) }
    }

    private suspend fun evictControlIfMatch(runId: TaskChainRunId, control: ChainControl) {
        registryMutex.withLock {
            if (controls[runId] === control) {
                controls.remove(runId)
            }
        }
    }

    private fun emitEvent(event: TaskChainRuntimeEvent) {
        _events.tryEmit(event)
    }

    private data class PendingTruncationState(
        val stepIndex: Int,
        val request: HandoffResult.TruncationRequired
    )

    private data class StepExecutionPlan(
        val runId: TaskChainRunId,
        val chainCreatedAtEpochMs: Long,
        val stepIndex: Int,
        val definition: TaskChainStepDefinition,
        val inputPayload: String,
        val executionRunId: ExecutionRunId,
        val idempotencyKey: IdempotencyKey,
        val execStartedAtEpochMs: Long
    )

    private class ChainControl(
        private val executor: TaskChainExecutor,
        initialState: TaskChainRunState
    ) {
        val mutex = Mutex()
        var activeJob: Job? = null
        var currentStepJob: Job? = null
        var isLoopExecuting: Boolean = false
        var pauseRequested: Boolean = false
        @Volatile
        var cancelRequested: Boolean = false
        var pendingTruncation: PendingTruncationState? = null
        private var completionDeferred: CompletableDeferred<TaskChainRunState> = CompletableDeferred()

        private val _snapshotFlow = MutableStateFlow(
            TaskChainExecutionSnapshot(runState = initialState)
        )
        val snapshotFlow: StateFlow<TaskChainExecutionSnapshot> = _snapshotFlow.asStateFlow()

        val handle: ActiveTaskChainExecution = object : ActiveTaskChainExecution {
            override val runId: TaskChainRunId = initialState.runId
            override val state: StateFlow<TaskChainExecutionSnapshot> = snapshotFlow
            override suspend fun requestPause(): TaskChainPauseOutcome = executor.requestPause(runId)
            override suspend fun cancel(): TaskChainRunState? = executor.cancelRun(runId)
            override suspend fun awaitCompletion(): TaskChainRunState = awaitTerminalOrStop()
        }

        fun resetCompletionDeferredLocked() {
            if (completionDeferred.isCompleted) {
                completionDeferred = CompletableDeferred()
            }
        }

        fun completeWithLocked(state: TaskChainRunState) {
            if (!completionDeferred.isCompleted) {
                completionDeferred.complete(state)
            }
        }

        fun publishLocked(
            state: TaskChainRunState,
            isPauseDeferred: Boolean = pauseRequested,
            pendingTruncation: HandoffResult.TruncationRequired? = this.pendingTruncation?.request,
            streamingText: String = _snapshotFlow.value.activeStepStreamingText
        ) {
            _snapshotFlow.value = TaskChainExecutionSnapshot(
                runState = state,
                pendingTruncation = pendingTruncation,
                isPauseDeferred = isPauseDeferred,
                activeStepStreamingText = streamingText
            )
        }

        fun publishStreamingTextIfMatch(runId: TaskChainRunId, text: String) {
            _snapshotFlow.update { cur ->
                if (cur.runState.runId == runId) {
                    cur.copy(activeStepStreamingText = text)
                } else {
                    cur
                }
            }
        }

        suspend fun awaitTerminalOrStop(): TaskChainRunState {
            val deferred = mutex.withLock { completionDeferred }
            val job = mutex.withLock { activeJob }
            job?.join()
            return if (deferred.isCompleted) {
                deferred.await()
            } else {
                snapshotFlow.value.runState
            }
        }
    }
}
