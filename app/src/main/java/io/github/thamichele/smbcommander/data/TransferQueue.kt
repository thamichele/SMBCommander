/*
 * TransferQueue.kt - the queue of copies, moves and uploads, one job at a time
 *
 * Runs the jobs in order, with pause, resume and cancel, and carries a job on after a dropped connection. The copying
 * itself is Transfers' and PhoneUploads' job; keeping the app alive is TransferService's.
 *
 * Version: 1.28.6
 */
package io.github.thamichele.smbcommander.data

import io.github.thamichele.smbcommander.core.NasFileSystem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class TransferJob(
    val id: Long,
    /** "Copia «Foto» in Archivio" */
    val label: String,
    val state: State = State.Waiting,
    /** The file being transferred right now, for folders with many files. */
    val current: String = "",
    val done: Long = 0,
    val total: Long = -1,
    val error: String? = null,
    /** Said when the job ends well, such as "3 già presenti, saltati". */
    val note: String? = null,
    /** While [State.Retrying]: seconds before the next attempt. */
    val retryIn: Int = 0,
) {
    enum class State { Waiting, Running, Retrying, Paused, Done, Failed, Cancelled }

    val fraction: Float? get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
    val finished: Boolean get() = state == State.Done || state == State.Failed || state == State.Cancelled

    /** Running, or about to: what keeps the transfer service and its notification alive. */
    val busy: Boolean get() = state == State.Waiting || state == State.Running || state == State.Retrying
}

/** Called by a job with the file being transferred, its bytes so far and its size. */
typealias JobProgress = (name: String, done: Long, total: Long) -> Unit

/**
 * The work of a job. It may run more than once (after a pause, a dropped connection or "Riprova"), so it keeps what
 * it already did, see [io.github.thamichele.smbcommander.core.TransferLog], and carries on from there. It returns a
 * note for the end, or null.
 */
typealias TransferWork = (NasFileSystem, JobProgress) -> String?

/**
 * Copies, moves and uploads, one at a time, in the order they were asked. The queue belongs to the app, not to a
 * screen, so it keeps going while the user browses elsewhere, and [TransferService] keeps the app alive while it has
 * work, even with the app closed. A dropped connection is retried a few times, waiting longer each time.
 */
