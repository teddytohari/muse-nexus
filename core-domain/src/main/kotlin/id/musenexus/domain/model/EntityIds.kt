package id.musenexus.domain.model

private fun requireNonBlankTrimmed(value: String, label: String) {
    require(value.isNotBlank()) { "$label must not be blank" }
    require(value == value.trim()) { "$label must not have leading or trailing whitespace" }
}

@JvmInline
value class ProviderId(val value: String) {
    init {
        requireNonBlankTrimmed(value, "ProviderId")
    }
}

@JvmInline
value class AgentId(val value: String) {
    init {
        requireNonBlankTrimmed(value, "AgentId")
    }
}

@JvmInline
value class ConversationId(val value: String) {
    init {
        requireNonBlankTrimmed(value, "ConversationId")
    }
}

@JvmInline
value class MessageId(val value: String) {
    init {
        requireNonBlankTrimmed(value, "MessageId")
    }
}

@JvmInline
value class ExecutionRunId(val value: String) {
    init {
        requireNonBlankTrimmed(value, "ExecutionRunId")
    }
}

@JvmInline
value class BroadcastRunId(val value: String) {
    init {
        requireNonBlankTrimmed(value, "BroadcastRunId")
    }
}

@JvmInline
value class TaskChainTemplateId(val value: String) {
    init {
        requireNonBlankTrimmed(value, "TaskChainTemplateId")
    }
}

@JvmInline
value class TaskChainRunId(val value: String) {
    init {
        requireNonBlankTrimmed(value, "TaskChainRunId")
    }
}

@JvmInline
value class ModelId(val value: String) {
    init {
        requireNonBlankTrimmed(value, "ModelId")
    }
}

@JvmInline
value class IdempotencyKey(val value: String) {
    init {
        requireNonBlankTrimmed(value, "IdempotencyKey")
    }
}

/**
 * Non-secret vault alias pointing to a credential stored in [id.musenexus.domain.security.SecretVault].
 * Explicitly rejects plaintext secret patterns so raw API keys are never persisted in DB configs.
 */
@JvmInline
value class CredentialRef(val value: String) {
    init {
        requireNonBlankTrimmed(value, "CredentialRef")
        require(SAFE_ALIAS_REGEX.matches(value)) {
            "CredentialRef must be 1..64 chars using alphanumeric, '.', '_', or '-' starting with alphanumeric"
        }
        require(!looksLikeRawApiKey(value)) {
            "CredentialRef appears to contain a raw API key instead of a vault alias"
        }
    }

    private companion object {
        val SAFE_ALIAS_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")
        val FORBIDDEN_PREFIXES_IGNORE_CASE = listOf("sk-", "ghp_", "gho_", "ghu_", "ghs_", "ghr_", "akia")

        fun looksLikeRawApiKey(candidate: String): Boolean {
            if (candidate.startsWith("AIza")) return true
            val lower = candidate.lowercase()
            return FORBIDDEN_PREFIXES_IGNORE_CASE.any { lower.startsWith(it) }
        }
    }
}
