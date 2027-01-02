// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * Thumbnails.kt - the small copies of photos and videos of the NAS kept on the PC
 *
 * Each copy is made once: the photo is read over SMB, scaled down and saved as a JPEG in the cache, and every later
 * view loads it from there. Videos give a still and the frames of their animated preview; who decodes them is behind
 * VideoFrameReader. The originals are never changed. Drawing is the screens' job.
 */
package io.github.thamichele.smbcommander.desktop.data

import io.github.thamichele.smbcommander.core.FolderPreviews
import io.github.thamichele.smbcommander.core.NasException
import io.github.thamichele.smbcommander.core.NasFileSystem
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.core.VideoFramePlan
import io.github.thamichele.smbcommander.core.cacheKey
import io.github.thamichele.smbcommander.core.trimCache
import io.github.thamichele.smbcommander.core.writeCopy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO

/** Takes frames out of a video on the NAS. */
fun interface VideoFrameReader {
    /**
     * read() - decodes a few frames of a video
     * @param fs the NAS
     * @param entry the video
     * @param maxSidePx longest side of the frames
     * @param plan from the length of the video in milliseconds (0 when unknown) to the moments of the frames
     * @param isExact from the same length to whether the very moment is needed, or the nearest key frame will do
     * @param onFrame gets each frame, upright
     *
     * Context: blocking; interrupted when the preview leaves the screen.
     * Return: nothing; throws UnsupportedOperationException where no decoder is installed.
     */
    fun read(
        fs: NasFileSystem, entry: RemoteEntry, maxSidePx: Int, plan: (durationMs: Long) -> List<Long>,
        isExact: (durationMs: Long) -> Boolean, onFrame: (BufferedImage) -> Unit,
    )
}

