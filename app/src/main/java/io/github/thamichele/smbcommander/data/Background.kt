/*
 * Background.kt - small helpers shared by the jobs that run beside the screen
 *
 * Lowering the priority of the current thread while a thumbnail, a video frame or a photo sort is being made, the
 * short hash that names files in the caches, and the listing of a cache folder for trimming. No state.
 *
 * Version: 1.31.2
 */
package io.github.thamichele.smbcommander.data

import android.os.Process
import io.github.thamichele.smbcommander.core.Integrity
import java.io.File
import java.security.MessageDigest

/* Names in the caches only need to be unique, not secret: SHA-1 is short and fast enough. */
private const val CACHE_KEY_ALGORITHM = "SHA-1"

/**
 * atBackgroundPriority() - runs work at background priority, so the screen keeps scrolling smoothly
 * @param block the work, run on the calling thread
 *
 * The thread gets its old priority back afterwards, also when [block] fails.
 *
 * Context: blocking; meant for threads of Dispatchers.IO or Default.
 * Return: what [block] returned.
 */
inline fun <T> atBackgroundPriority(block: () -> T): T {
    val tid = Process.myTid()
    val before = Process.getThreadPriority(tid)
    Process.setThreadPriority(tid, Process.THREAD_PRIORITY_BACKGROUND)
    try {
        return block()
    } finally {
        Process.setThreadPriority(tid, before)
    }
}

/**
 * cacheKey() - a file name made from any text, such as a NAS path with its size and date
 * @param text what the file stands for
 *
 * Return: 40 hex characters.
 */
fun cacheKey(text: String): String =
    Integrity.hex(MessageDigest.getInstance(CACHE_KEY_ALGORITHM).digest(text.toByteArray()))

/** A file of a cache with its date and size, each read once from the storage. */
class CachedFile(val file: File, val modified: Long, val length: Long)

/**
 * newestFirst() - the files of a cache folder, the most recently used first
 * @param dir the folder
 *
 * Date and size are read once per file: sorting by File.lastModified() would ask the storage again at every
 * comparison, tens of thousands of times for a cache of thumbnails.
 *
 * Context: blocking, reads the folder.
 * Return: the files, or an empty list when the folder cannot be read.
 */
fun newestFirst(dir: File): List<CachedFile> =
    dir.listFiles().orEmpty().map { CachedFile(it, it.lastModified(), it.length()) }.sortedByDescending { it.modified }
