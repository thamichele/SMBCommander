/*
 * Thumbnails.kt - the reduced copies of the NAS photos kept on the phone, and the Coil fetcher that loads them
 *
 * Each copy is made once: the photo is read over SMB, scaled down, turned upright and saved as a JPEG in the cache;
 * every later view loads it from the phone. Video frames, song covers and the first page of a PDF become pictures the
 * same way. The originals stay on the NAS and are never changed. Animated video previews are VideoFrames' job.
 *
 * Version: 1.31.3
 */
package io.github.thamichele.smbcommander.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import android.media.ExifInterface
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.core.RemotePath
import io.github.thamichele.smbcommander.core.cacheKey
import io.github.thamichele.smbcommander.core.deleteStaleTemps
import io.github.thamichele.smbcommander.core.trimCache
import io.github.thamichele.smbcommander.core.writeCopy
import kotlinx.coroutines.Dispatchers
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

val RemoteEntry.isImage: Boolean get() = !isDirectory && extension in ThumbnailCache.IMAGE_EXTENSIONS
val RemoteEntry.isVideo: Boolean get() = !isDirectory && extension in ThumbnailCache.VIDEO_EXTENSIONS

/** Photos and videos: what the gallery and the viewer show. */
val RemoteEntry.isMedia: Boolean get() = isImage || isVideo

val RemoteEntry.isAudio: Boolean get() = !isDirectory && extension in ThumbnailCache.AUDIO_EXTENSIONS
private val RemoteEntry.isPdf: Boolean get() = !isDirectory && extension == PDF_EXTENSION

/** Files with a picture of their own in lists: photos, videos, the first page of a PDF, the cover of a song. */
val RemoteEntry.hasPicture: Boolean get() = isMedia || isAudio || (isPdf && size <= ThumbnailCache.MAX_PDF_BYTES)

/** How big a cached copy is, its JPEG quality, and how much of the cache its kind may take. */
enum class ImageSize(val folder: String, val quality: Int, val maxBytes: Long) {
    /** Small square-ish tile for lists and grids: the shorter side is at least 384 px, JPEG quality 75. */
    Thumb("thumbs", 75, 300L * MB),

    /** The big cards of "Pulizia rapida": sharp on a phone screen (longer side 1600 px) without the full original. */
    Card("cards", 80, 100L * MB),

    /** Only when a photo is opened full screen: the same pixels as the original, recompressed as JPEG quality 90. */
    Preview("full", 90, 200L * MB),
}

private const val MB = 1024L * 1024
private const val PDF_EXTENSION = "pdf"

/** Coil model for a cached copy of an image on the NAS. Size and date are part of it, so an edited photo refreshes. */
data class Thumb(
    val share: String,
    val path: String,
    val size: Long,
    val modified: Long,
    val variant: ImageSize = ImageSize.Thumb,
) {
    constructor(entry: RemoteEntry, variant: ImageSize = ImageSize.Thumb) :
        this(entry.share, entry.path, entry.size, entry.modified, variant)
}

/**
 * Makes each reduced copy once: the photo is read over SMB, scaled down, turned upright and saved as a small JPEG in
 * the cache. Every later view loads it from the phone without touching the NAS; the original stays on the NAS.
 */
class ThumbnailCache(private val dir: File, private val repository: NasRepository, val ratios: AspectRatios) {

    // a few at a time, so the NAS serves the visible ones quickly; previews get their own lane and never queue
    // behind a grid full of thumbnails
    private val thumbPermits = Semaphore(THUMBS_AT_ONCE)
    private val previewPermits = Semaphore(PREVIEWS_AT_ONCE)
    /** The background fill of [warmUp] and [background]: two downloads at most, besides those of the screen. */
    private val warmPermits = Semaphore(WARM_UPS_AT_ONCE)

    /** One lock per copy being made: a photo asked twice at once (ahead of the screen, then on it) is read once. */
    private val making = ConcurrentHashMap<String, Mutex>()

