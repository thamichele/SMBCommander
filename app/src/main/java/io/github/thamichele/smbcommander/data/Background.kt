/*
 * Background.kt - small helpers shared by the jobs that run beside the screen
 *
 * Lowering the priority of the current thread while a thumbnail, a video frame or a photo sort is being made, the
 * short hash that names files in the caches, and the writing and trimming of the folders of the image cache.
 * No state.
 *
 * Version: 1.31.4
 */
package io.github.thamichele.smbcommander.data

import android.graphics.Bitmap
import android.os.Process
import io.github.thamichele.smbcommander.core.Integrity
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/* Names in the caches only need to be unique, not secret: SHA-1 is short and fast enough. */
private const val CACHE_KEY_ALGORITHM = "SHA-1"

/* End of the name of a copy still being written. */
private const val PART_SUFFIX = ".part"

/* A temporary file not touched for ten minutes was left by a crash: nothing being made takes that long. */
private const val STALE_TEMP_MS = 10 * 60 * 1_000L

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

/**
 * writeJpeg() - saves a picture as a JPEG
 * @param target the file, created or replaced
 * @param quality the JPEG quality, 0..100
 *
 * Android only answers false when the storage is full: without this check half a picture would stay in the cache as
 * if it were whole.
 *
 * Context: blocking.
 * Return: nothing; throws IOException when the picture was not written whole.
 */
fun Bitmap.writeJpeg(target: File, quality: Int) {
    val isWhole = target.outputStream().use { compress(Bitmap.CompressFormat.JPEG, quality, it) }
    if (!isWhole) throw IOException("Copia non salvata: ${target.name}")
}

/**
 * writeCopy() - writes a file of a cache in one step
 * @param target the file
 * @param write fills the temporary file it is given, next to [target] and with a name of its own
 *
 * The copy appears only when whole, also when two jobs make the same one at once; nothing is left behind on errors.
 *
 * Context: blocking.
 * Return: nothing; what [write] throws goes on to the caller.
 */
fun writeCopy(target: File, write: (File) -> Unit) {
    val temp = tempFor(target)
    try {
        write(temp)
        temp.renameTo(target)
    } finally {
        // already gone when the renaming worked
        temp.delete()
    }
}

/* A new file next to [target], empty and with a name nobody else has. */
private fun tempFor(target: File): File {
    target.parentFile?.mkdirs()
    return File.createTempFile(target.name, PART_SUFFIX, target.parentFile)
}

/* A file of a cache with its date and size, each read once from the storage. */
private class CachedFile(val file: File, val modified: Long, val length: Long)

/**
 * trimCache() - keeps a cache folder under its limit, dropping the files used least recently
 * @param dir the folder; folders inside it are left alone
 * @param maxBytes the limit
 *
 * Copies left half written by a crash go too; those being written right now stay. Date and size are read once per
 * file: sorting by File.lastModified() would ask the storage again at every comparison, and the dates change while
 * photos are being viewed.
 *
 * Context: blocking, reads the folder.
 * Return: nothing.
 */
fun trimCache(dir: File, maxBytes: Long) {
    deleteStaleTemps(dir) { it.name.endsWith(PART_SUFFIX) }
    val files = dir.listFiles { f -> f.isFile && !f.name.endsWith(PART_SUFFIX) }.orEmpty()
        .map { CachedFile(it, it.lastModified(), it.length()) }
        .sortedByDescending { it.modified }
    var total = 0L
    for (f in files) {
        total += f.length
        if (total > maxBytes) f.file.delete()
    }
}

/**
 * deleteStaleTemps() - deletes the temporary files a crash left in a folder
 * @param dir the folder
 * @param isTemp tells the temporary files from the others
 *
 * Context: blocking, reads the folder.
 * Return: nothing.
 */
fun deleteStaleTemps(dir: File, isTemp: (File) -> Boolean) {
    val stale = System.currentTimeMillis() - STALE_TEMP_MS
    dir.listFiles { f -> f.isFile && isTemp(f) && f.lastModified() < stale }?.forEach { it.delete() }
}
