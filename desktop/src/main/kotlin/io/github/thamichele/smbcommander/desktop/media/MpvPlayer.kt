// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * MpvPlayer.kt - plays one file of the NAS at a time, and tells the screens how far it is
 *
 * The state is read by Compose and changes on the main thread only. Two threads of its own listen to libmpv and draw
 * the pictures. Which file comes next is not its business: see MediaCenter.
 */
package io.github.thamichele.smbcommander.desktop.media

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.thamichele.smbcommander.core.NasFileSystem
import io.github.thamichele.smbcommander.core.PlaybackTime
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.desktop.data.readable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.math.abs

/** Ways a video fills its space, in the order the button goes through them, as on Android. */
enum class VideoFit(val label: String, internal val isKept: Boolean = true, internal val crop: Int = 0, internal val ratio: String = "-1") {
    Fit("Adatta"),
    Crop("Ritaglia", crop = 1),
    Stretch("Allunga", isKept = false),
    Wide("16:9", ratio = "16:9"),
    Classic("4:3", ratio = "4:3"),
    ;

    /** The one after this, the first after the last. */
    val next: VideoFit get() = entries[(ordinal + 1) % entries.size]
}

/**
 * A player. [scope] runs on the main thread; [hasVideo] is false for music, which then shows no picture; [onEnded]
 * is called on the main thread when a file played to its end.
 */
