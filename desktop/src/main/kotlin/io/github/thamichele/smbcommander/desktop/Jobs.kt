// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * Jobs.kt - the queue of the transfers, one at a time
 *
 * Runs blocking work in the background and shows how far it is. What the work does is not its business.
 */
package io.github.thamichele.smbcommander.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.thamichele.smbcommander.core.Transfers
import io.github.thamichele.smbcommander.desktop.data.readable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One transfer in the queue, as the screen shows it. */
class TransferJob(
    val title: String,
    internal val work: (Transfers.Listener) -> Unit,
    internal val onDone: () -> Unit,
) {
    /** What is being done now, such as the file on its way. */
    var detail by mutableStateOf("In attesa")
        internal set

    /** From 0 to 1, or null while unknown. */
    var fraction by mutableStateOf<Float?>(null)
        internal set

    /** Why it stopped, or null. */
    var error by mutableStateOf<String?>(null)
        internal set
    internal var cancel: () -> Unit = {}
}

/** Runs the transfers in the order they were asked for. Called from the main thread only. */
class Jobs(private val scope: CoroutineScope) {
    private val turn = Mutex()

    /* The work started and maybe not over, also after stop(): it still has to clean up. */
    private val started = mutableListOf<Job>()

    /** Transfers waiting, running or failed; the finished ones leave by themselves. */
    val list = mutableStateListOf<TransferJob>()

    val isRunning: Boolean get() = list.any { it.error == null }

    /**
     * add() - puts a transfer at the end of the queue
     * @param title what it does, for the user
     * @param onDone called on the main thread at the end, also when it failed or was stopped
     * @param work the transfer: blocking, and able to carry on where it stopped when it runs again
     *
     * Return: nothing.
     */
    fun add(title: String, onDone: () -> Unit, work: (Transfers.Listener) -> Unit) {
        start(TransferJob(title, work, onDone).also { list += it })
    }

    /**
     * retry() - runs a failed transfer again
     * @param job the transfer
     *
     * Return: nothing.
     */
    fun retry(job: TransferJob) {
        job.error = null
        job.detail = "In attesa"
        start(job)
    }

    /**
     * stop() - stops a transfer, or takes away one that failed
     * @param job the transfer
     *
     * Return: nothing.
     */
    fun stop(job: TransferJob) {
        job.cancel()
        list -= job
    }

    /**
     * stopAll() - stops every transfer and waits until they have cleaned up after themselves
     *
     * Context: suspends until the last one is over.
     * Return: nothing.
     */
    suspend fun stopAll() {
        list.toList().forEach(::stop)
        started.toList().joinAll()
    }

    private fun start(job: TransferJob) {
        val running = scope.launch {
            try {
                turn.withLock { runInterruptible(Dispatchers.IO) { job.work { name, done, total -> job.show(name, done, total) } } }
                list -= job
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                job.error = e.readable()
            } finally {
                job.onDone()
            }
        }
        started.removeAll { it.isCompleted }
        started += running
        job.cancel = { running.cancel() }
    }

    private fun TransferJob.show(name: String, done: Long, total: Long) {
        detail = name
        fraction = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
    }
}
