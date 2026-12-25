package id.musenexus.domain.resource

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourceBudgetPolicyTest {

    @Test
    fun normalPressureHonorsUserConcurrencyAndBufferWindow() {
        val config = ResourceBudgetConfig(userMaxConcurrency = 2, streamBufferWindowMs = 50L)
        val decision = ResourceBudgetPolicy.evaluate(
            config = config,
            pressure = MemoryPressureLevel.NORMAL,
            batterySaverActive = false
        )

        assertEquals(2, decision.effectiveConcurrency)
        assertEquals(50L, decision.streamFlushIntervalMs)
        assertFalse(decision.shouldThrottleUiUpdates)
        assertFalse(decision.shouldPauseNewQueuedWork)
        assertTrue(ResourceBudgetPolicy.canLaunchAdditionalRun(decision, activeRunsCount = 1))
        assertFalse(ResourceBudgetPolicy.canLaunchAdditionalRun(decision, activeRunsCount = 2))
    }

    @Test
    fun moderateLowAndBatterySaverClampConcurrencyToOneAndIncreaseFlushWindow() {
        val config = ResourceBudgetConfig(userMaxConcurrency = 3, streamBufferWindowMs = 50L)

        val batteryDecision = ResourceBudgetPolicy.evaluate(config, MemoryPressureLevel.NORMAL, batterySaverActive = true)
        assertEquals(1, batteryDecision.effectiveConcurrency)
        assertTrue(batteryDecision.streamFlushIntervalMs >= 100L)
        assertFalse(batteryDecision.shouldPauseNewQueuedWork)

        val lowMemDecision = ResourceBudgetPolicy.evaluate(config, MemoryPressureLevel.RUNNING_LOW, batterySaverActive = false)
        assertEquals(1, lowMemDecision.effectiveConcurrency)
        assertTrue(lowMemDecision.shouldThrottleUiUpdates)
        assertTrue(lowMemDecision.streamFlushIntervalMs >= 100L)
        assertFalse(lowMemDecision.shouldPauseNewQueuedWork)

        val modMemDecision = ResourceBudgetPolicy.evaluate(config, MemoryPressureLevel.RUNNING_MODERATE, batterySaverActive = false)
        assertEquals(1, modMemDecision.effectiveConcurrency)
        assertTrue(modMemDecision.shouldThrottleUiUpdates)
    }

    @Test
    fun criticalMemoryPressurePausesNewQueuedWork() {
        val config = ResourceBudgetConfig(userMaxConcurrency = 3, streamBufferWindowMs = 50L)
        val decision = ResourceBudgetPolicy.evaluate(config, MemoryPressureLevel.RUNNING_CRITICAL)

        assertEquals(1, decision.effectiveConcurrency)
        assertTrue(decision.shouldThrottleUiUpdates)
        assertTrue(decision.shouldPauseNewQueuedWork)
        assertTrue(decision.streamFlushIntervalMs >= 200L)
        assertFalse(ResourceBudgetPolicy.canLaunchAdditionalRun(decision, activeRunsCount = 0))
    }

    @Test
    fun broadcastConfirmationAndBoundsValidationWorkAsSpecified() {
        assertFalse(ResourceBudgetPolicy.requiresBroadcastConfirmation(1))
        assertFalse(ResourceBudgetPolicy.requiresBroadcastConfirmation(3))
        assertTrue(ResourceBudgetPolicy.requiresBroadcastConfirmation(4))
        assertTrue(ResourceBudgetPolicy.requiresBroadcastConfirmation(5))

        assertThrowsIllegalArg { ResourceBudgetPolicy.requiresBroadcastConfirmation(0) }
        assertThrowsIllegalArg { ResourceBudgetConfig(userMaxConcurrency = 0) }
        assertThrowsIllegalArg { ResourceBudgetConfig(userMaxConcurrency = 4) }
        assertThrowsIllegalArg { ResourceBudgetConfig(streamBufferWindowMs = 10L) }
        assertThrowsIllegalArg { ResourceBudgetConfig(streamBufferWindowMs = 600L) }
        assertThrowsIllegalArg { ResourceBudgetConfig(maxActiveBroadcastAgents = 1) }
        assertThrowsIllegalArg { ResourceBudgetConfig(maxChainSteps = 0) }
        assertThrowsIllegalArg {
            val d = ResourceBudgetPolicy.evaluate(ResourceBudgetConfig(), MemoryPressureLevel.NORMAL)
            ResourceBudgetPolicy.canLaunchAdditionalRun(d, activeRunsCount = -1)
        }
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
