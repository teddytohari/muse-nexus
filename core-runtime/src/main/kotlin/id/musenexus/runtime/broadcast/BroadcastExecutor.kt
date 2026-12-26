package id.musenexus.runtime.broadcast

import id.musenexus.domain.model.AgentId
import id.musenexus.domain.model.BroadcastItem
import id.musenexus.domain.model.BroadcastItemStatus
import id.musenexus.domain.model.BroadcastRun
import id.musenexus.domain.model.BroadcastRunId
import id.musenexus.domain.model.BroadcastRunStatus
import id.musenexus.domain.model.ChatMessage
import id.musenexus.domain.model.ExecutionKind
import id.musenexus.domain.model.ExecutionRunId
import id.musenexus.domain.model.IdempotencyKey
import id.musenexus.domain.model.MessageRole
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.TokenUsage
import id.musenexus.domain.provider.GenerationRequest
import id.musenexus.domain.provider.NormalizedProviderError
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.provider.ProviderErrorCategory
import id.musenexus.domain.provider.StreamEvent
import id.musenexus.domain.repository.BroadcastRepository
import id.musenexus.domain.repository.ExecutionEventRecord
import id.musenexus.domain.repository.ExecutionRunRepository
import id.musenexus.domain.resource.ResourceBudgetConfig
import id.musenexus.domain.security.RedactionPolicy
import id.musenexus.adapters.VaultBackedProviderClient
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
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class BroadcastTarget(
    val targetId: String,
    val agentId: AgentId,
    val providerConfig: ProviderConfig,
    val modelId: ModelId,
    val systemPrompt: String? = null,
    val temperature: Double? = null,
    val maxOutputTokens: Int? = null,
    val stream: Boolean = true
) {
    init {
        require(targetId.isNotBlank()) { "targetId must not be blank" }
    }
}

data class BroadcastRequest(
    val broadcastRunId: BroadcastRunId,
    val prompt: String,
    val targets: List<BroadcastTarget>,
    val maxConcurrency: Int = ResourceBudgetConfig.DEFAULT_CONCURRENCY,
    val retryPolicy: RetryPolicy = RetryPolicy.NO_RETRY
) {
    init {
        require(prompt.isNotBlank()) { "Broadcast prompt must not be blank" }
        require(targets.isNotEmpty()) { "Broadcast targets must not be empty" }
        require(targets.distinctBy { it.targetId }.size == targets.size) {
            "Broadcast targetId values must be unique"
        }
        require(maxConcurrency in ResourceBudgetConfig.MIN_CONCURRENCY..ResourceBudgetConfig.MAX_CONCURRENCY) {
            "maxConcurrency must be within ${ResourceBudgetConfig.MIN_CONCURRENCY}..${ResourceBudgetConfig.MAX_CONCURRENCY}"
        }
    }
}

data class BroadcastTargetSnapshot(
    val targetId: String,
    val agentId: AgentId,
    val providerId: String,
    val modelId: String,
    val sortOrder: Int,
    val executionRunId: ExecutionRunId? = null,
    val status: BroadcastItemStatus = BroadcastItemStatus.QUEUED,
    val outputText: String = "",
    val reasoningText: String = "",
    val usage: TokenUsage = TokenUsage.unavailable(),
    val error: NormalizedProviderError? = null,
    val persistedErrorCode: String? = null,
    val persistedItemId: String? = null
)

data class BroadcastSnapshot(
    val broadcastRunId: BroadcastRunId,
    val prompt: String,
    val status: BroadcastRunStatus,
    val maxConcurrency: Int,
    val targets: List<BroadcastTargetSnapshot>,
    val createdAtEpochMs: Long,
    val completedAtEpochMs: Long? = null
)

interface ActiveBroadcastExecution {
    val broadcastRunId: BroadcastRunId
    val state: StateFlow<BroadcastSnapshot>
    suspend fun cancelTarget(targetId: String)
    suspend fun cancelAll()
    suspend fun retryTarget(targetId: String)
    suspend fun awaitCompletion()
}

/**
 * Controlled parallel fan-out executor for sending one prompt to multiple independent provider/model targets.
 *
 * Isolation & resource guarantees:
 * - Default concurrency = 2, capped by `min(request.maxConcurrency, resourceBudgetManager.effectiveConcurrency)`.
 * - Runs each target inside a [SupervisorJob] so one target failing never fails/cancels other targets.
 * - Each target invokes [VaultBackedProviderClient] strictly with its own [ProviderConfig] & `credentialRef`.
 * - Serializes all target & run state updates behind a per-broadcast [Mutex] to eliminate race conditions.
 */