class TransferQueue(
    private val repository: NasRepository,
    /** True for errors that mean the network or the NAS went away, worth trying again. */
    private val isConnectionLost: (Throwable) -> Boolean,
    /** An error said in words. */
    private val describe: (Throwable) -> String,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ids = AtomicLong()
    private val works = ConcurrentHashMap<Long, Work>()
    private val wake = Channel<Unit>(Channel.CONFLATED)

    /*
     * Held while a job is chosen, paused, resumed or cancelled: a pause that arrives between the choice of a job and
     * its start must still find it. Guards [running] and [pauseRequested].
     */
    private val lock = Any()
    private var running: Job? = null
    private var pauseRequested = false

    private val _jobs = MutableStateFlow<List<TransferJob>>(emptyList())
    val jobs: StateFlow<List<TransferJob>> = _jobs.asStateFlow()

    private val _paused = MutableStateFlow(false)
    /** The user paused the queue: nothing starts until [resume]. */
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    private val _finished = MutableSharedFlow<TransferJob>(extraBufferCapacity = 64)
    /** Each job as it ends, so screens can reload the folders it touched. */
    val finished: SharedFlow<TransferJob> = _finished

    init {
        scope.launch {
            while (true) startNext(this)?.join() ?: wake.receive()
        }
    }

    /* A job's work, and what to do when the job is given up for good without having succeeded. */
    private class Work(val run: TransferWork, val onDropped: () -> Unit)

    /* Starts the oldest waiting job; paused ones come first again on resume. Null when there is nothing to start. */
    private fun startNext(worker: CoroutineScope): Job? = synchronized(lock) {
        if (_paused.value) return null
        val next = _jobs.value.firstOrNull { it.state == TransferJob.State.Waiting } ?: return null
        val work = works.getValue(next.id)
        pauseRequested = false
        worker.launch { run(next.id, work.run) }.also { running = it }
    }

    /**
     * enqueue() - adds a job at the end of the queue
     * @param label what the card shows, such as "Copia «Foto» in Archivio"
     * @param onDropped called when the job is cancelled, or forgotten after it failed: it will not run again
     * @param work the job itself
     *
     * Return: the id of the job.
     */
    fun enqueue(label: String, onDropped: () -> Unit = {}, work: TransferWork): Long {
        val id = ids.incrementAndGet()
        works[id] = Work(work, onDropped)
        _jobs.update { it + TransferJob(id, label) }
        wake.trySend(Unit)
        return id
    }

    /**
     * pause() - stops the job running now, keeping what it did, and holds the queue until [resume]
     *
     * Return: nothing.
     */
    fun pause(): Unit = synchronized(lock) {
        if (_jobs.value.none { it.busy }) return
        _paused.value = true
        pauseRequested = true
        running?.cancel()
    }

    /**
     * resume() - lets the queue run again after [pause]
     *
     * Return: nothing.
     */
    fun resume(): Unit = synchronized(lock) {
        _paused.value = false
        setWhere({ it.state == TransferJob.State.Paused }) { it.copy(state = TransferJob.State.Waiting) }
        wake.trySend(Unit)
    }

    /**
     * retry() - runs a failed job again: it carries on from where it stopped
     * @param id the job
     *
     * Return: nothing.
     */
    fun retry(id: Long): Unit = synchronized(lock) {
        if (works[id] == null) return
        setWhere({ it.id == id && it.state == TransferJob.State.Failed }) { it.copy(state = TransferJob.State.Waiting, error = null) }
        wake.trySend(Unit)
    }

    /**
     * cancelAll() - stops the job running now and drops the waiting and paused ones
     *
     * Return: nothing.
     */
    fun cancelAll(): Unit = synchronized(lock) {
        pauseRequested = false
        _paused.value = false
        val held = _jobs.value.filter { it.state == TransferJob.State.Waiting || it.state == TransferJob.State.Paused }.map { it.id }.toSet()
        setWhere({ it.id in held }) { it.copy(state = TransferJob.State.Cancelled) }
        running?.cancel()
        held.forEach(::drop)
    }

    /**
     * clearFinished() - forgets the jobs that ended, so the queue card can close
     *
     * Return: nothing.
     */
    fun clearFinished(): Unit = synchronized(lock) {
        val ended = _jobs.value.filter { it.finished }.map { it.id }.toSet()
        _jobs.update { list -> list.filterNot { it.id in ended } }
        ended.forEach(::drop)
    }

    /* Forgets the work of a job that will not run again; what the job kept on the phone is deleted off this thread. */
    private fun drop(id: Long) {
        val work = works.remove(id) ?: return
        scope.launch { work.onDropped() }
    }

    private suspend fun run(id: Long, work: TransferWork) {
        var attempt = 0
        try {
            while (true) {
                set(id) { it.copy(state = TransferJob.State.Running, retryIn = 0) }
                val failure = try {
                    return end(id, TransferJob.State.Done, note = perform(id, work))
                } catch (e: InterruptedException) {
                    throw e
                } catch (e: Exception) {
                    // a pause or a cancel may surface as any error of the NAS library: it is not a failure of the job
                    currentCoroutineContext().ensureActive()
                    e
                }
                if (!isConnectionLost(failure) || attempt >= RETRY_SECONDS.size) {
                    return end(id, TransferJob.State.Failed, error = describe(failure))
                }
                waitToRetry(id, RETRY_SECONDS[attempt++], describe(failure))
            }
        } catch (e: CancellationException) {
            stopped(id)
        } catch (e: InterruptedException) {
            stopped(id)
        }
    }

    /* Runs the work once. Interruptible: cancelling interrupts the thread, which the SMB copy loops check. */
    private suspend fun perform(id: Long, work: TransferWork): String? {
        var shownAt = 0L
        var shownName: String? = null
        return runInterruptible {
            work(repository.fs()) { name, done, total ->
                // called at every block copied: the card and the notification follow a few times a second,
                // and at once for a new file or its end
                val now = System.currentTimeMillis()
                if (name != shownName || done == total || now - shownAt >= PROGRESS_EVERY_MS) {
                    shownAt = now
                    shownName = name
                    set(id) { it.copy(current = name, done = done, total = total) }
                }
            }
        }
    }

    private suspend fun waitToRetry(id: Long, seconds: Int, error: String) {
        for (left in seconds downTo 1) {
            set(id) { it.copy(state = TransferJob.State.Retrying, retryIn = left, error = error) }
            delay(1_000)
        }
    }

    /* The job was stopped: by a pause, which keeps it for later, or by the user. */
    private fun stopped(id: Long): Unit = synchronized(lock) {
        if (!pauseRequested) return end(id, TransferJob.State.Cancelled)
        pauseRequested = false
        // resumed before the job had time to stop: it goes on, instead of staying paused in a queue that runs
        val state = if (_paused.value) TransferJob.State.Paused else TransferJob.State.Waiting
        set(id) { it.copy(state = state, retryIn = 0) }
    }

    private fun end(id: Long, state: TransferJob.State, error: String? = null, note: String? = null) {
        set(id) { it.copy(state = state, error = error, note = note, retryIn = 0) }
        // a failed job keeps its work, for "Riprova"
        if (state == TransferJob.State.Done) works.remove(id)
        if (state == TransferJob.State.Cancelled) drop(id)
        _jobs.value.firstOrNull { it.id == id }?.let { _finished.tryEmit(it) }
    }

    private fun set(id: Long, change: (TransferJob) -> TransferJob) = setWhere({ it.id == id }, change)

    private fun setWhere(which: (TransferJob) -> Boolean, change: (TransferJob) -> TransferJob) =
        _jobs.update { list -> list.map { if (which(it)) change(it) else it } }

    private companion object {
        /** Waits before each new attempt after a dropped connection: about 4 minutes in all, then the job fails. */
        val RETRY_SECONDS = intArrayOf(5, 10, 20, 30, 60, 120)

        /** The progress of a job is shown again at most this often. */
        const val PROGRESS_EVERY_MS = 250L
    }
}
