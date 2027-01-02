// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * PhotoFileTest.kt - tests of the photos the viewer reads
 *
 * photo.heic is 64x32 pixels, blue above and red below. Its test is skipped without libheif or its decoder.
 */
package io.github.thamichele.smbcommander.desktop.media

import io.github.thamichele.smbcommander.desktop.MemoryNas
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

class PhotoFileTest {
    @get:Rule
    val temp = TemporaryFolder()
    private val nas by lazy { MemoryNas(temp.newFolder("nas")).apply { file("Casa", "").mkdirs() } }

    private fun load(name: String) = PhotoFile.load(nas, nas.stat("Casa", name)!!)

    private fun colorAt(image: Image, x: Int, y: Int): Int = Bitmap.makeFromImage(image).use { it.getColor(x, y) }

    @Test
    fun `a photo keeps its size and a huge one is made smaller`() {
        ImageIO.write(BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB), "png", nas.file("Casa", "a.png"))
        ImageIO.write(BufferedImage(10_000, 10, BufferedImage.TYPE_INT_RGB), "png", nas.file("Casa", "b.png"))
        assertEquals(40 to 20, load("a.png").use { it.width to it.height })
        assertEquals(8_192 to 8, load("b.png").use { it.width to it.height })
    }

    @Test
    fun `a broken photo is an error, not an empty picture`() {
        nas.file("Casa", "a.jpg").writeText("non è una foto")
        nas.file("Casa", "b.heic").writeText("neanche questa")
        assertThrows(Exception::class.java) { load("a.jpg") }
        assertThrows(Exception::class.java) { load("b.heic") }
    }

    @Test
    fun `a photo of a recent phone is decoded`() {
        nas.file("Casa", "a.heic").writeBytes(PhotoFileTest::class.java.getResourceAsStream("/photo.heic")!!.use { it.readBytes() })
        val image = try {
            load("a.heic")
        } catch (e: Exception) {
            assumeNoException(e)
            throw e
        }
        assertEquals(64 to 32, image.width to image.height)
        assertTrue((colorAt(image, 30, 4) and 0xFF) > 200)
        assertTrue((colorAt(image, 30, 28) shr 16 and 0xFF) > 200)
        image.close()
    }
}
