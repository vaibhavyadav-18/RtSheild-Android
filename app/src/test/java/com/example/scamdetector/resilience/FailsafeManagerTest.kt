package com.example.scamdetector.resilience

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * Unit tests for FailsafeManager.
 * Verifies retry state tracking and degraded mode transitions.
 */
class FailsafeManagerTest {

    private lateinit var manager: FailsafeManager

    @Before
    fun setup() {
        manager = FailsafeManager()
    }

    @Test
    fun `initial state is healthy`() {
        val state = manager.getComponentState(FailsafeManager.Component.STT)
        assertTrue(state.isHealthy)
        assertEquals(0, state.retryCount)
        assertNull(state.lastError)
    }

    @Test
    fun `failure increments retry count`() {
        manager.reportFailure(FailsafeManager.Component.STT, "test error")
        val state = manager.getComponentState(FailsafeManager.Component.STT)
        assertEquals(1, state.retryCount)
        assertFalse(state.isHealthy)
        assertEquals("test error", state.lastError)
    }

    @Test
    fun `reportHealthy resets state`() {
        manager.reportFailure(FailsafeManager.Component.ML_PREDICTOR, "error")
        manager.reportHealthy(FailsafeManager.Component.ML_PREDICTOR)
        val state = manager.getComponentState(FailsafeManager.Component.ML_PREDICTOR)
        assertTrue(state.isHealthy)
        assertEquals(0, state.retryCount)
    }

    @Test
    fun `getAllStates returns all components`() {
        val states = manager.getAllStates()
        assertEquals(FailsafeManager.Component.entries.size, states.size)
    }

    @Test
    fun `resetAll clears all states`() {
        manager.reportFailure(FailsafeManager.Component.STT, "err1")
        manager.reportFailure(FailsafeManager.Component.AUDIO, "err2")
        manager.resetAll()

        FailsafeManager.Component.entries.forEach { component ->
            val state = manager.getComponentState(component)
            assertTrue(state.isHealthy)
            assertEquals(0, state.retryCount)
        }
    }
}
