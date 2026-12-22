/*
 * Copyright (c) Jam.gg 2024.
 * Copyright (c) Filippo Scognamiglio 2025.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

// Keep the existing Android JVM entry points compatible with compiled callers.
@file:JvmName("HapticGenerator_androidKt")

package gg.padkit.haptics

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Create an Android vibration adapter for Omnidroid actions without constructing a Compose control.
 * All adapters share one rate limit, because they all drive the same vibrator.
 */
fun createAndroidHapticFeedback(context: Context): HapticFeedback = AndroidHapticGenerator(context.applicationContext)

/**
 * Vibrates at once when the vibrator is free, and drops effects that come faster than [rateLimiter] allows.
 * The system calls run on [executor], which must be serial: it owns the cached capabilities and effects.
 */
internal class AndroidHapticGenerator(
    applicationContext: Context,
    private val rateLimiter: VibrationRateLimiter = sharedRateLimiter,
    private val executor: Executor = sharedExecutor,
) : HapticFeedback {
    private val vibrator =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            applicationContext.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            applicationContext.getSystemService(Vibrator::class.java)
        }

    // Before API 31 each capability query is a binder call; read them once, on first use.
    private val hasVibrator by lazy(LazyThreadSafetyMode.NONE) { vibrator?.hasVibrator() == true }
    private val hasAmplitudeControl by lazy(LazyThreadSafetyMode.NONE) {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && vibrator?.hasAmplitudeControl() == true
    }

    // Intensity rarely changes, so the last effect per type is reused instead of rebuilt per press.
    private var pressAmplitude = NO_AMPLITUDE
    private var pressEffect: Any? = null
    private var releaseAmplitude = NO_AMPLITUDE
    private var releaseEffect: Any? = null

    // A slow vibrator service must not build up a queue of late vibrations.
    private val sending = AtomicBoolean()

    override fun generate(
        type: HapticEffect,
        intensity: Float,
    ) {
        if (!intensity.isFinite() || intensity <= 0f) return
        val output = vibrator ?: return
        if (sending.get() || !rateLimiter.tryAcquire()) return
        sending.set(true)
        executor.execute {
            try {
                vibrate(output, type, intensity)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Vibration failed", e)
            } finally {
                sending.set(false)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrate(
        output: Vibrator,
        type: HapticEffect,
        intensity: Float,
    ) {
        if (!hasVibrator) return
        val press = type == HapticEffect.PRESS
        val duration = if (press) PRESS_MILLIS else RELEASE_MILLIS
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val amplitude =
                if (hasAmplitudeControl) {
                    (intensity.coerceAtMost(1f) * if (press) 255 else 180).roundToInt().coerceIn(1, 255)
                } else {
                    VibrationEffect.DEFAULT_AMPLITUDE
                }
            output.vibrate(effect(press, duration, amplitude))
        } else {
            output.vibrate(duration)
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun effect(
        press: Boolean,
        duration: Long,
        amplitude: Int,
    ): VibrationEffect =
        if (press) {
            (pressEffect as? VibrationEffect)?.takeIf { pressAmplitude == amplitude }
                ?: VibrationEffect.createOneShot(duration, amplitude).also {
                    pressEffect = it
                    pressAmplitude = amplitude
                }
        } else {
            (releaseEffect as? VibrationEffect)?.takeIf { releaseAmplitude == amplitude }
                ?: VibrationEffect.createOneShot(duration, amplitude).also {
                    releaseEffect = it
                    releaseAmplitude = amplitude
                }
        }

    private companion object {
        const val PRESS_MILLIS = 30L
        const val RELEASE_MILLIS = 15L
        const val NO_AMPLITUDE = Int.MIN_VALUE
        const val IDLE_THREAD_SECONDS = 10L
        const val TAG = "PadKitHaptics"

        val sharedRateLimiter = VibrationRateLimiter()

        // One worker keeps effects in order. It exits when idle.
        val sharedExecutor: Executor =
            ThreadPoolExecutor(1, 1, IDLE_THREAD_SECONDS, TimeUnit.SECONDS, LinkedBlockingQueue()) { task ->
                Thread(task, TAG).apply { isDaemon = true }
            }.apply { allowCoreThreadTimeOut(true) }
    }
}

@Composable
fun rememberHapticFeedback(): HapticFeedback {
    val context = LocalContext.current.applicationContext
    return remember(context) { createAndroidHapticFeedback(context) }
}