class MpvPlayer internal constructor(
    lib: LibMpv, private val scope: CoroutineScope, hasVideo: Boolean, private val onEnded: () -> Unit,
) {
    private companion object {
        const val MS_PER_SECOND = 1_000L
        /* The clock on the screen shows seconds: finer changes would only redraw it for nothing. */
        const val CLOCK_STEP_MS = 200L
        const val MAX_SIDE_PX = 8_192
        const val MAX_VOLUME = 100f
        val COMMON = mapOf(
            // what comes next is read from the NAS ahead of time: a slow moment of the network is not seen
            "cache" to "yes", "cache-secs" to "30", "demuxer-max-bytes" to "96MiB", "demuxer-max-back-bytes" to "32MiB",
            "audio-client-name" to "SMBCommander",
            // a PC without a sound card still plays, in silence
            "audio-fallback-to-null" to "yes",
        )
        val VIDEO = COMMON + mapOf("vo" to "libmpv", "hwdec" to "auto-copy-safe", "keep-open" to "yes")
        val MUSIC = COMMON + mapOf("vo" to "null", "vid" to "no")
    }

    private val core = MpvCore(lib, if (hasVideo) VIDEO else MUSIC)

    /** The file loaded, or null. */
    var entry by mutableStateOf<RemoteEntry?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set

    /** Waiting for the NAS. */
    var isBuffering by mutableStateOf(false)
        private set
    var isEnded by mutableStateOf(false)
        private set
    var positionMs by mutableStateOf(0L)
        private set

    /** Zero while unknown. */
    var durationMs by mutableStateOf(0L)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** What the file says of itself; empty when it says nothing. */
    var title by mutableStateOf("")
        private set
    var artist by mutableStateOf("")
        private set

    /** The picture to show now, as large as [resize] asked. */
    var frame by mutableStateOf<Image?>(null)
        private set
    var fit by mutableStateOf(VideoFit.Fit)
        private set

    /** From 0 to 1. */
    var volume by mutableStateOf(1f)
        private set

    private var source: NasSource? = null
    private var address: String? = null

    @Volatile
    private var isClosed = false

    /* How far the pictures of this file are to be turned, see MpvCore.rotation(). */
    @Volatile
    private var rotation = 0

    /* Width and height wanted, packed in one value so that they always change together. */
    private val wantedSize = AtomicReference(0 to 0)
    private val drawing = Semaphore(0)
    private val pendingFrame = AtomicReference<Image?>()
    private val screen = if (hasVideo) core.Screen { drawing.release() } else null
    private val drawer = screen?.let { thread(isDaemon = true, name = "mpv-draw") { drawLoop(it) } }
    private val listener = thread(isDaemon = true, name = "mpv-events") { listen() }

    /**
     * load() - plays a file from its start, in place of the one before
     * @param fs the NAS
     * @param file the file
     *
     * Return: nothing.
     */
    fun load(fs: NasFileSystem, file: RemoteEntry) {
        val next = NasSource(fs, file)
        val nextAddress = NasStreams.add(next)
        address?.let(NasStreams::remove)
        source = next
        address = nextAddress
        clear()
        entry = file
        isPlaying = true
        isBuffering = true
        core.send("set", "pause", "no")
        core.send("loadfile", nextAddress)
    }

    /**
     * stop() - stops and forgets the file
     *
     * Return: nothing.
     */
    fun stop() {
        if (entry == null) return
        address?.let(NasStreams::remove)
        source = null
        address = null
        clear()
        core.send("stop")
    }

    private fun clear() {
        entry = null
        isPlaying = false
        isBuffering = false
        isEnded = false
        positionMs = 0
        durationMs = 0
        error = null
        title = ""
        artist = ""
        show(null)
    }

    /**
     * toggle() - pauses or goes on; from the end, or after an error, plays the file again
     *
     * Return: nothing.
     */
    fun toggle() {
        val loaded = source ?: return
        when {
            error != null -> load(loaded.fs, loaded.entry)
            isEnded -> {
                seekTo(0)
                setPaused(false)
            }
            else -> setPaused(isPlaying)
        }
    }

    /**
     * pause() - stops for a moment, if it is playing
     *
     * Return: nothing.
     */
    fun pause() {
        if (entry != null && isPlaying) setPaused(true)
    }

    /* Written here too: libmpv tells of a pause only when it lasts long enough to be seen as a change. */
    private fun setPaused(isPaused: Boolean) {
        isPlaying = !isPaused
        core.send("set", "pause", if (isPaused) "yes" else "no")
    }

    /**
     * seekTo() - jumps inside the file
     * @param toMs where, in milliseconds from the start
     *
     * Return: nothing.
     */
    fun seekTo(toMs: Long) {
        if (entry == null) return
        isEnded = false
        positionMs = PlaybackTime.seekTarget(toMs, 0, durationMs)
        core.send("seek", (positionMs.toDouble() / MS_PER_SECOND).toString(), "absolute")
    }

    /**
     * seekBy() - jumps by a step
     * @param deltaMs how far; negative goes back
     *
     * Return: nothing.
     */
    fun seekBy(deltaMs: Long) = seekTo(PlaybackTime.seekTarget(positionMs, deltaMs, durationMs))

    /**
     * changeVolume() - sets how loud it plays
     * @param to from 0 to 1
     *
     * Return: nothing.
     */
    fun changeVolume(to: Float) {
        volume = to.coerceIn(0f, 1f)
        core.send("set", "volume", (volume * MAX_VOLUME).toString())
    }

    /**
     * changeFit() - sets how the video fills its space
     * @param to the way
     *
     * Return: nothing.
     */
    fun changeFit(to: VideoFit) {
        fit = to
        applyFit()
    }

    /* The shape is that of the picture before it is turned. */
    private fun applyFit() {
        val wanted = fit
        val ratio = if (isSideways(rotation)) wanted.ratio.split(':').reversed().joinToString(":") else wanted.ratio
        core.send("set", "keepaspect", if (wanted.isKept) "yes" else "no")
        core.send("set", "panscan", wanted.crop.toString())
        core.send("set", "video-aspect-override", ratio)
    }

    /**
     * resize() - tells how large the pictures are shown
     * @param width in pixels
     * @param height in pixels
     *
     * Return: nothing.
     */
    fun resize(width: Int, height: Int) {
        val size = width.coerceAtMost(MAX_SIDE_PX) to height.coerceAtMost(MAX_SIDE_PX)
        if (wantedSize.getAndSet(size) != size) drawing.release()
    }

    /**
     * close() - stops and frees everything; the player cannot be used any more
     *
     * Context: returns at once, the file on the NAS is closed in the background.
     * Return: the thread that closes, to wait for when the connection is about to end.
     */
    fun close(): Thread {
        stop()
        isClosed = true
        drawing.release()
        core.wake()
        return thread(name = "mpv-close") {
            drawer?.join()
            screen?.close()
            listener.join()
            core.destroy()
        }
    }

    private fun listen() {
        core.observe("time-pos", LibMpv.FORMAT_DOUBLE)
        core.observe("duration", LibMpv.FORMAT_DOUBLE)
        core.observe("pause", LibMpv.FORMAT_FLAG)
        core.observe("paused-for-cache", LibMpv.FORMAT_FLAG)
        core.observe("eof-reached", LibMpv.FORMAT_FLAG)
        core.observe("metadata/by-key/title", LibMpv.FORMAT_STRING)
        core.observe("metadata/by-key/artist", LibMpv.FORMAT_STRING)
        while (!isClosed) {
            val event = core.nextEvent(timeoutSec = -1.0)
            when (event.id) {
                LibMpv.EVENT_SHUTDOWN -> return
                // before the first picture: a turned one is never shown lying down
                LibMpv.EVENT_FILE_LOADED -> {
                    rotation = core.rotation()
                    applyFit()
                }
                LibMpv.EVENT_PLAYBACK_RESTART -> post { isBuffering = false }
                LibMpv.EVENT_PROPERTY_CHANGE -> onProperty(event)
                LibMpv.EVENT_END_FILE -> event.endReason.let { reason -> post { onFileEnd(reason) } }
            }
        }
    }

    /* Changes the state on the main thread, unless the file was closed in the meantime. */
    private fun post(change: () -> Unit) {
        scope.launch { if (entry != null && !isClosed) change() }
    }

    /* The values are read here, as they are gone at the next event. */
    private fun onProperty(event: MpvEvent) {
        val name = event.property
        when (name) {
            "pause" -> event.flag.let { post { isPlaying = !it && error == null && !isEnded } }
            "paused-for-cache" -> event.flag.let { post { isBuffering = it } }
            "eof-reached" -> event.flag.let { post { onEndReached(it) } }
            "time-pos" -> event.number?.let { post { onClock((it * MS_PER_SECOND).toLong()) } }
            "duration" -> event.number?.let { post { durationMs = (it * MS_PER_SECOND).toLong() } }
            "metadata/by-key/title" -> event.text.let { post { title = it.orEmpty() } }
            "metadata/by-key/artist" -> event.text.let { post { artist = it.orEmpty() } }
        }
    }

    private fun onClock(atMs: Long) {
        if (abs(atMs - positionMs) >= CLOCK_STEP_MS) positionMs = atMs.coerceAtLeast(0)
    }

    /* With keep-open the last picture of a video stays, and this tells that it is over; a jump back takes it away. */
    private fun onEndReached(isReached: Boolean) {
        isEnded = isReached
        if (!isReached) return
        isPlaying = false
        if (!failIfNasStopped()) onEnded()
    }

    private fun onFileEnd(reason: Int) {
        if (reason != LibMpv.END_FILE_EOF && reason != LibMpv.END_FILE_ERROR) return
        isPlaying = false
        isBuffering = false
        when {
            failIfNasStopped() -> Unit
            reason == LibMpv.END_FILE_ERROR -> error = "Questo file non si può riprodurre qui: aprilo con un'app di sistema"
            else -> {
                isEnded = true
                onEnded()
            }
        }
    }

    /* libmpv takes a NAS that stops answering for the end of the file: said as it is, and never as "finished". */
    private fun failIfNasStopped(): Boolean {
        val cause = source?.error ?: return false
        error = cause.readable()
        return true
    }

    private fun drawLoop(screen: MpvCore.Screen) {
        var bitmap: Bitmap? = null
        while (true) {
            drawing.acquire()
            drawing.drainPermits()
            if (isClosed) break
            val isNew = screen.hasNewFrame()
            val turn = rotation
            val (width, height) = wantedSize.get().let { if (isSideways(turn)) it.second to it.first else it }
            if (width <= 0 || height <= 0) continue
            val isSameSize = bitmap != null && bitmap.width == width && bitmap.height == height
            if (!isNew && isSameSize) continue
            if (bitmap == null || !isSameSize) {
                bitmap?.close()
                bitmap = newCanvasBitmap(width, height)
            }
            if (!screen.draw(bitmap, isPaced = isNew)) continue
            publish(if (turn == 0) Image.makeFromBitmap(bitmap) else upright(bitmap, turn).use(Image::makeFromBitmap))
        }
        bitmap?.close()
    }

    /* A picture the window had no time to show gives its place to the next one: they never pile up. */
    private fun publish(image: Image) {
        val late = pendingFrame.getAndSet(image)
        if (late != null) return late.close()
        scope.launch {
            val newest = pendingFrame.getAndSet(null)
            if (entry == null || isClosed) newest?.close() else show(newest)
        }
    }

    /* On the main thread, where the window is drawn too: nobody is using the old picture while it is freed. */
    private fun show(image: Image?) {
        val old = frame
        frame = image
        old?.close()
    }
}
