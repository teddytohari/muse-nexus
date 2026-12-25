package id.musenexus.domain.model

/**
 * Pure transition validator for [ExecutionRunStatus] as specified in docs/architecture/DATA_MODEL.md.
 */
object ExecutionRunStateMachine {

    private val allowedTransitions: Map<ExecutionRunStatus, Set<ExecutionRunStatus>> = mapOf(
        ExecutionRunStatus.QUEUED to setOf(
            ExecutionRunStatus.RUNNING,
            ExecutionRunStatus.CANCELED
        ),
        ExecutionRunStatus.RUNNING to setOf(
            ExecutionRunStatus.STREAMING,
            ExecutionRunStatus.SUCCEEDED,
            ExecutionRunStatus.FAILED,
            ExecutionRunStatus.CANCELED,
            ExecutionRunStatus.INTERRUPTED
        ),
        ExecutionRunStatus.STREAMING to setOf(
            ExecutionRunStatus.SUCCEEDED,
            ExecutionRunStatus.FAILED,
            ExecutionRunStatus.CANCELED,
            ExecutionRunStatus.INTERRUPTED
        ),
        ExecutionRunStatus.SUCCEEDED to emptySet(),
        ExecutionRunStatus.FAILED to emptySet(),
        ExecutionRunStatus.CANCELED to emptySet(),
        ExecutionRunStatus.INTERRUPTED to emptySet()
    )

    fun canTransition(from: ExecutionRunStatus, to: ExecutionRunStatus): Boolean =
        allowedTransitions[from]?.contains(to) == true

    fun isTerminal(status: ExecutionRunStatus): Boolean =
        allowedTransitions[status]?.isEmpty() == true
}