class BroadcastExecutor(
    private val providerClient: VaultBackedProviderClient,
    private val resourceBudgetManager: ResourceBudgetManager,
    private val broadcastRepository: BroadcastRepository? = null,
    private val executionRunRepository: ExecutionRunRepository? = null,
    private val clock: RuntimeClock = SystemRuntimeClock,
    private val idGenerator: IdGenerator = UuidIdGenerator,
    private val maxPersistedOutputPerTargetChars: Int = BoundedTextAccumulator.DEFAULT_MAX_PERSISTED_CHARS
) {
    private val registryMutex = Mutex()
    private val activeSessions = mutableMapOf<BroadcastRunId, BroadcastSession>()

    suspend fun start(scope: CoroutineScope, request: BroadcastRequest): ActiveBroadcastExecution {
        val maxTargetsAllowed = resourceBudgetManager.state.value.config.maxActiveBroadcastAgents
        require(request.targets.size <= maxTargetsAllowed) {
            "Broadcast targets (${request.targets.size}) exceeds maxActiveBroadcastAgents ($maxTargetsAllowed)"
        }

        val session = registryMutex.withLock {
            val existing = activeSessions[request.broadcastRunId]
            if (existing != null && existing.hasActiveJobs()) {
                throw IllegalStateException("Broadcast '${request.broadcastRunId.value}' sudah aktif berjalan.")
            }

            val createdAt = clock.nowEpochMs()
            val initialTargetSnapshots = request.targets.mapIndexed { index, target ->
                BroadcastTargetSnapshot(
                    targetId = target.targetId,
                    agentId = target.agentId,
                    providerId = target.providerConfig.id.value,
                    modelId = target.modelId.value,
                    sortOrder = index,
                    status = BroadcastItemStatus.QUEUED
                )
            }
            val initialDomainItems = initialTargetSnapshots.map { it.toDomainItem(request.broadcastRunId) }
            val initialRun = BroadcastRun(
                id = request.broadcastRunId,
                prompt = request.prompt,
                status = BroadcastRunStatus.RUNNING,
                maxConcurrency = request.maxConcurrency,
                createdAtEpochMs = createdAt,
                completedAtEpochMs = null
            )
            broadcastRepository?.saveRunWithItems(initialRun, initialDomainItems)

            BroadcastSession(
                parentScope = scope,
                request = request,
                createdAt = createdAt,
                initialCompletedAt = null,
                initialSnapshots = initialTargetSnapshots
            ).also { activeSessions[request.broadcastRunId] = it }
        }
        session.launchInitialTargets()
        return session
    }

    /**
     * Explicit post-restart or partial-failure recovery entry point for persisted broadcasts.
     * Already-`SUCCEEDED` targets are preserved untouched and NEVER re-executed.
     */
    suspend fun retryPersistedTargets(
        scope: CoroutineScope,
        broadcastRunId: BroadcastRunId,
        targets: List<BroadcastTarget>,
        maxConcurrency: Int? = null,
        retryPolicy: RetryPolicy = RetryPolicy.NO_RETRY
    ): ActiveBroadcastExecution? {
        val repo = broadcastRepository ?: return null
        val maxTargetsAllowed = resourceBudgetManager.state.value.config.maxActiveBroadcastAgents
        require(targets.size <= maxTargetsAllowed) {
            "Broadcast targets (${targets.size}) exceeds maxActiveBroadcastAgents ($maxTargetsAllowed)"
        }

        val (session, targetsToLaunch) = registryMutex.withLock {
            val existing = activeSessions[broadcastRunId]
            if (existing != null && existing.hasActiveJobs()) {
                throw IllegalStateException("Broadcast '${broadcastRunId.value}' sudah aktif berjalan.")
            }

            val persistedRun = repo.getRun(broadcastRunId) ?: return null
            val persistedItems = repo.getItems(broadcastRunId)
            if (persistedItems.isEmpty()) return null

            val targetById = targets.associateBy { it.targetId }
            val prefix = "${broadcastRunId.value}_"
            val reconstructedSnapshots = persistedItems.map { item ->
                val resolvedTarget = if (item.id.startsWith(prefix)) {
                    targetById[item.id.removePrefix(prefix)]
                } else {
                    targetById[item.id]
                        ?: targets.getOrNull(item.sortOrder)?.takeIf { it.agentId == item.agentId }
                }
                val targetId = resolvedTarget?.targetId ?: item.id.removePrefix(prefix)
                val shouldRelaunch = item.status == BroadcastItemStatus.INTERRUPTED ||
                    item.status == BroadcastItemStatus.FAILED ||
                    item.status == BroadcastItemStatus.CANCELED ||
                    item.status == BroadcastItemStatus.QUEUED
                if (shouldRelaunch && resolvedTarget != null) {
                    BroadcastTargetSnapshot(
                        targetId = targetId,
                        agentId = item.agentId,
                        providerId = resolvedTarget.providerConfig.id.value,
                        modelId = resolvedTarget.modelId.value,
                        sortOrder = item.sortOrder,
                        executionRunId = null,
                        status = BroadcastItemStatus.QUEUED,
                        outputText = "",
                        reasoningText = "",
                        usage = TokenUsage.unavailable(),
                        error = null,
                        persistedItemId = item.id
                    )
                } else {
                    BroadcastTargetSnapshot(
                        targetId = targetId,
                        agentId = item.agentId,
                        providerId = resolvedTarget?.providerConfig?.id?.value ?: "",
                        modelId = resolvedTarget?.modelId?.value ?: "",
                        sortOrder = item.sortOrder,
                        executionRunId = item.executionRunId,
                        status = item.status,
                        outputText = item.outputText,
                        error = null,
                        persistedErrorCode = item.errorCode,
                        persistedItemId = item.id
                    )
                }
            }

            val effectiveMaxConcurrency = (maxConcurrency ?: persistedRun.maxConcurrency)
                .coerceIn(ResourceBudgetConfig.MIN_CONCURRENCY, ResourceBudgetConfig.MAX_CONCURRENCY)
            val toLaunch = reconstructedSnapshots.mapNotNull { snap ->
                if (snap.status == BroadcastItemStatus.QUEUED) targetById[snap.targetId] else null
            }

            val updatedRequest = BroadcastRequest(
                broadcastRunId = broadcastRunId,
                prompt = persistedRun.prompt,
                targets = targets,
                maxConcurrency = effectiveMaxConcurrency,
                retryPolicy = retryPolicy
            )
            val nextRunStatus = if (toLaunch.isNotEmpty()) BroadcastRunStatus.RUNNING else persistedRun.status
            val nextCompletedAt = if (toLaunch.isNotEmpty()) null else persistedRun.completedAtEpochMs
            repo.saveRunWithItems(
                run = persistedRun.copy(status = nextRunStatus, completedAtEpochMs = nextCompletedAt),
                items = reconstructedSnapshots.map { it.toDomainItem(broadcastRunId) }
            )

            val createdSession = BroadcastSession(
                parentScope = scope,
                request = updatedRequest,
                createdAt = persistedRun.createdAtEpochMs,
                initialCompletedAt = nextCompletedAt,
                initialSnapshots = reconstructedSnapshots
            )
            if (toLaunch.isNotEmpty()) {
                activeSessions[broadcastRunId] = createdSession
            }
            createdSession to toLaunch
        }
        session.launchTargets(targetsToLaunch)
        return session
    }

    private suspend fun unregisterSessionIfMatch(runId: BroadcastRunId, session: BroadcastSession) {
        registryMutex.withLock {
            if (activeSessions[runId] === session) {
                activeSessions.remove(runId)
            }
        }
    }

    private inner class BroadcastSession(
        private val parentScope: CoroutineScope,
        private val request: BroadcastRequest,
        private val createdAt: Long,
        initialCompletedAt: Long?,
        initialSnapshots: List<BroadcastTargetSnapshot>
    ) : ActiveBroadcastExecution {

        override val broadcastRunId: BroadcastRunId = request.broadcastRunId

        private var batchSupervisor: CompletableJob? = null
        private val stateMutex = Mutex()
        private val targetJobs = mutableMapOf<String, Job>()
        private val targetDefs = request.targets.associateBy { it.targetId }
        private val snapshots = initialSnapshots.associateBy { it.targetId }.toMutableMap()
        private val gate = AdaptiveLocalGate(request.maxConcurrency) {
            minOf(request.maxConcurrency, resourceBudgetManager.currentDecision().effectiveConcurrency)
        }
        private var cancelAllRequested = false

        private val _state = MutableStateFlow(
            BroadcastSnapshot(
                broadcastRunId = broadcastRunId,
                prompt = request.prompt,
                status = computeAggregateStatusLocked(orderedSnapshotsLocked(), forceCompletedStatus = false),
                maxConcurrency = request.maxConcurrency,
                targets = orderedSnapshotsLocked(),
                createdAtEpochMs = createdAt,
                completedAtEpochMs = initialCompletedAt
            )
        )
        override val state: StateFlow<BroadcastSnapshot> = _state.asStateFlow()

        suspend fun hasActiveJobs(): Boolean = stateMutex.withLock { targetJobs.isNotEmpty() }

        private fun ensureBatchScopeLocked(): CoroutineScope {
            val existing = batchSupervisor
            val sup = if (existing != null && existing.isActive) {
                existing
            } else {
                SupervisorJob(parentScope.coroutineContext[Job]).also { batchSupervisor = it }
            }
            return CoroutineScope(parentScope.coroutineContext + sup)
        }

        suspend fun launchInitialTargets() {
            launchTargets(request.targets)
        }

        suspend fun launchTargets(targetsToLaunch: List<BroadcastTarget>) {
            if (targetsToLaunch.isEmpty()) return
            val jobsToStart = mutableListOf<Job>()
            stateMutex.withLock {
                if (cancelAllRequested) return
                for (target in targetsToLaunch) {
                    val job = launchTargetInternalLocked(target)
                    targetJobs[target.targetId] = job
                    jobsToStart.add(job)
                }
            }
            jobsToStart.forEach { it.start() }
        }

        override suspend fun cancelTarget(targetId: String) {
            val jobToCancel: Job?
            var becameEmpty = false
            stateMutex.withLock {
                val current = snapshots[targetId] ?: return
                if (isTerminalItemStatus(current.status)) return
                jobToCancel = targetJobs[targetId]
                if (jobToCancel == null) {
                    snapshots[targetId] = current.copy(status = BroadcastItemStatus.CANCELED)
                    persistAndPublishLocked()
                }
            }
            if (jobToCancel != null) {
                jobToCancel.cancel()
                jobToCancel.join()
                stateMutex.withLock {
                    if (targetJobs[targetId] === jobToCancel) {
                        targetJobs.remove(targetId)
                    }
                    val cur = snapshots[targetId]
                    if (cur != null && !isTerminalItemStatus(cur.status)) {
                        snapshots[targetId] = cur.copy(status = BroadcastItemStatus.CANCELED)
                    }
                    if (targetJobs.isEmpty()) {
                        batchSupervisor?.complete()
                        batchSupervisor = null
                        becameEmpty = true
                    }
                    persistAndPublishLocked()
                }
                if (becameEmpty) {
                    unregisterSessionIfMatch(broadcastRunId, this@BroadcastSession)
                }
            }
        }

        override suspend fun cancelAll() {
            val jobsToJoin: List<Map.Entry<String, Job>>
            var becameEmpty = false
            stateMutex.withLock {
                if (targetJobs.isEmpty() && orderedSnapshotsLocked().all { isTerminalItemStatus(it.status) }) {
                    return
                }
                cancelAllRequested = true
                for ((id, snap) in snapshots.entries.toList()) {
                    if (!isTerminalItemStatus(snap.status) && targetJobs[id] == null) {
                        snapshots[id] = snap.copy(status = BroadcastItemStatus.CANCELED)
                    }
                }
                jobsToJoin = targetJobs.entries.map { it.key to it.value }.map {
                    object : Map.Entry<String, Job> {
                        override val key: String = it.first
                        override val value: Job = it.second
                    }
                }
                persistAndPublishLocked()
            }
            jobsToJoin.forEach { it.value.cancel() }
            jobsToJoin.forEach { it.value.join() }
            stateMutex.withLock {
                for ((id, job) in jobsToJoin) {
                    if (targetJobs[id] === job) {
                        targetJobs.remove(id)
                    }
                    val cur = snapshots[id]
                    if (cur != null && !isTerminalItemStatus(cur.status)) {
                        snapshots[id] = cur.copy(status = BroadcastItemStatus.CANCELED)
                    }
                }
                if (targetJobs.isEmpty()) {
                    batchSupervisor?.complete()
                    batchSupervisor = null
                    becameEmpty = true
                }
                persistAndPublishLocked(forceCompletedStatus = true)
            }
            if (becameEmpty) {
                unregisterSessionIfMatch(broadcastRunId, this@BroadcastSession)
            }
        }

        override suspend fun retryTarget(targetId: String) {
            val jobToStart: Job? = registryMutex.withLock {
                val activeOwner = activeSessions[broadcastRunId]
                if (activeOwner != null && activeOwner !== this && activeOwner.hasActiveJobs()) {
                    throw IllegalStateException("Broadcast '${broadcastRunId.value}' sedang dijalankan oleh sesi lain.")
                }
                stateMutex.withLock {
                    val target = targetDefs[targetId]
                        ?: throw IllegalArgumentException("Unknown broadcast target '$targetId'")
                    val current = snapshots[targetId]
                        ?: throw IllegalArgumentException("Missing snapshot for target '$targetId'")
                    if (current.status != BroadcastItemStatus.FAILED &&
                        current.status != BroadcastItemStatus.INTERRUPTED &&
                        current.status != BroadcastItemStatus.CANCELED
                    ) {
                        return@withLock null
                    }
                    activeSessions[broadcastRunId] = this
                    cancelAllRequested = false
                    snapshots[targetId] = current.copy(
                        status = BroadcastItemStatus.QUEUED,
                        outputText = "",
                        reasoningText = "",
                        error = null,
                        usage = TokenUsage.unavailable(),
                        executionRunId = null,
                        persistedErrorCode = null
                    )
                    persistAndPublishLocked()
                    val job = launchTargetInternalLocked(target)
                    targetJobs[targetId] = job
                    job
                }
            }
            jobToStart?.start()
        }

        override suspend fun awaitCompletion() {
            while (true) {
                val activeJobs = stateMutex.withLock {
                    targetJobs.values.toList()
                }
                if (activeJobs.isEmpty()) break
                activeJobs.forEach { it.join() }
            }
        }

        private fun launchTargetInternalLocked(target: BroadcastTarget): Job =
            ensureBatchScopeLocked().launch(start = CoroutineStart.LAZY) {
                val selfJob = currentCoroutineContext()[Job]
                val runId = ExecutionRunId(idGenerator.nextId("bc_exec"))
                val idempotencyKey = IdempotencyKey(idGenerator.nextId("bc_idem"))
                val startedAt = maxOf(clock.nowEpochMs(), createdAt)
                val outputAccum = BoundedTextAccumulator(maxPersistedOutputPerTargetChars)
                val reasoningAccum = BoundedTextAccumulator(maxPersistedOutputPerTargetChars)

                var localPermit: LocalGatePermit? = null
                var budgetPermit: SlotPermit? = null
                var hasReceivedOutput = false
                var latestUsage = TokenUsage.unavailable()
                var currentExecStatus = id.musenexus.domain.model.ExecutionRunStatus.QUEUED
                var terminalSet = false

                try {
                    // Persist QUEUED ExecutionRun & link to BroadcastItem cleanly.
                    val queuedExec = id.musenexus.domain.model.ExecutionRun(
                        id = runId,
                        kind = ExecutionKind.BROADCAST_ITEM,
                        providerId = target.providerConfig.id,
                        modelId = target.modelId,
                        idempotencyKey = idempotencyKey,
                        status = currentExecStatus,
                        usage = TokenUsage.unavailable(),
                        startedAtEpochMs = startedAt
                    )
                    executionRunRepository?.upsertRun(queuedExec)
                    stateMutex.withLock {
                        val snap = snapshots[target.targetId] ?: return@withLock
                        snapshots[target.targetId] = snap.copy(executionRunId = runId)
                        persistItemLocked(snapshots.getValue(target.targetId))
                    }

                    localPermit = gate.acquire()
                    budgetPermit = try {
                        resourceBudgetManager.acquire()
                    } catch (ex: ResourceQueueFullException) {
                        val error = NormalizedProviderError(
                            category = ProviderErrorCategory.RATE_LIMITED,
                            providerErrorCode = "RUNTIME_QUEUE_FULL",
                            sanitizedMessage = RedactionPolicy.redact(ex.message ?: "Antrean eksekusi penuh."),
                            retryable = true,
                            recoveryHint = "Tunggu hingga eksekusi aktif selesai."
                        )
                        withContext(NonCancellable) {
                            executionRunRepository?.upsertRun(
                                queuedExec.copy(status = id.musenexus.domain.model.ExecutionRunStatus.RUNNING)
                            )
                            finishTargetFailed(target, runId, idempotencyKey, startedAt, error, latestUsage, outputAccum.snapshot())
                            terminalSet = true
                        }
                        return@launch
                    }

                    currentExecStatus = id.musenexus.domain.model.ExecutionRunStatus.RUNNING
                    executionRunRepository?.upsertRun(
                        queuedExec.copy(status = currentExecStatus)
                    )
                    stateMutex.withLock {
                        val snap = snapshots[target.targetId]
                        if (snap != null) {
                            snapshots[target.targetId] = snap.copy(status = BroadcastItemStatus.RUNNING)
                            persistAndPublishLocked()
                        }
                    }

                    val genRequest = GenerationRequest(
                        idempotencyKey = idempotencyKey,
                        modelId = target.modelId,
                        messages = listOf(ChatMessage(MessageRole.USER, request.prompt)),
                        systemPrompt = target.systemPrompt,
                        temperature = target.temperature,
                        maxOutputTokens = target.maxOutputTokens,
                        stream = target.stream
                    )

                    var attempt = 1
                    while (attempt <= request.retryPolicy.maxAttempts) {
                        var retryError: NormalizedProviderError? = null
                        var attemptFinished = false

                        providerClient.streamChat(target.providerConfig, genRequest).collect { ev ->
                            when (ev) {
                                is StreamEvent.Started -> Unit
                                is StreamEvent.TextDelta -> {
                                    if (ev.text.isNotEmpty()) {
                                        hasReceivedOutput = true
                                        outputAccum.append(ev.text)
                                        if (currentExecStatus == id.musenexus.domain.model.ExecutionRunStatus.RUNNING) {
                                            currentExecStatus = id.musenexus.domain.model.ExecutionRunStatus.STREAMING
                                            executionRunRepository?.upsertRun(queuedExec.copy(status = currentExecStatus))
                                        }
                                        stateMutex.withLock {
                                            val cur = snapshots[target.targetId] ?: return@withLock
                                            snapshots[target.targetId] = cur.copy(
                                                status = BroadcastItemStatus.STREAMING,
                                                outputText = outputAccum.snapshot()
                                            )
                                            publishSnapshotOnlyLocked()
                                        }
                                    }
                                }
                                is StreamEvent.ReasoningDelta -> {
                                    if (ev.text.isNotEmpty()) {
                                        hasReceivedOutput = true
                                        reasoningAccum.append(ev.text)
                                        stateMutex.withLock {
                                            val cur = snapshots[target.targetId] ?: return@withLock
                                            snapshots[target.targetId] = cur.copy(
                                                status = BroadcastItemStatus.STREAMING,
                                                reasoningText = reasoningAccum.snapshot()
                                            )
                                            publishSnapshotOnlyLocked()
                                        }
                                    }
                                }
                                is StreamEvent.UsageReported -> {
                                    latestUsage = ev.usage
                                    stateMutex.withLock {
                                        val cur = snapshots[target.targetId] ?: return@withLock
                                        snapshots[target.targetId] = cur.copy(usage = ev.usage)
                                        publishSnapshotOnlyLocked()
                                    }
                                }
                                is StreamEvent.Completed -> {
                                    val endedAt = maxOf(clock.nowEpochMs(), startedAt)
                                    val latency = (endedAt - startedAt).coerceAtLeast(0L)
                                    latestUsage = ev.usage
                                    withContext(NonCancellable) {
                                        executionRunRepository?.upsertRun(
                                            queuedExec.copy(
                                                status = id.musenexus.domain.model.ExecutionRunStatus.SUCCEEDED,
                                                latencyMs = latency,
                                                usage = ev.usage,
                                                error = null,
                                                endedAtEpochMs = endedAt
                                            )
                                        )
                                        executionRunRepository?.appendEvent(
                                            ExecutionEventRecord(
                                                executionRunId = runId,
                                                eventType = "SUCCEEDED",
                                                detailSanitized = "broadcast=${broadcastRunId.value} target=${target.targetId} finishReason=${ev.finishReason}",
                                                timestampEpochMs = endedAt
                                            )
                                        )
                                        stateMutex.withLock {
                                            val cur = snapshots[target.targetId] ?: return@withLock
                                            snapshots[target.targetId] = cur.copy(
                                                status = BroadcastItemStatus.SUCCEEDED,
                                                outputText = outputAccum.snapshot(),
                                                reasoningText = reasoningAccum.snapshot(),
                                                usage = ev.usage,
                                                error = null
                                            )
                                            persistAndPublishLocked()
                                        }
                                        terminalSet = true
                                    }
                                    attemptFinished = true
                                }
                                is StreamEvent.Failed -> {
                                    val safeError = ev.error.sanitize()
                                    if (request.retryPolicy.shouldRetry(safeError, attempt, hasReceivedOutput)) {
                                        retryError = safeError
                                    } else {
                                        finishTargetFailed(
                                            target = target,
                                            runId = runId,
                                            idempotencyKey = idempotencyKey,
                                            startedAt = startedAt,
                                            error = safeError,
                                            usage = latestUsage,
                                            partialOutput = outputAccum.snapshot()
                                        )
                                        terminalSet = true
                                        attemptFinished = true
                                    }
                                }
                            }
                        }

                        if (attemptFinished) break

                        val errToRetry = retryError
                        if (errToRetry != null) {
                            val delayMs = request.retryPolicy.computeBackoffMs(errToRetry, attempt)
                            if (delayMs > 0L) delay(delayMs)
                            attempt++
                            continue
                        }

                        val fallbackError = NormalizedProviderError(
                            category = ProviderErrorCategory.PARSE_ERROR,
                            providerErrorCode = "INCOMPLETE_PROVIDER_FLOW",
                            sanitizedMessage = "Stream target berakhir tanpa status selesai atau gagal.",
                            retryable = false,
                            recoveryHint = "Ulangi target ini."
                        )
                        finishTargetFailed(
                            target = target,
                            runId = runId,
                            idempotencyKey = idempotencyKey,
                            startedAt = startedAt,
                            error = fallbackError,
                            usage = latestUsage,
                            partialOutput = outputAccum.snapshot()
                        )
                        terminalSet = true
                        break
                    }
                } catch (ex: CancellationException) {
                    withContext(NonCancellable) {
                        if (!terminalSet) {
                            val endedAt = maxOf(clock.nowEpochMs(), startedAt)
                            val latency = (endedAt - startedAt).coerceAtLeast(0L)
                            executionRunRepository?.upsertRun(
                                id.musenexus.domain.model.ExecutionRun(
                                    id = runId,
                                    kind = ExecutionKind.BROADCAST_ITEM,
                                    providerId = target.providerConfig.id,
                                    modelId = target.modelId,
                                    idempotencyKey = idempotencyKey,
                                    status = id.musenexus.domain.model.ExecutionRunStatus.CANCELED,
                                    latencyMs = latency,
                                    usage = latestUsage,
                                    startedAtEpochMs = startedAt,
                                    endedAtEpochMs = endedAt
                                )
                            )
                            executionRunRepository?.appendEvent(
                                ExecutionEventRecord(
                                    executionRunId = runId,
                                    eventType = "CANCELED",
                                    detailSanitized = "broadcast=${broadcastRunId.value} target=${target.targetId}",
                                    timestampEpochMs = endedAt
                                )
                            )
                            stateMutex.withLock {
                                val cur = snapshots[target.targetId] ?: return@withLock
                                snapshots[target.targetId] = cur.copy(
                                    status = BroadcastItemStatus.CANCELED,
                                    outputText = outputAccum.snapshot(),
                                    reasoningText = reasoningAccum.snapshot(),
                                    usage = latestUsage
                                )
                                persistAndPublishLocked()
                            }
                            terminalSet = true
                        }
                    }
                    throw ex
                } catch (ex: Throwable) {
                    if (!terminalSet) {
                        val unexpected = NormalizedProviderError(
                            category = ProviderErrorCategory.UNKNOWN,
                            providerErrorCode = "UNEXPECTED_BROADCAST_ERROR",
                            sanitizedMessage = RedactionPolicy.redact(
                                "${ex::class.simpleName ?: "Exception"}: ${ex.message ?: "Kesalahan runtime broadcast."}"
                            ),
                            retryable = false,
                            recoveryHint = "Ulangi target broadcast ini."
                        )
                        finishTargetFailed(target, runId, idempotencyKey, startedAt, unexpected, latestUsage, outputAccum.snapshot())
                        terminalSet = true
                    }
                } finally {
                    outputAccum.clear()
                    reasoningAccum.clear()
                    withContext(NonCancellable) {
                        budgetPermit?.release()
                        localPermit?.release()
                        val becameEmpty = stateMutex.withLock {
                            if (targetJobs[target.targetId] === selfJob) {
                                targetJobs.remove(target.targetId)
                            }
                            val empty = targetJobs.isEmpty()
                            if (empty) {
                                batchSupervisor?.complete()
                                batchSupervisor = null
                            }
                            persistAndPublishLocked()
                            empty
                        }
                        if (becameEmpty) {
                            unregisterSessionIfMatch(broadcastRunId, this@BroadcastSession)
                        }
                    }
                }
            }

        private suspend fun finishTargetFailed(
            target: BroadcastTarget,
            runId: ExecutionRunId,
            idempotencyKey: IdempotencyKey,
            startedAt: Long,
            error: NormalizedProviderError,
            usage: TokenUsage,
            partialOutput: String
        ) {
            val safeError = error.sanitize()
            withContext(NonCancellable) {
                val endedAt = maxOf(clock.nowEpochMs(), startedAt)
                val latency = (endedAt - startedAt).coerceAtLeast(0L)
                executionRunRepository?.upsertRun(
                    id.musenexus.domain.model.ExecutionRun(
                        id = runId,
                        kind = ExecutionKind.BROADCAST_ITEM,
                        providerId = target.providerConfig.id,
                        modelId = target.modelId,
                        idempotencyKey = idempotencyKey,
                        status = id.musenexus.domain.model.ExecutionRunStatus.FAILED,
                        latencyMs = latency,
                        usage = usage,
                        error = safeError,
                        startedAtEpochMs = startedAt,
                        endedAtEpochMs = endedAt
                    )
                )
                executionRunRepository?.appendEvent(
                    ExecutionEventRecord(
                        executionRunId = runId,
                        eventType = "FAILED",
                        detailSanitized = "broadcast=${broadcastRunId.value} target=${target.targetId} category=${safeError.category}",
                        timestampEpochMs = endedAt
                    )
                )
                stateMutex.withLock {
                    val cur = snapshots[target.targetId] ?: return@withLock
                    snapshots[target.targetId] = cur.copy(
                        status = BroadcastItemStatus.FAILED,
                        outputText = partialOutput,
                        usage = usage,
                        error = safeError,
                        persistedErrorCode = safeError.providerErrorCode ?: safeError.category.name
                    )
                    persistAndPublishLocked()
                }
            }
        }

        private fun NormalizedProviderError.sanitize(): NormalizedProviderError =
            copy(
                sanitizedMessage = RedactionPolicy.redact(sanitizedMessage),
                recoveryHint = RedactionPolicy.redact(recoveryHint)
            )

        private suspend fun persistItemLocked(snap: BroadcastTargetSnapshot) {
            broadcastRepository?.upsertItem(snap.toDomainItem(broadcastRunId))
        }

        private suspend fun persistAndPublishLocked(forceCompletedStatus: Boolean = false) {
            val ordered = orderedSnapshotsLocked()
            for (snap in ordered) {
                broadcastRepository?.upsertItem(snap.toDomainItem(broadcastRunId))
            }
            val aggregateStatus = computeAggregateStatusLocked(ordered, forceCompletedStatus)
            val completedAt = if (aggregateStatus == BroadcastRunStatus.RUNNING ||
                aggregateStatus == BroadcastRunStatus.PENDING
            ) {
                null
            } else {
                maxOf(clock.nowEpochMs(), createdAt)
            }
            broadcastRepository?.updateRunStatus(broadcastRunId, aggregateStatus, completedAt)
            _state.value = BroadcastSnapshot(
                broadcastRunId = broadcastRunId,
                prompt = request.prompt,
                status = aggregateStatus,
                maxConcurrency = request.maxConcurrency,
                targets = ordered,
                createdAtEpochMs = createdAt,
                completedAtEpochMs = completedAt
            )
        }

        private fun publishSnapshotOnlyLocked() {
            val ordered = orderedSnapshotsLocked()
            _state.value = _state.value.copy(
                status = computeAggregateStatusLocked(ordered, forceCompletedStatus = false),
                targets = ordered
            )
        }

        private fun orderedSnapshotsLocked(): List<BroadcastTargetSnapshot> =
            snapshots.values.sortedBy { it.sortOrder }

        private fun computeAggregateStatusLocked(
            ordered: List<BroadcastTargetSnapshot>,
            forceCompletedStatus: Boolean
        ): BroadcastRunStatus {
            val hasPendingOrRunning = ordered.any {
                it.status == BroadcastItemStatus.QUEUED ||
                    it.status == BroadcastItemStatus.RUNNING ||
                    it.status == BroadcastItemStatus.STREAMING
            }
            if (hasPendingOrRunning && !forceCompletedStatus) {
                return BroadcastRunStatus.RUNNING
            }
            if (cancelAllRequested) {
                return BroadcastRunStatus.CANCELED
            }
            if (ordered.all { it.status == BroadcastItemStatus.SUCCEEDED }) {
                return BroadcastRunStatus.COMPLETED
            }
            if (ordered.all { it.status == BroadcastItemStatus.CANCELED }) {
                return BroadcastRunStatus.CANCELED
            }
            if (ordered.any { it.status == BroadcastItemStatus.INTERRUPTED }) {
                return BroadcastRunStatus.INTERRUPTED
            }
            return BroadcastRunStatus.PARTIAL_FAILURE
        }
    }

    private fun BroadcastTargetSnapshot.toDomainItem(runId: BroadcastRunId): BroadcastItem =
        BroadcastItem(
            id = persistedItemId ?: "${runId.value}_$targetId",
            broadcastRunId = runId,
            agentId = agentId,
            executionRunId = executionRunId,
            status = status,
            outputText = outputText,
            errorCode = error?.providerErrorCode ?: error?.category?.name ?: persistedErrorCode,
            sortOrder = sortOrder
        )

    private fun isTerminalItemStatus(status: BroadcastItemStatus): Boolean =
        status == BroadcastItemStatus.SUCCEEDED ||
            status == BroadcastItemStatus.FAILED ||
            status == BroadcastItemStatus.CANCELED ||
            status == BroadcastItemStatus.INTERRUPTED

    private interface LocalGatePermit {
        suspend fun release()
    }

    private class AdaptiveLocalGate(
        private val maxCap: Int,
        private val effectiveCapProvider: () -> Int
    ) {
        private class GateWaiter(
            val deferred: CompletableDeferred<Unit> = CompletableDeferred(),
            var granted: Boolean = false,
            var dequeued: Boolean = false
        )

        private val mutex = Mutex()
        private val waiters = ArrayDeque<GateWaiter>()
        private var active = 0

        suspend fun acquire(): LocalGatePermit {
            val waiter: GateWaiter
            mutex.withLock {
                val cap = minOf(maxCap, effectiveCapProvider()).coerceAtLeast(1)
                if (active < cap && waiters.isEmpty()) {
                    active++
                    return PermitImpl()
                }
                waiter = GateWaiter()
                waiters.addLast(waiter)
            }
            try {
                waiter.deferred.await()
                return PermitImpl()
            } catch (ex: Throwable) {
                withContext(NonCancellable) {
                    mutex.withLock {
                        waiter.deferred.cancel()
                        if (!waiter.dequeued) {
                            waiters.remove(waiter)
                            waiter.dequeued = true
                        }
                        if (waiter.granted) {
                            waiter.granted = false
                            active = (active - 1).coerceAtLeast(0)
                            dispatchWaitersLocked()
                        }
                    }
                }
                throw ex
            }
        }

        private fun dispatchWaitersLocked() {
            val cap = minOf(maxCap, effectiveCapProvider()).coerceAtLeast(1)
            while (waiters.isNotEmpty() && active < cap) {
                val next = waiters.removeFirst()
                next.dequeued = true
                if (next.deferred.isCancelled) continue
                next.granted = true
                active++
                if (!next.deferred.complete(Unit)) {
                    next.granted = false
                    active = (active - 1).coerceAtLeast(0)
                }
            }
        }

        private inner class PermitImpl : LocalGatePermit {
            private var released = false
            override suspend fun release() {
                withContext(NonCancellable) {
                    mutex.withLock {
                        if (released) return@withLock
                        released = true
                        active = (active - 1).coerceAtLeast(0)
                        dispatchWaitersLocked()
                    }
                }
            }
        }
    }
}
