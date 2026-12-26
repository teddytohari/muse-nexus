package id.musenexus.runtime.chat

import id.musenexus.adapters.VaultBackedProviderClient
import id.musenexus.domain.model.ConversationId
import id.musenexus.domain.model.ConversationMessage
import id.musenexus.domain.model.ExecutionKind
import id.musenexus.domain.model.ExecutionRun
import id.musenexus.domain.model.ExecutionRunId
import id.musenexus.domain.model.ExecutionRunStatus
import id.musenexus.domain.model.FinishReason
import id.musenexus.domain.model.IdempotencyKey
import id.musenexus.domain.model.MessageId
import id.musenexus.domain.model.MessageRole
import id.musenexus.domain.model.MessageStatus
import id.musenexus.domain.model.TokenUsage
import id.musenexus.domain.provider.GenerationRequest
import id.musenexus.domain.provider.NormalizedProviderError
import id.musenexus.domain.provider.ProviderConfig
import id.musenexus.domain.provider.ProviderErrorCategory
import id.musenexus.domain.provider.StreamEvent
import id.musenexus.domain.repository.ConversationRepository
import id.musenexus.domain.repository.ExecutionEventRecord
import id.musenexus.domain.repository.ExecutionRunRepository
import id.musenexus.domain.security.RedactionPolicy
import id.musenexus.runtime.common.BoundedTextAccumulator
import id.musenexus.runtime.common.RetryPolicy
import id.musenexus.runtime.common.RuntimeClock
import id.musenexus.runtime.common.SystemRuntimeClock
import id.musenexus.runtime.resource.ResourceBudgetManager
import id.musenexus.runtime.resource.ResourceQueueFullException
import id.musenexus.runtime.resource.SlotPermit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ChatExecutionRequest(
    val executionRunId: ExecutionRunId,
    val idempotencyKey: IdempotencyKey,
    val providerConfig: ProviderConfig,
    val generationRequest: GenerationRequest,
    val executionKind: ExecutionKind = ExecutionKind.CHAT,
    val conversationId: ConversationId? = null,
    val userMessageId: MessageId? = null,
    val assistantMessageId: MessageId? = null,
    val userPromptToPersist: String? = null,
    val retryPolicy: RetryPolicy = RetryPolicy.CONTROLLED_DEFAULT
)

enum class ChatLifecycleState {
    QUEUED,
    RUNNING,
    STREAMING,
    COMPLETED,
    FAILED,
    CANCELLED
}

sealed interface ChatRuntimeEvent {
    val executionRunId: ExecutionRunId

    data class Queued(override val executionRunId: ExecutionRunId) : ChatRuntimeEvent
    data class Running(override val executionRunId: ExecutionRunId, val attempt: Int) : ChatRuntimeEvent
    data class Started(override val executionRunId: ExecutionRunId, val providerRequestId: String?) : ChatRuntimeEvent
    data class TextDelta(override val executionRunId: ExecutionRunId, val delta: String) : ChatRuntimeEvent
    data class ReasoningDelta(override val executionRunId: ExecutionRunId, val delta: String) : ChatRuntimeEvent
    data class UsageReported(override val executionRunId: ExecutionRunId, val usage: TokenUsage) : ChatRuntimeEvent
    data class Retrying(
        override val executionRunId: ExecutionRunId,
        val nextAttempt: Int,
        val delayMs: Long,
        val error: NormalizedProviderError
    ) : ChatRuntimeEvent
    data class Completed(
        override val executionRunId: ExecutionRunId,
        val finishReason: FinishReason,
        val usage: TokenUsage,
        val latencyMs: Long
    ) : ChatRuntimeEvent
    data class Failed(
        override val executionRunId: ExecutionRunId,
        val error: NormalizedProviderError,
        val latencyMs: Long
    ) : ChatRuntimeEvent
}

data class ChatExecutionState(
    val executionRunId: ExecutionRunId,
    val lifecycleState: ChatLifecycleState,
    val outputText: String = "",
    val reasoningText: String = "",
    val usage: TokenUsage = TokenUsage.unavailable(),
    val finishReason: FinishReason? = null,
    val error: NormalizedProviderError? = null,
    val attempt: Int = 1,
    val wasOutputTruncatedForStorage: Boolean = false
)

