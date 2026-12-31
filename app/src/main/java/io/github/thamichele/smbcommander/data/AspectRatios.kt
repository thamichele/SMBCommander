/*
 * AspectRatios.kt - the shape of each photo, learnt from its thumbnail and kept on the phone
 *
 * Lets the mosaic of the gallery lay photos out by their real shape without asking the NAS anything. Making the
 * thumbnails is ThumbnailCache's job, keeping the file is KeyedLines'.
 *
 * Version: 1.31.4
 */
package io.github.thamichele.smbcommander.data

import io.github.thamichele.smbcommander.core.KeyedLines
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import kotlin.concurrent.thread

/**
 * Width / height of each photo as it is shown (turned upright), learnt from its thumbnail the first time it is made
 * or loaded, and kept in [file] on the phone.
 */
class AspectRatios(file: File) {

    private val ratios = KeyedLines(file, encode = Float::toString, decode = { it.toFloatOrNull()?.takeIf(::isShape) })
    private val _version = MutableStateFlow(0)

    /** Grows each time a new shape is learnt, so the mosaic can arrange itself again. */
    val version: StateFlow<Int> = _version.asStateFlow()

    init {
        // thousands of lines: read beside the start of the app, not in it
        thread(name = "aspect-ratios") { ratios.load() }
    }

    /**
     * get() - the shape of a photo, if already learnt
     * @param key the name of its thumbnail, see ThumbnailCache.key
     *
     * Return: width / height, or null when not learnt yet.
     */
    operator fun get(key: String): Float? = ratios[key]

    /**
     * put() - learns the shape of a photo and appends it to the file
     * @param key the name of its thumbnail
     * @param ratio width / height, more than zero
     * @param publish false to tell the mosaic only at the next [publish]
     *
     * Context: writes a line to a file of the phone.
     * Return: nothing; a shape already known is not written again.
     */
    fun put(key: String, ratio: Float, publish: Boolean = true) {
        if (isShape(ratio) && ratios.put(key, ratio) && publish) publish()
    }

    /**
     * publish() - tells the mosaic that new shapes were learnt
     *
     * Return: nothing.
     */
    fun publish() = _version.update { it + 1 }

    /**
     * clear() - forgets every shape, also on the phone's storage
     *
     * Return: nothing.
     */
    fun clear() {
        ratios.clear()
        publish()
    }

    /* Private: false also for "not a number". */
    private fun isShape(ratio: Float): Boolean = ratio > 0f
}
