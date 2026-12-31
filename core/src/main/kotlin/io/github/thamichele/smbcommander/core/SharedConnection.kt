/*
 * SharedConnection.kt - one connection used by many threads, reopened when it drops
 *
 * Decides when a connection is opened, dropped and closed, and which operations run a second time. It knows nothing
 * of SMB: SmbNasFileSystem says how to open, check and close, and which errors mean that the connection is gone.
 *
 * Version: 1.31.3
 */
package io.github.thamichele.smbcommander.core

import java.io.IOException

/**
 * Hands the same connection to every caller. [open] makes a new one, [isAlive] tells whether it still stands,
 * [release] closes it and never throws, [isLost] recognises the errors that mean the connection dropped.
 */
class SharedConnection<C : Any>(
    private val open: () -> C,
    private val isAlive: (C) -> Boolean,
    private val release: (C) -> Unit,
    private val isLost: (Exception) -> Boolean,
) {
    private val lock = Any()
    @Volatile
    private var current: C? = null
    private var closed = false

    /**
     * get() - the connection in use, opened now when there is none
     *
     * Context: blocking; only one thread opens, the others wait for it.
     * Return: a connection that stood a moment ago; the errors of [open] are thrown as they are.
     */
    fun get(): C {
        current?.takeIf(isAlive)?.let { return it }
        synchronized(lock) {
            current?.let { if (isAlive(it)) return it else drop(it) }
            // an IOException as cause: a queued transfer tries again, on the connection that replaced this one
            if (closed) throw NasException(MSG_LOST, IOException("connection closed by the app"))
            return open().also { current = it }
        }
    }

    /**
     * use() - runs [block] on the connection, once more on a fresh one when the first dropped (NAS asleep, Wi-Fi)
     * @param block the operation; its second argument is true on the second run, when the first may have reached the
     * NAS and only its answer was lost
     *
     * Only the connection that failed is dropped: a late error of one thread never closes the one another thread has
     * just opened. A thread cancelled while it waits stops too, but the connection is fine and stays open.
     *
     * A thread already cancelled when it calls still gets its answer, and stays marked as cancelled: this is how a
     * stopped copy deletes its temporary file.
     *
     * Context: blocking; stops with InterruptedException when the thread is interrupted meanwhile.
     * Return: what [block] returned; a second drop is thrown as NasException.
     */
    fun <T> use(block: (connection: C, again: Boolean) -> T): T {
        val cancelledBefore = Thread.interrupted()
        try {
            return run(block)
        } finally {
            if (cancelledBefore) Thread.currentThread().interrupt()
        }
    }

    private fun <T> run(block: (connection: C, again: Boolean) -> T): T {
        var again = false
        while (true) {
            var used: C? = null
            try {
                return block(get().also { used = it }, again)
            } catch (e: Exception) {
                if (!isLost(e)) throw e
                if (isInterruption(e)) throw InterruptedException()
                used?.let(::drop)
                if (again) throw NasException("$MSG_LOST: ${e.message ?: e.javaClass.simpleName}", e)
                again = true
            }
        }
    }

    /**
     * close() - closes the connection for good
     *
     * Context: blocking: waits for a connection being opened.
     * Return: nothing; later calls of [get] and [use] fail.
     */
    fun close() = synchronized(lock) {
        closed = true
        current?.let(::drop)
        Unit
    }

    /* Closes [connection] unless another thread already did and moved on to a new one. */
    private fun drop(connection: C) = synchronized(lock) {
        if (current === connection) {
            current = null
            release(connection)
        }
    }

    private companion object {
        const val MSG_LOST = "Connessione al NAS interrotta"
    }
}

private const val MAX_CAUSES = 8

/**
 * isInterruption() - tells whether an operation failed because its thread was cancelled
 * @param e the error
 *
 * The SMB library wraps the InterruptedException in errors of its own and may lose the mark on the thread, so both
 * are looked at.
 *
 * Return: true when the thread was interrupted; the connection and the NAS are fine.
 */
internal fun isInterruption(e: Throwable): Boolean = Thread.currentThread().isInterrupted ||
    generateSequence(e) { it.cause }.take(MAX_CAUSES).any { it is InterruptedException }