    /**
     * Copies that cannot be made because of the file itself (a song without a cover, a broken photo or video, a locked
     * PDF): tried once per run, not at every scroll. An error of the NAS never ends here, so those are tried again.
     */
    private val unreadable: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * get() - the copy of a photo, made now when it is not on the phone yet
     * @param thumb the photo and the size wanted
     *
     * Context: suspends while the photo is read from the NAS; cancelling stops the download.
     * Return: the JPEG file in the cache.
     */
    suspend fun get(thumb: Thumb): File {
        val name = key(thumb)
        val target = file(name, thumb.variant)
        if (target.exists()) {
            target.setLastModified(System.currentTimeMillis())
            learnRatio(thumb, name, target)
            return target
        }
        make(thumb, target, if (thumb.variant == ImageSize.Thumb) thumbPermits else previewPermits)
        learnRatio(thumb, name, target)
        return target
    }

    /* Private: makes the copy at [target] if it is still missing, one maker per copy, within [permits]. */
    private suspend fun make(thumb: Thumb, target: File, permits: Semaphore) {
        val lock = making.getOrPut(target.path) { Mutex() }
        try {
            // the turn first, then the lock: who holds the lock is always working, never waiting behind others
            permits.withPermit { lock.withLock { withContext(Dispatchers.IO) { makeNow(thumb, target) } } }
        } finally {
            // nobody else waiting: the lock is not needed any more
            if (!lock.isLocked) making.remove(target.path, lock)
        }
    }

    /* Private, on the IO dispatcher with the lock of [target]: the making itself, and what follows from it. */
    private suspend fun makeNow(thumb: Thumb, target: File) {
        if (target.exists()) return
        if (target.path in unreadable) throw UnreadableMediaException(NO_PICTURE)
        val job = currentCoroutineContext()[Job]
        // a photo scrolled past (or dragged past with the date bar) stops downloading at once
        val wanted = { job?.isActive != false }
        try {
            // thumbnails are made at low priority: the CPU goes first to the screen, which keeps scrolling smoothly
            // while dozens of them are being made
            if (thumb.variant == ImageSize.Thumb) atBackgroundPriority { create(thumb, wanted) } else create(thumb, wanted)
        } catch (e: UnreadableMediaException) {
            unreadable += target.path
            throw e
        }
        // the cache keeps itself small while photos are browsed, not only at the next start
        if (created.incrementAndGet() % TRIM_EVERY == 0) runCatching { trim() }
    }

    /**
     * warmUp() - fills the thumbnail cache in the background, newest photos first
     * @param photos the photos, in the order they should be made
     *
     * Independent of what is on screen: when the gallery scrolls or jumps somewhere, its thumbnails are already on
     * the phone. It stops before the thumbnail limit of the cache, so it never pushes out what it has just made, and
     * it works in its own lane with fewer downloads at once, so what is on screen always comes first.
     *
     * Context: suspends until done or cancelled.
     * Return: nothing.
     */
    suspend fun warmUp(photos: List<RemoteEntry>) = withContext(Dispatchers.IO) {
        val budget = ImageSize.Thumb.maxBytes * WARM_UP_SHARE_PERCENT / PERCENT
        val used = AtomicLong()
        val learnt = AtomicInteger()
        val next = AtomicInteger()
        try {
            coroutineScope {
                repeat(WARM_UPS_AT_ONCE) {
                    launch {
                        while (used.get() <= budget) {
                            ensureActive()
                            val photo = photos.getOrNull(next.getAndIncrement()) ?: break
                            used.addAndGet(warm(photo, learnt))
                        }
                    }
                }
            }
        } finally {
            if (learnt.get() % RATIO_BATCH != 0) ratios.publish()
        }
    }

    /* Private: one photo of [warmUp]; returns the bytes its thumbnail takes, 0 when it could not be made. */
    private suspend fun warm(photo: RemoteEntry, learnt: AtomicInteger): Long {
        val thumb = Thumb(photo)
        val name = key(thumb)
        val target = file(name, ImageSize.Thumb)
        if (target.exists()) return target.length()
        try {
            make(thumb, target, warmPermits)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // one photo that fails, even for lack of memory, does not stop the others
            return 0
        }
        // the shapes reach the mosaic in batches, not one rearrangement per photo
        val isNew = learnRatio(thumb, name, target, publish = false)
        if (isNew && learnt.incrementAndGet() % RATIO_BATCH == 0) ratios.publish()
        return target.length()
    }

