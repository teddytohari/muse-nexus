package id.musenexus.domain.taskchain

/**
 * Pure, deterministic state machine for linear durable TaskChain runs.
 * Enforces explicit truncation approval, downstream blocking on failure, and fresh run IDs on retry.
 */
object TaskChainStateMachine {

    fun transition(current: TaskChainRunState, event: TaskChainEvent): TaskChainTransitionResult =
        when (event) {
            is TaskChainEvent.Start -> handleStart(current, event)
            is TaskChainEvent.RequestTruncationApproval -> handleRequestTruncation(current, event)
            is TaskChainEvent.ApproveTruncation -> handleApproveTruncation(current, event)
            is TaskChainEvent.RejectTruncation -> handleRejectTruncation(current, event)
            is TaskChainEvent.StepStarted -> handleStepStarted(current, event)
            is TaskChainEvent.StepSucceeded -> handleStepSucceeded(current, event)
            is TaskChainEvent.StepFailed -> handleStepFailed(current, event)
            is TaskChainEvent.Pause -> handlePause(current, event)
            is TaskChainEvent.Resume -> handleResume(current, event)
            is TaskChainEvent.RetryStep -> handleRetryStep(current, event)
            is TaskChainEvent.Cancel -> handleCancel(current, event)
            is TaskChainEvent.MarkInterrupted -> handleMarkInterrupted(current, event)
        }

    private fun handleStart(current: TaskChainRunState, event: TaskChainEvent.Start): TaskChainTransitionResult {
        if (current.status != TaskChainRunStatus.PENDING) {
            return reject(current, "Can only start a chain in PENDING status")
        }
        if (event.atEpochMs < current.createdAtEpochMs) {
            return reject(current, "Start timestamp cannot precede creation timestamp")
        }
        return allowed(current.copy(status = TaskChainRunStatus.RUNNING, currentStepIndex = 0))
    }

    private fun handleRequestTruncation(
        current: TaskChainRunState,
        event: TaskChainEvent.RequestTruncationApproval
    ): TaskChainTransitionResult {
        if (current.status != TaskChainRunStatus.RUNNING) {
            return reject(current, "Can only request truncation approval while RUNNING")
        }
        if (!isValidCurrentStep(current, event.stepIndex, TaskChainStepStatus.PENDING)) {
            return reject(current, "Step ${event.stepIndex} is not the active PENDING step")
        }
        if (!previousStepSucceeded(current, event.stepIndex)) {
            return reject(current, "Previous step must succeed before proceeding")
        }
        if (event.originalLength <= current.maxHandoffChars) {
            return reject(current, "Payload length does not exceed maxHandoffChars")
        }

        val updatedSteps = current.steps.updateAt(event.stepIndex) {
            it.copy(status = TaskChainStepStatus.AWAITING_TRUNCATION_APPROVAL)
        }
        return allowed(
            current.copy(
                status = TaskChainRunStatus.AWAITING_TRUNCATION_APPROVAL,
                steps = updatedSteps
            )
        )
    }

    private fun handleApproveTruncation(
        current: TaskChainRunState,
        event: TaskChainEvent.ApproveTruncation
    ): TaskChainTransitionResult {
        if (current.status != TaskChainRunStatus.AWAITING_TRUNCATION_APPROVAL) {
            return reject(current, "Chain is not awaiting truncation approval")
        }
        if (!isValidCurrentStep(current, event.stepIndex, TaskChainStepStatus.AWAITING_TRUNCATION_APPROVAL)) {
            return reject(current, "Step ${event.stepIndex} is not awaiting truncation approval")
        }
        if (event.approvedBy.isBlank()) {
            return reject(current, "Truncation approver identifier must not be blank")
        }
        if (event.truncatedPayload.isBlank()) {
            return reject(current, "Approved truncated payload must not be blank")
        }
        if (event.truncatedPayload.length > current.maxHandoffChars) {
            return reject(current, "Approved truncated payload still exceeds maxHandoffChars")
        }
        if (event.atEpochMs < current.createdAtEpochMs) {
            return reject(current, "Approval timestamp cannot precede creation timestamp")
        }

        val updatedSteps = current.steps.updateAt(event.stepIndex) {
            it.copy(
                status = TaskChainStepStatus.PENDING,
                inputPayload = event.truncatedPayload,
                wasTruncated = true,
                truncationApprovedByUser = event.approvedBy
            )
        }
        return allowed(
            current.copy(
                status = TaskChainRunStatus.RUNNING,
                steps = updatedSteps
            )
        )
    }

