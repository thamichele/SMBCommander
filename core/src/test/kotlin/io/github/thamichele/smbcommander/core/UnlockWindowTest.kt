// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * UnlockWindowTest.kt - tests of the time after an unlock in which the app does not ask again
 *
 * Version: 1.31.4
 */
package io.github.thamichele.smbcommander.core

import io.github.thamichele.smbcommander.core.UnlockWindow.Moment
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnlockWindowTest {

    private val unlocked = Moment(sinceBootMs = 5_000_000, bootCount = 7)

    private fun isOpenAfter(ms: Long, bootCount: Int = 7) =
        UnlockWindow.isOpen(unlocked, Moment(unlocked.sinceBootMs + ms, bootCount), WINDOW_MS)

    @Test
    fun anUnlockCountsUntilTheWindowEnds() {
        assertTrue(isOpenAfter(0))
        assertTrue(isOpenAfter(WINDOW_MS - 1))
        assertFalse(isOpenAfter(WINDOW_MS))
    }

    /* The bug: with the date of the phone set back, "now" came before the unlock and the window never ended. */
    @Test
    fun aMomentBeforeTheUnlockIsNotRecent() {
        assertFalse(isOpenAfter(-1))
        assertFalse(isOpenAfter(-3_600_000))
    }

    @Test
    fun aRestartOfThePhoneEndsTheWindow() {
        assertFalse(isOpenAfter(1_000, bootCount = 8))
    }

    @Test
    fun neverUnlockedIsClosed() {
        assertFalse(UnlockWindow.isOpen(null, unlocked, WINDOW_MS))
    }

    private companion object {
        const val WINDOW_MS = 600_000L
    }
}
