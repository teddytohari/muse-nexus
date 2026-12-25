package id.musenexus.domain.resource

import id.musenexus.domain.taskchain.TaskChainConstants

enum class MemoryPressureLevel {
    NORMAL,
    RUNNING_MODERATE,
    RUNNING_LOW,
    RUNNING_CRITICAL
}

data class ResourceBudgetConfig(
    val userMaxConcurrency: Int = DEFAULT_CONCURRENCY,
    val streamBufferWindowMs: Long = DEFAULT_STREAM_BUFFER_WINDOW_MS,
    val maxActiveBroadcastAgents: Int = DEFAULT_MAX_BROADCAST_AGENTS,
    val maxChainSteps: Int = TaskChainConstants.MAX_MVP_CHAIN_STEPS
) {
    init {
        require(userMaxConcurrency in MIN_CONCURRENCY..MAX_CONCURRENCY) {
            "userMaxConcurrency must be within $MIN_CONCURRENCY..$MAX_CONCURRENCY"
        }
        require(streamBufferWindowMs in MIN_STREAM_BUFFER_WINDOW_MS..MAX_STREAM_BUFFER_WINDOW_MS) {
            "streamBufferWindowMs must be within $MIN_STREAM_BUFFER_WINDOW_MS..$MAX_STREAM_BUFFER_WINDOW_MS"
        }
        require(maxActiveBroadcastAgents in 2..MAX_ALLOWED_BROADCAST_AGENTS) {
            "maxActiveBroadcastAgents must be within 2..$MAX_ALLOWED_BROADCAST_AGENTS"
        }
        require(maxChainSteps in 1..TaskChainConstants.MAX_MVP_CHAIN_STEPS) {
            "maxChainSteps must be within 1..${TaskChainConstants.MAX_MVP_CHAIN_STEPS}"
        }
    }

    companion object {
        const val MIN_CONCURRENCY: Int = 1
        const val DEFAULT_CONCURRENCY: Int = 2
        const val MAX_CONCURRENCY: Int = 3
        const val MIN_STREAM_BUFFER_WINDOW_MS: Long = 16L
        const val DEFAULT_STREAM_BUFFER_WINDOW_MS: Long = 50L
        const val MAX_STREAM_BUFFER_WINDOW_MS: Long = 500L
        const val DEFAULT_MAX_BROADCAST_AGENTS: Int = 5
        const val MAX_ALLOWED_BROADCAST_AGENTS: Int = 10
        const val BROADCAST_CONFIRMATION_THRESHOLD: Int = 3
    }
}

data class ResourceBudgetDecision(
    val effectiveConcurrency: Int,
    val shouldThrottleUiUpdates: Boolean,
    val streamFlushIntervalMs: Long,
    val shouldPauseNewQueuedWork: Boolean,
    val reason: String
)

/**
 * Adaptive concurrency and UI-throttling policy tuned for 6 GB RAM Android devices.
 */
object ResourceBudgetPolicy {

    private const val REDUCED_FLUSH_INTERVAL_MS: Long = 100L
    private const val CRITICAL_FLUSH_INTERVAL_MS: Long = 200L

    fun evaluate(
        config: ResourceBudgetConfig,
        pressure: MemoryPressureLevel,
        batterySaverActive: Boolean = false
    ): ResourceBudgetDecision = when {
        pressure == MemoryPressureLevel.RUNNING_CRITICAL -> ResourceBudgetDecision(
            effectiveConcurrency = ResourceBudgetConfig.MIN_CONCURRENCY,
            shouldThrottleUiUpdates = true,
            streamFlushIntervalMs = maxOf(config.streamBufferWindowMs, CRITICAL_FLUSH_INTERVAL_MS),
            shouldPauseNewQueuedWork = true,
            reason = "Critical memory pressure: pausing additional queued runs"
        )
        pressure == MemoryPressureLevel.RUNNING_LOW -> ResourceBudgetDecision(
            effectiveConcurrency = ResourceBudgetConfig.MIN_CONCURRENCY,
            shouldThrottleUiUpdates = true,
            streamFlushIntervalMs = maxOf(config.streamBufferWindowMs, REDUCED_FLUSH_INTERVAL_MS),
            shouldPauseNewQueuedWork = false,
            reason = "Low memory pressure: clamped concurrency to 1 and throttled UI updates"
        )
        pressure == MemoryPressureLevel.RUNNING_MODERATE -> ResourceBudgetDecision(
            effectiveConcurrency = ResourceBudgetConfig.MIN_CONCURRENCY,
            shouldThrottleUiUpdates = true,
            streamFlushIntervalMs = maxOf(config.streamBufferWindowMs, REDUCED_FLUSH_INTERVAL_MS),
            shouldPauseNewQueuedWork = false,
            reason = "Moderate memory pressure: clamped concurrency to 1 and throttled UI updates"
        )
        batterySaverActive -> ResourceBudgetDecision(
            effectiveConcurrency = ResourceBudgetConfig.MIN_CONCURRENCY,
            shouldThrottleUiUpdates = true,
            streamFlushIntervalMs = maxOf(config.streamBufferWindowMs, REDUCED_FLUSH_INTERVAL_MS),
            shouldPauseNewQueuedWork = false,
            reason = "Battery Saver active: clamped concurrency to 1"
        )
        else -> ResourceBudgetDecision(
            effectiveConcurrency = config.userMaxConcurrency,
            shouldThrottleUiUpdates = false,
            streamFlushIntervalMs = config.streamBufferWindowMs,
            shouldPauseNewQueuedWork = false,
            reason = "Normal resource headroom"
        )
    }

    fun canLaunchAdditionalRun(decision: ResourceBudgetDecision, activeRunsCount: Int): Boolean {
        require(activeRunsCount >= 0) { "activeRunsCount must be >= 0" }
        return !decision.shouldPauseNewQueuedWork && activeRunsCount < decision.effectiveConcurrency
    }

    fun requiresBroadcastConfirmation(selectedAgentCount: Int): Boolean {
        require(selectedAgentCount >= 1) { "selectedAgentCount must be >= 1" }
        return selectedAgentCount > ResourceBudgetConfig.BROADCAST_CONFIRMATION_THRESHOLD
    }
}
