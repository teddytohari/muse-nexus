package id.musenexus.domain.model

import id.musenexus.domain.provider.NormalizedProviderError
import id.musenexus.domain.provider.ProviderErrorCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainModelsTest {

    @Test
    fun typedIdsAcceptValidValuesAndRejectBlankOrPaddedStrings() {
        assertEquals("openai-main", ProviderId("openai-main").value)
        assertEquals("gpt-4o-mini", ModelId("gpt-4o-mini").value)
        assertEquals("agent_1", AgentId("agent_1").value)
        assertEquals("conv-1", ConversationId("conv-1").value)
        assertEquals("msg-1", MessageId("msg-1").value)
        assertEquals("run-1", ExecutionRunId("run-1").value)
        assertEquals("bc-1", BroadcastRunId("bc-1").value)
        assertEquals("tpl-1", TaskChainTemplateId("tpl-1").value)
        assertEquals("chain-1", TaskChainRunId("chain-1").value)
        assertEquals("idem-123", IdempotencyKey("idem-123").value)

        assertThrowsIllegalArg { ProviderId("") }
        assertThrowsIllegalArg { ProviderId("   ") }
        assertThrowsIllegalArg { ModelId(" gpt-4o") }
        assertThrowsIllegalArg { AgentId("agent_1 ") }
        assertThrowsIllegalArg { IdempotencyKey("\t") }
    }

    @Test
    fun credentialRefAllowsSafeAliasAndRejectsPlaintextApiKeys() {
        assertEquals("openai_default.key-1", CredentialRef("openai_default.key-1").value)

        assertThrowsIllegalArg { CredentialRef("") }
        assertThrowsIllegalArg { CredentialRef("key with spaces") }
        assertThrowsIllegalArg { CredentialRef("-leading-dash") }
        assertThrowsIllegalArg { CredentialRef("a".repeat(65)) }
        assertThrowsIllegalArg { CredentialRef("sk-" + "1234567890abcdefghij") }
        assertThrowsIllegalArg { CredentialRef("AIza" + "SyDummyKey1234567890123456") }
        assertThrowsIllegalArg { CredentialRef("ghp_" + "1234567890abcdefghij") }
        assertThrowsIllegalArg { CredentialRef("AKIA" + "IOSFODNN7EXAMPLE") }
    }

    @Test
    fun tokenUsageUnavailableRequiresAllNullCounts() {
        val unavailable = TokenUsage.unavailable()
        assertEquals(UsageSource.UNAVAILABLE, unavailable.source)
        assertNull(unavailable.inputTokens)
        assertNull(unavailable.outputTokens)
        assertNull(unavailable.totalTokens)

        assertThrowsIllegalArg {
            TokenUsage(inputTokens = 0, outputTokens = null, totalTokens = null, source = UsageSource.UNAVAILABLE)
        }
        assertThrowsIllegalArg {
            TokenUsage(inputTokens = null, outputTokens = 10, totalTokens = null, source = UsageSource.UNAVAILABLE)
        }
    }

    @Test
    fun tokenUsageReportedValidatesNonNegativeCountsAndComputesTotalWhenMissing() {
        val usage = TokenUsage.reported(inputTokens = 120, outputTokens = 80)
        assertEquals(UsageSource.REPORTED_BY_PROVIDER, usage.source)
        assertEquals(200, usage.totalTokens)

        val partialUsage = TokenUsage.reported(inputTokens = null, outputTokens = 45, totalTokens = null)
        assertEquals(45, partialUsage.outputTokens)
        assertNull(partialUsage.totalTokens)

        assertThrowsIllegalArg { TokenUsage.reported(inputTokens = null, outputTokens = null, totalTokens = null) }
        assertThrowsIllegalArg { TokenUsage.reported(inputTokens = -1, outputTokens = 5) }
        assertThrowsIllegalArg { TokenUsage.reported(inputTokens = 10, outputTokens = -2) }
        assertThrowsIllegalArg { TokenUsage.reported(inputTokens = 10, outputTokens = 2, totalTokens = -1) }
    }

    @Test
    fun agentProfileValidatesBoundsForTemperatureAndTokens() {
        val valid = AgentProfile(
            id = AgentId("a1"),
            name = "Arsitek",
            roleDescription = "Merancang arsitektur",
            providerId = ProviderId("p1"),
            modelId = ModelId("m1"),
            systemPrompt = "Jawab ringkas.",
            temperature = 0.7,
            maxOutputTokens = 1024,
            isArchived = false,
            updatedAtEpochMs = 1000L
        )
        assertEquals(0.7, valid.temperature!!, 0.0)

        assertThrowsIllegalArg { valid.copy(name = " ") }
        assertThrowsIllegalArg { valid.copy(temperature = -0.1) }
        assertThrowsIllegalArg { valid.copy(temperature = 2.1) }
        assertThrowsIllegalArg { valid.copy(temperature = Double.NaN) }
        assertThrowsIllegalArg { valid.copy(temperature = Double.POSITIVE_INFINITY) }
        assertThrowsIllegalArg { valid.copy(maxOutputTokens = 0) }
        assertThrowsIllegalArg { valid.copy(updatedAtEpochMs = -5L) }
    }

    @Test
    fun executionRunStateMachineAllowsDocumentedTransitionsAndRejectsIllegalOnes() {
        assertTrue(ExecutionRunStateMachine.canTransition(ExecutionRunStatus.QUEUED, ExecutionRunStatus.RUNNING))
        assertTrue(ExecutionRunStateMachine.canTransition(ExecutionRunStatus.QUEUED, ExecutionRunStatus.CANCELED))
        assertTrue(ExecutionRunStateMachine.canTransition(ExecutionRunStatus.RUNNING, ExecutionRunStatus.STREAMING))
        assertTrue(ExecutionRunStateMachine.canTransition(ExecutionRunStatus.RUNNING, ExecutionRunStatus.SUCCEEDED))
        assertTrue(ExecutionRunStateMachine.canTransition(ExecutionRunStatus.RUNNING, ExecutionRunStatus.FAILED))
        assertTrue(ExecutionRunStateMachine.canTransition(ExecutionRunStatus.RUNNING, ExecutionRunStatus.CANCELED))
        assertTrue(ExecutionRunStateMachine.canTransition(ExecutionRunStatus.RUNNING, ExecutionRunStatus.INTERRUPTED))
        assertTrue(ExecutionRunStateMachine.canTransition(ExecutionRunStatus.STREAMING, ExecutionRunStatus.SUCCEEDED))
        assertTrue(ExecutionRunStateMachine.canTransition(ExecutionRunStatus.STREAMING, ExecutionRunStatus.INTERRUPTED))

        assertFalse(ExecutionRunStateMachine.canTransition(ExecutionRunStatus.QUEUED, ExecutionRunStatus.SUCCEEDED))
        assertFalse(ExecutionRunStateMachine.canTransition(ExecutionRunStatus.QUEUED, ExecutionRunStatus.STREAMING))
        assertFalse(ExecutionRunStateMachine.canTransition(ExecutionRunStatus.SUCCEEDED, ExecutionRunStatus.RUNNING))
        assertFalse(ExecutionRunStateMachine.canTransition(ExecutionRunStatus.FAILED, ExecutionRunStatus.RUNNING))
        assertFalse(ExecutionRunStateMachine.canTransition(ExecutionRunStatus.CANCELED, ExecutionRunStatus.RUNNING))
        assertFalse(ExecutionRunStateMachine.canTransition(ExecutionRunStatus.INTERRUPTED, ExecutionRunStatus.SUCCEEDED))

        assertTrue(ExecutionRunStateMachine.isTerminal(ExecutionRunStatus.SUCCEEDED))
        assertTrue(ExecutionRunStateMachine.isTerminal(ExecutionRunStatus.FAILED))
        assertTrue(ExecutionRunStateMachine.isTerminal(ExecutionRunStatus.CANCELED))
        assertTrue(ExecutionRunStateMachine.isTerminal(ExecutionRunStatus.INTERRUPTED))
        assertFalse(ExecutionRunStateMachine.isTerminal(ExecutionRunStatus.RUNNING))
    }

    @Test
    fun executionRunValidatesTimestampsAndFailureErrorRequirement() {
        val sampleError = NormalizedProviderError(
            category = ProviderErrorCategory.TIMEOUT,
            sanitizedMessage = "Request timed out",
            retryable = true,
            recoveryHint = "Coba ulangi permintaan."
        )

        val failedRun = ExecutionRun(
            id = ExecutionRunId("run-1"),
            kind = ExecutionKind.CHAT,
            providerId = ProviderId("p1"),
            modelId = ModelId("m1"),
            idempotencyKey = IdempotencyKey("idem-1"),
            status = ExecutionRunStatus.FAILED,
            latencyMs = 1500L,
            usage = TokenUsage.unavailable(),
            error = sampleError,
            startedAtEpochMs = 100L,
            endedAtEpochMs = 1600L
        )
        assertEquals(ExecutionRunStatus.FAILED, failedRun.status)

        assertThrowsIllegalArg { failedRun.copy(error = null) }
        assertThrowsIllegalArg { failedRun.copy(latencyMs = -1L) }
        assertThrowsIllegalArg { failedRun.copy(endedAtEpochMs = 50L) }
    }

    @Test
    fun conversationPresetAndBroadcastModelsEnforceInvariants() {
        assertEquals("Halo", ChatMessage(MessageRole.USER, "Halo").content)
        assertThrowsIllegalArg { ChatMessage(MessageRole.USER, " ") }

        val conv = Conversation(
            id = ConversationId("c1"),
            title = "Diskusi",
            agentId = AgentId("a1"),
            createdAtEpochMs = 100L,
            updatedAtEpochMs = 200L
        )
        assertEquals(200L, conv.updatedAtEpochMs)
        assertThrowsIllegalArg { conv.copy(updatedAtEpochMs = 50L) }
        assertThrowsIllegalArg { conv.copy(title = " ") }

        val msg = ConversationMessage(
            id = MessageId("m1"),
            conversationId = conv.id,
            role = MessageRole.ASSISTANT,
            content = "Jawaban",
            status = MessageStatus.COMPLETE,
            createdAtEpochMs = 210L
        )
        assertEquals(MessageStatus.COMPLETE, msg.status)
        assertThrowsIllegalArg { msg.copy(createdAtEpochMs = -1L) }

        val preset = PromptPreset(
            id = "preset-1",
            title = "Ringkas",
            category = "Produktivitas",
            bodyTemplate = "Ringkas: {{input}}",
            updatedAtEpochMs = 250L
        )
        assertEquals("Ringkas", preset.title)
        assertThrowsIllegalArg { preset.copy(bodyTemplate = " ") }

        val broadcast = BroadcastRun(
            id = BroadcastRunId("b1"),
            prompt = "Halo",
            status = BroadcastRunStatus.RUNNING,
            maxConcurrency = 2,
            createdAtEpochMs = 100L,
            completedAtEpochMs = null
        )
        assertThrowsIllegalArg { broadcast.copy(maxConcurrency = 0) }
        assertThrowsIllegalArg { broadcast.copy(maxConcurrency = 4) }
        assertThrowsIllegalArg { broadcast.copy(prompt = "") }

        val item = BroadcastItem(
            id = "item-1",
            broadcastRunId = broadcast.id,
            agentId = AgentId("a1"),
            status = BroadcastItemStatus.QUEUED,
            sortOrder = 0
        )
        assertEquals(0, item.sortOrder)
        assertThrowsIllegalArg { item.copy(sortOrder = -1) }
        assertThrowsIllegalArg { item.copy(id = " ") }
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
