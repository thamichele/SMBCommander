// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * MpvCore.kt - one instance of libmpv: its start, its commands and its pictures drawn in memory
 *
 * What MpvPlayer (playing) and VideoFrames (still pictures) have in common. Knows nothing of the window.
 */
package io.github.thamichele.smbcommander.desktop.media

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.PointerByReference
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import kotlin.math.roundToInt

/** An instance of libmpv started with [options], able to open the addresses of [NasStreams]. */
internal class MpvCore(private val lib: LibMpv, options: Map<String, String>) {
    private companion object {
        /* No file of the PC configures or extends the player, and a file of the NAS cannot make it open others. */
        val SAFE = mapOf(
            "config" to "no", "terminal" to "no", "load-scripts" to "no", "ytdl" to "no", "osc" to "no",
            "input-default-bindings" to "no", "access-references" to "no", "ordered-chapters" to "no",
            // libmpv ends the whole program when it draws a turned video in memory: it is turned here, see upright()
            "video-rotate" to "no",
            "sub-auto" to "no", "audio-file-auto" to "no", "cover-art-auto" to "no", "idle" to "yes",
        )
    }

    val handle: Pointer

    init {
        LibC.instance.setlocale(LibC.LC_NUMERIC, "C")
        handle = lib.mpv_create() ?: error("libmpv non parte")
        try {
            // an option an older mpv does not know is no reason not to play
            (SAFE + options).forEach { (name, value) -> lib.mpv_set_option_string(handle, name, value) }
            check(lib.mpv_initialize(handle))
            check(lib.mpv_stream_cb_add_ro(handle, NasStreams.PROTOCOL, null, NasStreams.onOpen))
        } catch (e: Exception) {
            lib.mpv_terminate_destroy(handle)
            throw e
        }
    }

    private fun check(result: Int) {
        if (result < 0) error("libmpv: ${lib.mpv_error_string(result)}")
    }

    /**
     * send() - gives a command without waiting for it
     * @param args the command and its arguments, as in the manual of mpv
     *
     * Return: nothing; one that fails changes nothing.
     */
    fun send(vararg args: String) {
        lib.mpv_command_async(handle, 0, arrayOf(*args))
    }

    /**
     * observe() - asks for an event at each change of a property
     * @param name the property
     * @param format one of the FORMAT constants of LibMpv
     *
     * Return: nothing.
     */
    fun observe(name: String, format: Int) {
        lib.mpv_observe_property(handle, 0, name, format)
    }

    /**
     * text() - the value of a property now
     * @param name the property
     *
     * Return: it as text, or null when there is none.
     */
    fun text(name: String): String? {
        val value = lib.mpv_get_property_string(handle, name) ?: return null
        try {
            return value.getString(0, "UTF-8")
        } finally {
            lib.mpv_free(value)
        }
    }

    /**
     * picture() - the picture shown now, in its own size and as it is stored, not turned
     *
     * Context: blocking, until the picture of the last jump is ready.
     * Return: a copy, to be closed by the caller, or null when there is none.
     */
    fun picture(): Bitmap? {
        val node = Memory(NODE_BYTES).apply { clear() }
        if (lib.mpv_command_ret(handle, arrayOf("screenshot-raw", "video"), node) < 0) return null
        try {
            val map = readMap(node)
            val width = map.getValue("w").getLong(0).toInt()
            val height = map.getValue("h").getLong(0).toInt()
            // struct mpv_byte_array { void *data; size_t size; }
            val data = map.getValue("data").getPointer(0).getPointer(0)
            return copyPixels(data, map.getValue("stride").getLong(0), width, height)
        } finally {
            lib.mpv_free_node_contents(node)
        }
    }

    /*
     * struct mpv_node { union { ... } u; mpv_format format; } holds here a pointer to
     * struct mpv_node_list { int num; mpv_node *values; char **keys; }
     */
    private fun readMap(node: Pointer): Map<String, Pointer> {
        val list = node.getPointer(0)
        val values = list.getPointer(NODE_LIST_VALUES_OFFSET)
        val keys = list.getPointer(NODE_LIST_KEYS_OFFSET)
        return (0 until list.getInt(0)).associate { i ->
            keys.getPointer(i.toLong() * Native.POINTER_SIZE).getString(0) to values.share(i * NODE_BYTES)
        }
    }