    /**
     * background() - the thumbnail of a photo for work done in the background (sorting the quick cleanup)
     * @param photo the photo
     *
     * From the phone when it is there, else made in the lane of [warmUp], so it never slows down what is on screen.
     *
     * Context: suspends while the photo is read from the NAS.
     * Return: the JPEG file in the cache.
     */
    suspend fun background(photo: RemoteEntry): File {
        val thumb = Thumb(photo)
        val name = key(thumb)
        val target = file(name, ImageSize.Thumb)
        if (!target.exists()) make(thumb, target, warmPermits)
        if (!target.exists()) throw IllegalStateException("Miniatura non disponibile")
        // the mosaic hears of new shapes with the next batch of [warmUp], not one rearrangement per photo
        learnRatio(thumb, name, target, publish = false)
        return target
    }

    /**
     * ratio() - width / height of a photo as shown
     * @param entry the photo
     *
     * Return: the shape, once one of its thumbnails has been loaded; null before.
     */
    fun ratio(entry: RemoteEntry): Float? = ratios[key(Thumb(entry))]

    /* The thumbnail is upright already: its own size gives the shape, read from the file on the phone. */
    private fun learnRatio(thumb: Thumb, key: String, file: File, publish: Boolean = true): Boolean {
        if (thumb.variant != ImageSize.Thumb) return false
        if (ratios[key] != null) return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        ratios.put(key, bounds.outWidth.toFloat() / bounds.outHeight, publish)
        return true
    }

    private val created = AtomicInteger()

    /**
     * trim() - keeps each kind of copy under its own limit, dropping the least recently viewed first
     *
     * Thumbnails come back quickly from the NAS, full-resolution copies are kept only for the photos opened last.
     *
     * Context: blocking, walks the cache folders.
     * Return: nothing.
     */
    @Synchronized
    fun trim() {
        // the reduced 1600 px previews of older versions are no longer used
        File(dir, "previews").deleteRecursively()
        // originals being read when the app was closed
        deleteStaleTemps(dir) { it.name.startsWith(SOURCE_PREFIX) || it.name.startsWith(OLD_PDF_PREFIX) }
        for (variant in ImageSize.entries) trimCache(File(dir, variant.folder), variant.maxBytes)
    }

    private fun file(key: String, variant: ImageSize): File = File(File(dir, variant.folder), "$key.jpg")

    /* Private: writes the requested copy, reading the original once; a preview also leaves its thumbnail behind. */
    private fun create(thumb: Thumb, wanted: () -> Boolean) {
        val name = key(thumb)
        val missing = setOf(thumb.variant, ImageSize.Thumb).filter { !file(name, it).exists() }
        val extension = RemotePath.extension(RemotePath.name(thumb.path)).lowercase()
        when (extension) {
            in VIDEO_EXTENSIONS -> writeBitmap(name, missing, videoFrame(thumb))
            in AUDIO_EXTENSIONS -> writeBitmap(name, missing, audioCover(thumb))
            PDF_EXTENSION -> writeBitmap(name, missing, pdfPage(thumb, wanted))
            else -> withOriginal(thumb, wanted) { writePhoto(name, missing, it) }
        }
    }

