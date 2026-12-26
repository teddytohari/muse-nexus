package id.musenexus.runtime.chat

import id.musenexus.domain.model.AgentId
import id.musenexus.domain.model.ChatMessage
import id.musenexus.domain.model.Conversation
import id.musenexus.domain.model.ConversationId
import id.musenexus.domain.model.CredentialRef
import id.musenexus.domain.model.ExecutionRunId
import id.musenexus.domain.model.ExecutionRunStatus
import id.musenexus.domain.model.FinishReason
import id.musenexus.domain.model.IdempotencyKey
import id.musenexus.domain.model.MessageId
import id.musenexus.domain.model.MessageRole
import id.musenexus.domain.model.MessageStatus
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.TokenUsage
import id.musenexus.domain.model.UsageSource
import id.musenexus.domain.provider.GenerationRequest
import id.musenexus.domain.provider.NormalizedProviderError
import id.musenexus.domain.provider.ProviderErrorCategory
import id.musenexus.domain.provider.StreamEvent
import id.musenexus.runtime.FakeRuntimeClock
import id.musenexus.runtime.FakeSecretVault
import id.musenexus.runtime.InMemoryConversationRepository
import id.musenexus.runtime.InMemoryExecutionRunRepository
import id.musenexus.runtime.ScriptedProviderAdapter
import id.musenexus.runtime.buildVaultClient
import id.musenexus.runtime.common.RetryPolicy
import id.musenexus.runtime.resource.ResourceBudgetManager
import id.musenexus.runtime.testProviderConfig
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatExecutionEngineTest {

    private val dummyKey = "sk-" + "chat-engine-" + "secret000123"

    @Test
    fun streamingAndNonStreamingPersistTranscriptAndUsageAndWipeVaultBuffer() = runBlocking {
        val vault = FakeSecretVault()
        vault.put(CredentialRef("alias_prov-1"), dummyKey.toCharArray())
        val cfg = testProviderConfig()

        val adapter = ScriptedProviderAdapter { _, _, req ->
            flow {
                emit(StreamEvent.Started("prov-req-1"))
                if (req.stream) {
                    emit(StreamEvent.TextDelta("Halo "))
                    emit(StreamEvent.TextDelta("MUSE"))
                } else {
                    emit(StreamEvent.TextDelta("Non-stream OK"))
                }
                val usage = TokenUsage.reported(5, 3, 8)
                emit(StreamEvent.UsageReported(usage))
                emit(StreamEvent.Completed(FinishReason.STOP, usage))
            }
        }

        val execRepo = InMemoryExecutionRunRepository()
        val convRepo = InMemoryConversationRepository()
        val convId = ConversationId("conv_1")
        convRepo.upsertConversation(Conversation(convId, "Chat 1", AgentId("a1"), 1000L, 1000L))

        val budget = ResourceBudgetManager()
        val engine = ChatExecutionEngine(
            providerClient = buildVaultClient(vault, cfg to adapter),
            resourceBudgetManager = budget,
            executionRunRepository = execRepo,
            conversationRepository = convRepo,
            clock = FakeRuntimeClock()
        )

        // Streaming
        val streamReq = ChatExecutionRequest(
            executionRunId = ExecutionRunId("run_stream"),
            idempotencyKey = IdempotencyKey("idem_stream"),
            providerConfig = cfg,
            generationRequest = GenerationRequest(
                idempotencyKey = IdempotencyKey("idem_stream"),
                modelId = ModelId("gpt-test"),
                messages = listOf(ChatMessage(MessageRole.USER, "Hai")),
                stream = true
            ),
            conversationId = convId,
            userMessageId = MessageId("u1"),
            assistantMessageId = MessageId("a1"),
            userPromptToPersist = "Hai"
        )

        val streamEvents = engine.execute(streamReq).toList()
        val combined = streamEvents.filterIsInstance<ChatRuntimeEvent.TextDelta>().joinToString("") { it.delta }
        assertEquals("Halo MUSE", combined)
        assertTrue(streamEvents.last() is ChatRuntimeEvent.Completed)

        val persistedRun = execRepo.getById(ExecutionRunId("run_stream"))!!
        assertEquals(ExecutionRunStatus.SUCCEEDED, persistedRun.status)
        assertEquals(8, persistedRun.usage.totalTokens)
        assertEquals(UsageSource.REPORTED_BY_PROVIDER, persistedRun.usage.source)

        val msgs = convRepo.observeMessages(convId).first()
        assertEquals(2, msgs.size)
        assertEquals(MessageStatus.LOCAL_USER, msgs[0].status)
        assertEquals("Halo MUSE", msgs[1].content)
        assertEquals(MessageStatus.COMPLETE, msgs[1].status)

        // Non-streaming
        val nonStreamReq = streamReq.copy(
            executionRunId = ExecutionRunId("run_nonstream"),
            idempotencyKey = IdempotencyKey("idem_nonstream"),
            generationRequest = streamReq.generationRequest.copy(
                idempotencyKey = IdempotencyKey("idem_nonstream"),
                stream = false
            ),
            userMessageId = MessageId("u2"),
            assistantMessageId = MessageId("a2"),
            userPromptToPersist = "Non-stream?"
        )
        val nsEvents = engine.execute(nonStreamReq).toList()
        assertEquals("Non-stream OK", nsEvents.filterIsInstance<ChatRuntimeEvent.TextDelta>().joinToString("") { it.delta })
        assertEquals(0, budget.state.value.activeRunsCount)
        assertTrue(vault.wipeVerifiedCount >= 2)
    }

    @Test
    fun retryPolicyRetriesPreOutputServerErrorNeverAuthOrTimeoutByDefaultOrMidStream() = runBlocking {
        val vault = FakeSecretVault()
        vault.put(CredentialRef("alias_prov-1"), dummyKey.toCharArray())
        val cfg = testProviderConfig()

        // 1. Pre-output 500 recovers on attempt 2
        val attempts = AtomicInteger(0)
        val serverErrThenOk = ScriptedProviderAdapter { _, _, _ ->
            flow {
                val n = attempts.incrementAndGet()
                if (n == 1) {
                    emit(
                        StreamEvent.Failed(
                            NormalizedProviderError(
                                category = ProviderErrorCategory.SERVER_ERROR,
                                httpStatus = 500,
                                sanitizedMessage = "Transient 500 $dummyKey",
                                retryable = true,
                                recoveryHint = "Retry with valid config"
                            )
                        )
                    )
                } else {
                    emit(StreamEvent.TextDelta("Recovered"))
                    emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
                }
            }
        }

        val execRepo = InMemoryExecutionRunRepository()
        val budget = ResourceBudgetManager()
        val retryPolicy = RetryPolicy(maxAttempts = 2, baseBackoffMs = 10L, maxBackoffMs = 50L)

        val engine = ChatExecutionEngine(
            providerClient = buildVaultClient(vault, cfg to serverErrThenOk),
            resourceBudgetManager = budget,
            executionRunRepository = execRepo,
            clock = FakeRuntimeClock()
        )
        val retryEvents = engine.execute(
            ChatExecutionRequest(
                executionRunId = ExecutionRunId("run_retry_ok"),
                idempotencyKey = IdempotencyKey("idem_retry_ok"),
                providerConfig = cfg,
                generationRequest = GenerationRequest(
                    idempotencyKey = IdempotencyKey("idem_retry_ok"),
                    modelId = ModelId("gpt-test"),
                    messages = listOf(ChatMessage(MessageRole.USER, "Test"))
                ),
                retryPolicy = retryPolicy
            )
        ).toList()

        assertEquals(2, attempts.get())
        val retryingEvent = retryEvents.filterIsInstance<ChatRuntimeEvent.Retrying>().single()
        assertEquals(2, retryingEvent.nextAttempt)
        assertFalse(retryingEvent.error.sanitizedMessage.contains(dummyKey))
        assertTrue(retryEvents.last() is ChatRuntimeEvent.Completed)
        assertEquals(ExecutionRunStatus.SUCCEEDED, execRepo.getById(ExecutionRunId("run_retry_ok"))?.status)

        // 2. Permanent 401 AUTHENTICATION and default TIMEOUT MUST NOT retry automatically
        val permAttempts = AtomicInteger(0)
        val permanentFailAdapter = ScriptedProviderAdapter { _, _, _ ->
            flow {
                permAttempts.incrementAndGet()
                emit(
                    StreamEvent.Failed(
                        NormalizedProviderError(
                            category = ProviderErrorCategory.AUTHENTICATION,
                            httpStatus = 401,
                            sanitizedMessage = "Unauthorized $dummyKey",
                            retryable = false,
                            recoveryHint = "Update key"
                        )
                    )
                )
            }
        }
        val permEngine = ChatExecutionEngine(
            providerClient = buildVaultClient(vault, cfg to permanentFailAdapter),
            resourceBudgetManager = budget,
            executionRunRepository = execRepo,
            clock = FakeRuntimeClock()
        )
        val authFailEvents = permEngine.execute(
            ChatExecutionRequest(
                executionRunId = ExecutionRunId("run_401"),
                idempotencyKey = IdempotencyKey("idem_401"),
                providerConfig = cfg,
                generationRequest = GenerationRequest(
                    idempotencyKey = IdempotencyKey("idem_401"),
                    modelId = ModelId("gpt-test"),
                    messages = listOf(ChatMessage(MessageRole.USER, "Test"))
                ),
                retryPolicy = retryPolicy
            )
        ).toList()
        assertEquals(1, permAttempts.get())
        val authErr = (authFailEvents.last() as ChatRuntimeEvent.Failed).error
        assertFalse(authErr.sanitizedMessage.contains(dummyKey))
        assertTrue(authErr.sanitizedMessage.contains("[REDACTED]"))

        // 3. Timeout must NOT auto-retry under default policy (prevents duplicate billing)
        val timeoutAttempts = AtomicInteger(0)
        val timeoutAdapter = ScriptedProviderAdapter { _, _, _ ->
            flow {
                timeoutAttempts.incrementAndGet()
                emit(
                    StreamEvent.Failed(
                        NormalizedProviderError(
                            category = ProviderErrorCategory.TIMEOUT,
                            sanitizedMessage = "Read timed out",
                            retryable = true,
                            recoveryHint = "Retry manually"
                        )
                    )
                )
            }
        }
        val timeoutEngine = ChatExecutionEngine(
            providerClient = buildVaultClient(vault, cfg to timeoutAdapter),
            resourceBudgetManager = budget,
            executionRunRepository = execRepo,
            clock = FakeRuntimeClock()
        )
        timeoutEngine.execute(
            ChatExecutionRequest(
                executionRunId = ExecutionRunId("run_timeout"),
                idempotencyKey = IdempotencyKey("idem_timeout"),
                providerConfig = cfg,
                generationRequest = GenerationRequest(
                    idempotencyKey = IdempotencyKey("idem_timeout"),
                    modelId = ModelId("gpt-test"),
                    messages = listOf(ChatMessage(MessageRole.USER, "Test"))
                ),
                retryPolicy = retryPolicy
            )
        ).toList()
        assertEquals(1, timeoutAttempts.get())

        // 4. Mid-stream failure AFTER partial output must NEVER auto-retry
        val midAttempts = AtomicInteger(0)
        val midStreamAdapter = ScriptedProviderAdapter { _, _, _ ->
            flow {
                midAttempts.incrementAndGet()
                emit(StreamEvent.TextDelta("Sebagian"))
                emit(
                    StreamEvent.Failed(
                        NormalizedProviderError(
                            category = ProviderErrorCategory.SERVER_ERROR,
                            httpStatus = 500,
                            sanitizedMessage = "Stream drop",
                            retryable = true,
                            recoveryHint = "Retry"
                        )
                    )
                )
            }
        }
        val midEngine = ChatExecutionEngine(
            providerClient = buildVaultClient(vault, cfg to midStreamAdapter),
            resourceBudgetManager = budget,
            executionRunRepository = execRepo,
            clock = FakeRuntimeClock()
        )
        midEngine.execute(
            ChatExecutionRequest(
                executionRunId = ExecutionRunId("run_midfail"),
                idempotencyKey = IdempotencyKey("idem_midfail"),
                providerConfig = cfg,
                generationRequest = GenerationRequest(
                    idempotencyKey = IdempotencyKey("idem_midfail"),
                    modelId = ModelId("gpt-test"),
                    messages = listOf(ChatMessage(MessageRole.USER, "Test"))
                ),
                retryPolicy = retryPolicy
            )
        ).toList()
        assertEquals(1, midAttempts.get())
        assertEquals(0, budget.state.value.activeRunsCount)
    }

    @Test
    fun cancellationStopsInFlightProviderStreamPersistsPartialOutputAndFreesSlot() = runBlocking {
        val vault = FakeSecretVault()
        vault.put(CredentialRef("alias_prov-1"), dummyKey.toCharArray())
        val cfg = testProviderConfig()

        val firstChunkDelivered = CompletableDeferred<Unit>()
        val upstreamCancelled = AtomicBoolean(false)

        val slowAdapter = ScriptedProviderAdapter { _, _, _ ->
            channelFlow {
                try {
                    send(StreamEvent.Started("req-slow"))
                    send(StreamEvent.TextDelta("Parsial "))
                    firstChunkDelivered.complete(Unit)
                    delay(10_000L)
                    send(StreamEvent.TextDelta("Tak pernah terkirim"))
                } catch (ex: kotlinx.coroutines.CancellationException) {
                    upstreamCancelled.set(true)
                    throw ex
                }
            }
        }

        val execRepo = InMemoryExecutionRunRepository()
        val convRepo = InMemoryConversationRepository()
        val convId = ConversationId("conv_cancel")
        convRepo.upsertConversation(Conversation(convId, "Cancel", AgentId("a1"), 1000L, 1000L))

        val budget = ResourceBudgetManager()
        val engine = ChatExecutionEngine(
            providerClient = buildVaultClient(vault, cfg to slowAdapter),
            resourceBudgetManager = budget,
            executionRunRepository = execRepo,
            conversationRepository = convRepo,
            clock = FakeRuntimeClock()
        )

        val handle = engine.start(
            this,
            ChatExecutionRequest(
                executionRunId = ExecutionRunId("run_cancel"),
                idempotencyKey = IdempotencyKey("idem_cancel"),
                providerConfig = cfg,
                generationRequest = GenerationRequest(
                    idempotencyKey = IdempotencyKey("idem_cancel"),
                    modelId = ModelId("gpt-test"),
                    messages = listOf(ChatMessage(MessageRole.USER, "Hitung"))
                ),
                conversationId = convId,
                userMessageId = MessageId("u_c"),
                assistantMessageId = MessageId("a_c"),
                userPromptToPersist = "Hitung"
            )
        )

        firstChunkDelivered.await()
        // Allow buffered delta batch / flush or immediate cancel
        delay(80L)
        handle.cancel()
        handle.awaitCompletion()

        assertTrue(upstreamCancelled.get())
        assertEquals(ChatLifecycleState.CANCELLED, handle.state.value.lifecycleState)
        assertEquals(0, budget.state.value.activeRunsCount)
        assertEquals(ExecutionRunStatus.CANCELED, execRepo.getById(ExecutionRunId("run_cancel"))?.status)

        val msgs = convRepo.observeMessages(convId).first()
        val assistantMsg = msgs.last()
        assertEquals(MessageStatus.PARTIAL_CANCELED, assistantMsg.status)
        assertEquals("Parsial ", assistantMsg.content)
        // Verify prompt itself wasn't logged into execution events
        assertTrue(execRepo.allEventsSnapshot().none { it.detailSanitized.contains("Hitung") })
    }

    @Test
    fun immediateCancelAfterStartTransitionsCleanlyToCanceled() = runBlocking {
        val vault = FakeSecretVault()
        vault.put(CredentialRef("alias_prov-1"), dummyKey.toCharArray())
        val cfg = testProviderConfig()
        val adapter = ScriptedProviderAdapter { _, _, _ ->
            channelFlow {
                delay(10_000L)
                send(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
            }
        }
        val execRepo = InMemoryExecutionRunRepository()
        val convRepo = InMemoryConversationRepository()
        val convId = ConversationId("conv_imm_cancel")
        convRepo.upsertConversation(Conversation(convId, "Imm Cancel", AgentId("a1"), 1000L, 1000L))

        val budget = ResourceBudgetManager()
        val engine = ChatExecutionEngine(
            providerClient = buildVaultClient(vault, cfg to adapter),
            resourceBudgetManager = budget,
            executionRunRepository = execRepo,
            conversationRepository = convRepo,
            clock = FakeRuntimeClock()
        )
        val handle = engine.start(
            this,
            ChatExecutionRequest(
                executionRunId = ExecutionRunId("run_imm_cancel"),
                idempotencyKey = IdempotencyKey("idem_imm_cancel"),
                providerConfig = cfg,
                generationRequest = GenerationRequest(
                    idempotencyKey = IdempotencyKey("idem_imm_cancel"),
                    modelId = ModelId("gpt-test"),
                    messages = listOf(ChatMessage(MessageRole.USER, "Batal"))
                ),
                conversationId = convId,
                userMessageId = MessageId("u_ic"),
                assistantMessageId = MessageId("a_ic"),
                userPromptToPersist = "Batal"
            )
        )
        handle.cancel()
        handle.awaitCompletion()

        assertEquals(ChatLifecycleState.CANCELLED, handle.state.value.lifecycleState)
        assertEquals(0, budget.state.value.activeRunsCount)
        val persistedRun = execRepo.getById(ExecutionRunId("run_imm_cancel"))
        if (persistedRun != null) {
            assertEquals(ExecutionRunStatus.CANCELED, persistedRun.status)
        }
    }
}
