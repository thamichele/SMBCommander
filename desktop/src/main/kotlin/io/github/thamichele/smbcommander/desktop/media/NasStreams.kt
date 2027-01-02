// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * NasStreams.kt - files of the NAS given to libmpv as "nas://" addresses, read while they play
 *
 * Nothing is saved on the PC: libmpv asks for the bytes it needs, and they are read from the NAS a block at a time.
 * Knows nothing of playing: MpvCore gives these functions to each player.
 */
package io.github.thamichele.smbcommander.desktop.media

import com.sun.jna.CallbackThreadInitializer
import com.sun.jna.Native
import com.sun.jna.Pointer
import io.github.thamichele.smbcommander.core.NasFileSystem
import io.github.thamichele.smbcommander.core.RandomReader
import io.github.thamichele.smbcommander.core.RemoteEntry
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** A file being played. [error] is why the NAS stopped giving it, if it did. */
internal class NasSource(val fs: NasFileSystem, val entry: RemoteEntry) {
    @Volatile
    var error: Exception? = null
}

/**
 * One opening of a [NasSource]: a cursor over the file. libmpv reads from one thread; only [cancel] comes from others.
 *
 * Blocks start small, so that the first picture comes quickly, and grow while the file is read in order.
 */
internal class NasStream(private val source: NasSource) {
    private companion object {
        const val FIRST_BLOCK_BYTES = 256 * 1024
        const val MAX_BLOCK_BYTES = 2 * 1024 * 1024
    }

    private var reader: RandomReader = open()
    val size: Long = reader.size
    private var position = 0L
    private var block = ByteArray(0)
    private var blockStart = 0L
    private var blockLength = 0
    private var nextBlockBytes = FIRST_BLOCK_BYTES

    @Volatile
    private var isCancelled = false

    private fun open() = source.fs.openRandom(source.entry.share, source.entry.path)

    /**
     * seek() - moves the cursor
     * @param to position from the start of the file
     *
     * Return: false when it is outside the file.
     */
    fun seek(to: Long): Boolean {
        if (to !in 0..size) return false
        position = to
        return true
    }

    /**
     * read() - the next bytes of the file
     * @param target where they go
     * @param length at most this many
     *
     * Return: how many were read, 0 at the end of the file.
     */
    fun read(target: Pointer, length: Long): Int {
        if (isCancelled || length <= 0 || position >= size) return 0
        if (position !in blockStart until blockStart + blockLength) fetch()
        val from = (position - blockStart).toInt()
        val count = minOf(length, (blockLength - from).toLong()).toInt()
        if (count <= 0) return 0
        target.write(0, block, from, count)
        position += count
        return count
    }

    private fun fetch() {
        nextBlockBytes = if (position == blockStart + blockLength) minOf(nextBlockBytes * 2, MAX_BLOCK_BYTES) else FIRST_BLOCK_BYTES
        if (block.size < nextBlockBytes) block = ByteArray(nextBlockBytes)
        val wanted = minOf(nextBlockBytes.toLong(), size - position).toInt()
        blockStart = position
        blockLength = 0
        blockLength = try {
            reader.read(position, block, 0, wanted)
        } catch (_: Exception) {
            // the connection may have been closed while the video was paused: one more try on a new one
            closeReader()
            reader = open()
            reader.read(position, block, 0, wanted)
        }.coerceAtLeast(0)
    }

    /**
     * cancel() - makes the next reads end at once; called by any thread when the file is being closed
     *
     * Return: nothing.
     */
    fun cancel() {
        isCancelled = true
    }

    /**
     * close() - closes the file on the NAS
     *
     * Return: nothing.
     */
    fun close() = closeReader()

    private fun closeReader() {
        // a file that cannot be closed belongs to a lost connection: the NAS closes it by itself
        runCatching { reader.close() }
    }
}

/** The functions libmpv calls to read "nas://" addresses, and the files behind them. */
internal object NasStreams {
    const val PROTOCOL = "nas"

    private val ids = AtomicLong()
    private val sources = ConcurrentHashMap<Long, NasSource>()
    private val streams = ConcurrentHashMap<Long, NasStream>()

    /**
     * add() - gives a file an address libmpv can open
     * @param source the file
     *
     * Only the extension travels in the address, as some formats are recognised by it.
     *
     * Return: the address; it works until [remove].
     */
    fun add(source: NasSource): String {
        val id = ids.incrementAndGet()
        sources[id] = source
        return "$PROTOCOL://$id/file.${source.entry.extension.filter(Char::isLetterOrDigit)}"
    }

    /**
     * remove() - forgets an address; a file already open stays open until libmpv closes it
     * @param address what [add] returned
     *
     * Return: nothing.
     */
    fun remove(address: String) {
        idOf(address)?.let(sources::remove)
    }

    private fun idOf(address: String): Long? = address.removePrefix("$PROTOCOL://").substringBefore('/').toLongOrNull()

    /*
     * Kept in fields: libmpv holds only their addresses, and the garbage collector would take them away. An exception
     * must never leave them, as there is C code above.
     */
    private val onRead = LibMpv.ReadStream { cookie, buffer, length ->
        guarded(cookie, LibMpv.ERROR_GENERIC) { it.read(buffer, length).toLong() }
    }
    private val onSeek = LibMpv.SeekStream { cookie, offset ->
        guarded(cookie, LibMpv.ERROR_GENERIC) { if (it.seek(offset)) offset else LibMpv.ERROR_GENERIC }
    }
    private val onSize = LibMpv.SizeStream { cookie -> guarded(cookie, LibMpv.ERROR_GENERIC) { it.size } }
    private val onCancel = LibMpv.CloseStream { cookie -> streams[Pointer.nativeValue(cookie)]?.cancel() }
    private val onClose = LibMpv.CloseStream { cookie ->
        owners.remove(Pointer.nativeValue(cookie))
        streams.remove(Pointer.nativeValue(cookie))?.close()
    }
    private val owners = ConcurrentHashMap<Long, NasSource>()

    val onOpen = LibMpv.OpenStream { _, uri, info ->
        val source = idOf(uri)?.let(sources::get) ?: return@OpenStream LibMpv.ERROR_LOADING_FAILED
        try {
            val stream = NasStream(source)
            val cookie = ids.incrementAndGet()
            streams[cookie] = stream
            owners[cookie] = source
            info.cookie = Pointer(cookie)
            info.read = onRead
            info.seek = onSeek
            info.size = onSize
            info.close = onClose
            info.cancel = onCancel
            0
        } catch (e: Exception) {
            source.error = e
            LibMpv.ERROR_LOADING_FAILED
        }
    }

    init {
        // the reading thread stays known to Java between two calls: joining it at every block costs more than the block
        Native.setCallbackThreadInitializer(onRead, CallbackThreadInitializer(true, false, "mpv-nas"))
    }

    private inline fun guarded(cookie: Pointer, failed: Long, block: (NasStream) -> Long): Long {
        val id = Pointer.nativeValue(cookie)
        val stream = streams[id] ?: return failed
        return try {
            block(stream)
        } catch (e: Exception) {
            owners[id]?.error = e
            failed
        }
    }
}
