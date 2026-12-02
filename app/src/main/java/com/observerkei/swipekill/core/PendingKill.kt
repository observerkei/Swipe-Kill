package com.observerkei.swipekill.core

import java.util.concurrent.atomic.AtomicReference

/**
 * Represents a scheduled kill task.
 */
data class PendingKill(
    val packageName: String,
    val uid: Int,
    val userId: Int,
    val pid: Int,
    val originalMethod: Any?,
    val originalThisObject: Any?,
    val originalArguments: Array<Any?>?,
    val createdAt: Long = System.currentTimeMillis(),
    val sequenceId: Long,
    val state: AtomicReference<State> = AtomicReference(State.PENDING)
) {
    enum class State {
        PENDING,
        CANCELLED,
        EXECUTING,
        COMPLETED
    }

    fun tryCancel(): Boolean {
        return state.compareAndSet(State.PENDING, State.CANCELLED)
    }

    fun tryStartExecute(): Boolean {
        return state.compareAndSet(State.PENDING, State.EXECUTING)
    }

    fun markCompleted() {
        state.set(State.COMPLETED)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PendingKill) return false
        return sequenceId == other.sequenceId
    }

    override fun hashCode(): Int = sequenceId.hashCode()
}
