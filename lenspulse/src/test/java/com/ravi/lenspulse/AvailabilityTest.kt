package com.ravi.lenspulse

import com.ravi.lenspulse.core.LensPulseRuntime.Companion.decideAvailable
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AvailabilityTest {
    @Test
    fun switchOnRunsRegardlessOfAvailability() {
        assertTrue(decideAvailable(LensPulseAvailability.DEBUG_ONLY, enabled = true))
        assertTrue(decideAvailable(LensPulseAvailability.ALWAYS, enabled = true))
    }

    @Test
    fun switchOffDisablesEverywhere() {
        assertFalse(decideAvailable(LensPulseAvailability.ALWAYS, enabled = false))
        assertFalse(decideAvailable(LensPulseAvailability.DEBUG_ONLY, enabled = false))
    }

    @Test
    fun neverWins() {
        assertFalse(decideAvailable(LensPulseAvailability.NEVER, enabled = true))
    }
}