    private fun handleRejectTruncation(
        current: TaskChainRunState,
        event: TaskChainEvent.RejectTruncation
    ): TaskChainTransitionResult {
        if (current.status != TaskChainRunStatus.AWAITING_TRUNCATION_APPROVAL) {
            return reject(current, "Chain is not awaiting truncation approval")
        }
        if (!isValidCurrentStep(current, event.stepIndex, TaskChainStepStatus.AWAITING_TRUNCATION_APPROVAL)) {
            return reject(current, "Step ${event.stepIndex} is not awaiting truncation approval")
        }
        if (event.atEpochMs < current.createdAtEpochMs) {
            return reject(current, "Rejection timestamp cannot precede creation timestamp")
        }

        val updatedSteps = current.steps.mapIndexed { index, step ->
            when {
                index == event.stepIndex -> step.copy(status = TaskChainStepStatus.CANCELED)
                index > event.stepIndex -> step.copy(status = TaskChainStepStatus.BLOCKED)
                else -> step
            }
        }
        return allowed(
            current.copy(
                status = TaskChainRunStatus.CANCELED,
                steps = updatedSteps,
                completedAtEpochMs = event.atEpochMs
            )
        )
    }

    private fun handleStepStarted(
        current: TaskChainRunState,
        event: TaskChainEvent.StepStarted
    ): TaskChainTransitionResult {
        if (current.status != TaskChainRunStatus.RUNNING) {
            return reject(current, "Can only start a step while chain is RUNNING")
        }
        if (!isValidCurrentStep(current, event.stepIndex, TaskChainStepStatus.PENDING)) {
            return reject(current, "Step ${event.stepIndex} is not the active PENDING step")
        }
        if (!previousStepSucceeded(current, event.stepIndex)) {
            return reject(current, "Previous step must succeed before starting step ${event.stepIndex}")
        }
        if (event.inputPayload.isBlank()) {
            return reject(current, "Step inputPayload must not be blank")
        }
        if (event.inputPayload.length > current.maxHandoffChars) {
            return reject(current, "Step inputPayload exceeds maxHandoffChars without truncation approval")
        }

        val updatedSteps = current.steps.updateAt(event.stepIndex) {
            it.copy(
                status = TaskChainStepStatus.RUNNING,
                inputPayload = event.inputPayload,
                executionRunId = event.executionRunId,
                error = null
            )
        }
        return allowed(current.copy(steps = updatedSteps))
    }

    private fun handleStepSucceeded(
        current: TaskChainRunState,
        event: TaskChainEvent.StepSucceeded
    ): TaskChainTransitionResult {
        if (current.status != TaskChainRunStatus.RUNNING) {
            return reject(current, "Can only complete a step while chain is RUNNING")
        }
        if (!isValidCurrentStep(current, event.stepIndex, TaskChainStepStatus.RUNNING)) {
            return reject(current, "Step ${event.stepIndex} is not currently RUNNING")
        }
        if (event.atEpochMs < current.createdAtEpochMs) {
            return reject(current, "Completion timestamp cannot precede creation timestamp")
        }

        val updatedSteps = current.steps.updateAt(event.stepIndex) {
            it.copy(
                status = TaskChainStepStatus.SUCCEEDED,
                outputText = event.outputText,
                error = null
            )
        }
        val isLastStep = event.stepIndex == current.steps.lastIndex
        return if (isLastStep) {
            allowed(
                current.copy(
                    status = TaskChainRunStatus.COMPLETED,
                    steps = updatedSteps,
                    completedAtEpochMs = event.atEpochMs
                )
            )
        } else {
            allowed(
                current.copy(
                    status = TaskChainRunStatus.RUNNING,
                    currentStepIndex = event.stepIndex + 1,
                    steps = updatedSteps
                )
            )
        }
    }

