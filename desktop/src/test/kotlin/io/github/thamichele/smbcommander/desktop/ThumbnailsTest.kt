// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * ThumbnailsTest.kt - tests of the small copies of photos and videos and of their cache
 */
package io.github.thamichele.smbcommander.desktop

import io.github.thamichele.smbcommander.core.NasException
import io.github.thamichele.smbcommander.core.NasFileSystem
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.core.VideoFramePlan
import io.github.thamichele.smbcommander.desktop.data.Thumbnails
import io.github.thamichele.smbcommander.desktop.data.VideoFrameReader
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import javax.imageio.ImageIO

class ThumbnailsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val memory by lazy { MemoryNas(temp.newFolder("nas")).apply { file("s", "").mkdirs() } }
    private val downloaded = mutableListOf<String>()
    private var isOffline = false
    private val nas by lazy {
        object : NasFileSystem by memory {
            override fun download(share: String, path: String, out: OutputStream, progress: (Long, Long) -> Unit) {
                downloaded += path
                if (isOffline) throw NasException("rete caduta")
                memory.download(share, path, out, progress)
            }
        }
    }

    private fun thumbnails(videos: VideoFrameReader = VideoFrameReader { _, _, _, _, _, _ -> throw UnsupportedOperationException() }) =
        Thumbnails(File(temp.root, "cache"), "id", nas, videos)

    private fun put(path: String, bytes: ByteArray): RemoteEntry {
        memory.file("s", path).apply { parentFile.mkdirs() }.writeBytes(bytes)
        return memory.stat("s", path)!!
    }

    /* Left half red, right half blue. */
    private fun photo(width: Int, height: Int): BufferedImage = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).apply {
        createGraphics().apply {
            color = Color.RED
            fillRect(0, 0, width / 2, height)
            color = Color.BLUE
            fillRect(width / 2, 0, width, height)
        }.dispose()
    }

    private fun BufferedImage.encoded(format: String) = ByteArrayOutputStream().also { ImageIO.write(this, format, it) }.toByteArray()

    /* A JPEG whose EXIF data ask for a quarter turn clockwise, as a phone held upright writes. */
    private fun turned(jpeg: ByteArray): ByteArray {
        val exif = "Exif".toByteArray() + byteArrayOf(0, 0) + "MM".toByteArray() +
            byteArrayOf(0, 42, 0, 0, 0, 8, 0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, 6, 0, 0, 0, 0, 0, 0)
        val length = exif.size + 2
        val header = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (length shr 8).toByte(), length.toByte())
        return jpeg.copyOf(2) + header + exif + jpeg.drop(2)
    }

    @Test
    fun `a photo is scaled down once and then read from the PC`() = runBlocking {
        val entry = put("a.jpg", photo(2000, 1000).encoded("jpg"))
        val thumbnails = thumbnails()
        assertNull(thumbnails.cached(entry))
        val small = ImageIO.read(thumbnails.picture(entry))
        assertEquals(640 to 320, small.width to small.height)
        assertNotNull(thumbnails.cached(entry))
        thumbnails.picture(entry)
        assertEquals(listOf("a.jpg"), downloaded)
        assertNull("a changed photo gets a new copy", thumbnails.cached(entry.copy(modified = entry.modified + 1)))
    }

    @Test
    fun `a photo taken upright is shown upright`() = runBlocking {
        val small = ImageIO.read(thumbnails().picture(put("a.jpg", turned(photo(800, 400).encoded("jpg")))))
        assertEquals(320 to 640, small.width to small.height)
        assertTrue("red on top", Color(small.getRGB(160, 100)).red > 200)
    }

    @Test
    fun `a broken photo is read once, one the NAS did not give is asked again`() = runBlocking {
        val thumbnails = thumbnails()
        val broken = put("rotta.jpg", "non è una foto".toByteArray())
        repeat(2) { assertNull(thumbnails.picture(broken)) }
        assertEquals(1, downloaded.size)
        val good = put("buona.png", photo(50, 50).encoded("png"))
        isOffline = true
        assertNull(thumbnails.picture(good))
        isOffline = false
        assertNotNull(thumbnails.picture(good))
    }

    @Test
    fun `a video gives about ten frames in order, without repeating one`() = runBlocking {
        var reads = 0
        val videos = VideoFrameReader { _, _, _, plan, isExact, onFrame ->
            reads++
            assertEquals(false, isExact(600_000))
            plan(600_000).forEachIndexed { i, _ -> onFrame(photo(100 + maxOf(i, 1), 60)) }
        }
        val frames = thumbnails(videos).frames(put("v.mp4", ByteArray(10)))
        assertEquals((1 until VideoFramePlan.MAX_FRAMES).map { 100 + it }, frames.map { ImageIO.read(it).width })
        assertEquals(frames, thumbnails(videos).frames(memory.stat("s", "v.mp4")!!))
        assertEquals(1, reads)
    }

    @Test
    fun `without a decoder a video has no picture and no frames`() = runBlocking {
        val video = put("v.mp4", ByteArray(10))
        assertNull(thumbnails().picture(video))
        assertEquals(emptyList<File>(), thumbnails().frames(video))
    }

    @Test
    fun `a folder shows its photos`() = runBlocking {
        put("foto/a.jpg", ByteArray(1))
        put("foto/b.txt", ByteArray(1))
        val folder = memory.stat("s", "foto")!!
        assertEquals(listOf("a.jpg"), thumbnails().inside(folder).map { it.name })
        assertEquals(emptyList<RemoteEntry>(), thumbnails().inside(folder.copy(path = "manca")))
    }
}
