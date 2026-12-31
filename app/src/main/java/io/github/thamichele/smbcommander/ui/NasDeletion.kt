/*
 * NasDeletion.kt - deletes files from the NAS one by one, and keeps the backup from uploading them again
 *
 * Used by the file browser, the gallery and the viewer. Showing the steps is DeletionProgress's and DeletionDialog's
 * job; asking for a confirmation and telling the outcome are AppViewModel's.
 *
 * Version: 1.31.3
 */
package io.github.thamichele.smbcommander.ui

import io.github.thamichele.smbcommander.SmbCommanderApp
import io.github.thamichele.smbcommander.core.DeletedPhotos
import io.github.thamichele.smbcommander.core.FileTrash
import io.github.thamichele.smbcommander.core.Integrity
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.core.RemotePath
import io.github.thamichele.smbcommander.core.unlessGone
import io.github.thamichele.smbcommander.data.SavedFolder
import io.github.thamichele.smbcommander.data.isMedia
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Deletions asked from the screens of AppViewModel. */
class NasDeletion(private val app: SmbCommanderApp, private val tasks: ScreenTasks) {

    private val repo = app.repository

    /** The steps of the deletion under way, for its window. */
    val progress = DeletionProgress()

    /** How a deletion went, and what it moved to the bin. */
    class Result(val deletion: Deletion, val trashed: List<FileTrash.Item>)

    /**
     * run() - deletes files and folders one by one
     * @param entries what to delete
     * @param toTrash true moves them to the bin of their share, false deletes them for good
     * @param onGone called with what is no longer on the NAS, also when the deletion is cancelled half way
     *
     * With more than one, each step is shown by [progress]. One that is no longer there (deleted or moved from another
     * device in the meantime) is skipped, and one that fails does not stop the others. Those of the backup folder are
     * written to its list of deleted photos first, and taken off it again if they were skipped or not deleted: a
     * photo moved elsewhere must not stay remembered as deleted.
     *
     * Context: suspends; called on the main thread.
     * Return: the outcome of every file.
     */
    suspend fun run(entries: List<RemoteEntry>, toTrash: Boolean, onGone: (List<RemoteEntry>) -> Unit): Result {
        val trashed = ArrayList<FileTrash.Item>()
        var state = Deletion(total = entries.size, preparing = 0)
        fun publish(next: Deletion) {
            state = next
            if (entries.size > 1) progress.show(next)
        }
        progress.start()
        publish(state)
        val remembered = try {
            remember(entries) { done, total -> publish(state.copy(preparing = done, preparingTotal = total)) }
        } catch (e: Exception) {
            publish(state.copy(preparing = null, finished = true, error = e.readable()))
            throw e
        }
        publish(state.copy(preparing = null))
        try {
            for (entry in entries) {
                if (progress.isStopRequested) break
                publish(state.copy(current = entry))
                val step = DeletionProgress.step(entry) { deleteOne(entry, trashed.takeIf { toTrash }) }
                publish(state.copy(steps = state.steps + step))
            }
        } finally {
            publish(state.copy(current = null, finished = true))
            forgetKept(remembered, state.deleted.toSet())
            val gone = state.deleted + state.skipped
            if (gone.isNotEmpty()) {
                app.deletedPhotos.emit(gone) // the gallery may show them too
                onGone(gone)
            }
        }
        return Result(state, trashed)
    }

    /* Private: moves [entry] to the bin and adds it to [trashed], or deletes it when null. False when already gone. */
    private suspend fun deleteOne(entry: RemoteEntry, trashed: MutableList<FileTrash.Item>?): Boolean = repo.io { fs ->
        fs.unlessGone(entry.share, entry.path) {
            if (trashed != null) trashed.add(FileTrash.discard(fs, entry)) else fs.delete(entry.share, entry.path)
        } != null
    }

    /*
     * Private: writes size and hash of the photos and videos of the backup folder to its list of deleted ones, so the
     * backup never uploads them again. Returns the lines this deletion added, by photo.
     */
    private suspend fun remember(entries: List<RemoteEntry>, onProgress: (done: Int, total: Int) -> Unit): Map<RemoteEntry, String> {
        val destination = app.backupSettings.load().destination ?: return emptyMap()
        val inBackup = entries.filter { !it.isDirectory && it.isMedia && isInside(it, destination) }
        if (inBackup.isEmpty()) return emptyMap()
        try {
            val known = repo.io { DeletedPhotos.read(it, destination.share, destination.path) }
            val lines = LinkedHashMap<RemoteEntry, String>()
            for ((i, photo) in inBackup.withIndex()) {
                onProgress(i, inBackup.size)
                // a photo already gone from the NAS is skipped here and by the deletion
                val hash = repo.io { fs -> fs.unlessGone(photo.share, photo.path) { Integrity.remoteSha256(fs, photo.share, photo.path) } }
                if (hash != null) lines[photo] = DeletedPhotos.entry(photo.size, hash)
            }
            repo.io { DeletedPhotos.add(it, destination.share, destination.path, lines.values) }
            // lines that were already on the list (an earlier copy of the same photo) are never taken off it again
            return lines.filterValues { it !in known }
        } finally {
            onProgress(inBackup.size, inBackup.size)
        }
    }

    /* Private: takes the lines of the photos that were not deleted off the list again. */
    private suspend fun forgetKept(remembered: Map<RemoteEntry, String>, deleted: Set<RemoteEntry>) {
        // two identical photos share a line: it stays while one of them was deleted
        val stillDeleted = deleted.mapNotNullTo(HashSet()) { remembered[it] }
        val lines = remembered.filterKeys { it !in deleted }.values.filter { it !in stillDeleted }
        if (lines.isEmpty()) return
        val destination = app.backupSettings.load().destination ?: return
        withContext(NonCancellable) {
            try {
                repo.io { DeletedPhotos.remove(it, destination.share, destination.path, lines) }
            } catch (e: Exception) {
                tasks.message("Elenco delle foto eliminate non aggiornato: ${e.readable()}")
            }
        }
    }

    private fun isInside(photo: RemoteEntry, folder: SavedFolder): Boolean {
        if (photo.share != folder.share) return false
        val dir = RemotePath.normalize(folder.path)
        return dir.isEmpty() || RemotePath.normalize(photo.path).startsWith("$dir/")
    }
}