    private fun handleStepFailed(
        current: TaskChainRunState,
        event: TaskChainEvent.StepFailed
    ): TaskChainTransitionResult {
        if (current.status != TaskChainRunStatus.RUNNING) {
            return reject(current, "Can only fail a step while chain is RUNNING")
        }
        if (!isValidCurrentStep(current, event.stepIndex, TaskChainStepStatus.RUNNING)) {
            return reject(current, "Step ${event.stepIndex} is not currently RUNNING")
        }
        if (event.atEpochMs < current.createdAtEpochMs) {
            return reject(current, "Failure timestamp cannot precede creation timestamp")
        }

        val updatedSteps = current.steps.mapIndexed { index, step ->
            when {
                index == event.stepIndex -> step.copy(status = TaskChainStepStatus.FAILED, error = event.error)
                index > event.stepIndex -> step.copy(status = TaskChainStepStatus.BLOCKED)
                else -> step
            }
        }
        return allowed(
            current.copy(
                status = TaskChainRunStatus.FAILED,
                steps = updatedSteps,
                completedAtEpochMs = event.atEpochMs
            )
        )
    }

    private fun handlePause(current: TaskChainRunState, event: TaskChainEvent.Pause): TaskChainTransitionResult {
        if (current.status != TaskChainRunStatus.RUNNING) {
            return reject(current, "Can only pause a RUNNING chain")
        }
        if (current.currentStepIndex !in current.steps.indices) {
            return reject(current, "Step index ${current.currentStepIndex} is out of bounds")
        }
        if (current.steps[current.currentStepIndex].status == TaskChainStepStatus.RUNNING) {
            return reject(current, "Cannot pause while a step is actively executing")
        }
        if (event.atEpochMs < current.createdAtEpochMs) {
            return reject(current, "Pause timestamp cannot precede creation timestamp")
        }
        return allowed(current.copy(status = TaskChainRunStatus.PAUSED))
    }

    private fun handleResume(current: TaskChainRunState, event: TaskChainEvent.Resume): TaskChainTransitionResult {
        val currentStepPendingAfterInterStepInterrupt =
            current.status == TaskChainRunStatus.INTERRUPTED &&
                current.currentStepIndex in current.steps.indices &&
                current.steps[current.currentStepIndex].status == TaskChainStepStatus.PENDING
        if (current.status != TaskChainRunStatus.PAUSED && !currentStepPendingAfterInterStepInterrupt) {
            return reject(
                current,
                "Can only resume a PAUSED chain (or INTERRUPTED chain whose active step never started)"
            )
        }
        if (event.atEpochMs < current.createdAtEpochMs) {
            return reject(current, "Resume timestamp cannot precede creation timestamp")
        }
        return allowed(current.copy(status = TaskChainRunStatus.RUNNING))
    }

    private fun handleRetryStep(
        current: TaskChainRunState,
        event: TaskChainEvent.RetryStep
    ): TaskChainTransitionResult {
        if (current.status != TaskChainRunStatus.FAILED && current.status != TaskChainRunStatus.INTERRUPTED) {
            return reject(current, "Can only retry a step when chain is FAILED or INTERRUPTED")
        }
        if (event.stepIndex !in current.steps.indices) {
            return reject(current, "Step index ${event.stepIndex} is out of bounds")
        }
        if (event.stepIndex != current.currentStepIndex) {
            return reject(current, "Can only retry the active failed/interrupted step")
        }
        val target = current.steps[event.stepIndex]
        if (target.status != TaskChainStepStatus.FAILED && target.status != TaskChainStepStatus.INTERRUPTED) {
            return reject(current, "Target step is not FAILED or INTERRUPTED")
        }
        if (target.executionRunId == event.newExecutionRunId) {
            return reject(current, "Retry must use a new ExecutionRunId for idempotency")
        }
        if (target.inputPayload.isNullOrBlank()) {
            return reject(current, "Cannot retry step without a recorded inputPayload")
        }

        val updatedSteps = current.steps.mapIndexed { index, step ->
            when {
                index == event.stepIndex -> step.copy(
                    status = TaskChainStepStatus.RUNNING,
                    executionRunId = event.newExecutionRunId,
                    error = null
                )
                index > event.stepIndex && step.status == TaskChainStepStatus.BLOCKED ->
                    step.copy(status = TaskChainStepStatus.PENDING)
                else -> step
            }
        }
        return allowed(
            current.copy(
                status = TaskChainRunStatus.RUNNING,
                steps = updatedSteps,
                completedAtEpochMs = null
            )
        )
    }

