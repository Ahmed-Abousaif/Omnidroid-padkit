package gg.padkit

import androidx.compose.ui.geometry.Offset
import gg.padkit.handlers.Pointer

/**
 * Keep a gesture outside the controls with its host until every pointer is released.
 *
 * Runs on every pointer event, so ID bookkeeping uses reused primitive arrays and the common
 * case (no host pointers) returns the caller's list without copying.
 */
internal class TouchPointerRouter {
    private var previousIds = LongArray(INITIAL_CAPACITY)
    private var previousCount = 0
    private var unhandledIds = LongArray(INITIAL_CAPACITY)
    private var unhandledCount = 0
    private val controlsBuffer = ArrayList<Pointer>(INITIAL_CAPACITY)

    /**
     * [controls] is borrowed: it is the input list or a buffer reused by the next call.
     * [unhandled] is a new list whenever it is non-empty, because hosts may keep it.
     */
    class Result(val controls: List<Pointer>, val unhandled: List<UnhandledPointer>)

    fun route(
        pointers: List<Pointer>,
        acceptUnhandled: Boolean,
        hitsControl: (Offset) -> Boolean,
    ): Result {
        // Drop released host pointers and capture new ones that start outside every control.
        var kept = 0
        for (index in 0 until unhandledCount) {
            val id = unhandledIds[index]
            if (indexOf(pointers, id) >= 0) unhandledIds[kept++] = id
        }
        unhandledCount = kept
        if (acceptUnhandled) {
            for (index in pointers.indices) {
                val pointer = pointers[index]
                if (!wasPressed(pointer.pointerId) && !hitsControl(pointer.position)) addUnhandled(pointer.pointerId)
            }
        }

        val result =
            if (unhandledCount == 0) {
                Result(pointers, emptyList())
            } else {
                controlsBuffer.clear()
                val unhandled = ArrayList<UnhandledPointer>(unhandledCount)
                for (index in pointers.indices) {
                    val pointer = pointers[index]
                    if (isUnhandled(pointer.pointerId)) {
                        unhandled += UnhandledPointer(pointer.pointerId, pointer.position, isNew = !wasPressed(pointer.pointerId))
                    } else {
                        controlsBuffer += pointer
                    }
                }
                Result(controlsBuffer, unhandled)
            }

        rememberPressed(pointers)
        return result
    }

    private fun indexOf(
        pointers: List<Pointer>,
        id: Long,
    ): Int {
        for (index in pointers.indices) {
            if (pointers[index].pointerId == id) return index
        }
        return -1
    }

    private fun wasPressed(id: Long): Boolean {
        for (index in 0 until previousCount) {
            if (previousIds[index] == id) return true
        }
        return false
    }

    private fun isUnhandled(id: Long): Boolean {
        for (index in 0 until unhandledCount) {
            if (unhandledIds[index] == id) return true
        }
        return false
    }

    private fun addUnhandled(id: Long) {
        if (isUnhandled(id)) return
        if (unhandledCount == unhandledIds.size) unhandledIds = unhandledIds.copyOf(unhandledIds.size * 2)
        unhandledIds[unhandledCount++] = id
    }

    private fun rememberPressed(pointers: List<Pointer>) {
        if (previousIds.size < pointers.size) previousIds = LongArray(pointers.size * 2)
        for (index in pointers.indices) previousIds[index] = pointers[index].pointerId
        previousCount = pointers.size
    }

    private companion object {
        const val INITIAL_CAPACITY = 10
    }
}
