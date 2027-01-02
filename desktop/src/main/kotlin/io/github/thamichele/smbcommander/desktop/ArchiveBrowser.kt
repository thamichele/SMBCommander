// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * ArchiveBrowser.kt - a ZIP of the NAS opened like a folder
 *
 * Holds the archive being looked at. Reads only its index and the files asked for: what to do with them is decided by
 * AppModel. Called from the main thread only.
 */
package io.github.thamichele.smbcommander.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.thamichele.smbcommander.core.NasFileSystem
import io.github.thamichele.smbcommander.core.NaturalOrder
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.core.RemotePath
import io.github.thamichele.smbcommander.core.ZipArchive
import io.github.thamichele.smbcommander.desktop.data.readable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/** The archive on the screen, if any. */
class ArchiveBrowser(private val scope: CoroutineScope) {
    /** The archive being looked at, or null. */
    var entry by mutableStateOf<RemoteEntry?>(null)
        private set

    /** The folder shown, inside the archive; "" is the top. */
    var dir by mutableStateOf("")
        private set
    private var content by mutableStateOf<ZipArchive?>(null)
    var error by mutableStateOf<String?>(null)
        private set
    val isLoading: Boolean get() = entry != null && content == null && error == null
    private var opening: Job? = null

    /** What the folder shown holds, folders first. */
    val items: List<ZipArchive.Entry>
        get() = content?.list(dir).orEmpty()
            .sortedWith(compareByDescending<ZipArchive.Entry> { it.isDirectory }.thenBy(NaturalOrder) { it.name })

    /**
     * open() - reads the index of an archive and shows its top
     * @param nas where it is
     * @param archive the archive
     *
     * Return: nothing.
     */
    fun open(nas: NasFileSystem, archive: RemoteEntry) {
        close()
        entry = archive
        opening = scope.launch {
            try {
                // the index stays good after the file is closed: each extraction opens the archive again
                content = runInterruptible(Dispatchers.IO) {
                    nas.openRandom(archive.share, archive.path).use(ZipArchive::read)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.readable()
            }
        }
    }

    /**
     * show() - shows a folder of the archive
     * @param path its path inside the archive, "" for the top
     *
     * Return: nothing.
     */
    fun show(path: String) {
        dir = RemotePath.normalize(path)
    }

    /**
     * up() - shows the folder above, or closes the archive from its top
     *
     * Return: nothing.
     */
    fun up() {
        if (dir.isEmpty()) close() else show(RemotePath.parent(dir))
    }

    /**
     * close() - goes back to the files of the NAS
     *
     * Return: nothing.
     */
    fun close() {
        opening?.cancel()
        entry = null
        content = null
        error = null
        dir = ""
    }
}
