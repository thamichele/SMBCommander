// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * VideoFramePlanTest.kt - tests of the moments of a video's animated preview
 *
 * Version: 1.33.0
 */
package io.github.thamichele.smbcommander.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoFramePlanTest {

    @Test
    fun longVideoGetsTenFramesSpreadOverItsLength() {
        val positions = VideoFramePlan.positions(600_000)
        assertEquals(VideoFramePlan.MAX_FRAMES, positions.size)
        assertEquals(10_000L, positions.first())
        assertEquals(590_000L, positions.last())
        assertEquals(1, positions.zipWithNext { a, b -> (b - a) / 100 }.distinct().size)
    }

    @Test
    fun tenSecondsAreEnoughForTenFrames() {
        assertEquals((500L..9_500L step 1_000L).toList(), VideoFramePlan.positions(10_000))
    }

    @Test
    fun shortVideoGetsFewerFramesInsideItsLength() {
        assertEquals(listOf(150L, 1_050L, 1_950L, 2_850L), VideoFramePlan.positions(3_000))
        assertEquals(listOf(250L), VideoFramePlan.positions(500))
    }

    @Test
    fun unknownLengthGetsOneFrame() {
        assertEquals(1, VideoFramePlan.positions(0).size)
        assertEquals(1, VideoFramePlan.positions(-1).size)
    }

    @Test
    fun onlyShortVideosNeedExactFrames() {
        assertTrue(VideoFramePlan.isExact(8_000))
        assertFalse(VideoFramePlan.isExact(600_000))
        assertFalse(VideoFramePlan.isExact(0))
    }
}
