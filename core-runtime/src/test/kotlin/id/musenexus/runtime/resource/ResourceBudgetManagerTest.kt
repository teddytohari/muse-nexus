package id.musenexus.runtime.resource

import id.musenexus.domain.resource.MemoryPressureLevel
import id.musenexus.domain.resource.ResourceBudgetConfig
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourceBudgetManagerTest {

    @Test
    fun enforcesDefaultConcurrencyTwoAndReleasesCleanly() = runBlocking {
        val manager = ResourceBudgetManager()
        assertEquals(2, manager.currentDecision().effectiveConcurrency)

        val currentActive = AtomicInteger(0)
        val peakActive = AtomicInteger(0)

        coroutineScope {
            repeat(5) {
                launch {
                    manager.withSlot {
                        val active = currentActive.incrementAndGet()
                        peakActive.accumulateAndGet(active, ::max)
                        delay(40L)
                        currentActive.decrementAndGet()
                    }
                }
            }
        }

        assertEquals(2, peakActive.get())
        assertEquals(0, manager.state.value.activeRunsCount)
        assertEquals(0, manager.state.value.queuedRunsCount)
    }

    @Test
    fun memoryPressureReducesConcurrencyToOneAndRecoversWhenNormal() = runBlocking {
        val manager = ResourceBudgetManager()

        val slot1Started = CompletableDeferred<Unit>()
        val slot1Release = CompletableDeferred<Unit>()
        val slot2Started = CompletableDeferred<Unit>()
        val slot2Release = CompletableDeferred<Unit>()
        val slot3Started = CompletableDeferred<Unit>()
        val slot3Release = CompletableDeferred<Unit>()

        coroutineScope {
            val j1 = launch {
                manager.withSlot {
                    slot1Started.complete(Unit)
                    slot1Release.await()
                }
            }
            val j2 = launch {
                slot1Started.await()
                manager.withSlot {
                    slot2Started.complete(Unit)
                    slot2Release.await()
                }
            }

            slot1Started.await()
            slot2Started.await()
            assertEquals(2, manager.state.value.activeRunsCount)

            // Trigger RUNNING_LOW while 2 tasks are active -> effective concurrency becomes 1
            manager.updateMemoryPressure(MemoryPressureLevel.RUNNING_LOW)
            assertEquals(1, manager.currentDecision().effectiveConcurrency)
            assertTrue(manager.currentDecision().streamFlushIntervalMs >= 100L)

            val j3 = launch {
                manager.withSlot {
                    slot3Started.complete(Unit)
                    slot3Release.await()
                }
            }
            delay(30L)
            assertEquals(1, manager.state.value.queuedRunsCount)

            // Completing j1 reduces activeCount from 2 -> 1; j3 MUST still wait because limit is 1!
            slot1Release.complete(Unit)
            j1.join()
            delay(40L)
            assertEquals(1, manager.state.value.activeRunsCount)
            assertFalse("Third job must not launch while activeCount == 1 under RUNNING_LOW", slot3Started.isCompleted)

            // Completing j2 drops activeCount to 0 -> j3 launches
            slot2Release.complete(Unit)
            j2.join()
            slot3Started.await()
            assertEquals(1, manager.state.value.activeRunsCount)
            assertEquals(0, manager.state.value.queuedRunsCount)

            slot3Release.complete(Unit)
            j3.join()
        }

        assertEquals(0, manager.state.value.activeRunsCount)
        assertEquals(0, manager.state.value.queuedRunsCount)
    }

    @Test
    fun criticalPressurePausesQueuedWorkAndResumesWhenPressureDrops() = runBlocking {
        val manager = ResourceBudgetManager(initialPressure = MemoryPressureLevel.RUNNING_CRITICAL)
        assertTrue(manager.currentDecision().shouldPauseNewQueuedWork)

        val launched = CompletableDeferred<Unit>()
        coroutineScope {
            val job = launch {
                manager.withSlot {
                    launched.complete(Unit)
                }
            }
            delay(40L)
            assertFalse(launched.isCompleted)
            assertEquals(1, manager.state.value.queuedRunsCount)

            manager.updateMemoryPressure(MemoryPressureLevel.NORMAL)
            launched.await()
            job.join()
        }
        assertEquals(0, manager.state.value.activeRunsCount)
        assertEquals(0, manager.state.value.queuedRunsCount)
    }

    @Test
    fun cancellationWhileQueuedOrActiveDoesNotLeakPermitsAndQueueLimitEnforced() = runBlocking {
        val manager = ResourceBudgetManager(
            initialConfig = ResourceBudgetConfig(userMaxConcurrency = 1),
            maxQueuedRuns = 2
        )

        val firstEntered = CompletableDeferred<Unit>()
        val firstRelease = CompletableDeferred<Unit>()

        coroutineScope {
            val holder = launch {
                manager.withSlot {
                    firstEntered.complete(Unit)
                    firstRelease.await()
                }
            }
            firstEntered.await()

            val q1 = async {
                manager.withSlot { "q1" }
            }
            val q2 = async {
                manager.withSlot { "q2" }
            }
            delay(30L)
            assertEquals(2, manager.state.value.queuedRunsCount)

            val overflowRejected = try {
                manager.acquire()
                false
            } catch (_: ResourceQueueFullException) {
                true
            }
            assertTrue(overflowRejected)

            // Cancel one queued waiter and verify queue shrinks and slot remains intact
            q1.cancel()
            val q1Cancelled = try {
                q1.await()
                false
            } catch (_: CancellationException) {
                true
            }
            assertTrue(q1Cancelled)
            assertEquals(1, manager.state.value.queuedRunsCount)

            firstRelease.complete(Unit)
            holder.join()
            assertEquals("q2", q2.await())
        }

        // Verify double-release on a permit cannot push activeCount negative or above config
        val permit = manager.acquire()
        assertEquals(1, manager.state.value.activeRunsCount)
        permit.release()
        permit.release()
        assertEquals(0, manager.state.value.activeRunsCount)
    }
}
