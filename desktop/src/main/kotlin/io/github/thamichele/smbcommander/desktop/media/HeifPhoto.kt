// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * HeifPhoto.kt - photos in HEIC and AVIF, the formats of recent phones, decoded by the libheif of the system
 *
 * libmpv cannot be used for them: a phone stores a photo as many tiles, and it would show only one. libheif joins them
 * and turns the photo upright. It is a dependency of the packages.
 */
package io.github.thamichele.smbcommander.desktop.media

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.io.IOException

/* From libheif/heif.h; the names are those of the C library. */
@Suppress("FunctionName")
private interface LibHeif : Library {
    fun heif_context_alloc(): Pointer?
    fun heif_context_free(context: Pointer)
    fun heif_context_read_from_memory_without_copy(context: Pointer, data: Pointer, size: Long, options: Pointer?): Result
    fun heif_context_get_primary_image_handle(context: Pointer, handle: PointerByReference): Result
    fun heif_image_handle_release(handle: Pointer)
    fun heif_decode_image(handle: Pointer, image: PointerByReference, colorspace: Int, chroma: Int, options: Pointer?): Result
    fun heif_image_get_width(image: Pointer, channel: Int): Int
    fun heif_image_get_height(image: Pointer, channel: Int): Int
    fun heif_image_get_plane_readonly(image: Pointer, channel: Int, stride: IntByReference): Pointer?
    fun heif_image_release(image: Pointer)

    /** struct heif_error */
    @Structure.FieldOrder("code", "subcode", "message")
    class Result : Structure(), Structure.ByValue {
        @JvmField var code: Int = 0
        @JvmField var subcode: Int = 0
        @JvmField var message: String? = null
    }

    companion object {
        const val COLORSPACE_RGB = 1
        const val CHROMA_RGBA = 11
        const val CHANNEL_INTERLEAVED = 10

        val instance: LibHeif? by lazy {
            try {
                Native.load("libheif.so.1", LibHeif::class.java)
            } catch (_: UnsatisfiedLinkError) {
                // not installed: null tells it, and the photo opens with another program
                null
            }
        }
    }
}

/** Decodes HEIC and AVIF photos. */
object HeifPhoto {
    private const val BYTES_PER_PIXEL = 4

    /**
     * decode() - the main picture of a file
     * @param bytes the whole file
     *
     * Context: blocking.
     * Return: the picture, upright, to be closed by the caller; throws IOException when it cannot be decoded.
     */
    fun decode(bytes: ByteArray): Image {
        val lib = LibHeif.instance ?: throw IOException("Manca la libreria libheif")
        if (bytes.isEmpty()) throw IOException("Il file è vuoto")
        // libheif reads from here until the context is freed
        val data = Memory(bytes.size.toLong()).apply { write(0, bytes, 0, bytes.size) }
        val context = lib.heif_context_alloc() ?: throw IOException("Memoria esaurita")
        try {
            check(lib.heif_context_read_from_memory_without_copy(context, data, data.size(), null))
            val handle = PointerByReference()
            check(lib.heif_context_get_primary_image_handle(context, handle))
            try {
                return decode(lib, handle.value)
            } finally {
                lib.heif_image_handle_release(handle.value)
            }
        } finally {
            lib.heif_context_free(context)
            data.close()
        }
    }

    private fun decode(lib: LibHeif, handle: Pointer): Image {
        val image = PointerByReference()
        check(lib.heif_decode_image(handle, image, LibHeif.COLORSPACE_RGB, LibHeif.CHROMA_RGBA, null))
        try {
            val width = lib.heif_image_get_width(image.value, LibHeif.CHANNEL_INTERLEAVED)
            val height = lib.heif_image_get_height(image.value, LibHeif.CHANNEL_INTERLEAVED)
            val stride = IntByReference()
            val plane = lib.heif_image_get_plane_readonly(image.value, LibHeif.CHANNEL_INTERLEAVED, stride)
            if (plane == null || width <= 0 || height <= 0) throw IOException("Foto danneggiata")
            val row = width * BYTES_PER_PIXEL
            val pixels = ByteArray(Math.multiplyExact(row, height))
            for (y in 0 until height) plane.read(y.toLong() * stride.value, pixels, y * row, row)
            return Image.makeRaster(ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.UNPREMUL), pixels, row)
        } finally {
            lib.heif_image_release(image.value)
        }
    }

    private fun check(result: LibHeif.Result) {
        if (result.code != 0) throw IOException("Foto non leggibile: ${result.message}")
    }
}
