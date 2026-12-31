/*
 * ScreenTasks.kt - what every part of AppViewModel shares: its coroutines, its messages and the progress bar
 *
 * One place says what happens to an error: a cancellation goes on, anything else becomes a message. What to do on the
 * NAS stays with the parts that use it.
 *
 * Version: 1.31.4
 */
package io.github.thamichele.smbcommander.ui

import android.os.SystemClock
import io.github.thamichele.smbcommander.core.Progress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** The coroutines, messages and progress bar of AppViewModel, for the classes that do part of its work. */
class ScreenTasks(private val scope: CoroutineScope) {

    private val _events = Channel<UiEvent>(Channel.BUFFERED)

    /** Messages, files to open and files to share, each handled once by the screen. */
    val events: Flow<UiEvent> = _events.receiveAsFlow()

    private val _transfer = MutableStateFlow<Transfer?>(null)

    /** The download or upload the user is waiting for; null when there is none. */
    val transfer: StateFlow<Transfer?> = _transfer.asStateFlow()

    /**
     * launch() - runs some work and says what went wrong
     * @param onError what to do with an error; a message with its reason by default
     * @param block the work
     *
     * A cancellation is not an error: it ends the work without a word.
     *
     * Context: launches a coroutine on the main thread.
     * Return: the job.
     */
    fun launch(
        onError: suspend (Exception) -> Unit = { message(it.readable()) },
        block: suspend CoroutineScope.() -> Unit,
    ): Job = scope.launch { attempt(onError) { block() } }

    /**
     * attempt() - like [launch], inside a coroutine that has more to do afterwards
     * @param onError what to do with an error; a message with its reason by default
     * @param block the work
     *
     * Context: suspends while [block] runs.
     * Return: nothing.
     */
    suspend fun attempt(
        onError: suspend (Exception) -> Unit = { message(it.readable()) },
        block: suspend () -> Unit,
    ) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // NAS work already cancelled can still end with its own error: nobody is waiting for it any more
            currentCoroutineContext().ensureActive()
            onError(e)
        }
    }

    /**
     * message() - shows a short message at the bottom of the screen
     * @param text what to say
     *
     * Return: nothing.
     */
    fun message(text: String) = send(UiEvent.Message(text))

    /**
     * send() - hands something to the screen
     * @param event the message, or the files to open or share
     *
     * Return: nothing.
     */
    fun send(event: UiEvent) {
        _events.trySend(event)
    }

    /**
     * show() - puts a step in the progress bar
     * @param step the step shown now
     *
     * Return: nothing.
     */
    fun show(step: Transfer) {
        _transfer.value = step
    }

    /**
     * progress() - the progress of a download or upload as the bar over the screen shows it
     * @param label what the bar says
     *
     * The NAS reports every block, hundreds of times a second on a fast network: the bar moves at most four times a
     * second, and at the end.
     *
     * Return: the function to hand to the download or upload.
     */
    fun progress(label: String): Progress {
        var shownAt = 0L
        return { done, total ->
            val now = SystemClock.elapsedRealtime()
            if (done == total || now - shownAt >= PROGRESS_EVERY_MS) {
                shownAt = now
                show(Transfer(label, done, total))
            }
        }
    }

    /**
     * hideProgress() - takes the progress bar away
     *
     * Return: nothing.
     */
    fun hideProgress() {
        _transfer.value = null
    }

    private companion object {
        /** How often the progress bar of a download or upload moves at most: four times a second. */
        const val PROGRESS_EVERY_MS = 250L
    }
}
