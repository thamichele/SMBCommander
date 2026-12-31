/*
 * ArchiveBrowser.kt - the ZIP archive of the NAS opened like a folder
 *
 * Keeps the one archive open, reads its folders and extracts one file to the phone. Which folder is on screen is
 * AppViewModel's job, and extracting onto the NAS is the transfer queue's.
 *
 * Version: 1.31.4
 */
package io.github.thamichele.smbcommander.ui

import io.github.thamichele.smbcommander.SmbCommanderApp
import io.github.thamichele.smbcommander.core.NaturalOrder
import io.github.thamichele.smbcommander.core.RandomReader
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.core.ZipArchive
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The archive being browsed; every function is called on the main thread. */
class ArchiveBrowser(private val app: SmbCommanderApp, private val tasks: ScreenTasks) {

    private val _state = MutableStateFlow(ArchiveState())
    val state: StateFlow<ArchiveState> = _state.asStateFlow()

    private var archive: ZipArchive? = null
    private var reader: RandomReader? = null
    private var opening: Job? = null

    /**
     * open() - opens an archive and shows its top folder
     * @param entry the archive
     *
     * Only its index is read, not the whole file. The archive open before, or still opening, is closed.
     *
     * Return: nothing.
     */
    fun open(entry: RemoteEntry) {
        close()
        _state.value = ArchiveState(loading = true)
        opening = tasks.launch(onError = { _state.value = ArchiveState(error = it.readable()) }) {
            // closed here unless the archive ends up open: it failed, or another one was opened meanwhile
            var pending: RandomReader? = null
            try {
                val zip = app.repository.io { fs ->
                    val opened = fs.openRandom(entry.share, entry.path)
                    pending = opened
                    ZipArchive.read(opened)
                }
                archive = zip
                reader = pending
                pending = null
                show("")
            } finally {
                pending?.let(::closeInBackground)
            }
        }
    }

    /**
     * show() - shows a folder of the open archive
     * @param dir the folder inside the archive, "" for the top
     *
     * Return: nothing.
     */
    fun show(dir: String) {
        val zip = archive ?: return
        val order = compareByDescending<ZipArchive.Entry> { it.isDirectory }.thenBy(NaturalOrder) { it.name }
        _state.value = ArchiveState(items = zip.list(dir).sortedWith(order))
    }

    /**
     * close() - closes the archive, or stops opening it
     *
     * Return: nothing.
     */
    fun close() {
        opening?.cancel()
        reader?.let(::closeInBackground)
        archive = null
        reader = null
    }

    /* Private: talks to the NAS, so off the main thread; it must happen even when the screens are already gone. */
    private fun closeInBackground(reader: RandomReader) {
        CoroutineScope(Dispatchers.IO).launch {
            // a file that cannot be closed belongs to a connection already lost: the NAS closes it by itself
            runCatching { reader.close() }
        }
    }

    /**
     * openFile() - extracts one file of the archive to the phone and opens it with another app
     * @param item the file of the archive
     *
     * Nothing is written to the NAS.
     *
     * Context: launches a coroutine.
     * Return: the job.
     */
    fun openFile(item: ZipArchive.Entry): Job = tasks.launch {
        val zip = archive ?: return@launch
        val dir = app.shareCache.newFolder()
        try {
            val local = File(dir, item.name)
            withContext(Dispatchers.IO) { extract(zip, item, local) }
            app.shareCache.scheduleCleanup()
            tasks.send(UiEvent.OpenFile(local, item.name, edit = false))
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        } finally {
            tasks.hideProgress()
        }
    }

    private fun extract(zip: ZipArchive, item: ZipArchive.Entry, local: File) {
        val progress = tasks.progress("Estraggo ${item.name}")
        zip.open(item).use { input ->
            local.outputStream().use { out ->
                val buffer = ByteArray(COPY_BUFFER_BYTES)
                var done = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    done += n
                    progress(done, item.size)
                }
            }
        }
    }

    private companion object {
        const val COPY_BUFFER_BYTES = 64 * 1024
    }
}
