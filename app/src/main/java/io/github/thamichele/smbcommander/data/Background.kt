/*
 * Background.kt - small helpers shared by the jobs that run beside the screen
 *
 * Lowering the priority of the current thread while a thumbnail, a video frame or a photo sort is being made, and
 * saving a picture as a JPEG. No state.
 *
 * Version: 1.33.0
 */
package io.github.thamichele.smbcommander.data

import android.graphics.Bitmap
import android.os.Process
import java.io.File
import java.io.IOException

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