    private fun copyPixels(from: Pointer, stride: Long, width: Int, height: Int): Bitmap {
        val bitmap = newCanvasBitmap(width, height)
        val row = ByteArray(width * bitmap.bytesPerPixel)
        val to = Pointer(checkNotNull(bitmap.peekPixels()).addr)
        for (y in 0L until height) {
            from.read(y * stride, row, 0, row.size)
            // libmpv leaves the fourth byte at zero, and Java and Compose read it as "transparent"
            for (i in ALPHA_OFFSET until row.size step bitmap.bytesPerPixel) row[i] = OPAQUE
            to.write(y * bitmap.rowBytes, row, 0, row.size)
        }
        return bitmap
    }

    /**
     * rotation() - how far the picture of the file is to be turned to stand upright, as phones store their videos
     *
     * Return: 0, 90, 180 or 270 degrees, clockwise.
     */
    fun rotation(): Int {
        val degrees = text("current-tracks/video/demux-rotation")?.toIntOrNull() ?: 0
        return Math.floorMod(degrees, FULL_TURN) / QUARTER_TURN * QUARTER_TURN
    }

    /**
     * nextEvent() - waits for an event
     * @param timeoutSec how long; negative waits for ever
     *
     * Context: blocking, always from the same thread.
     * Return: the event; its data is good until the next call.
     */
    fun nextEvent(timeoutSec: Double): MpvEvent {
        val event = lib.mpv_wait_event(handle, timeoutSec)
        return MpvEvent(event.getInt(0), event.getPointer(LibMpv.EVENT_DATA_OFFSET))
    }

    /**
     * wake() - makes [nextEvent] return at once; for any thread
     *
     * Return: nothing.
     */
    fun wake() = lib.mpv_wakeup(handle)

    /**
     * destroy() - stops everything, once no other thread uses this object
     *
     * Context: blocking, as the file open on the NAS is closed too.
     * Return: nothing.
     */
    fun destroy() = lib.mpv_terminate_destroy(handle)

    /** The pictures of this instance, drawn in memory. To be closed before [destroy]. */
    inner class Screen(private val onUpdate: () -> Unit) {
        private val context: Pointer
        private val sizeParam = Memory(2L * Int.SIZE_BYTES)
        private val strideParam = Memory(Native.SIZE_T_SIZE.toLong())
        private val blockParam = Memory(Int.SIZE_BYTES.toLong())
        private val formatParam = cString("bgr0")
        private val apiParam = cString("sw")
        private val callback = LibMpv.OnUpdate { onUpdate() }

        init {
            val result = PointerByReference()
            check(lib.mpv_render_context_create(result, handle, params(API_TYPE to apiParam)))
            context = result.value
            lib.mpv_render_context_set_update_callback(context, callback, null)
        }

        /**
         * hasNewFrame() - tells whether there is a picture to draw; asked after each call of onUpdate
         *
         * Return: true when [draw] would give a new one.
         */
        fun hasNewFrame(): Boolean = lib.mpv_render_context_update(context) and UPDATE_FRAME != 0L

        /**
         * draw() - draws the current picture
         * @param target where; the picture is fitted into it, with black around
         * @param isPaced wait for the moment the picture is due, as playing needs
         *
         * Return: false when libmpv could not.
         */
        fun draw(target: Bitmap, isPaced: Boolean): Boolean {
            val pixels = target.peekPixels() ?: return false
            sizeParam.setInt(0, target.width)
            sizeParam.setInt(Int.SIZE_BYTES.toLong(), target.height)
            strideParam.setLong(0, target.rowBytes.toLong())
            blockParam.setInt(0, if (isPaced) 1 else 0)
            val params = params(
                SW_SIZE to sizeParam, SW_FORMAT to formatParam, SW_STRIDE to strideParam,
                SW_POINTER to Pointer(pixels.addr), BLOCK_FOR_TARGET_TIME to blockParam,
            )
            return lib.mpv_render_context_render(context, params) >= 0
        }

        /**
         * close() - ends the drawing, once no thread is inside [draw]
         *
         * Return: nothing.
         */
        fun close() = lib.mpv_render_context_free(context)

        private fun cString(text: String) = Memory(text.length + 1L).apply { setString(0, text) }

        /* An array of struct mpv_render_param { int type; void *data; }, ended by one of type 0. */
        private fun params(vararg values: Pair<Int, Pointer>): Memory {
            val memory = Memory((values.size + 1) * PARAM_BYTES)
            memory.clear()
            values.forEachIndexed { i, (type, data) ->
                memory.setInt(i * PARAM_BYTES, type)
                memory.setPointer(i * PARAM_BYTES + PARAM_DATA_OFFSET, data)
            }
            return memory
        }
    }
}

