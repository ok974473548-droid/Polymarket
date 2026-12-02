package com.kontur.market

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteHapticsParityTest {
    @Test fun defaultAndSinglePulsesPreserveDuration() {
        assertArrayEquals(longArrayOf(15), deliver(longArrayOf()))
        for (duration in longArrayOf(5, 6, 8, 12, 18, 20)) {
            val pulse = longArrayOf(duration)
            assertArrayEquals(pulse, deliver(pulse))
        }
    }

    @Test fun copyAndErrorUseAndroidPauseThenPulseIntervals() {
        assertArrayEquals(longArrayOf(0, 12, 50, 12), deliver(longArrayOf(12, 50, 12)))
        assertArrayEquals(longArrayOf(0, 30, 60, 30), deliver(longArrayOf(30, 60, 30)))
    }

    @Test fun appAndSystemSettingsShortCircuitTheVibrationService() {
        val copy = longArrayOf(12, 50, 12)
        assertFalse(dispatchSiteHaptic(copy, appEnabled = false,
            systemEnabled = { error("System preference was read while the app preference was off") },
            output = { error("Vibration service was read while the app preference was off") }))
        assertFalse(dispatchSiteHaptic(copy, appEnabled = true, systemEnabled = { false },
            output = { error("Vibration service was read while the system preference was off") }))
    }

    @Test fun devicesWithoutAVibratorDoNotReportDelivery() {
        assertFalse(dispatchSiteHaptic(longArrayOf(12, 50, 12), appEnabled = true,
            systemEnabled = { true }, output = { null }))
    }

    private fun deliver(pattern: LongArray): LongArray {
        val received = mutableListOf<LongArray>()
        assertTrue(dispatchSiteHaptic(pattern, appEnabled = true, systemEnabled = { true },
            output = { { timings -> received.add(timings) } }))
        return received.single()
    }
}