    private fun handleCancel(current: TaskChainRunState, event: TaskChainEvent.Cancel): TaskChainTransitionResult {
        val cancelable = setOf(
            TaskChainRunStatus.PENDING,
            TaskChainRunStatus.RUNNING,
            TaskChainRunStatus.AWAITING_TRUNCATION_APPROVAL,
            TaskChainRunStatus.PAUSED
        )
        if (current.status !in cancelable) {
            return reject(current, "Cannot cancel chain in terminal or interrupted state")
        }
        if (event.atEpochMs < current.createdAtEpochMs) {
            return reject(current, "Cancel timestamp cannot precede creation timestamp")
        }

        val updatedSteps = current.steps.mapIndexed { index, step ->
            when {
                index == current.currentStepIndex && step.status != TaskChainStepStatus.SUCCEEDED ->
                    step.copy(status = TaskChainStepStatus.CANCELED)
                index > current.currentStepIndex && step.status == TaskChainStepStatus.PENDING ->
                    step.copy(status = TaskChainStepStatus.BLOCKED)
                else -> step
            }
        }
        return allowed(
            current.copy(
                status = TaskChainRunStatus.CANCELED,
                steps = updatedSteps,
                completedAtEpochMs = event.atEpochMs
            )
        )
    }

    private fun handleMarkInterrupted(
        current: TaskChainRunState,
        event: TaskChainEvent.MarkInterrupted
    ): TaskChainTransitionResult {
        if (current.status != TaskChainRunStatus.RUNNING) {
            return reject(current, "Only RUNNING chains can be marked INTERRUPTED on recovery")
        }
        if (event.atEpochMs < current.createdAtEpochMs) {
            return reject(current, "Interruption timestamp cannot precede creation timestamp")
        }

        val updatedSteps = current.steps.map { step ->
            if (step.status == TaskChainStepStatus.RUNNING) {
                step.copy(status = TaskChainStepStatus.INTERRUPTED)
            } else {
                step
            }
        }
        return allowed(
            current.copy(
                status = TaskChainRunStatus.INTERRUPTED,
                steps = updatedSteps,
                completedAtEpochMs = null
            )
        )
    }

    private fun isValidCurrentStep(
        state: TaskChainRunState,
        stepIndex: Int,
        expectedStatus: TaskChainStepStatus
    ): Boolean = stepIndex in state.steps.indices &&
        stepIndex == state.currentStepIndex &&
        state.steps[stepIndex].status == expectedStatus

    private fun previousStepSucceeded(state: TaskChainRunState, stepIndex: Int): Boolean =
        stepIndex in state.steps.indices &&
            (stepIndex == 0 || state.steps[stepIndex - 1].status == TaskChainStepStatus.SUCCEEDED)

    private fun allowed(state: TaskChainRunState) = TaskChainTransitionResult.Allowed(state)

    private fun reject(current: TaskChainRunState, reason: String) =
        TaskChainTransitionResult.Rejected(reason = reason, currentStatus = current.status)

    private fun List<TaskChainStepState>.updateAt(
        index: Int,
        transform: (TaskChainStepState) -> TaskChainStepState
    ): List<TaskChainStepState> = mapIndexed { i, item -> if (i == index) transform(item) else item }
}
