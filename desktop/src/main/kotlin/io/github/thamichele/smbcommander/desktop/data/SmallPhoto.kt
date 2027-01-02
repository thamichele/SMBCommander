// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * SmallPhoto.kt - scales a photo down to the size of the previews
 *
 * Works on bytes in memory with Skia, the library that draws the window. No files and no NAS here.
 */
package io.github.thamichele.smbcommander.desktop.data

import org.jetbrains.skia.Codec
import org.jetbrains.skia.Color
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import kotlin.math.min
import kotlin.math.roundToInt

object SmallPhoto {
    /** Shorter side of the copies: sharp also on a screen at 200%. */
    private const val SIDE_PX = 320
    private const val QUALITY = 80

    /* A decoded photo takes four bytes a pixel: this is half a gigabyte. */
    private const val MAX_PIXELS = 120_000_000L

    /**
     * make() - the small copy of a photo
     * @param photo the content of the file, in any format Skia reads
     *
     * Turned upright as its EXIF data say, on white where it is transparent.
     *
     * Context: blocking, and only one at a time: several large photos decoded together would fill the memory.
     * Return: a JPEG; throws UndecodableException when the photo is broken or too big.
     */
    @Synchronized
    fun make(photo: ByteArray): ByteArray = try {
        Data.makeFromBytes(photo).use { data ->
            val size = Codec.makeFromData(data).use { it.width.toLong() * it.height }
            if (size > MAX_PIXELS) throw UndecodableException()
        }
        Image.makeFromEncoded(photo).use(::shrink)
    } catch (e: IllegalArgumentException) {
        throw UndecodableException(e)
    }

    private fun shrink(image: Image): ByteArray {
        val scale = min(1f, SIDE_PX.toFloat() / min(image.width, image.height))
        val width = (image.width * scale).roundToInt().coerceAtLeast(1)
        val height = (image.height * scale).roundToInt().coerceAtLeast(1)
        return Surface.makeRasterN32Premul(width, height).use { surface ->
            surface.canvas.clear(Color.WHITE)
            surface.canvas.drawImageRect(
                image, Rect.makeWH(image.width.toFloat(), image.height.toFloat()), Rect.makeWH(width.toFloat(), height.toFloat()),
                FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true,
            )
            surface.makeImageSnapshot().use { small ->
                small.encodeToData(EncodedImageFormat.JPEG, QUALITY)?.use { it.bytes } ?: throw UndecodableException()
            }
        }
    }
}
