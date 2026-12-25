package id.musenexus.domain.taskchain

import id.musenexus.domain.model.AgentId
import id.musenexus.domain.model.ExecutionRunId
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.ProviderId
import id.musenexus.domain.model.TaskChainRunId
import id.musenexus.domain.provider.NormalizedProviderError

object TaskChainConstants {
    const val MAX_MVP_CHAIN_STEPS: Int = 5
    const val DEFAULT_MAX_HANDOFF_CHARS: Int = 16_000
}

enum class TaskChainRunStatus {
    PENDING,
    RUNNING,
    AWAITING_TRUNCATION_APPROVAL,
    PAUSED,
    FAILED,
    CANCELED,
    INTERRUPTED,
    COMPLETED
}

enum class TaskChainStepStatus {
    PENDING,
    AWAITING_TRUNCATION_APPROVAL,
    RUNNING,
    SUCCEEDED,
    FAILED,
    BLOCKED,
    CANCELED,
    INTERRUPTED
}

data class TaskChainStepDefinition(
    val stepOrder: Int,
    val agentId: AgentId,
    val agentNameSnapshot: String,
    val providerId: ProviderId,
    val modelId: ModelId,
    val instructionTemplate: String
) {
    init {
        require(stepOrder >= 0) { "stepOrder must be >= 0" }
        require(agentNameSnapshot.isNotBlank()) { "agentNameSnapshot must not be blank" }
        require(instructionTemplate.isNotBlank()) { "instructionTemplate must not be blank" }
    }
}

data class TaskChainStepState(
    val definition: TaskChainStepDefinition,
    val status: TaskChainStepStatus = TaskChainStepStatus.PENDING,
    val inputPayload: String? = null,
    val outputText: String? = null,
    val wasTruncated: Boolean = false,
    val truncationApprovedByUser: String? = null,
    val executionRunId: ExecutionRunId? = null,
    val error: NormalizedProviderError? = null
)

data class TaskChainRunState(
    val runId: TaskChainRunId,
    val templateNameSnapshot: String,
    val initialInput: String,
    val maxHandoffChars: Int = TaskChainConstants.DEFAULT_MAX_HANDOFF_CHARS,
    val status: TaskChainRunStatus = TaskChainRunStatus.PENDING,
    val currentStepIndex: Int = 0,
    val steps: List<TaskChainStepState>,
    val createdAtEpochMs: Long,
    val completedAtEpochMs: Long? = null
) {
    init {
        require(templateNameSnapshot.isNotBlank()) { "templateNameSnapshot must not be blank" }
        require(initialInput.isNotBlank()) { "initialInput must not be blank" }
        require(maxHandoffChars >= 1) { "maxHandoffChars must be >= 1" }
        require(steps.size in 1..TaskChainConstants.MAX_MVP_CHAIN_STEPS) {
            "TaskChain steps count must be within 1..${TaskChainConstants.MAX_MVP_CHAIN_STEPS}"
        }
        steps.forEachIndexed { index, step ->
            require(step.definition.stepOrder == index) {
                "TaskChain stepOrder must be contiguous starting at 0 (expected $index, got ${step.definition.stepOrder})"
            }
        }
        require(currentStepIndex in steps.indices) { "currentStepIndex out of bounds" }
        require(createdAtEpochMs >= 0L) { "createdAtEpochMs must be >= 0" }
        if (completedAtEpochMs != null) {
            require(completedAtEpochMs >= createdAtEpochMs) { "completedAtEpochMs must be >= createdAtEpochMs" }
        }
    }
}

sealed interface TaskChainEvent {
    data class Start(val atEpochMs: Long) : TaskChainEvent
    data class RequestTruncationApproval(val stepIndex: Int, val originalLength: Int) : TaskChainEvent
    data class ApproveTruncation(
        val stepIndex: Int,
        val truncatedPayload: String,
        val approvedBy: String,
        val atEpochMs: Long
    ) : TaskChainEvent
    data class RejectTruncation(val stepIndex: Int, val atEpochMs: Long) : TaskChainEvent
    data class StepStarted(
        val stepIndex: Int,
        val inputPayload: String,
        val executionRunId: ExecutionRunId
    ) : TaskChainEvent
    data class StepSucceeded(
        val stepIndex: Int,
        val outputText: String,
        val atEpochMs: Long
    ) : TaskChainEvent
    data class StepFailed(
        val stepIndex: Int,
        val error: NormalizedProviderError,
        val atEpochMs: Long
    ) : TaskChainEvent
    data class Pause(val atEpochMs: Long) : TaskChainEvent
    data class Resume(val atEpochMs: Long) : TaskChainEvent
    data class RetryStep(val stepIndex: Int, val newExecutionRunId: ExecutionRunId) : TaskChainEvent
    data class Cancel(val atEpochMs: Long) : TaskChainEvent
    data class MarkInterrupted(val atEpochMs: Long) : TaskChainEvent
}

sealed interface TaskChainTransitionResult {
    data class Allowed(val state: TaskChainRunState) : TaskChainTransitionResult
    data class Rejected(val reason: String, val currentStatus: TaskChainRunStatus) : TaskChainTransitionResult
}
