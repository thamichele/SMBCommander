// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * VideoFrames.kt - still pictures taken from a file of the NAS: frames of videos, covers of songs, rare photo formats
 *
 * Reads only the parts of the file the pictures need. Makes no sound and opens no window.
 */
package io.github.thamichele.smbcommander.desktop.media

import io.github.thamichele.smbcommander.core.NasException
import io.github.thamichele.smbcommander.core.NasFileSystem
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.desktop.data.readable
import org.jetbrains.skia.Bitmap
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlin.math.max

/** Takes pictures out of files. Several calls may run together, also while a video plays. */
object VideoFrames {
    private const val MS_PER_SECOND = 1_000.0
    private const val OPEN_TIMEOUT_MS = 20_000L
    private const val FRAME_TIMEOUT_MS = 10_000L
    private const val POLL_MS = 100L
    private val OPTIONS = mapOf(
        "vo" to "null", "ao" to "null", "aid" to "no", "sid" to "no", "pause" to "yes", "keep-open" to "yes",
        // a few pictures do not need the blocks after them
        "cache" to "no", "hr-seek-framedrop" to "no", "image-display-duration" to "inf", "audio-display" to "embedded-first",
    )

    /**
     * read() - takes pictures at given moments
     * @param fs the NAS
     * @param entry the file
     * @param maxSidePx the longer side of the pictures; a smaller video is not enlarged
     * @param plan the moments wanted in milliseconds, given the length of the file (0 when unknown)
     * @param isExact given the length, whether the very moment is wanted; otherwise the nearest key frame, quicker
     * @param onFrame gets each picture, already upright
     *
     * Context: blocking; stops soon when the thread is interrupted.
     * Return: nothing; throws UnsupportedOperationException without libmpv, NasException when the NAS
     * does not answer, IOException for a file without pictures.
     */
    fun read(
        fs: NasFileSystem, entry: RemoteEntry, maxSidePx: Int, plan: (durationMs: Long) -> List<Long>,
        isExact: (durationMs: Long) -> Boolean, onFrame: (BufferedImage) -> Unit,
    ) = open(fs, entry, maxSidePx) { taker ->
        val durationMs = taker.durationMs
        val precision = if (isExact(durationMs)) "exact" else "keyframes"
        for (atMs in plan(durationMs)) {
            if (atMs > 0) taker.seek(atMs, precision)
            onFrame(taker.take().use(::copyOf))
        }
    }

    /**
     * first() - the first picture of a file: a photo, or the cover inside a song
     * @param fs the NAS
     * @param entry the file
     * @param maxSidePx the longer side of the picture
     *
     * Context: blocking; stops soon when the thread is interrupted.
     * Return: the picture, to be closed by the caller; throws as [read].
     */
    fun first(fs: NasFileSystem, entry: RemoteEntry, maxSidePx: Int): Bitmap =
        open(fs, entry, maxSidePx) { it.take() }

    /* By hand, as libmpv leaves at zero the byte Java reads as "transparent". */
    private fun copyOf(bitmap: Bitmap): BufferedImage {
        val bytes = checkNotNull(bitmap.readPixels()) { "Memoria esaurita" }
        val copy = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_RGB)
        val pixels = (copy.raster.dataBuffer as DataBufferInt).data
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(pixels)
        return copy
    }

    private fun <T> open(fs: NasFileSystem, entry: RemoteEntry, maxSidePx: Int, block: (Taker) -> T): T {
        val lib = LibMpv.instance ?: throw UnsupportedOperationException("Manca la libreria mpv")
        val source = NasSource(fs, entry)
        val address = NasStreams.add(source)
        val core = MpvCore(lib, OPTIONS)
        try {
            val taker = Taker(core, source, maxSidePx)
            taker.load(address)
            return block(taker)
        } finally {
            core.destroy()
            NasStreams.remove(address)
        }
    }

    private class Taker(private val core: MpvCore, private val source: NasSource, private val maxSidePx: Int) {
        val durationMs: Long get() = ((core.text("duration")?.toDoubleOrNull() ?: 0.0) * MS_PER_SECOND).toLong()

        fun load(address: String) {
            core.send("loadfile", address)
            waitRestart(OPEN_TIMEOUT_MS)
        }

        fun seek(atMs: Long, precision: String) {
            core.send("seek", (atMs / MS_PER_SECOND).toString(), "absolute+$precision")
            waitRestart(FRAME_TIMEOUT_MS)
        }

        /* The first picture after an opening or a jump is ready when playing restarts from there. */
        private fun waitRestart(timeoutMs: Long) {
            val end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
            while (System.nanoTime() < end) {
                if (Thread.interrupted()) throw InterruptedException()
                val event = core.nextEvent(POLL_MS / MS_PER_SECOND)
                if (event.id == LibMpv.EVENT_PLAYBACK_RESTART) return
                if (event.id == LibMpv.EVENT_END_FILE) throw unreadable()
            }
            throw unreadable()
        }

        /* The NAS that did not answer may answer later; a file without pictures never will. */
        private fun unreadable(): Exception =
            source.error?.let { NasException(it.readable(), it) } ?: IOException("Nessuna immagine in «${source.entry.name}»")

        fun take(): Bitmap {
            val stored = core.picture() ?: throw unreadable()
            return stored.use {
                upright(it, core.rotation(), minOf(1f, maxSidePx.toFloat() / max(it.width, it.height)))
            }
        }
    }
}
