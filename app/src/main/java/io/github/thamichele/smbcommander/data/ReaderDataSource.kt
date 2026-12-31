/*
 * ReaderDataSource.kt - lets Android's media classes read a NAS file in place
 *
 * Only the parts they ask for travel. It also tells a file with nothing to show from a NAS that did not answer:
 * Android's decoder reports both the same way, but only the first is worth remembering.
 *
 * Version: 1.31.3
 */
package io.github.thamichele.smbcommander.data

import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import io.github.thamichele.smbcommander.core.NasFileSystem
import io.github.thamichele.smbcommander.core.RandomReader
import kotlinx.coroutines.CancellationException

/** The file was read, and it has no picture this phone can show: asking the NAS again would not help. */
class UnreadableMediaException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

/** Lets Android's media classes read a NAS file in place. Opening and closing the reader is the caller's job. */
class ReaderDataSource(private val reader: RandomReader) : MediaDataSource() {

    /** The last error of the NAS: Android swallows it and only says that the file cannot be decoded. */
    @Volatile
    var failure: Exception? = null
        private set

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int = try {
        if (position >= reader.size) -1 else reader.read(position, buffer, offset, size)
    } catch (e: Exception) {
        failure = e
        throw e
    }

    override fun getSize(): Long = reader.size

    // the reader is closed by whoever opened it
    override fun close() {}
}

/**
 * readMedia() - asks Android's metadata reader something about a video or a song on the NAS
 * @param share the share
 * @param path the file
 * @param read the question; null when the file has no answer
 *
 * Context: blocking; only the parts the reader asks for travel.
 * Return: what [read] found. Throws UnreadableMediaException when the file has no answer or cannot be decoded, and
 * the error of the NAS when that is the reason.
 */
fun <T : Any> NasFileSystem.readMedia(share: String, path: String, read: (MediaMetadataRetriever) -> T?): T =
    openRandom(share, path).use { reader ->
        val source = ReaderDataSource(reader)
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(source)
            read(retriever) ?: throw UnreadableMediaException("Nessuna immagine")
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            throw source.failure ?: UnreadableMediaException("Nessuna immagine", e)
        } finally {
            retriever.release()
        }
    }