/** The copies of one NAS in [dir]. [serverId] keeps those of two NAS apart. */
class Thumbnails(
    private val dir: File,
    private val serverId: String,
    private val fs: NasFileSystem,
    private val videos: VideoFrameReader,
) {
    private val previews = FolderPreviews(::rankOf)

    /* A few at a time: opening a folder must not wait behind a window full of previews. */
    private val photoPermits = Semaphore(PHOTOS_AT_ONCE)
    private val stillPermits = Semaphore(1)
    private val framePermits = Semaphore(1)
    private val folderPermits = Semaphore(FOLDERS_AT_ONCE)

    /* Files that cannot be decoded: tried once per run. An error of the NAS never ends here. */
    private val unreadable: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val created = AtomicInteger()

    /**
     * cached() - the copy of a photo or the still of a video, if it is on the PC
     * @param entry the file
     *
     * Context: suspends, off the main thread.
     * Return: the JPEG, or null when picture() has to make it.
     */
    suspend fun cached(entry: RemoteEntry): File? = onDisk { fresh(still(entry)) }

    /**
     * picture() - the copy of a photo or the still of a video, made now when it is missing
     * @param entry the file, for which hasPicture() is true
     *
     * Context: suspends; cancelling stops the reading.
     * Return: the JPEG, or null when there is no picture to show.
     */
    suspend fun picture(entry: RemoteEntry): File? {
        val target = still(entry)
        val isVideo = isVideo(entry)
        (if (isVideo) stillPermits else photoPermits).withPermit {
            make(target) {
                if (!isVideo) return@make writeCopy(target) { it.writeBytes(SmallPhoto.make(readPhoto(entry))) }
                val frame = decode(entry) { VideoFramePlan.positions(it).take(1) }.firstOrNull() ?: throw UndecodableException()
                writeCopy(target) { it.writeBytes(frame) }
            }
        }
        return onDisk { fresh(target) }
    }

    /**
     * frames() - the frames of the animated preview of a video, made now when they are missing
     * @param video the video
     *
     * Context: suspends; cancelling stops the reading.
     * Return: the JPEGs in the order to show them, empty when the video cannot be decoded.
     */
    suspend fun frames(video: RemoteEntry): List<File> {
        val files = List(VideoFramePlan.MAX_FRAMES) { file(video, "-$it") }
        framePermits.withPermit {
            make(files.first()) {
                val frames = decode(video, VideoFramePlan::positions)
                // the first one is written last: when it is there, all the others are too
                for (i in frames.indices.reversed()) writeCopy(files[i]) { it.writeBytes(frames[i]) }
            }
        }
        return onDisk { files.takeWhile { fresh(it) != null } }
    }

    /**
     * inside() - the files whose pictures show on a folder
     * @param folder the folder
     *
     * Context: suspends, reads names from the NAS when the answer is not known.
     * Return: the files, empty when there are none or the folder cannot be read.
     */
    suspend fun inside(folder: RemoteEntry): List<RemoteEntry> = previews.known(folder) ?: folderPermits.withPermit {
        try {
            onDisk { previews.find(fs, folder) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // a folder that cannot be read says so when it is opened; here it only stays without pictures
            currentCoroutineContext().ensureActive()
            emptyList()
        }
    }

    /**
     * knownInside() - the answer of inside(), when it was asked not long ago
     * @param folder the folder
     *
     * Return: the files, or null.
     */
    fun knownInside(folder: RemoteEntry): List<RemoteEntry>? = previews.known(folder)

    /**
     * trim() - keeps the cache under its limit, dropping the copies seen least recently
     *
     * Context: suspends, off the main thread.
     * Return: nothing.
     */
    suspend fun trim() = onDisk { trimCache(dir, MAX_BYTES) }

    /* Runs [block], which writes [target], unless it is there or known to be impossible. */
    private suspend fun make(target: File, block: () -> Unit) {
        try {
            onDisk { if (!target.exists() && target.name !in unreadable) block() else return@onDisk }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            // not decodable, or no decoder; what the NAS did not give is asked again when the preview comes back
            if (e is UndecodableException || e is UnsupportedOperationException) unreadable += target.name
            return
        } catch (_: OutOfMemoryError) {
            // not an Exception: a huge photo would close the app instead of staying without a preview
            unreadable += target.name
            return
        }
        if (created.incrementAndGet() % TRIM_EVERY == 0) trim()
    }

    private fun readPhoto(entry: RemoteEntry): ByteArray {
        if (entry.size > MAX_PHOTO_BYTES) throw UndecodableException()
        val bytes = ByteArrayOutputStream(entry.size.toInt())
        fs.download(entry.share, entry.path, bytes)
        return bytes.toByteArray()
    }

    /* The frames of [video] as JPEGs; twice the same key frame counts once, or the preview would look stuck. */
    private fun decode(video: RemoteEntry, plan: (Long) -> List<Long>): List<ByteArray> {
        val frames = mutableListOf<ByteArray>()
        try {
            videos.read(fs, video, FRAME_PX, plan, VideoFramePlan::isExact) { frame ->
                val jpeg = jpegOf(frame)
                if (frames.lastOrNull()?.contentEquals(jpeg) != true) frames += jpeg
            }
        } catch (e: NasException) {
            throw e
        } catch (e: InterruptedException) {
            throw e
        } catch (e: UnsupportedOperationException) {
            throw e
        } catch (e: Exception) {
            throw UndecodableException(e)
        }
        return frames.ifEmpty { throw UndecodableException() }
    }

    /* JPEG has no transparency: the frame goes on a picture without it first. */
    private fun jpegOf(frame: BufferedImage): ByteArray {
        val plain = BufferedImage(frame.width, frame.height, BufferedImage.TYPE_INT_RGB)
        plain.createGraphics().apply { drawImage(frame, 0, 0, Color.BLACK, null) }.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(plain, "jpg", it) }.toByteArray()
    }

    private fun still(entry: RemoteEntry) = file(entry, "")

    /* Size and date are part of the name: a file that changed gets new copies. */
    private fun file(entry: RemoteEntry, suffix: String) =
        File(dir, cacheKey("$serverId/${entry.share}/${entry.path}:${entry.size}:${entry.modified}") + "$suffix.jpg")

    /* [file] marked as just seen, or null when it is not there. */
    private fun fresh(file: File): File? = file.takeIf { it.setLastModified(System.currentTimeMillis()) }

    private suspend fun <T> onDisk(block: () -> T): T = runInterruptible(Dispatchers.IO, block)

    companion object {
        private val PHOTOS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")
        val VIDEOS = setOf("mp4", "mkv", "avi", "mov", "webm", "m4v", "mpg", "mpeg", "3gp", "wmv", "ts")

        private const val PHOTOS_AT_ONCE = 3
        private const val FOLDERS_AT_ONCE = 2
        private const val FRAME_PX = 480

        /* A bigger photo would take too long only to show it small. */
        private const val MAX_PHOTO_BYTES = 64L * 1024 * 1024

        private const val MAX_BYTES = 500L * 1024 * 1024
        private const val TRIM_EVERY = 100

        fun isVideo(entry: RemoteEntry) = entry.extension.lowercase() in VIDEOS

        /** Whether [entry] can show a picture of its own. */
        fun hasPicture(entry: RemoteEntry) = entry.extension.lowercase() in PHOTOS || isVideo(entry)

        private fun rankOf(file: RemoteEntry): Int? = when {
            isVideo(file) -> FolderPreviews.RANK_VIDEO
            hasPicture(file) -> FolderPreviews.RANK_PHOTO
            else -> null
        }
    }
}

/** The file itself has no picture to give: broken, too big or in a format nobody here decodes. */
class UndecodableException(cause: Throwable? = null) : Exception("File non decodificabile", cause)
