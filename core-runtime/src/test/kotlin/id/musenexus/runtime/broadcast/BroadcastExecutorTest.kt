package id.musenexus.runtime.broadcast

import id.musenexus.domain.model.AgentId
import id.musenexus.domain.model.BroadcastItemStatus
import id.musenexus.domain.model.BroadcastRunId
import id.musenexus.domain.model.BroadcastRunStatus
import id.musenexus.domain.model.CredentialRef
import id.musenexus.domain.model.FinishReason
import id.musenexus.domain.model.ModelId
import id.musenexus.domain.model.TokenUsage
import id.musenexus.domain.provider.NormalizedProviderError
import id.musenexus.domain.provider.ProviderErrorCategory
import id.musenexus.domain.provider.StreamEvent
import id.musenexus.domain.resource.MemoryPressureLevel
import id.musenexus.runtime.FakeRuntimeClock
import id.musenexus.runtime.FakeSecretVault
import id.musenexus.runtime.InMemoryBroadcastRepository
import id.musenexus.runtime.InMemoryExecutionRunRepository
import id.musenexus.runtime.ScriptedProviderAdapter
import id.musenexus.runtime.SequentialIdGenerator
import id.musenexus.runtime.buildVaultClient
import id.musenexus.runtime.resource.ResourceBudgetManager
import id.musenexus.runtime.testProviderConfig
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BroadcastExecutorTest {

    private val key1 = "sk-" + "broadcast-alpha-" + "111122223333"
    private val key2 = "sk-" + "broadcast-beta-" + "444455556666"
    private val key3 = "sk-" + "broadcast-gamma-" + "777788889999"

    @Test
    fun enforcesMaxConcurrencyTwoAndIsolatesFailuresAndCredentialsAcrossTargets() = runBlocking {
        val vault = FakeSecretVault()
        vault.put(CredentialRef("alias_p1"), key1.toCharArray())
        vault.put(CredentialRef("alias_p2"), key2.toCharArray())
        vault.put(CredentialRef("alias_p3"), key3.toCharArray())

        val cfg1 = testProviderConfig(id = "p1", credentialRef = "alias_p1")
        val cfg2 = testProviderConfig(id = "p2", credentialRef = "alias_p2")
        val cfg3 = testProviderConfig(id = "p3", credentialRef = "alias_p3")

        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)

        val adapter1 = ScriptedProviderAdapter { _, apiKey, _ ->
            flow {
                val cur = active.incrementAndGet()
                peak.accumulateAndGet(cur, ::max)
                delay(50L)
                assertEquals(key1, apiKey)
                emit(StreamEvent.TextDelta("Jawaban 1"))
                emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.reported(4, 2, 6)))
                active.decrementAndGet()
            }
        }
        val adapter2 = ScriptedProviderAdapter { _, apiKey, _ ->
            flow {
                val cur = active.incrementAndGet()
                peak.accumulateAndGet(cur, ::max)
                delay(30L)
                assertEquals(key2, apiKey)
                emit(
                    StreamEvent.Failed(
                        NormalizedProviderError(
                            category = ProviderErrorCategory.RATE_LIMITED,
                            httpStatus = 429,
                            providerErrorCode = "429",
                            sanitizedMessage = "Rate limit exceeded [key=$apiKey]",
                            retryable = true,
                            retryAfterSeconds = 5L,
                            recoveryHint = "Tunggu sebentar"
                        )
                    )
                )
                active.decrementAndGet()
            }
        }
        val adapter3 = ScriptedProviderAdapter { _, apiKey, _ ->
            flow {
                val cur = active.incrementAndGet()
                peak.accumulateAndGet(cur, ::max)
                delay(40L)
                assertEquals(key3, apiKey)
                emit(StreamEvent.TextDelta("Jawaban 3"))
                emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
                active.decrementAndGet()
            }
        }

        val execRepo = InMemoryExecutionRunRepository()
        val bcRepo = InMemoryBroadcastRepository(execRepo)
        val budget = ResourceBudgetManager()
        val executor = BroadcastExecutor(
            providerClient = buildVaultClient(vault, cfg1 to adapter1, cfg2 to adapter2, cfg3 to adapter3),
            resourceBudgetManager = budget,
            broadcastRepository = bcRepo,
            executionRunRepository = execRepo,
            clock = FakeRuntimeClock(),
            idGenerator = SequentialIdGenerator()
        )

        val request = BroadcastRequest(
            broadcastRunId = BroadcastRunId("bc_run_1"),
            prompt = "Bandingkan 3 agent",
            targets = listOf(
                BroadcastTarget("t1", AgentId("a1"), cfg1, ModelId("m1")),
                BroadcastTarget("t2", AgentId("a2"), cfg2, ModelId("m2")),
                BroadcastTarget("t3", AgentId("a3"), cfg3, ModelId("m3"))
            ),
            maxConcurrency = 2
        )

        val handle = executor.start(this, request)
        handle.awaitCompletion()

        val snap = handle.state.value
        assertEquals(2, peak.get())
        assertEquals(BroadcastRunStatus.PARTIAL_FAILURE, snap.status)

        val t1 = snap.targets.first { it.targetId == "t1" }
        val t2 = snap.targets.first { it.targetId == "t2" }
        val t3 = snap.targets.first { it.targetId == "t3" }

        assertEquals(BroadcastItemStatus.SUCCEEDED, t1.status)
        assertEquals("Jawaban 1", t1.outputText)
        assertEquals(BroadcastItemStatus.FAILED, t2.status)
        assertEquals(ProviderErrorCategory.RATE_LIMITED, t2.error?.category)
        assertFalse(t2.error!!.sanitizedMessage.contains(key1))
        assertFalse(t2.error!!.sanitizedMessage.contains(key2))
        assertFalse(t2.error!!.sanitizedMessage.contains(key3))
        assertEquals(BroadcastItemStatus.SUCCEEDED, t3.status)
        assertEquals("Jawaban 3", t3.outputText)

        // Persisted items match snapshot
        assertEquals(BroadcastRunStatus.PARTIAL_FAILURE, bcRepo.getRun(request.broadcastRunId)?.status)
        assertEquals(3, bcRepo.getItems(request.broadcastRunId).size)
        assertEquals(0, budget.state.value.activeRunsCount)
    }

    @Test
    fun supportsPerTargetCancellationWithoutStoppingSiblingAndCancelAllStopsEverything() = runBlocking {
        val vault = FakeSecretVault()
        vault.put(CredentialRef("alias_p1"), key1.toCharArray())
        vault.put(CredentialRef("alias_p2"), key2.toCharArray())
        val cfg1 = testProviderConfig(id = "p1", credentialRef = "alias_p1")
        val cfg2 = testProviderConfig(id = "p2", credentialRef = "alias_p2")

        val t1Started = CompletableDeferred<Unit>()
        val t2Started = CompletableDeferred<Unit>()
        val t2CanFinish = CompletableDeferred<Unit>()

        val slowAdapter = ScriptedProviderAdapter { _, _, _ ->
            channelFlow {
                t1Started.complete(Unit)
                send(StreamEvent.TextDelta("Parsial1"))
                delay(10_000L)
                send(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
            }
        }
        val controlledAdapter = ScriptedProviderAdapter { _, _, _ ->
            channelFlow {
                t2Started.complete(Unit)
                send(StreamEvent.TextDelta("Selesai2"))
                t2CanFinish.await()
                send(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
            }
        }

        val execRepo = InMemoryExecutionRunRepository()
        val bcRepo = InMemoryBroadcastRepository(execRepo)
        val budget = ResourceBudgetManager()
        val executor = BroadcastExecutor(
            providerClient = buildVaultClient(vault, cfg1 to slowAdapter, cfg2 to controlledAdapter),
            resourceBudgetManager = budget,
            broadcastRepository = bcRepo,
            executionRunRepository = execRepo,
            clock = FakeRuntimeClock(),
            idGenerator = SequentialIdGenerator()
        )

        val handle = executor.start(
            this,
            BroadcastRequest(
                broadcastRunId = BroadcastRunId("bc_cancel_single"),
                prompt = "Test cancel",
                targets = listOf(
                    BroadcastTarget("t1", AgentId("a1"), cfg1, ModelId("m1")),
                    BroadcastTarget("t2", AgentId("a2"), cfg2, ModelId("m2"))
                )
            )
        )

        t1Started.await()
        t2Started.await()
        delay(30L)
        handle.cancelTarget("t1")

        t2CanFinish.complete(Unit)
        handle.awaitCompletion()

        val snap = handle.state.value
        assertEquals(BroadcastRunStatus.PARTIAL_FAILURE, snap.status)
        assertEquals(BroadcastItemStatus.CANCELED, snap.targets.first { it.targetId == "t1" }.status)
        assertEquals(BroadcastItemStatus.SUCCEEDED, snap.targets.first { it.targetId == "t2" }.status)

        // Now verify cancelAll cancels all remaining targets and frees budget slots
        val slow2 = ScriptedProviderAdapter { _, _, _ ->
            channelFlow {
                try {
                    send(StreamEvent.TextDelta("Mulai"))
                    delay(10_000L)
                } catch (ex: CancellationException) {
                    throw ex
                }
            }
        }
        val executor2 = BroadcastExecutor(
            providerClient = buildVaultClient(vault, cfg1 to slowAdapter, cfg2 to slow2),
            resourceBudgetManager = budget,
            broadcastRepository = bcRepo,
            executionRunRepository = execRepo,
            clock = FakeRuntimeClock(),
            idGenerator = SequentialIdGenerator()
        )
        val handle2 = executor2.start(
            this,
            BroadcastRequest(
                broadcastRunId = BroadcastRunId("bc_cancel_all"),
                prompt = "Cancel all",
                targets = listOf(
                    BroadcastTarget("t1", AgentId("a1"), cfg1, ModelId("m1")),
                    BroadcastTarget("t2", AgentId("a2"), cfg2, ModelId("m2"))
                )
            )
        )
        delay(40L)
        handle2.cancelAll()
        handle2.awaitCompletion()

        assertEquals(BroadcastRunStatus.CANCELED, handle2.state.value.status)
        assertTrue(handle2.state.value.targets.all { it.status == BroadcastItemStatus.CANCELED })
        assertEquals(0, budget.state.value.activeRunsCount)
    }

    @Test
    fun retryTargetReRunsOnlyFailedTargetWithoutTouchingSucceededTargetsAndAdaptsToMemoryPressure() = runBlocking {
        val vault = FakeSecretVault()
        vault.put(CredentialRef("alias_p1"), key1.toCharArray())
        vault.put(CredentialRef("alias_p2"), key2.toCharArray())
        val cfg1 = testProviderConfig(id = "p1", credentialRef = "alias_p1")
        val cfg2 = testProviderConfig(id = "p2", credentialRef = "alias_p2")

        val t1Calls = AtomicInteger(0)
        val t2Calls = AtomicInteger(0)

        val a1 = ScriptedProviderAdapter { _, _, _ ->
            flow {
                t1Calls.incrementAndGet()
                emit(StreamEvent.TextDelta("Stabil"))
                emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
            }
        }
        val a2 = ScriptedProviderAdapter { _, _, _ ->
            flow {
                val n = t2Calls.incrementAndGet()
                if (n == 1) {
                    emit(
                        StreamEvent.Failed(
                            NormalizedProviderError(
                                category = ProviderErrorCategory.SERVER_ERROR,
                                httpStatus = 500,
                                sanitizedMessage = "Boom",
                                retryable = true,
                                recoveryHint = "Retry"
                            )
                        )
                    )
                } else {
                    emit(StreamEvent.TextDelta("Pulih"))
                    emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
                }
            }
        }

        val execRepo = InMemoryExecutionRunRepository()
        val bcRepo = InMemoryBroadcastRepository(execRepo)
        val budget = ResourceBudgetManager(initialPressure = MemoryPressureLevel.RUNNING_LOW)
        val executor = BroadcastExecutor(
            providerClient = buildVaultClient(vault, cfg1 to a1, cfg2 to a2),
            resourceBudgetManager = budget,
            broadcastRepository = bcRepo,
            executionRunRepository = execRepo,
            clock = FakeRuntimeClock(),
            idGenerator = SequentialIdGenerator()
        )

        val handle = executor.start(
            this,
            BroadcastRequest(
                broadcastRunId = BroadcastRunId("bc_retry"),
                prompt = "Retry test",
                targets = listOf(
                    BroadcastTarget("t1", AgentId("a1"), cfg1, ModelId("m1")),
                    BroadcastTarget("t2", AgentId("a2"), cfg2, ModelId("m2"))
                ),
                maxConcurrency = 2
            )
        )
        handle.awaitCompletion()
        assertEquals(BroadcastRunStatus.PARTIAL_FAILURE, handle.state.value.status)

        handle.retryTarget("t2")
        handle.awaitCompletion()

        assertEquals(1, t1Calls.get())
        assertEquals(2, t2Calls.get())
        assertEquals(BroadcastRunStatus.COMPLETED, handle.state.value.status)
        assertEquals("Pulih", handle.state.value.targets.first { it.targetId == "t2" }.outputText)

        // cancelAll on an already-COMPLETED broadcast MUST NOT overwrite status to CANCELED
        handle.cancelAll()
        assertEquals(BroadcastRunStatus.COMPLETED, handle.state.value.status)
        assertEquals(BroadcastRunStatus.COMPLETED, bcRepo.getRun(handle.broadcastRunId)?.status)
    }

    @Test
    fun immediateCancelBeforeDispatchAndCustomPersistedIdsWorkCleanly() = runBlocking {
        val vault = FakeSecretVault()
        vault.put(CredentialRef("alias_p1"), key1.toCharArray())
        vault.put(CredentialRef("alias_p2"), key2.toCharArray())
        val cfg1 = testProviderConfig(id = "p1", credentialRef = "alias_p1")
        val cfg2 = testProviderConfig(id = "p2", credentialRef = "alias_p2")

        val calls = AtomicInteger(0)
        val adapter = ScriptedProviderAdapter { _, _, req ->
            calls.incrementAndGet()
            flow {
                emit(StreamEvent.TextDelta("ok-${req.modelId.value}"))
                emit(StreamEvent.Completed(FinishReason.STOP, TokenUsage.unavailable()))
            }
        }
        val execRepo = InMemoryExecutionRunRepository()
        val bcRepo = InMemoryBroadcastRepository(execRepo)
        val budget = ResourceBudgetManager(initialPressure = MemoryPressureLevel.RUNNING_LOW)
        val executor = BroadcastExecutor(
            providerClient = buildVaultClient(vault, cfg1 to adapter, cfg2 to adapter),
            resourceBudgetManager = budget,
            broadcastRepository = bcRepo,
            executionRunRepository = execRepo,
            clock = FakeRuntimeClock(),
            idGenerator = SequentialIdGenerator()
        )

        // 1. Pre-dispatch cancelTarget on lazy jobs must not hang awaitCompletion
        val h1 = executor.start(
            this,
            BroadcastRequest(
                broadcastRunId = BroadcastRunId("bc_pre_cancel"),
                prompt = "Pre cancel",
                targets = listOf(
                    BroadcastTarget("t1", AgentId("a1"), cfg1, ModelId("m1")),
                    BroadcastTarget("t2", AgentId("a2"), cfg2, ModelId("m2"))
                )
            )
        )
        h1.cancelTarget("t2")
        h1.awaitCompletion()
        assertEquals(BroadcastItemStatus.CANCELED, h1.state.value.targets.first { it.targetId == "t2" }.status)
        assertEquals(BroadcastItemStatus.SUCCEEDED, h1.state.value.targets.first { it.targetId == "t1" }.status)
        assertEquals(0, budget.state.value.activeRunsCount)

        // 2. Persisted custom item IDs (non-prefixed) preserve IDs and completedAtEpochMs cleanly
        val customRunId = BroadcastRunId("bc_custom_ids")
        bcRepo.saveRunWithItems(
            id.musenexus.domain.model.BroadcastRun(customRunId, "Custom IDs", BroadcastRunStatus.INTERRUPTED, 2, createdAtEpochMs = 1_000L, completedAtEpochMs = 1_500L),
            listOf(
                id.musenexus.domain.model.BroadcastItem("bi_custom_0", customRunId, AgentId("a1"), null, BroadcastItemStatus.SUCCEEDED, "Sudah jadi", sortOrder = 0),
                id.musenexus.domain.model.BroadcastItem("bi_custom_1", customRunId, AgentId("a2"), null, BroadcastItemStatus.INTERRUPTED, "", sortOrder = 1)
            )
        )
        val callsBefore = calls.get()
        val resumed = executor.retryPersistedTargets(
            this,
            customRunId,
            listOf(
                BroadcastTarget("t1", AgentId("a1"), cfg1, ModelId("m1")),
                BroadcastTarget("t2", AgentId("a2"), cfg2, ModelId("m2"))
            )
        )!!
        resumed.awaitCompletion()
        assertEquals(BroadcastRunStatus.COMPLETED, resumed.state.value.status)
        assertEquals(callsBefore + 1, calls.get()) // Only bi_custom_1 ran; SUCCEEDED bi_custom_0 skipped
        assertEquals(listOf("bi_custom_0", "bi_custom_1"), bcRepo.getItems(customRunId).map { it.id })
    }
}
