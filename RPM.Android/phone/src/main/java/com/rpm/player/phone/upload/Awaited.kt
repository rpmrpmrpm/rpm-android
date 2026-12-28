package com.rpm.player.phone.upload

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A value that takes time to read, for work that can start before it is read. "Not read yet" and "there is none" are
 * two answers here: the work waits for the first and ends at the second.
 */
class Awaited<T : Any> {
    private sealed interface State<out T> {
        data object Reading : State<Nothing>
        class Known<T>(val value: T?) : State<T>
    }

    private val state = MutableStateFlow<State<T>>(State.Reading)

    /** The value is being read, or read again. */
    fun reading() {
        state.value = State.Reading
    }

    /** The value is read. Null means there is none. */
    fun known(value: T?) {
        state.value = State.Known(value)
    }

    /** The value, once it is read. Null when there is none, and when it is not read within [ms]. */
    suspend fun within(ms: Long): T? = withTimeoutOrNull(ms) { state.filterIsInstance<State.Known<T>>().first().value }
}
