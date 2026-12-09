// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * MusicLifetimeTest.kt - tests of the rules that keep the music service alive
 *
 * Version: 1.31.0
 */
package io.github.thamichele.smbcommander.core

import io.github.thamichele.smbcommander.core.MusicLifetime.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MusicLifetimeTest {

    @Test
    fun playingKeepsTheServiceWithoutLimit() {
        val phase = MusicLifetime.phase(playWhenReady = true, hasError = false, isEnded = false, songCount = 3)
        assertEquals(Phase.PLAYING, phase)
        assertNull(MusicLifetime.stopAfterMs(phase))
    }

    @Test
    fun pauseAndErrorWaitTenMinutes() {
        val paused = MusicLifetime.phase(playWhenReady = false, hasError = false, isEnded = false, songCount = 3)
        val failed = MusicLifetime.phase(playWhenReady = true, hasError = true, isEnded = false, songCount = 3)
        assertEquals(Phase.PAUSED, paused)
        assertEquals(Phase.PAUSED, failed)
        assertEquals(600_000L, MusicLifetime.stopAfterMs(paused))
    }

    @Test
    fun endedOrEmptyQueueClosesAtOnce() {
        val ended = MusicLifetime.phase(playWhenReady = true, hasError = false, isEnded = true, songCount = 3)
        val empty = MusicLifetime.phase(playWhenReady = false, hasError = false, isEnded = false, songCount = 0)
        assertEquals(Phase.FINISHED, ended)
        assertEquals(Phase.FINISHED, empty)
        assertEquals(0L, MusicLifetime.stopAfterMs(ended))
    }
}
