package gg.padkit

import android.content.Context
import android.os.Build
import android.os.Vibrator
import android.os.VibratorManager
import gg.padkit.haptics.AndroidHapticGenerator
import gg.padkit.haptics.HapticEffect
import gg.padkit.haptics.HapticFeedback
import gg.padkit.haptics.VibrationRateLimiter
import gg.padkit.haptics.createAndroidHapticFeedback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowVibrator
import org.robolectric.util.ReflectionHelpers
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 25, 26, 28, 35])
class AndroidHapticFeedbackTest {
    private val context = RuntimeEnvironment.getApplication()
    private val vibrator =
        if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
    private val shadow = shadowOf(vibrator)
    private var now = 1_000L

    /** Vibrates on the calling thread and follows [now], so each test controls the timing. */
    private fun createFeedback(executor: Executor = Executor { it.run() }): HapticFeedback =
        AndroidHapticGenerator(context, VibrationRateLimiter { now }, executor)

    @Test
    fun silentAndInvalidStrengthNeverVibrates() {
        shadow.setHasVibrator(true)
        val feedback = createFeedback()
        listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY).forEach { feedback.generate(HapticEffect.PRESS, it) }
        assertFalse(shadow.isVibrating)
    }

    @Test
    fun pressAndReleaseHaveDistinctDurationsWithLegacyAndCapabilityFallbacks() {
        shadow.setHasVibrator(true)
        shadow.setHasAmplitudeControl(false)
        val feedback = createFeedback()
        feedback.generate(HapticEffect.PRESS, 0.5f)
        assertTrue(shadow.isVibrating)
        assertEquals(30L, shadow.milliseconds)
        now += 50
        feedback.generate(HapticEffect.RELEASE, 0.5f)
        assertEquals(15L, shadow.milliseconds)
    }

    @Test
    fun missingHardwareIsSilent() {
        shadow.setHasVibrator(false)
        createFeedback().generate(HapticEffect.PRESS, 1f)
        assertFalse(shadow.isVibrating)
    }

    @Test
    @Config(sdk = [35])
    fun amplitudeTracksLiveIntensityOnCapableHardware() {
        shadow.setHasVibrator(true)
        shadow.setHasAmplitudeControl(true)
        val feedback = createFeedback()
        feedback.generate(HapticEffect.PRESS, 0.5f)
        assertEquals(128f / 255f, amplitude(), 0.001f)
        now += 50
        feedback.generate(HapticEffect.RELEASE, 0.25f)
        assertEquals(45f / 255f, amplitude(), 0.001f)
        now += 50
        feedback.generate(HapticEffect.PRESS, 0.1f)
        assertEquals(26f / 255f, amplitude(), 0.001f)
    }

    @Test
    fun effectsWithinTheLimitAreDroppedAndTheNextOneIsImmediate() {
        shadow.setHasVibrator(true)
        val feedback = createFeedback()
        feedback.generate(HapticEffect.PRESS, 1f)
        assertEquals(30L, shadow.milliseconds)
        now += 49
        feedback.generate(HapticEffect.RELEASE, 1f)
        assertEquals(30L, shadow.milliseconds)
        now += 1
        feedback.generate(HapticEffect.RELEASE, 1f)
        assertEquals(15L, shadow.milliseconds)
    }

    @Test
    fun aSlowVibratorDoesNotQueueLateEffects() {
        shadow.setHasVibrator(true)
        val tasks = ArrayDeque<Runnable>()
        val feedback = createFeedback { tasks.addLast(it) }
        repeat(20) {
            feedback.generate(HapticEffect.PRESS, 1f)
            now += 60
        }
        assertEquals(1, tasks.size)
        tasks.removeFirst().run()
        feedback.generate(HapticEffect.PRESS, 1f)
        assertEquals(1, tasks.size)
    }

    @Test
    fun defaultAdapterVibratesWithoutBlockingTheCaller() {
        shadow.setHasVibrator(true)
        createAndroidHapticFeedback(context).generate(HapticEffect.PRESS, 1f)
        val deadline = System.nanoTime() + 5_000_000_000L
        while (!shadow.isVibrating && System.nanoTime() < deadline) Thread.sleep(5)
        assertTrue(shadow.isVibrating)
    }

    private fun amplitude(): Float {
        val segments =
            ReflectionHelpers.getStaticField<List<Any>>(
                ShadowVibrator::class.java,
                "vibrationEffectSegments",
            )
        return ReflectionHelpers.callInstanceMethod(segments.single(), "getAmplitude")
    }
}
