package id.musenexus.domain.taskchain

import id.musenexus.domain.model.AgentId
import id.musenexus.domain.model.ExecutionRunId
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.ProviderId
import id.musenexus.domain.model.TaskChainRunId
import id.musenexus.domain.provider.NormalizedProviderError
import id.musenexus.domain.provider.ProviderErrorCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskChainAndHandoffTest {

    private fun createThreeStepChain(maxHandoffChars: Int = 100): TaskChainRunState {
        val steps = (0..2).map { index ->
            TaskChainStepState(
                definition = TaskChainStepDefinition(
                    stepOrder = index,
                    agentId = AgentId("agent-$index"),
                    agentNameSnapshot = "Agent $index",
                    providerId = ProviderId("prov-$index"),
                    modelId = ModelId("model-$index"),
                    instructionTemplate = "Step $index: {{prev_output}}"
                )
            )
        }
        return TaskChainRunState(
            runId = TaskChainRunId("chain-1"),
            templateNameSnapshot = "Riset → Ringkas → Review",
            initialInput = "Input awal",
            maxHandoffChars = maxHandoffChars,
            steps = steps,
            createdAtEpochMs = 1000L
        )
    }

    private fun assertAllowed(result: TaskChainTransitionResult): TaskChainRunState {
        assertTrue("Expected Allowed but got $result", result is TaskChainTransitionResult.Allowed)
        return (result as TaskChainTransitionResult.Allowed).state
    }

    private fun assertRejected(result: TaskChainTransitionResult) {
        assertTrue("Expected Rejected but got $result", result is TaskChainTransitionResult.Rejected)
    }

    @Test
    fun happyPathCompletesAllThreeStepsAndSetsCompletedTimestamp() {
        var state = createThreeStepChain()
        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.Start(1010L)))
        assertEquals(TaskChainRunStatus.RUNNING, state.status)

        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.StepStarted(0, "in-0", ExecutionRunId("r0"))))
        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.StepSucceeded(0, "out-0", 1100L)))
        assertEquals(1, state.currentStepIndex)
        assertEquals(TaskChainRunStatus.RUNNING, state.status)

        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.StepStarted(1, "in-1", ExecutionRunId("r1"))))
        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.StepSucceeded(1, "out-1", 1200L)))
        assertEquals(2, state.currentStepIndex)

        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.StepStarted(2, "in-2", ExecutionRunId("r2"))))
        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.StepSucceeded(2, "out-2", 1300L)))
        assertEquals(TaskChainRunStatus.COMPLETED, state.status)
        assertEquals(1300L, state.completedAtEpochMs)

        // Terminal state must reject subsequent transitions
        assertRejected(TaskChainStateMachine.transition(state, TaskChainEvent.Cancel(1400L)))
        assertRejected(TaskChainStateMachine.transition(state, TaskChainEvent.MarkInterrupted(1400L)))
    }

    @Test
    fun failureBlocksDownstreamStepsAndRetryRequiresFreshExecutionRunId() {
        val error = NormalizedProviderError(
            category = ProviderErrorCategory.SERVER_ERROR,
            httpStatus = 500,
            sanitizedMessage = "Server error",
            retryable = true,
            recoveryHint = "Ulangi langkah."
        )
        var state = createThreeStepChain()
        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.Start(1010L)))
        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.StepStarted(0, "in-0", ExecutionRunId("r0"))))
        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.StepSucceeded(0, "out-0", 1100L)))
        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.StepStarted(1, "in-1", ExecutionRunId("r1"))))
        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.StepFailed(1, error, 1200L)))

        assertEquals(TaskChainRunStatus.FAILED, state.status)
        assertEquals(TaskChainStepStatus.SUCCEEDED, state.steps[0].status)
        assertEquals(TaskChainStepStatus.FAILED, state.steps[1].status)
        assertEquals(TaskChainStepStatus.BLOCKED, state.steps[2].status)

        // Starting step 2 while step 1 failed must be rejected
        assertRejected(TaskChainStateMachine.transition(state, TaskChainEvent.StepStarted(2, "fake", ExecutionRunId("r2"))))
        // Retrying with the same ExecutionRunId must be rejected for idempotency
        assertRejected(TaskChainStateMachine.transition(state, TaskChainEvent.RetryStep(1, ExecutionRunId("r1"))))

        // Retrying with a new ExecutionRunId restores downstream BLOCKED step to PENDING without rerunning step 0
        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.RetryStep(1, ExecutionRunId("r1-retry"))))
        assertEquals(TaskChainRunStatus.RUNNING, state.status)
        assertNull(state.completedAtEpochMs)
        assertEquals(TaskChainStepStatus.SUCCEEDED, state.steps[0].status)
        assertEquals(TaskChainStepStatus.RUNNING, state.steps[1].status)
        assertEquals(ExecutionRunId("r1-retry"), state.steps[1].executionRunId)
        assertNull(state.steps[1].error)
        assertEquals(TaskChainStepStatus.PENDING, state.steps[2].status)
    }

    @Test
    fun retryWithOutOfBoundsIndicesIsRejectedWithoutMutatingState() {
        val error = NormalizedProviderError(
            category = ProviderErrorCategory.SERVER_ERROR,
            httpStatus = 500,
            sanitizedMessage = "Server error",
            retryable = true,
            recoveryHint = "Ulangi langkah."
        )
        var failedState = createThreeStepChain()
        failedState = assertAllowed(TaskChainStateMachine.transition(failedState, TaskChainEvent.Start(1010L)))
        failedState = assertAllowed(TaskChainStateMachine.transition(failedState, TaskChainEvent.StepStarted(0, "in-0", ExecutionRunId("r0"))))
        failedState = assertAllowed(TaskChainStateMachine.transition(failedState, TaskChainEvent.StepFailed(0, error, 1100L)))
        val snapshot = failedState.copy()

        val negativeResult = TaskChainStateMachine.transition(
            failedState,
            TaskChainEvent.RetryStep(-1, ExecutionRunId("r-neg"))
        )
        assertTrue("Expected Rejected for index -1", negativeResult is TaskChainTransitionResult.Rejected)
        val negativeRejected = negativeResult as TaskChainTransitionResult.Rejected
        assertEquals(TaskChainRunStatus.FAILED, negativeRejected.currentStatus)
        assertTrue("Expected explicit out-of-bounds reason, got: ${negativeRejected.reason}", negativeRejected.reason.contains("out of bounds"))
        assertEquals(snapshot, failedState)

        val upperBoundResult = TaskChainStateMachine.transition(
            failedState,
            TaskChainEvent.RetryStep(failedState.steps.size, ExecutionRunId("r-oob"))
        )
        assertTrue("Expected Rejected for index == steps.size", upperBoundResult is TaskChainTransitionResult.Rejected)
        val upperRejected = upperBoundResult as TaskChainTransitionResult.Rejected
        assertEquals(TaskChainRunStatus.FAILED, upperRejected.currentStatus)
        assertTrue("Expected explicit out-of-bounds reason, got: ${upperRejected.reason}", upperRejected.reason.contains("out of bounds"))
        assertEquals(snapshot, failedState)
    }

    @Test
    fun indexBasedEventsRejectOutOfBoundsIndicesWithoutException() {
        var running = createThreeStepChain(maxHandoffChars = 20)
        running = assertAllowed(TaskChainStateMachine.transition(running, TaskChainEvent.Start(1010L)))

        val oobIndices = listOf(-1, running.steps.size)
        val sampleError = NormalizedProviderError(
            category = ProviderErrorCategory.TIMEOUT,
            sanitizedMessage = "Timeout",
            retryable = true,
            recoveryHint = "Coba lagi."
        )
        for (idx in oobIndices) {
            assertRejected(TaskChainStateMachine.transition(running, TaskChainEvent.RequestTruncationApproval(idx, 50)))
            assertRejected(TaskChainStateMachine.transition(running, TaskChainEvent.StepStarted(idx, "in", ExecutionRunId("r-$idx"))))
            assertRejected(TaskChainStateMachine.transition(running, TaskChainEvent.StepSucceeded(idx, "out", 1100L)))
            assertRejected(TaskChainStateMachine.transition(running, TaskChainEvent.StepFailed(idx, sampleError, 1100L)))
        }

        val awaiting = assertAllowed(
            TaskChainStateMachine.transition(running, TaskChainEvent.RequestTruncationApproval(0, 50))
        )
        for (idx in oobIndices) {
            assertRejected(TaskChainStateMachine.transition(awaiting, TaskChainEvent.ApproveTruncation(idx, "ok", "user", 1100L)))
            assertRejected(TaskChainStateMachine.transition(awaiting, TaskChainEvent.RejectTruncation(idx, 1100L)))
        }
    }

    @Test
    fun truncationApprovalFlowEnforcesExplicitUserConsentAndRejectsSilentBypass() {
        var state = createThreeStepChain(maxHandoffChars = 20)
        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.Start(1010L)))

        // Attempting to start with oversized payload must be rejected
        assertRejected(
            TaskChainStateMachine.transition(state, TaskChainEvent.StepStarted(0, "x".repeat(25), ExecutionRunId("r0")))
        )

        state = assertAllowed(
            TaskChainStateMachine.transition(state, TaskChainEvent.RequestTruncationApproval(0, originalLength = 25))
        )
        assertEquals(TaskChainRunStatus.AWAITING_TRUNCATION_APPROVAL, state.status)
        assertEquals(TaskChainStepStatus.AWAITING_TRUNCATION_APPROVAL, state.steps[0].status)

        // Reject blank approver or payload still over maxHandoffChars
        assertRejected(
            TaskChainStateMachine.transition(state, TaskChainEvent.ApproveTruncation(0, "short", " ", 1020L))
        )
        assertRejected(
            TaskChainStateMachine.transition(state, TaskChainEvent.ApproveTruncation(0, "x".repeat(21), "user", 1020L))
        )

        state = assertAllowed(
            TaskChainStateMachine.transition(state, TaskChainEvent.ApproveTruncation(0, "truncated-payload", "user", 1020L))
        )
        assertEquals(TaskChainRunStatus.RUNNING, state.status)
        assertTrue(state.steps[0].wasTruncated)
        assertEquals("user", state.steps[0].truncationApprovedByUser)
        assertEquals(TaskChainStepStatus.PENDING, state.steps[0].status)

        // Separate branch: rejecting truncation cancels chain explicitly
        var rejectState = createThreeStepChain(maxHandoffChars = 20)
        rejectState = assertAllowed(TaskChainStateMachine.transition(rejectState, TaskChainEvent.Start(1010L)))
        rejectState = assertAllowed(TaskChainStateMachine.transition(rejectState, TaskChainEvent.RequestTruncationApproval(0, 30)))
        rejectState = assertAllowed(TaskChainStateMachine.transition(rejectState, TaskChainEvent.RejectTruncation(0, 1020L)))
        assertEquals(TaskChainRunStatus.CANCELED, rejectState.status)
        assertEquals(TaskChainStepStatus.CANCELED, rejectState.steps[0].status)
        assertEquals(TaskChainStepStatus.BLOCKED, rejectState.steps[1].status)
    }

    @Test
    fun pauseResumeAndInterruptionRecoveryPreserveTruthfulState() {
        var state = createThreeStepChain()
        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.Start(1010L)))
        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.Pause(1020L)))
        assertEquals(TaskChainRunStatus.PAUSED, state.status)

        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.Resume(1030L)))
        assertEquals(TaskChainRunStatus.RUNNING, state.status)

        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.StepStarted(0, "in-0", ExecutionRunId("r0"))))
        // Cannot pause while step is actively executing
        assertRejected(TaskChainStateMachine.transition(state, TaskChainEvent.Pause(1040L)))

        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.MarkInterrupted(1050L)))
        assertEquals(TaskChainRunStatus.INTERRUPTED, state.status)
        assertEquals(TaskChainStepStatus.INTERRUPTED, state.steps[0].status)
        assertEquals(TaskChainStepStatus.PENDING, state.steps[1].status)

        // Actively interrupted step (provider may have received call) MUST reject auto-resume
        assertRejected(TaskChainStateMachine.transition(state, TaskChainEvent.Resume(1060L)))
    }

    @Test
    fun interStepInterruptionWhenNextStepNeverStartedAllowsSafeResumeWithoutRerunningCompletedStep() {
        var state = createThreeStepChain()
        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.Start(1010L)))
        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.StepStarted(0, "in-0", ExecutionRunId("r0"))))
        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.StepSucceeded(0, "out-0", 1100L)))
        // Crash happens before Step 1 starts -> currentStepIndex=1, step 1 still PENDING
        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.MarkInterrupted(1150L)))
        assertEquals(TaskChainRunStatus.INTERRUPTED, state.status)
        assertEquals(TaskChainStepStatus.SUCCEEDED, state.steps[0].status)
        assertEquals(TaskChainStepStatus.PENDING, state.steps[1].status)

        state = assertAllowed(TaskChainStateMachine.transition(state, TaskChainEvent.Resume(1200L)))
        assertEquals(TaskChainRunStatus.RUNNING, state.status)
        assertEquals(1, state.currentStepIndex)
        assertEquals(TaskChainStepStatus.SUCCEEDED, state.steps[0].status)
    }

    @Test
    fun taskChainRunStateEnforcesMaxStepsAndContiguousOrder() {
        val tooManySteps = (0..TaskChainConstants.MAX_MVP_CHAIN_STEPS).map { index ->
            TaskChainStepState(
                definition = TaskChainStepDefinition(
                    stepOrder = index,
                    agentId = AgentId("a-$index"),
                    agentNameSnapshot = "A $index",
                    providerId = ProviderId("p-$index"),
                    modelId = ModelId("m-$index"),
                    instructionTemplate = "Run"
                )
            )
        }
        assertThrowsIllegalArg {
            TaskChainRunState(
                runId = TaskChainRunId("c"),
                templateNameSnapshot = "Too many",
                initialInput = "hi",
                maxHandoffChars = 100,
                steps = tooManySteps,
                createdAtEpochMs = 0L
            )
        }

        val gapSteps = listOf(0, 2).map { index ->
            TaskChainStepState(
                definition = TaskChainStepDefinition(
                    stepOrder = index,
                    agentId = AgentId("a-$index"),
                    agentNameSnapshot = "A $index",
                    providerId = ProviderId("p-$index"),
                    modelId = ModelId("m-$index"),
                    instructionTemplate = "Run"
                )
            )
        }
        assertThrowsIllegalArg {
            TaskChainRunState(
                runId = TaskChainRunId("c"),
                templateNameSnapshot = "Gap",
                initialInput = "hi",
                maxHandoffChars = 100,
                steps = gapSteps,
                createdAtEpochMs = 0L
            )
        }
    }

    @Test
    fun handoffBuilderPerformsSinglePassSubstitutionAndNeverTruncatesSilently() {
        val ready = HandoffBuilder.build(
            stepOrder = 1,
            instructionTemplate = "Ringkas: {{prev_output}} | Awal: {{initial_input}}",
            initialInput = "TOPIK_RAHASIA",
            previousOutput = "Hasil mengandung {{initial_input}} literal",
            maxHandoffChars = 200
        )
        assertTrue(ready is HandoffResult.Ready)
        val payload = (ready as HandoffResult.Ready).payload
        // Must NOT expand {{initial_input}} inside previousOutput (single-pass safety)
        assertEquals(
            "Ringkas: Hasil mengandung {{initial_input}} literal | Awal: TOPIK_RAHASIA",
            payload
        )

        val oversized = HandoffBuilder.build(
            stepOrder = 1,
            instructionTemplate = "Analisa:\n{{prev_output}}",
            initialInput = "Awal",
            previousOutput = "A".repeat(120),
            maxHandoffChars = 60
        )
        assertTrue(oversized is HandoffResult.TruncationRequired)
        val req = oversized as HandoffResult.TruncationRequired
        assertTrue(req.originalLength > 60)
        assertTrue(req.droppedChars > 0)
        assertTrue(req.proposedTruncatedPayload.length <= 60)

        val confirmed = HandoffBuilder.confirmTruncation(req, "user-1")
        assertEquals(req.proposedTruncatedPayload, confirmed.payload)
        assertEquals("user-1", confirmed.approvedBy)
        assertThrowsIllegalArg { HandoffBuilder.confirmTruncation(req, " ") }

        // Missing previous output on step > 0 must fail loudly
        assertThrowsIllegalArg {
            HandoffBuilder.build(
                stepOrder = 1,
                instructionTemplate = "{{prev_output}}",
                initialInput = "Awal",
                previousOutput = null,
                maxHandoffChars = 100
            )
        }
    }

    @Test
    fun handoffBuilderHandlesSmallBoundaryWithoutSplittingSurrogatePair() {
        val emojiOutput = "\uD83D\uDE00".repeat(10) // 20 UTF-16 code units
        val result = HandoffBuilder.build(
            stepOrder = 0,
            instructionTemplate = "{{initial_input}}",
            initialInput = emojiOutput,
            previousOutput = null,
            maxHandoffChars = 5 // odd limit right in the middle of a surrogate pair
        )
        assertTrue(result is HandoffResult.TruncationRequired)
        val truncated = (result as HandoffResult.TruncationRequired).proposedTruncatedPayload
        assertTrue(truncated.length <= 5)
        assertTrue(!Character.isHighSurrogate(truncated.last()))
    }

    private fun assertThrowsIllegalArg(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }
}
