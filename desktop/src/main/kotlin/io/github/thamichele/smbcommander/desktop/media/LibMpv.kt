// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * LibMpv.kt - the functions of libmpv the app calls, and how the library of the system is found
 *
 * Only declarations, taken from mpv/client.h, render.h and stream_cb.h. libmpv is not bundled: it is a dependency of
 * the packages (mpv on Arch, libmpv2 or libmpv1 on Debian and Ubuntu).
 */
package io.github.thamichele.smbcommander.desktop.media

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.ptr.PointerByReference

/* The names are those of the C library: JNA looks them up as they are written. */
@Suppress("FunctionName")
internal interface LibMpv : Library {
    fun mpv_create(): Pointer?
    fun mpv_initialize(mpv: Pointer): Int
    fun mpv_terminate_destroy(mpv: Pointer)
    fun mpv_error_string(error: Int): String
    fun mpv_free(data: Pointer)
    fun mpv_set_option_string(mpv: Pointer, name: String, value: String): Int
    fun mpv_get_property_string(mpv: Pointer, name: String): Pointer?
    fun mpv_observe_property(mpv: Pointer, userData: Long, name: String, format: Int): Int
    fun mpv_command_ret(mpv: Pointer, args: Array<String>, result: Pointer): Int
    fun mpv_free_node_contents(node: Pointer)
    fun mpv_command_async(mpv: Pointer, userData: Long, args: Array<String>): Int
    fun mpv_wait_event(mpv: Pointer, timeoutSec: Double): Pointer
    fun mpv_wakeup(mpv: Pointer)
    fun mpv_stream_cb_add_ro(mpv: Pointer, protocol: String, userData: Pointer?, open: OpenStream): Int
    fun mpv_render_context_create(result: PointerByReference, mpv: Pointer, params: Pointer): Int
    fun mpv_render_context_set_update_callback(context: Pointer, callback: OnUpdate, data: Pointer?)
    fun mpv_render_context_update(context: Pointer): Long
    fun mpv_render_context_render(context: Pointer, params: Pointer): Int
    fun mpv_render_context_free(context: Pointer)

    fun interface OnUpdate : Callback { fun invoke(data: Pointer?) }
    fun interface OpenStream : Callback { fun invoke(userData: Pointer?, uri: String, info: StreamInfo): Int }
    fun interface ReadStream : Callback { fun invoke(cookie: Pointer, buffer: Pointer, length: Long): Long }
    fun interface SeekStream : Callback { fun invoke(cookie: Pointer, offset: Long): Long }
    fun interface SizeStream : Callback { fun invoke(cookie: Pointer): Long }
    fun interface CloseStream : Callback { fun invoke(cookie: Pointer) }

    /** mpv_stream_cb_info: filled by [OpenStream] with the functions that read the file. */
    @Structure.FieldOrder("cookie", "read", "seek", "size", "close", "cancel")
    class StreamInfo(at: Pointer?) : Structure(at) {
        /* JNA asks for it to work out the layout. */
        @Suppress("unused")
        constructor() : this(null)

        @JvmField var cookie: Pointer? = null
        @JvmField var read: ReadStream? = null
        @JvmField var seek: SeekStream? = null
        @JvmField var size: SizeStream? = null
        @JvmField var close: CloseStream? = null
        @JvmField var cancel: CloseStream? = null
    }

    companion object {
        const val FORMAT_STRING = 1
        const val FORMAT_FLAG = 3
        const val FORMAT_DOUBLE = 5

        const val EVENT_SHUTDOWN = 1
        const val EVENT_END_FILE = 7
        const val EVENT_FILE_LOADED = 8
        const val EVENT_PLAYBACK_RESTART = 21
        const val EVENT_PROPERTY_CHANGE = 22
        const val END_FILE_EOF = 0
        const val END_FILE_ERROR = 4

        const val ERROR_LOADING_FAILED = -13
        const val ERROR_GENERIC = -20L

        /* struct mpv_event { int event_id; int error; uint64_t reply_userdata; void *data; } */
        const val EVENT_DATA_OFFSET = 16L
        /* struct mpv_event_property { const char *name; mpv_format format; void *data; } */
        const val PROPERTY_FORMAT_OFFSET = 8L
        const val PROPERTY_DATA_OFFSET = 16L

        private val NAMES = listOf("libmpv.so.2", "libmpv.so.1")

        /** The library of the system, or null when it is not installed. */
        val instance: LibMpv? by lazy {
            val options = mapOf(Library.OPTION_STRING_ENCODING to "UTF-8")
            NAMES.firstNotNullOfOrNull { name ->
                try {
                    Native.load(name, LibMpv::class.java, options)
                } catch (_: UnsatisfiedLinkError) {
                    // not this version: the next name is tried, and null tells that there is none
                    null
                }
            }
        }
    }
}

/* mpv refuses to start unless numbers are written with a dot, and Java takes the comma of an Italian desktop. */
@Suppress("FunctionName")
internal interface LibC : Library {
    fun setlocale(category: Int, locale: String): Pointer?

    companion object {
        const val LC_NUMERIC = 1
        val instance: LibC by lazy { Native.load("c", LibC::class.java) }
    }
}
