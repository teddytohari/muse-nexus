package id.musenexus.runtime.resource

import id.musenexus.domain.resource.MemoryPressureLevel
import id.musenexus.domain.resource.ResourceBudgetConfig
import id.musenexus.domain.resource.ResourceBudgetDecision
import id.musenexus.domain.resource.ResourceBudgetPolicy
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class ResourceBudgetSnapshot(
    val config: ResourceBudgetConfig,
    val memoryPressure: MemoryPressureLevel,
    val batterySaverActive: Boolean,
    val activeRunsCount: Int,
    val queuedRunsCount: Int,
    val decision: ResourceBudgetDecision
)

class ResourceQueueFullException(val maxQueuedRuns: Int) :
    RuntimeException("Antrean runtime penuh (maksimum $maxQueuedRuns pekerjaan menunggu).")

interface SlotPermit {
    suspend fun release()
}

/**
 * Adaptive concurrency scheduler tuned for 6 GB RAM Android devices.
 *
 * Design guarantees:
 * - Default concurrency = 2; clamps down cleanly to 1 under moderate/low/critical memory pressure
 *   or Battery Saver without corrupting in-flight slots.
 * - Bounds queued waiters ([maxQueuedRuns]) to prevent unbounded memory growth under burst triggers.
 * - Never drops or leaks slot permits when a waiting or running coroutine is cancelled.
 * - No permanent background service or global mutable singletons.
 */
class ResourceBudgetManager(
    initialConfig: ResourceBudgetConfig = ResourceBudgetConfig(),
    initialPressure: MemoryPressureLevel = MemoryPressureLevel.NORMAL,
    initialBatterySaver: Boolean = false,
    val maxQueuedRuns: Int = DEFAULT_MAX_QUEUED_RUNS
) {
    init {
        require(maxQueuedRuns in 1..MAX_ALLOWED_QUEUED_RUNS) {
            "maxQueuedRuns must be within 1..$MAX_ALLOWED_QUEUED_RUNS"
        }
    }

    private class Waiter(
        val deferred: CompletableDeferred<Unit> = CompletableDeferred(),
        val granted: AtomicBoolean = AtomicBoolean(false),
        val dequeued: AtomicBoolean = AtomicBoolean(false)
    )

    private val mutex = Mutex()
    private val waitQueue = ArrayDeque<Waiter>()
    private var config: ResourceBudgetConfig = initialConfig
    private var memoryPressure: MemoryPressureLevel = initialPressure
    private var batterySaverActive: Boolean = initialBatterySaver
    private var activeCount: Int = 0

    private val _state = MutableStateFlow(
        ResourceBudgetSnapshot(
            config = initialConfig,
            memoryPressure = initialPressure,
            batterySaverActive = initialBatterySaver,
            activeRunsCount = 0,
            queuedRunsCount = 0,
            decision = ResourceBudgetPolicy.evaluate(initialConfig, initialPressure, initialBatterySaver)
        )
    )
    val state: StateFlow<ResourceBudgetSnapshot> = _state.asStateFlow()

    fun currentDecision(): ResourceBudgetDecision = _state.value.decision

    suspend fun updateMemoryPressure(level: MemoryPressureLevel) {
        mutex.withLock {
            memoryPressure = level
            dispatchWaitersLocked()
        }
    }

    suspend fun updateBatterySaver(active: Boolean) {
        mutex.withLock {
            batterySaverActive = active
            dispatchWaitersLocked()
        }
    }

    suspend fun updateConfig(newConfig: ResourceBudgetConfig) {
        mutex.withLock {
            config = newConfig
            dispatchWaitersLocked()
        }
    }

    suspend fun acquire(): SlotPermit {
        currentCoroutineContext().ensureActive()
        val waiter: Waiter
        mutex.withLock {
            val decision = currentDecisionLocked()
            if (!decision.shouldPauseNewQueuedWork &&
                activeCount < decision.effectiveConcurrency &&
                waitQueue.isEmpty()
            ) {
                activeCount++
                publishStateLocked(decision)
                return ManagedSlotPermit()
            }
            if (waitQueue.size >= maxQueuedRuns) {
                throw ResourceQueueFullException(maxQueuedRuns)
            }
            waiter = Waiter()
            waitQueue.addLast(waiter)
            publishStateLocked(decision)
        }

        try {
            waiter.deferred.await()
            return ManagedSlotPermit()
        } catch (ex: Throwable) {
            withContext(NonCancellable) {
                mutex.withLock {
                    waiter.deferred.cancel()
                    if (!waiter.dequeued.getAndSet(true)) {
                        waitQueue.remove(waiter)
                    }
                    if (waiter.granted.compareAndSet(true, false)) {
                        activeCount = (activeCount - 1).coerceAtLeast(0)
                    }
                    dispatchWaitersLocked()
                }
            }
            throw ex
        }
    }

    suspend fun <T> withSlot(block: suspend (ResourceBudgetDecision) -> T): T {
        val permit = acquire()
        return try {
            block(currentDecision())
        } finally {
            withContext(NonCancellable) {
                permit.release()
            }
        }
    }

    private fun currentDecisionLocked(): ResourceBudgetDecision =
        ResourceBudgetPolicy.evaluate(config, memoryPressure, batterySaverActive)

    private fun dispatchWaitersLocked() {
        while (waitQueue.isNotEmpty()) {
            val decision = currentDecisionLocked()
            if (!ResourceBudgetPolicy.canLaunchAdditionalRun(decision, activeCount)) {
                break
            }
            val next = waitQueue.removeFirst()
            next.dequeued.set(true)
            if (next.deferred.isCancelled) {
                continue
            }
            activeCount++
            next.granted.set(true)
            if (!next.deferred.complete(Unit)) {
                next.granted.set(false)
                activeCount = (activeCount - 1).coerceAtLeast(0)
            }
        }
        publishStateLocked(currentDecisionLocked())
    }

    private fun publishStateLocked(decision: ResourceBudgetDecision) {
        _state.value = ResourceBudgetSnapshot(
            config = config,
            memoryPressure = memoryPressure,
            batterySaverActive = batterySaverActive,
            activeRunsCount = activeCount,
            queuedRunsCount = waitQueue.size,
            decision = decision
        )
    }

    private suspend fun releaseSlot() {
        withContext(NonCancellable) {
            mutex.withLock {
                activeCount = (activeCount - 1).coerceAtLeast(0)
                dispatchWaitersLocked()
            }
        }
    }

    private inner class ManagedSlotPermit : SlotPermit {
        private val released = AtomicBoolean(false)

        override suspend fun release() {
            if (released.compareAndSet(false, true)) {
                releaseSlot()
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_QUEUED_RUNS: Int = 32
        const val MAX_ALLOWED_QUEUED_RUNS: Int = 128
    }
}
