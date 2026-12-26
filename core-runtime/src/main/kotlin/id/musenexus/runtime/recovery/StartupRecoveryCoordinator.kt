package id.musenexus.runtime.recovery

import id.musenexus.domain.repository.BroadcastRepository
import id.musenexus.domain.repository.ConversationRepository
import id.musenexus.domain.repository.ExecutionRunRepository
import id.musenexus.domain.repository.TaskChainRepository
import id.musenexus.runtime.common.RuntimeClock
import id.musenexus.runtime.common.SystemRuntimeClock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class StartupRecoveryReport(
    val recoveredAtEpochMs: Long,
    val interruptedExecutionRunsCount: Int,
    val canceledQueuedRunsCount: Int,
    val interruptedMessagesCount: Int,
    val interruptedBroadcastRunsCount: Int,
    val interruptedTaskChainsCount: Int
) {
    val totalRecoveredArtifacts: Int
        get() = interruptedExecutionRunsCount +
            canceledQueuedRunsCount +
            interruptedMessagesCount +
            interruptedBroadcastRunsCount +
            interruptedTaskChainsCount

    val hadIncompleteWork: Boolean
        get() = totalRecoveredArtifacts > 0
}

/**
 * Process-death and cold-start runtime state reconciliation coordinator.
 *
 * Durability & cost-safety contract:
 * - Converts orphaned `RUNNING`/`STREAMING` execution runs to `INTERRUPTED` and orphaned `QUEUED`
 *   execution runs to `CANCELED` (since queued runs were never transmitted to providers).
 * - Converts incomplete `PENDING`/`STREAMING` assistant chat messages to `PARTIAL_INTERRUPTED`.
 * - Converts active `TaskChain` and `Broadcast` runs to `INTERRUPTED` via repository contracts
 *   without touching already-`SUCCEEDED` steps or items.
 * - Strictly idempotent and NEVER auto-retries potentially billed provider calls on startup;
 *   user consent is required via `TaskChainExecutor.retryStep` / `resumeRun` (for clean inter-step)
 *   or `BroadcastExecutor.retryPersistedTargets`.
 */
class StartupRecoveryCoordinator(
    private val executionRunRepository: ExecutionRunRepository,
    private val conversationRepository: ConversationRepository,
    private val taskChainRepository: TaskChainRepository,
    private val broadcastRepository: BroadcastRepository? = null,
    private val clock: RuntimeClock = SystemRuntimeClock
) {
    private val mutex = Mutex()

    suspend fun recoverOnStartup(): StartupRecoveryReport = mutex.withLock {
        val now = clock.nowEpochMs()
        val interruptedRuns = executionRunRepository.markInFlightRunsInterrupted(now)
        val canceledQueuedRuns = executionRunRepository.markQueuedRunsCanceled(now)
        val interruptedMessages = conversationRepository.markInFlightMessagesInterrupted()
        val interruptedBroadcasts = broadcastRepository?.markInFlightBroadcastsInterrupted(now) ?: 0
        val interruptedChains = taskChainRepository.markRunningChainsInterrupted(now)

        StartupRecoveryReport(
            recoveredAtEpochMs = now,
            interruptedExecutionRunsCount = interruptedRuns,
            canceledQueuedRunsCount = canceledQueuedRuns,
            interruptedMessagesCount = interruptedMessages,
            interruptedBroadcastRunsCount = interruptedBroadcasts,
            interruptedTaskChainsCount = interruptedChains
        )
    }
}
