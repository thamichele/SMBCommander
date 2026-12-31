// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * UnlockWindow.kt - whether the app was unlocked a short while ago
 *
 * Counts the time since the phone was turned on, never the date: the date can be set back by hand, and an unlock of
 * hours ago would look recent again. Asking for the unlock and saving its moment are the app's job.
 *
 * Version: 1.31.4
 */
package io.github.thamichele.smbcommander.core

/** Rules for the time after an unlock in which the app does not ask again. */
object UnlockWindow {

    /**
     * A moment no one can move by changing the date.
     * [sinceBootMs] counts from the last start of the phone, sleep included; [bootCount] tells one start from another.
     */
    data class Moment(val sinceBootMs: Long, val bootCount: Int)

    /**
     * isOpen() - tells whether an unlock still counts
     * @param unlocked when the app was unlocked, null when it never was
     * @param now the moment to check
     * @param windowMs how long an unlock lasts, in milliseconds
     *
     * An unlock made before the phone restarted never counts: the time since the start began again from zero.
     *
     * Return: true less than [windowMs] after the unlock.
     */
    fun isOpen(unlocked: Moment?, now: Moment, windowMs: Long): Boolean {
        if (unlocked == null || unlocked.bootCount != now.bootCount) return false
        return now.sinceBootMs - unlocked.sinceBootMs in 0 until windowMs
    }
}
