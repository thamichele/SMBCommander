// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * FolderPreviews.kt - which pictures show from a folder in the block view, as on Windows
 *
 * Looks inside a folder on the NAS and picks a few files with a picture of their own; when the folder holds only
 * other folders it looks a little inside those. It remembers the answers for a while. It reads only names, never
 * the files: making and drawing the small copies is the apps' job.
 *
 * Version: 1.33.0
 */
package io.github.thamichele.smbcommander.core

/**
 * Picks the files shown on a folder. [rankOf] gives the place of a file in the choice, lowest first, or null for a
 * file without a picture. Safe to use from several threads.
 */
class FolderPreviews(
    private val rankOf: (RemoteEntry) -> Int?,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Found(val files: List<RemoteEntry>, val at: Long)

    /* Access order: the first folder is the one used least recently. */
    private val known = object : LinkedHashMap<RemoteEntry, Found>(INITIAL_FOLDERS, LOAD_FACTOR, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<RemoteEntry, Found>) = size > MAX_KNOWN
    }

    /**
     * known() - the files picked not long ago for a folder
     * @param folder the folder, with its date: one that changed is looked at again
     *
     * Return: the files, empty for a folder without pictures; null when it must be looked at with find().
     */
    fun known(folder: RemoteEntry): List<RemoteEntry>? = synchronized(known) {
        known[folder]?.takeIf { now() - it.at < KEEP_MS }?.files
    }

    /**
     * find() - looks inside a folder and picks the files to show on it
     * @param fs the file system
     * @param folder the folder
     * @param stopped asked before each folder is read: true gives up, and nothing is remembered
     *
     * The folder itself comes first. Only when nothing in it has a picture are the folders inside it read, in order
     * of name and MAX_READS folders in all: a year divided by month shows a photo, a deep tree costs no more than that.
     *
     * Context: blocking, reads the NAS.
     * Return: up to MAX_FILES files. An error of the NAS on [folder] is thrown; a folder inside it that cannot be
     * read counts as empty.
     */
    fun find(fs: NasFileSystem, folder: RemoteEntry, stopped: () -> Boolean = { false }): List<RemoteEntry> {
        val children = fs.list(folder.share, folder.path).filterNot { FolderScan.isHidden(it.name) }
        var picked = pick(children)
        if (picked.isEmpty()) {
            val inside = children.filter { it.isDirectory }.sortedWith(BY_NAME).take(MAX_READS - 1)
            for (sub in inside) {
                if (stopped()) return emptyList()
                picked = pick(listOrEmpty(fs, sub))
                if (picked.isNotEmpty()) break
            }
        }
        if (stopped()) return emptyList()
        synchronized(known) { known[folder] = Found(picked, now()) }
        return picked
    }

    /**
     * clear() - forgets every answer, for a NAS that is being forgotten or a folder read again on request
     *
     * Return: nothing.
     */
    fun clear() = synchronized(known) { known.clear() }

    private fun listOrEmpty(fs: NasFileSystem, folder: RemoteEntry): List<RemoteEntry> = try {
        fs.list(folder.share, folder.path).filterNot { FolderScan.isHidden(it.name) }
    } catch (e: InterruptedException) {
        throw e
    } catch (_: Exception) {
        // a folder this user may not open: the next one may have pictures
        emptyList()
    }

    /* Songs of one album share their cover: of the files that are not photos or videos one is enough. */
    private fun pick(children: List<RemoteEntry>): List<RemoteEntry> {
        val ranked = children.mapNotNull { file -> if (file.isDirectory) null else rankOf(file)?.let { it to file } }
        val sorted = ranked.sortedWith(compareBy<Pair<Int, RemoteEntry>> { it.first }.thenBy(BY_NAME) { it.second })
        val (others, media) = sorted.partition { it.first >= RANK_OTHER }
        return media.take(MAX_FILES).ifEmpty { others.take(1) }.map { it.second }
    }

    companion object {
        /** Ranks for [rankOf]: photos first, then videos, then what only has a cover or a first page. */
        const val RANK_PHOTO = 0
        const val RANK_VIDEO = 1
        const val RANK_OTHER = 2

        /** Pictures on one folder: more would be too small to recognise. */
        const val MAX_FILES = 2

        /** Folders read at most for one preview, the folder itself included. */
        const val MAX_READS = 4

        /* The date of a folder does not change when something changes deeper inside: look again after a while. */
        private const val KEEP_MS = 5 * 60_000L
        private const val MAX_KNOWN = 1_000
        private const val INITIAL_FOLDERS = 64
        private const val LOAD_FACTOR = 0.75f
        private val BY_NAME = compareBy<RemoteEntry, String>(NaturalOrder) { it.name }
    }
}
