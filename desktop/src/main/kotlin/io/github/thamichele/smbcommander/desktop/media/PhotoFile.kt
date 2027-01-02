// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * PhotoFile.kt - a photo of the NAS, read and decoded to be shown in the viewer
 *
 * The common formats are decoded by Skia, HEIC and AVIF by libheif, TIFF by libmpv. Nothing is saved on the PC.
 */
package io.github.thamichele.smbcommander.desktop.media

import io.github.thamichele.smbcommander.core.NasException
import io.github.thamichele.smbcommander.core.NasFileSystem
import io.github.thamichele.smbcommander.core.RemoteEntry
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** Reads photos at the size the viewer needs. */
object PhotoFile {
    /* Enough to zoom in on the details; a larger one fills the memory, and graphics cards refuse it. */
    private const val MAX_SIDE_PX = 8_192
    private const val MAX_FILE_BYTES = 256L * 1024 * 1024
    private const val TOO_BIG = "Foto troppo grande per essere mostrata qui"
    private val FOR_HEIF = setOf("heic", "heif", "avif")
    private val FOR_MPV = setOf("tif", "tiff")

    /**
     * load() - reads and decodes a photo
     * @param fs the NAS
     * @param entry the photo
     *
     * Context: blocking; stops when the thread is interrupted.
     * Return: the picture, upright, to be closed by the caller; throws when it cannot be read.
     */
    fun load(fs: NasFileSystem, entry: RemoteEntry): Image = try {
        read(fs, entry)
    } catch (e: OutOfMemoryError) {
        // not an Exception: it would close the app instead of showing why there is no picture
        throw NasException(TOO_BIG, e)
    }

    private fun read(fs: NasFileSystem, entry: RemoteEntry): Image {
        val extension = entry.extension.lowercase()
        if (extension in FOR_MPV) {
            return VideoFrames.first(fs, entry, MAX_SIDE_PX).use(Image::makeFromBitmap)
        }
        if (entry.size > MAX_FILE_BYTES) throw NasException(TOO_BIG)
        val bytes = ByteArrayOutputStream(entry.size.toInt())
        fs.download(entry.share, entry.path, bytes)
        val read = bytes.toByteArray()
        return shrink(if (extension in FOR_HEIF) HeifPhoto.decode(read) else Image.makeFromEncoded(read))
    }

    /* Drawn once here: Skia would otherwise decode it at the first draw, on the thread of the window. */
    private fun shrink(original: Image): Image = original.use { encoded ->
        val scale = minOf(1f, MAX_SIDE_PX.toFloat() / max(encoded.width, encoded.height))
        val width = max(1, (encoded.width * scale).roundToInt())
        val height = max(1, (encoded.height * scale).roundToInt())
        Surface.makeRasterN32Premul(width, height).use { surface ->
            val sampling = FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR)
            val source = Rect.makeWH(encoded.width.toFloat(), encoded.height.toFloat())
            surface.canvas.drawImageRect(encoded, source, Rect.makeWH(width.toFloat(), height.toFloat()), sampling, null, true)
            surface.makeImageSnapshot()
        }
    }
}