    /* Private: saves the photo in [source] as each copy in [missing]. */
    private fun writePhoto(name: String, missing: List<ImageSize>, source: File) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw UnreadableMediaException(UNREADABLE)
        val exif = runCatching { ExifInterface(source.path) }.getOrNull()
        for (variant in missing) {
            writeCopy(file(name, variant)) { temp ->
                write(source, bounds.outWidth, bounds.outHeight, variant, exif, temp)
                // a JPEG already lighter than our copy stays as it is: same pixels, fewer bytes, nothing lost
                if (variant == ImageSize.Preview && bounds.outMimeType == "image/jpeg" && source.length() <= temp.length()) {
                    source.copyTo(temp, overwrite = true)
                }
            }
        }
    }

    /* Private: brings the original to the phone for the time of [use]. */
    private fun <T> withOriginal(thumb: Thumb, wanted: () -> Boolean, use: (File) -> T): T {
        dir.mkdirs()
        val source = File.createTempFile(SOURCE_PREFIX, null, dir)
        try {
            download(thumb, source, wanted)
            return use(source)
        } finally {
            source.delete()
        }
    }

    /* Copies the original to [target] on the phone, stopping as soon as nobody wants it any more. */
    private fun download(thumb: Thumb, target: File, wanted: () -> Boolean) {
        repository.fs().openRead(thumb.share, thumb.path).use { input ->
            target.outputStream().use { out ->
                val buffer = ByteArray(DOWNLOAD_BUFFER_BYTES)
                while (true) {
                    if (!wanted()) throw CancellationException("Non serve più")
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                }
            }
        }
    }

    /* Private: the cover inside a song (ID3, FLAC, MP4 tags), read straight from the NAS: only the tags travel. */
    private fun audioCover(thumb: Thumb): Bitmap {
        val bytes = repository.fs().readMedia(thumb.share, thumb.path) { it.embeddedPicture }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= THUMB_PX && bounds.outHeight / (sample * 2) >= THUMB_PX) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw UnreadableMediaException(NO_PICTURE)
    }

    /* Private: the first page of a PDF, drawn on white by Android's own renderer; the file comes to the cache first. */
    private fun pdfPage(thumb: Thumb, wanted: () -> Boolean): Bitmap {
        if (thumb.size > MAX_PDF_BYTES) throw UnreadableMediaException(NO_PICTURE)
        return withOriginal(thumb, wanted) { source ->
            try {
                ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    PdfRenderer(fd).use { renderer -> renderer.openPage(0).use(::draw) }
                }
            } catch (e: Exception) {
                // broken, empty or locked with a password
                throw UnreadableMediaException(NO_PICTURE, e)
            }
        }
    }

    private fun draw(page: PdfRenderer.Page): Bitmap {
        val scale = CARD_PX.toFloat() / max(page.width, page.height)
        val bitmap = Bitmap.createBitmap(scaled(page.width, scale), scaled(page.height, scale), Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.WHITE)
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        return bitmap
    }

    /* Private: a frame near the start of a video, read straight from the NAS: only the parts the decoder asks for. */
    private fun videoFrame(thumb: Thumb): Bitmap = repository.fs().readMedia(thumb.share, thumb.path) {
        it.getFrameAtTime(VIDEO_FRAME_US, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: it.frameAtTime
    }

    /* Private: saves [frame] as each copy in [missing], scaled as each one wants, then frees it. */
    private fun writeBitmap(name: String, missing: List<ImageSize>, frame: Bitmap) {
        try {
            for (variant in missing) {
                val scale = scaleFor(variant, frame.width, frame.height)
                val bitmap = if (scale < 1f) {
                    Bitmap.createScaledBitmap(frame, scaled(frame.width, scale), scaled(frame.height, scale), true)
                } else {
                    frame
                }
                writeCopy(file(name, variant)) { bitmap.writeJpeg(it, variant.quality) }
                if (bitmap !== frame) bitmap.recycle()
            }
        } finally {
            frame.recycle()
        }
    }

    private fun write(source: File, width: Int, height: Int, variant: ImageSize, exif: ExifInterface?, target: File) {
        // a very large photo may not fit in memory at full size: then it is halved until it does
        var reduce = 1
        while (true) {
            try {
                val bitmap = decode(source, width, height, variant, reduce)
                val upright = rotate(bitmap, exif)
                try {
                    upright.writeJpeg(target, variant.quality)
                } finally {
                    if (upright !== bitmap) upright.recycle()
                    bitmap.recycle()
                }
                return
            } catch (e: OutOfMemoryError) {
                if (reduce >= MAX_REDUCE) throw IllegalStateException("Immagine troppo grande")
                reduce *= 2
            }
        }
    }

    private fun decode(source: File, width: Int, height: Int, variant: ImageSize, reduce: Int = 1): Bitmap {
        // sample down by powers of two while the result stays at least as big as needed, then scale exactly
        val scale = scaleFor(variant, width, height) / reduce
        var sample = 1
        while (width / (sample * 2) >= width * scale && height / (sample * 2) >= height * scale) sample *= 2
        val decoded = BitmapFactory.decodeFile(source.path, BitmapFactory.Options().apply {
            inSampleSize = sample
            // half the memory for the small copies (JPEGs have no transparency anyway): less garbage to collect while
            // the gallery scrolls
            if (variant != ImageSize.Preview) inPreferredConfig = Bitmap.Config.RGB_565
        })
        // at full size the reason may be the memory of the phone, not the photo: that one may be tried again
            ?: throw if (variant == ImageSize.Preview) IllegalStateException(UNREADABLE) else UnreadableMediaException(UNREADABLE)
        val w = scaled(width, scale)
        val h = scaled(height, scale)
        if (decoded.width <= w || decoded.height <= h) return decoded
        return Bitmap.createScaledBitmap(decoded, w, h, true).also { if (it !== decoded) decoded.recycle() }
    }

    private fun scaleFor(variant: ImageSize, width: Int, height: Int): Float = when (variant) {
        ImageSize.Thumb -> min(1f, THUMB_PX.toFloat() / min(width, height))
        ImageSize.Card -> min(1f, CARD_PX.toFloat() / max(width, height))
        ImageSize.Preview -> 1f
    }

    /* Private: a side in pixels after scaling, never zero. */
    private fun scaled(side: Int, scale: Float): Int = (side * scale).roundToInt().coerceAtLeast(1)

    private fun rotate(bitmap: Bitmap, exif: ExifInterface?): Bitmap {
        val matrix = Matrix()
        when (exif?.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    /**
     * key() - the name of the copies of a photo in the cache
     * @param thumb the photo
     *
     * Return: a hash of where the photo is and of its size and date, so an edited photo gets new copies.
     */
    fun key(thumb: Thumb): String = cacheKey("${thumb.share}/${thumb.path}:${thumb.size}:${thumb.modified}")

    class Fetcher(private val thumb: Thumb, private val cache: ThumbnailCache) : coil3.fetch.Fetcher {
        override suspend fun fetch(): FetchResult {
            val file = cache.get(thumb)
            return SourceFetchResult(
                source = ImageSource(file = file.toOkioPath(), fileSystem = FileSystem.SYSTEM),
                mimeType = "image/jpeg",
                dataSource = DataSource.DISK,
            )
        }

        class Factory(private val cache: ThumbnailCache) : coil3.fetch.Fetcher.Factory<Thumb> {
            override fun create(data: Thumb, options: Options, imageLoader: ImageLoader): coil3.fetch.Fetcher =
                Fetcher(data, cache)
        }
    }

    companion object {
        const val THUMB_PX = 384
        const val CARD_PX = 1600
        /** New copies made between two trims of the cache. */
        private const val TRIM_EVERY = 25
        val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
        val VIDEO_EXTENSIONS = setOf("mp4", "m4v", "mov", "3gp", "mkv", "webm")
        val AUDIO_EXTENSIONS = setOf("mp3", "flac", "m4a", "aac", "ogg", "oga", "opus", "wav", "wma")
        /** Bigger PDFs get no picture: the whole file would have to come to the phone for it. */
        const val MAX_PDF_BYTES = 30L * 1024 * 1024

        private const val THUMBS_AT_ONCE = 4
        private const val PREVIEWS_AT_ONCE = 2
        private const val WARM_UPS_AT_ONCE = 2

        /* The warm-up stops at 80% of the thumbnail limit, so it never pushes out what it has just made. */
        private const val WARM_UP_SHARE_PERCENT = 80
        private const val PERCENT = 100

        /* Shapes learnt by the warm-up reach the mosaic in batches of this many. */
        private const val RATIO_BATCH = 100
        private const val DOWNLOAD_BUFFER_BYTES = 1 shl 16

        /* The frame of a video thumbnail: one second in, past the black of the very first frames. */
        private const val VIDEO_FRAME_US = 1_000_000L

        /* A photo too big for memory is halved up to three times before giving up. */
        private const val MAX_REDUCE = 8

        /* Names of the originals brought to the phone while their copies are made; versions up to 1.31.3 had two. */
        private const val SOURCE_PREFIX = "src"
        private const val OLD_PDF_PREFIX = "pdf"

        private const val NO_PICTURE = "Nessuna immagine"
        private const val UNREADABLE = "Immagine non leggibile"
    }
}
