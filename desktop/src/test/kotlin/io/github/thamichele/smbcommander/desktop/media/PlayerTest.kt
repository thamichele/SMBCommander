// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * PlayerTest.kt - tests of the player and of the still pictures, with the real libmpv
 *
 * Skipped where libmpv is not installed; the build on GitHub installs it. clip.mp4 is 3 seconds long, red, green and
 * blue for one second each, 64x32 pixels stored to be shown turned, so 32x64, with a white square at the bottom left.
 */
package io.github.thamichele.smbcommander.desktop.media

import io.github.thamichele.smbcommander.core.NasException
import io.github.thamichele.smbcommander.desktop.MemoryNas
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.IOException

class PlayerTest {
    @get:Rule
    val temp = TemporaryFolder()
    private val scope = CoroutineScope(Dispatchers.Default.limitedParallelism(1))
    private lateinit var nas: MemoryNas

    @Before
    fun setUp() {
        assumeTrue(LibMpv.instance != null)
        // the locale of an Italian desktop, where numbers take a comma: the player must start all the same
        LibC.instance.setlocale(LibC.LC_NUMERIC, "it_IT.UTF-8")
        nas = MemoryNas(temp.newFolder("nas"))
        nas.file("Casa", "").mkdirs()
        val clip = PlayerTest::class.java.getResourceAsStream("/clip.mp4")!!.use { it.readBytes() }
        nas.file("Casa", "clip.mp4").writeBytes(clip)
        nas.file("Casa", "broken.mp4").writeText("not a video")
    }

    @After
    fun tearDown() = scope.cancel()

    private fun entry(name: String) = nas.stat("Casa", name)!!
    private fun waitFor(condition: () -> Boolean) = runBlocking { withTimeout(10_000) { while (!condition()) delay(20) } }
    private fun player(onEnded: () -> Unit = {}) = MpvPlayer(LibMpv.instance!!, scope, hasVideo = true, onEnded)

    /* The colour in the middle, as "r", "g" or "b". */
    private fun BufferedImage.main(): String {
        val rgb = getRGB(width / 2, height / 2)
        return listOf("r" to (rgb shr 16 and 0xFF), "g" to (rgb shr 8 and 0xFF), "b" to (rgb and 0xFF)).maxBy { it.second }.first
    }

    private fun isWhite(image: BufferedImage, x: Int, y: Int) = (image.getRGB(x, y) shr 16 and 0xFF) > 150

    @Test
    fun `a video plays from the NAS, shows pictures and tells when it ends`() {
        var ended = 0
        val player = player { ended++ }
        player.resize(40, 40)
        player.load(nas, entry("clip.mp4"))
        waitFor { player.frame != null && player.durationMs in 2_900..3_100 }
        assertTrue(player.isPlaying)
        player.seekTo(2_700)
        waitFor { ended == 1 }
        assertTrue(player.isEnded && !player.isPlaying && player.error == null)
        player.toggle()
        waitFor { player.isPlaying && player.positionMs in 200..1_500 }
        player.close().join()
        assertEquals(0, nas.openFiles.get())
    }

    @Test
    fun `a file that is no video and a NAS that stops answering are told`() {
        val player = player()
        player.load(nas, entry("broken.mp4"))
        waitFor { player.error != null }
        assertTrue("app di sistema" in player.error!!)
        nas.isOffline = true
        player.load(nas, entry("clip.mp4"))
        waitFor { player.error != null }
        assertEquals("rete caduta", player.error)
        nas.isOffline = false
        player.toggle()
        waitFor { player.error == null && player.positionMs > 0 }
        player.close().join()
        assertEquals(0, nas.openFiles.get())
    }

    @Test
    fun `frames are taken at the moments asked, upright and small`() {
        val frames = mutableListOf<BufferedImage>()
        VideoFrames.read(nas, entry("clip.mp4"), 32, { d -> assertEquals(3_000.0, d.toDouble(), 100.0); listOf(0, 1_500, 2_500) }, { true }) { frames += it }
        assertEquals(listOf("r", "g", "b"), frames.map { it.main() })
        assertEquals(listOf(16 to 32), frames.map { it.width to it.height }.distinct())
        assertEquals("the white square is at the bottom left", listOf(true, false), listOf(2 to 29, 13 to 2).map { (x, y) -> isWhite(frames[2], x, y) })
        assertEquals(0, nas.openFiles.get())
    }

    @Test
    fun `no picture comes from a file that has none`() {
        assertThrows(IOException::class.java) { VideoFrames.first(nas, entry("broken.mp4"), 32) }
        nas.isOffline = true
        assertThrows(NasException::class.java) { VideoFrames.first(nas, entry("clip.mp4"), 32) }
        assertEquals(0, nas.openFiles.get())
    }
}
