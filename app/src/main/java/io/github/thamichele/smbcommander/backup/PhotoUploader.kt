/*
 * PhotoUploader.kt - saves one photo of the phone in the backup folder
 *
 * Skips a photo deleted on purpose from the gallery or already on the NAS, uploads the others verified by SHA-256.
 * Choosing the photos, the ledger and what to show the user are PhotoBackupWorker's job.
 *
 * Version: 1.34.2
 */
package io.github.thamichele.smbcommander.backup

import android.content.Context
import io.github.thamichele.smbcommander.core.BackupPlacement
import io.github.thamichele.smbcommander.core.DeletedPhotos
import io.github.thamichele.smbcommander.core.EditSync
import io.github.thamichele.smbcommander.core.Integrity
import io.github.thamichele.smbcommander.core.NasFileSystem
import io.github.thamichele.smbcommander.core.RemotePath
import io.github.thamichele.smbcommander.core.StoppableInputStream
import io.github.thamichele.smbcommander.core.makeDirs
import io.github.thamichele.smbcommander.data.SavedFolder
import java.io.InputStream

/**
 * Saves the photos of one run in [destination]. [deleted] holds the lines of the list of deleted photos; the photo
 * being read is left halfway as soon as [isStopped] says so.
 */
class PhotoUploader(
    private val context: Context,
    private val fs: NasFileSystem,
    private val destination: SavedFolder,
    private val byMonth: Boolean,
    private val deleted: Set<String>,
    private val isStopped: () -> Boolean,
) {
    private val deletedSizes = DeletedPhotos.sizes(deleted)
    private val createdDirs = HashSet<String>()

    /**
     * save() - makes sure a photo is on the NAS, unless it was deleted from there on purpose
     * @param item the photo
     *
     * After a reinstall the ledger is empty: photos already on the NAS are recognised by size and hash. The photo is
     * hashed at most once, and only when its size alone does not decide.
     *
     * Context: blocking; stops with CancellationException.
     * Return: nothing; a photo that could not be saved is an exception.
     */
    fun save(item: MediaItem) {
        val hash by lazy { open(item).use { Integrity.sha256(it) } }
        // the size Android has on record can be wrong: an upload of another length would fail at every run
        val size = PhotoBackupWorker.sizeOf(context, item)
        if (size in deletedSizes && DeletedPhotos.entry(size, hash) in deleted) return
        val folder = PhotoBackupWorker.folderFor(destination.path, item, byMonth)
        fs.makeDirs(destination.share, folder, createdDirs)
        val target = RemotePath.child(folder, PhotoBackupWorker.remoteName(item))
        val placement = BackupPlacement.find(fs, destination.share, target, size) { hash }
        if (placement is BackupPlacement.Upload) {
            // the name was free a moment ago: another phone may have taken it since, and its photo stays
            EditSync.safeUpload(fs, destination.share, placement.path, size, { open(item) }, replace = false)
        }
    }

    /**
     * nasAnswers() - tells a photo that cannot be saved from a NAS that went away
     *
     * Context: blocking.
     * Return: true when the backup folder can still be reached.
     */
    fun nasAnswers(): Boolean = runCatching { fs.stat(destination.share, destination.path) }.getOrNull() != null

    private fun open(item: MediaItem): InputStream =
        StoppableInputStream(PhotoBackupWorker.openOriginal(context, item), isStopped)
}
