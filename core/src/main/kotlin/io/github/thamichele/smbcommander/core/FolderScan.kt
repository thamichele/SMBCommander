/*
 * FolderScan.kt - walks a folder and everything under it: its size, and a search by name
 *
 * Breadth first, so nearer folders come first and a stop leaves a useful partial result. A subfolder that cannot be
 * read is skipped; only the folder asked for must be readable. Showing the results is the app's job.
 *
 * Version: 1.28.6
 */
package io.github.thamichele.smbcommander.core

/** Size of a folder and search by name, over every level below it. */
object FolderScan {

    /* Levels below the folder a search goes, and matches it stops at: enough for any real NAS, bounded anyway. */
    private const val SEARCH_DEPTH = 30
    private const val SEARCH_LIMIT = 2000

    /* Levels the size of a folder counts: only a link that leads back to its own folder goes this deep. */
    private const val MEASURE_DEPTH = 100

    /** What a folder holds, all levels included. */
    data class Totals(val files: Int = 0, val folders: Int = 0, val bytes: Long = 0) {
        /**
         * plus() - the totals with one more element
         * @param e a file or a folder
         *
         * Return: new totals; this one is unchanged.
         */
        operator fun plus(e: RemoteEntry) =
            if (e.isDirectory) copy(folders = folders + 1) else copy(files = files + 1, bytes = bytes + e.size)
    }

    /**
     * isHidden() - tells whether a name is hidden or belongs to the system
     * @param name a file or folder name
     *
     * Return: true for ".name", "@Recycle", "#recycle".
     */
    fun isHidden(name: String) = name.startsWith(".") || name.startsWith("@") || name.startsWith("#")

    /**
     * measure() - adds up the files under a folder
     * @param fs the file system
     * @param share the share
     * @param path the folder
     * @param stopped asked before each folder: true stops at once
     * @param onUnreadable called for each subfolder that cannot be read or is too deep, and is skipped
     * @param onProgress called after each folder with the totals so far
     *
     * Context: blocking.
     * Return: the totals, partial when stopped.
     */
    fun measure(
        fs: NasFileSystem,
        share: String,
        path: String,
        stopped: () -> Boolean = { false },
        onUnreadable: () -> Unit = {},
        onProgress: (Totals) -> Unit = {},
    ): Totals {
        var totals = Totals()
        walk(fs, share, path, MEASURE_DEPTH, stopped, onUnreadable) { children ->
            for (child in children) totals += child
            onProgress(totals)
            children
        }
        return totals
    }

    /**
     * search() - looks for names containing [query], any case, under a folder
     * @param fs the file system
     * @param share the share
     * @param path the folder
     * @param query the text to look for; blank finds nothing
     * @param includeHidden also look at hidden elements
     * @param maxDepth levels below [path] to go at most
     * @param limit matches to stop at
     * @param stopped asked before each folder: true stops at once
     * @param onFolder the folder being read
     * @param onFound each match, as soon as it is seen
     *
     * Context: blocking.
     * Return: how many matches were found.
     */
    fun search(
        fs: NasFileSystem,
        share: String,
        path: String,
        query: String,
        includeHidden: Boolean = false,
        maxDepth: Int = SEARCH_DEPTH,
        limit: Int = SEARCH_LIMIT,
        stopped: () -> Boolean = { false },
        onFolder: (String) -> Unit = {},
        onFound: (RemoteEntry) -> Unit,
    ): Int {
        val needle = query.trim()
        if (needle.isEmpty()) return 0
        var found = 0
        walk(fs, share, path, maxDepth, { stopped() || found >= limit }, onSkipped = {}, onFolder) { children ->
            val shown = if (includeHidden) children else children.filterNot { isHidden(it.name) }
            for (child in shown) {
                if (found >= limit) break
                if (!child.name.contains(needle, ignoreCase = true)) continue
                onFound(child)
                found++
            }
            shown
        }
        return found
    }

    /*
     * Reads [path] and the folders below it, nearest first, down to [maxDepth] levels. [visit] gets what each folder
     * holds and returns the elements whose folders are read next. Only an error on [path] itself is thrown.
     */
    private fun walk(
        fs: NasFileSystem,
        share: String,
        path: String,
        maxDepth: Int,
        stopped: () -> Boolean,
        onSkipped: () -> Unit,
        onFolder: (String) -> Unit = {},
        visit: (List<RemoteEntry>) -> List<RemoteEntry>,
    ) {
        val pending = ArrayDeque<Pair<String, Int>>().apply { add(RemotePath.normalize(path) to 0) }
        while (pending.isNotEmpty() && !stopped()) {
            val (dir, depth) = pending.removeFirst()
            onFolder(dir)
            val children = try {
                fs.list(share, dir)
            } catch (e: Exception) {
                if (depth == 0 || e is InterruptedException) throw e
                onSkipped()
                continue
            }
            for (child in visit(children)) {
                if (!child.isDirectory) continue
                if (depth < maxDepth) pending.addLast(child.path to depth + 1) else onSkipped()
            }
        }
    }
}