/* From mpv/render.h. */
private const val API_TYPE = 1
private const val BLOCK_FOR_TARGET_TIME = 12
private const val SW_SIZE = 17
private const val SW_FORMAT = 18
private const val SW_STRIDE = 19
private const val SW_POINTER = 20
private const val UPDATE_FRAME = 1L
private const val PARAM_BYTES = 16L
private const val PARAM_DATA_OFFSET = 8L

/**
 * newCanvasBitmap() - a bitmap libmpv can draw on
 * @param width in pixels
 * @param height in pixels
 *
 * Return: the bitmap, to be closed by the caller.
 */
internal fun newCanvasBitmap(width: Int, height: Int): Bitmap = Bitmap().apply {
    check(allocPixels(ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE))) { "Memoria esaurita" }
}

/* The last byte of a pixel of four. */
private const val ALPHA_OFFSET = 3
private const val OPAQUE = 0xFF.toByte()

/* From mpv/client.h. */
private const val NODE_BYTES = 16L
private const val NODE_LIST_VALUES_OFFSET = 8L
private const val NODE_LIST_KEYS_OFFSET = 16L

private const val FULL_TURN = 360
private const val QUARTER_TURN = 90

/**
 * isSideways() - tells whether turning by these degrees swaps width and height
 * @param rotation what MpvCore.rotation() gave
 *
 * Return: true for 90 and 270.
 */
internal fun isSideways(rotation: Int): Boolean = rotation % (2 * QUARTER_TURN) != 0

/**
 * upright() - a copy of a picture, turned to stand upright and made smaller if asked
 * @param drawn the picture as it is stored; not closed
 * @param rotation what MpvCore.rotation() gave
 * @param scale how large the copy is, 1 for the same size
 *
 * Return: the copy, to be closed by the caller.
 */
internal fun upright(drawn: Bitmap, rotation: Int, scale: Float = 1f): Bitmap {
    val width = (drawn.width * scale).roundToInt().coerceAtLeast(1)
    val height = (drawn.height * scale).roundToInt().coerceAtLeast(1)
    val turned = if (isSideways(rotation)) newCanvasBitmap(height, width) else newCanvasBitmap(width, height)
    Canvas(turned).use { canvas ->
        canvas.translate(turned.width / 2f, turned.height / 2f)
        canvas.rotate(rotation.toFloat())
        val target = Rect.makeXYWH(-width / 2f, -height / 2f, width.toFloat(), height.toFloat())
        Image.makeFromBitmap(drawn).use { image ->
            val source = Rect.makeWH(image.width.toFloat(), image.height.toFloat())
            canvas.drawImageRect(image, source, target, FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true)
        }
    }
    return turned
}

/** An event of libmpv, see mpv_event in client.h. */
internal class MpvEvent(val id: Int, private val data: Pointer?) {
    /** Name of the property changed, for EVENT_PROPERTY_CHANGE. */
    val property: String get() = data?.getPointer(0)?.getString(0).orEmpty()

    private fun value(format: Int): Pointer? =
        data?.takeIf { it.getInt(LibMpv.PROPERTY_FORMAT_OFFSET) == format }?.getPointer(LibMpv.PROPERTY_DATA_OFFSET)

    /** Value of a property observed as a flag; false while it has none. */
    val flag: Boolean get() = value(LibMpv.FORMAT_FLAG)?.getInt(0) == 1

    /** Value of a property observed as a number; null while it has none. */
    val number: Double? get() = value(LibMpv.FORMAT_DOUBLE)?.getDouble(0)

    /** Value of a property observed as text; null while it has none. */
    val text: String? get() = value(LibMpv.FORMAT_STRING)?.getPointer(0)?.getString(0, "UTF-8")

    /** Why the file ended, one of the END_FILE constants, for EVENT_END_FILE. */
    val endReason: Int get() = data?.getInt(0) ?: LibMpv.END_FILE_ERROR
}
