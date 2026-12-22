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

package gg.padkit.haptics

import android.os.SystemClock

/** Allows the first vibration at once, then at most one per [minIntervalMillis]. */
internal class VibrationRateLimiter(
    private val minIntervalMillis: Long = MIN_INTERVAL_MILLIS,
    private val clock: () -> Long = SystemClock::uptimeMillis,
) {
    private var lastStart: Long? = null

    /** Returns true if a vibration may start now. A refused request doesn't extend the wait. */
    @Synchronized
    fun tryAcquire(): Boolean {
        val now = clock()
        val last = lastStart
        if (last != null && now - last in 0 until minIntervalMillis) return false
        lastStart = now
        return true
    }

    private companion object {
        // Longer than the 30 ms press effect, so a new effect never cuts off one that is still playing.
        const val MIN_INTERVAL_MILLIS = 50L
    }
}
