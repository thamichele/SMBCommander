// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * FolderContents.kt - which files of the NAS show on a folder in the block view
 *
 * Runs the search of FolderPreviews (core) in the background, a few folders at a time. The pictures themselves are
 * ordinary thumbnails (Thumbnails.kt).
 *
 * Version: 1.33.0
 */
package io.github.thamichele.smbcommander.data

import io.github.thamichele.smbcommander.core.FolderPreviews
import io.github.thamichele.smbcommander.core.RemoteEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** The files shown on each folder, looked for once and remembered for a while. */
class FolderContents(private val repository: NasRepository) {

    private val previews = FolderPreviews(::rankOf)

    /* Two folders at a time at most: opening a folder must not wait behind a screen full of previews. */
    private val permits = Semaphore(MAX_AT_ONCE)

    /**
     * known() - the files of a folder, when they were looked for not long ago
     * @param folder the folder
     *
     * Return: the files, or null when get() has to ask the NAS.
     */
    fun known(folder: RemoteEntry): List<RemoteEntry>? = previews.known(folder)

    /**
     * get() - the files to show on a folder
     * @param folder the folder
     *
     * Context: suspends, off the main thread; cancelling stops before the next folder is read.
     * Return: the files, empty when there are none or the NAS did not answer: the folder is then drawn closed.
     */
    suspend fun get(folder: RemoteEntry): List<RemoteEntry> = permits.withPermit {
        withContext(Dispatchers.IO) {
            try {
                previews.known(folder) ?: previews.find(repository.fs(), folder, stopped = { !isActive })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // a folder that cannot be read says so when it is opened; here it only stays without pictures
                ensureActive()
                emptyList()
            }
        }
    }

    /**
     * clear() - forgets the answers, with the NAS they came from
     *
     * Return: nothing.
     */
    fun clear() = previews.clear()

    private companion object {
        const val MAX_AT_ONCE = 2

        fun rankOf(file: RemoteEntry): Int? = when {
            file.isImage -> FolderPreviews.RANK_PHOTO
            file.isVideo -> FolderPreviews.RANK_VIDEO
            file.hasPicture -> FolderPreviews.RANK_OTHER
            else -> null
        }
    }
}
