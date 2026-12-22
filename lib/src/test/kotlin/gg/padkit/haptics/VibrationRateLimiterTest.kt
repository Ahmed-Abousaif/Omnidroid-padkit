package gg.padkit.haptics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VibrationRateLimiterTest {
    private var now = 0L
    private val limiter = VibrationRateLimiter(minIntervalMillis = 50) { now }

    @Test
    fun singlePressesAreNeverHeldBack() {
        repeat(10) {
            assertTrue(limiter.tryAcquire())
            now += 50
        }
    }

    @Test
    fun rapidPressesAreCappedWithoutStarvingFeedback() {
        var started = 0
        // 100 effects per second for 10 seconds.
        repeat(1_000) {
            if (limiter.tryAcquire()) started++
            now += 10
        }
        assertEquals(200, started)
    }

    @Test
    fun clockGoingBackDoesNotMuteFeedback() {
        now = 10_000
        assertTrue(limiter.tryAcquire())
        now = 100
        assertTrue(limiter.tryAcquire())
        assertFalse(limiter.tryAcquire())
    }
}