interface ActiveChatExecution {
    val executionRunId: ExecutionRunId
    val state: StateFlow<ChatExecutionState>
    fun cancel()
    suspend fun awaitCompletion()
}

/**
 * Orchestrates single chat/inference executions via [VaultBackedProviderClient]:
 * - Acquires adaptive concurrency permits from [ResourceBudgetManager]
 * - Supports streaming & non-streaming through the unified adapter contract
 * - Enforces controlled retries (never on permanent auth/request errors or after output begins)
 * - Persists lifecycle metadata & partial outputs on cancel/fail safely without retaining caches
 * - Never ignores [CancellationException] and never logs raw secrets or user prompts
 */
class ChatExecutionEngine(
    private val providerClient: VaultBackedProviderClient,
    private val resourceBudgetManager: ResourceBudgetManager,
    private val executionRunRepository: ExecutionRunRepository? = null,
    private val conversationRepository: ConversationRepository? = null,
    private val clock: RuntimeClock = SystemRuntimeClock,
    private val maxPersistedOutputChars: Int = BoundedTextAccumulator.DEFAULT_MAX_PERSISTED_CHARS
) {

    fun start(scope: CoroutineScope, request: ChatExecutionRequest): ActiveChatExecution {
        val stateFlow = MutableStateFlow(
            ChatExecutionState(
                executionRunId = request.executionRunId,
                lifecycleState = ChatLifecycleState.QUEUED
            )
        )
        val persistedAccum = BoundedTextAccumulator(maxPersistedOutputChars)
        val reasoningAccum = BoundedTextAccumulator(maxPersistedOutputChars)

        val job: Job = scope.launch {
            try {
                executeInternal(
                    request = request,
                    onOutputTruncated = {
                        stateFlow.value = stateFlow.value.copy(wasOutputTruncatedForStorage = true)
                    }
                ).collect { event ->
                    when (event) {
                        is ChatRuntimeEvent.Queued -> {
                            stateFlow.value = stateFlow.value.copy(lifecycleState = ChatLifecycleState.QUEUED)
                        }
                        is ChatRuntimeEvent.Running -> {
                            stateFlow.value = stateFlow.value.copy(
                                lifecycleState = ChatLifecycleState.RUNNING,
                                attempt = event.attempt
                            )
                        }
                        is ChatRuntimeEvent.Started -> Unit
                        is ChatRuntimeEvent.TextDelta -> {
                            persistedAccum.append(event.delta)
                            stateFlow.value = stateFlow.value.copy(
                                lifecycleState = ChatLifecycleState.STREAMING,
                                outputText = persistedAccum.snapshot(),
                                wasOutputTruncatedForStorage = stateFlow.value.wasOutputTruncatedForStorage ||
                                    persistedAccum.wasTruncated
                            )
                        }
                        is ChatRuntimeEvent.ReasoningDelta -> {
                            reasoningAccum.append(event.delta)
                            stateFlow.value = stateFlow.value.copy(
                                lifecycleState = ChatLifecycleState.STREAMING,
                                reasoningText = reasoningAccum.snapshot()
                            )
                        }
                        is ChatRuntimeEvent.UsageReported -> {
                            stateFlow.value = stateFlow.value.copy(usage = event.usage)
                        }
                        is ChatRuntimeEvent.Retrying -> {
                            stateFlow.value = stateFlow.value.copy(
                                attempt = event.nextAttempt,
                                error = event.error
                            )
                        }
                        is ChatRuntimeEvent.Completed -> {
                            stateFlow.value = stateFlow.value.copy(
                                lifecycleState = ChatLifecycleState.COMPLETED,
                                finishReason = event.finishReason,
                                usage = event.usage,
                                error = null
                            )
                        }
                        is ChatRuntimeEvent.Failed -> {
                            stateFlow.value = stateFlow.value.copy(
                                lifecycleState = ChatLifecycleState.FAILED,
                                error = event.error
                            )
                        }
                    }
                }
            } catch (ex: CancellationException) {
                stateFlow.value = stateFlow.value.copy(lifecycleState = ChatLifecycleState.CANCELLED)
                throw ex
            } finally {
                persistedAccum.clear()
                reasoningAccum.clear()
            }
        }
        job.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                val cur = stateFlow.value.lifecycleState
                if (cur != ChatLifecycleState.COMPLETED && cur != ChatLifecycleState.FAILED) {
                    stateFlow.value = stateFlow.value.copy(lifecycleState = ChatLifecycleState.CANCELLED)
                }
            }
        }

        return object : ActiveChatExecution {
            override val executionRunId: ExecutionRunId = request.executionRunId
            override val state: StateFlow<ChatExecutionState> = stateFlow.asStateFlow()
            override fun cancel() {
                job.cancel()
            }

            override suspend fun awaitCompletion() {
                job.join()
            }
        }
    }

    fun execute(request: ChatExecutionRequest): Flow<ChatRuntimeEvent> = executeInternal(request)

    private fun executeInternal(
        request: ChatExecutionRequest,
        onOutputTruncated: () -> Unit = {}
    ): Flow<ChatRuntimeEvent> = flow {
        val runId = request.executionRunId
        val startedAtMs = clock.nowEpochMs()
        val assistantMsgId = request.assistantMessageId
        val convId = request.conversationId

        var permit: SlotPermit? = null
        val persistedText = BoundedTextAccumulator(maxPersistedOutputChars)
        val deltaBatch = StringBuilder()
        var lastFlushNs = System.nanoTime()
        var hasReceivedOutput = false
        var flushedFirstTextChunk = false
        var hasRunPersisted = false
        var hasAssistantMsgPersisted = false
        var terminalPersisted = false
        var latestUsage: TokenUsage = TokenUsage.unavailable()

        var currentRun = ExecutionRun(
            id = runId,
            kind = request.executionKind,
            providerId = request.providerConfig.id,
            modelId = request.generationRequest.modelId,
            idempotencyKey = request.idempotencyKey,
            status = ExecutionRunStatus.QUEUED,
            usage = TokenUsage.unavailable(),
            startedAtEpochMs = startedAtMs
        )

        suspend fun flushDeltaBatch(force: Boolean) {
            if (deltaBatch.isEmpty()) return
            val flushIntervalMs = resourceBudgetManager.currentDecision().streamFlushIntervalMs
            val elapsedMs = (System.nanoTime() - lastFlushNs) / 1_000_000L
            if (!force && elapsedMs < flushIntervalMs) return

            val batch = deltaBatch.toString()
            deltaBatch.setLength(0)
            lastFlushNs = System.nanoTime()
            emit(ChatRuntimeEvent.TextDelta(runId, batch))

            if (convId != null && assistantMsgId != null && conversationRepository != null) {
                conversationRepository.appendMessage(
                    message = ConversationMessage(
                        id = assistantMsgId,
                        conversationId = convId,
                        role = MessageRole.ASSISTANT,
                        content = persistedText.snapshot(),
                        status = MessageStatus.STREAMING,
                        executionRunId = runId,
                        createdAtEpochMs = startedAtMs
                    ),
                    conversationUpdatedAtEpochMs = clock.nowEpochMs()
                )
            }
        }

        try {
            if (convId != null && conversationRepository != null) {
                val userMsgId = request.userMessageId
                val userPrompt = request.userPromptToPersist
                if (userMsgId != null && !userPrompt.isNullOrBlank()) {
                    conversationRepository.appendMessage(
                        message = ConversationMessage(
                            id = userMsgId,
                            conversationId = convId,
                            role = MessageRole.USER,
                            content = userPrompt,
                            status = MessageStatus.LOCAL_USER,
                            executionRunId = null,
                            createdAtEpochMs = startedAtMs
                        ),
                        conversationUpdatedAtEpochMs = startedAtMs
                    )
                }
            }

            executionRunRepository?.upsertRun(currentRun)
            hasRunPersisted = true
            executionRunRepository?.appendEvent(
                ExecutionEventRecord(
                    executionRunId = runId,
                    eventType = "QUEUED",
                    detailSanitized = "model=${request.generationRequest.modelId.value}",
                    timestampEpochMs = startedAtMs
                )
            )

            if (convId != null && assistantMsgId != null && conversationRepository != null) {
                val assistantCreatedAtMs = maxOf(clock.nowEpochMs(), startedAtMs + 1L)
                conversationRepository.appendMessage(
                    message = ConversationMessage(
                        id = assistantMsgId,
                        conversationId = convId,
                        role = MessageRole.ASSISTANT,
                        content = "",
                        status = MessageStatus.PENDING,
                        executionRunId = runId,
                        createdAtEpochMs = assistantCreatedAtMs
                    ),
                    conversationUpdatedAtEpochMs = assistantCreatedAtMs
                )
                hasAssistantMsgPersisted = true
            }

            emit(ChatRuntimeEvent.Queued(runId))

            permit = try {
                resourceBudgetManager.acquire()
            } catch (ex: ResourceQueueFullException) {
                val now = maxOf(clock.nowEpochMs(), startedAtMs)
                val error = NormalizedProviderError(
                    category = ProviderErrorCategory.RATE_LIMITED,
                    providerErrorCode = "RUNTIME_QUEUE_FULL",
                    sanitizedMessage = RedactionPolicy.redact(ex.message ?: "Antrean eksekusi penuh."),
                    retryable = true,
                    recoveryHint = "Tunggu hingga eksekusi aktif selesai sebelum mengirim ulang."
                )
                withContext(NonCancellable) {
                    currentRun = currentRun.copy(status = ExecutionRunStatus.RUNNING)
                    executionRunRepository?.upsertRun(currentRun)
                    currentRun = currentRun.copy(
                        status = ExecutionRunStatus.FAILED,
                        latencyMs = (now - startedAtMs).coerceAtLeast(0L),
                        error = error,
                        endedAtEpochMs = now
                    )
                    executionRunRepository?.upsertRun(currentRun)
                    executionRunRepository?.appendEvent(
                        ExecutionEventRecord(
                            executionRunId = runId,
                            eventType = "FAILED",
                            detailSanitized = "category=${error.category} code=${error.providerErrorCode}",
                            timestampEpochMs = now
                        )
                    )
                    if (convId != null && assistantMsgId != null && conversationRepository != null) {
                        conversationRepository.appendMessage(
                            message = ConversationMessage(
                                id = assistantMsgId,
                                conversationId = convId,
                                role = MessageRole.ASSISTANT,
                                content = "",
                                status = MessageStatus.FAILED,
                                executionRunId = runId,
                                createdAtEpochMs = startedAtMs
                            ),
                            conversationUpdatedAtEpochMs = now
                        )
                    }
                    terminalPersisted = true
                }
                emit(ChatRuntimeEvent.Failed(runId, error, currentRun.latencyMs ?: 0L))
                return@flow
            }

            currentRun = currentRun.copy(status = ExecutionRunStatus.RUNNING)
            executionRunRepository?.upsertRun(currentRun)

            var attempt = 1
            while (attempt <= request.retryPolicy.maxAttempts) {
                val attemptNow = clock.nowEpochMs()
                executionRunRepository?.appendEvent(
                    ExecutionEventRecord(
                        executionRunId = runId,
                        eventType = "RUNNING",
                        detailSanitized = "attempt=$attempt",
                        timestampEpochMs = attemptNow
                    )
                )
                emit(ChatRuntimeEvent.Running(runId, attempt))

                var attemptFailedToRetry: NormalizedProviderError? = null
                var attemptFinished = false

                providerClient.streamChat(request.providerConfig, request.generationRequest)
                    .collect { streamEvent ->
                        when (streamEvent) {
                            is StreamEvent.Started -> {
                                emit(ChatRuntimeEvent.Started(runId, streamEvent.providerRequestId))
                            }
                            is StreamEvent.TextDelta -> {
                                if (streamEvent.text.isNotEmpty()) {
                                    if (!hasReceivedOutput && currentRun.status == ExecutionRunStatus.RUNNING) {
                                        currentRun = currentRun.copy(status = ExecutionRunStatus.STREAMING)
                                        executionRunRepository?.upsertRun(currentRun)
                                    }
                                    hasReceivedOutput = true
                                    persistedText.append(streamEvent.text)
                                    if (persistedText.wasTruncated) {
                                        onOutputTruncated()
                                    }
                                    deltaBatch.append(streamEvent.text)
                                    val shouldForceFirstFlush = !flushedFirstTextChunk
                                    flushedFirstTextChunk = true
                                    flushDeltaBatch(force = shouldForceFirstFlush)
                                }
                            }
                            is StreamEvent.ReasoningDelta -> {
                                if (streamEvent.text.isNotEmpty()) {
                                    if (!hasReceivedOutput && currentRun.status == ExecutionRunStatus.RUNNING) {
                                        currentRun = currentRun.copy(status = ExecutionRunStatus.STREAMING)
                                        executionRunRepository?.upsertRun(currentRun)
                                    }
                                    hasReceivedOutput = true
                                    emit(ChatRuntimeEvent.ReasoningDelta(runId, streamEvent.text))
                                }
                            }
                            is StreamEvent.UsageReported -> {
                                latestUsage = streamEvent.usage
                                emit(ChatRuntimeEvent.UsageReported(runId, streamEvent.usage))
                            }
                            is StreamEvent.Completed -> {
                                flushDeltaBatch(force = true)
                                val completedAt = maxOf(clock.nowEpochMs(), startedAtMs)
                                val latencyMs = (completedAt - startedAtMs).coerceAtLeast(0L)
                                latestUsage = streamEvent.usage
                                withContext(NonCancellable) {
                                    currentRun = currentRun.copy(
                                        status = ExecutionRunStatus.SUCCEEDED,
                                        latencyMs = latencyMs,
                                        usage = streamEvent.usage,
                                        error = null,
                                        endedAtEpochMs = completedAt
                                    )
                                    executionRunRepository?.upsertRun(currentRun)
                                    executionRunRepository?.appendEvent(
                                        ExecutionEventRecord(
                                            executionRunId = runId,
                                            eventType = "SUCCEEDED",
                                            detailSanitized = "finishReason=${streamEvent.finishReason} usage=${streamEvent.usage.source}",
                                            timestampEpochMs = completedAt
                                        )
                                    )
                                    if (convId != null && assistantMsgId != null && conversationRepository != null) {
                                        conversationRepository.appendMessage(
                                            message = ConversationMessage(
                                                id = assistantMsgId,
                                                conversationId = convId,
                                                role = MessageRole.ASSISTANT,
                                                content = persistedText.snapshot(),
                                                status = MessageStatus.COMPLETE,
                                                executionRunId = runId,
                                                createdAtEpochMs = startedAtMs
                                            ),
                                            conversationUpdatedAtEpochMs = completedAt
                                        )
                                    }
                                    terminalPersisted = true
                                }
                                attemptFinished = true
                                emit(ChatRuntimeEvent.Completed(runId, streamEvent.finishReason, streamEvent.usage, latencyMs))
                            }
                            is StreamEvent.Failed -> {
                                flushDeltaBatch(force = true)
                                val err = streamEvent.error
                                val safeError = err.copy(
                                    sanitizedMessage = RedactionPolicy.redact(err.sanitizedMessage),
                                    recoveryHint = RedactionPolicy.redact(err.recoveryHint)
                                )
                                if (request.retryPolicy.shouldRetry(safeError, attempt, hasReceivedOutput)) {
                                    attemptFailedToRetry = safeError
                                } else {
                                    val failedAt = maxOf(clock.nowEpochMs(), startedAtMs)
                                    val latencyMs = (failedAt - startedAtMs).coerceAtLeast(0L)
                                    withContext(NonCancellable) {
                                        currentRun = currentRun.copy(
                                            status = ExecutionRunStatus.FAILED,
                                            latencyMs = latencyMs,
                                            usage = latestUsage,
                                            error = safeError,
                                            endedAtEpochMs = failedAt
                                        )
                                        executionRunRepository?.upsertRun(currentRun)
                                        executionRunRepository?.appendEvent(
                                            ExecutionEventRecord(
                                                executionRunId = runId,
                                                eventType = "FAILED",
                                                detailSanitized = "category=${safeError.category} status=${safeError.httpStatus} msg=${safeError.sanitizedMessage}",
                                                timestampEpochMs = failedAt
                                            )
                                        )
                                        if (convId != null && assistantMsgId != null && conversationRepository != null) {
                                            conversationRepository.appendMessage(
                                                message = ConversationMessage(
                                                    id = assistantMsgId,
                                                    conversationId = convId,
                                                    role = MessageRole.ASSISTANT,
                                                    content = persistedText.snapshot(),
                                                    status = MessageStatus.FAILED,
                                                    executionRunId = runId,
                                                    createdAtEpochMs = startedAtMs
                                                ),
                                                conversationUpdatedAtEpochMs = failedAt
                                            )
                                        }
                                        terminalPersisted = true
                                    }
                                    attemptFinished = true
                                    emit(ChatRuntimeEvent.Failed(runId, safeError, latencyMs))
                                }
                            }
                        }
                    }

                if (attemptFinished) break

                val retryError = attemptFailedToRetry
                if (retryError != null) {
                    val delayMs = request.retryPolicy.computeBackoffMs(retryError, attempt)
                    val retryNow = maxOf(clock.nowEpochMs(), startedAtMs)
                    executionRunRepository?.appendEvent(
                        ExecutionEventRecord(
                            executionRunId = runId,
                            eventType = "RETRY_SCHEDULED",
                            detailSanitized = "nextAttempt=${attempt + 1} delayMs=$delayMs category=${retryError.category}",
                            timestampEpochMs = retryNow
                        )
                    )
                    emit(ChatRuntimeEvent.Retrying(runId, attempt + 1, delayMs, retryError))
                    if (delayMs > 0L) delay(delayMs)
                    attempt++
                    continue
                }

                // Defensive guard if provider Flow ended without Completed or Failed event.
                val endedAt = maxOf(clock.nowEpochMs(), startedAtMs)
                val latencyMs = (endedAt - startedAtMs).coerceAtLeast(0L)
                val error = NormalizedProviderError(
                    category = ProviderErrorCategory.PARSE_ERROR,
                    providerErrorCode = "INCOMPLETE_PROVIDER_FLOW",
                    sanitizedMessage = "Stream provider berakhir tanpa status selesai atau gagal.",
                    retryable = false,
                    recoveryHint = "Coba ulang permintaan."
                )
                withContext(NonCancellable) {
                    currentRun = currentRun.copy(
                        status = ExecutionRunStatus.FAILED,
                        latencyMs = latencyMs,
                        usage = latestUsage,
                        error = error,
                        endedAtEpochMs = endedAt
                    )
                    executionRunRepository?.upsertRun(currentRun)
                    executionRunRepository?.appendEvent(
                        ExecutionEventRecord(
                            executionRunId = runId,
                            eventType = "FAILED",
                            detailSanitized = "category=${error.category} code=${error.providerErrorCode}",
                            timestampEpochMs = endedAt
                        )
                    )
                    if (convId != null && assistantMsgId != null && conversationRepository != null) {
                        conversationRepository.appendMessage(
                            message = ConversationMessage(
                                id = assistantMsgId,
                                conversationId = convId,
                                role = MessageRole.ASSISTANT,
                                content = persistedText.snapshot(),
                                status = MessageStatus.FAILED,
                                executionRunId = runId,
                                createdAtEpochMs = startedAtMs
                            ),
                            conversationUpdatedAtEpochMs = endedAt
                        )
                    }
                    terminalPersisted = true
                }
                emit(ChatRuntimeEvent.Failed(runId, error, latencyMs))
                break
            }
        } catch (ex: CancellationException) {
            withContext(NonCancellable) {
                if (!terminalPersisted) {
                    deltaBatch.setLength(0)
                    val canceledAt = maxOf(clock.nowEpochMs(), startedAtMs)
                    val latencyMs = (canceledAt - startedAtMs).coerceAtLeast(0L)
                    if (hasRunPersisted) {
                        currentRun = currentRun.copy(
                            status = ExecutionRunStatus.CANCELED,
                            latencyMs = latencyMs,
                            usage = latestUsage,
                            endedAtEpochMs = canceledAt
                        )
                        executionRunRepository?.upsertRun(currentRun)
                        executionRunRepository?.appendEvent(
                            ExecutionEventRecord(
                                executionRunId = runId,
                                eventType = "CANCELED",
                                detailSanitized = "chars=${persistedText.length}",
                                timestampEpochMs = canceledAt
                            )
                        )
                    }
                    if (hasAssistantMsgPersisted && convId != null && assistantMsgId != null && conversationRepository != null) {
                        conversationRepository.appendMessage(
                            message = ConversationMessage(
                                id = assistantMsgId,
                                conversationId = convId,
                                role = MessageRole.ASSISTANT,
                                content = persistedText.snapshot(),
                                status = MessageStatus.PARTIAL_CANCELED,
                                executionRunId = runId,
                                createdAtEpochMs = startedAtMs
                            ),
                            conversationUpdatedAtEpochMs = canceledAt
                        )
                    }
                    terminalPersisted = true
                }
            }
            throw ex
        } finally {
            deltaBatch.setLength(0)
            persistedText.clear()
            withContext(NonCancellable) {
                permit?.release()
            }
        }
    }
}
