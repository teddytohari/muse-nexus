package id.musenexus.domain.model

enum class MessageRole {
    SYSTEM,
    USER,
    ASSISTANT
}

enum class MessageStatus {
    LOCAL_USER,
    PENDING,
    STREAMING,
    COMPLETE,
    PARTIAL_CANCELED,
    PARTIAL_INTERRUPTED,
    FAILED
}

enum class ProviderStatus {
    VERIFIED,
    CUSTOM_UNVERIFIED,
    AUTH_INVALID,
    DEGRADED,
    DISABLED
}

enum class ExecutionKind {
    CHAT,
    BROADCAST_ITEM,
    TASK_CHAIN_STEP
}

enum class ExecutionRunStatus {
    QUEUED,
    RUNNING,
    STREAMING,
    SUCCEEDED,
    FAILED,
    CANCELED,
    INTERRUPTED
}

enum class UsageSource {
    REPORTED_BY_PROVIDER,
    UNAVAILABLE
}

enum class FinishReason {
    STOP,
    LENGTH,
    CONTENT_FILTER,
    TOOL_CALL,
    UNKNOWN
}

enum class BroadcastRunStatus {
    PENDING,
    RUNNING,
    COMPLETED,
    PARTIAL_FAILURE,
    CANCELED,
    INTERRUPTED
}

enum class BroadcastItemStatus {
    QUEUED,
    RUNNING,
    STREAMING,
    SUCCEEDED,
    FAILED,
    CANCELED,
    INTERRUPTED
}
