// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * MusicLifetime.kt - how long the music service may live once nothing plays
 *
 * The service that plays music with the screen off must exist only while it
 * is needed: while a song plays, for a while after a pause, never after the
 * queue has ended or been emptied. These rules are plain functions so they
 * can be tested without Android.
 *
 * Version: 1.31.0
 */
package io.github.thamichele.smbcommander.core

/** Rules for keeping the background music service alive. */
object MusicLifetime {

    /** A pause (or an error) longer than this closes the service and its notification: ten minutes. */
    const val PAUSE_LIMIT_MS = 10 * 60 * 1_000L

    /** What the player is doing, as far as the life of the service goes. */
    enum class Phase {
        /** playing, or waiting for data to play: the service stays */
        PLAYING,
        /** paused, or stopped by an error the user should still see: the service waits a while */
        PAUSED,
        /** the queue ended or was emptied: nothing left to do */
        FINISHED,
    }

    /**
     * phase() - sums up the state of the player
     * @param playWhenReady whether the player wants to play
     * @param hasError whether the player stopped on an error
     * @param isEnded whether the last song of the queue has ended
     * @param songCount how many songs are in the queue
     *
     * Return: the phase.
     */
    fun phase(playWhenReady: Boolean, hasError: Boolean, isEnded: Boolean, songCount: Int): Phase = when {
        songCount == 0 || isEnded -> Phase.FINISHED
        hasError || !playWhenReady -> Phase.PAUSED
        else -> Phase.PLAYING
    }

    /**
     * stopAfterMs() - how long the service may still live in a phase
     * @param phase what the player is doing
     *
     * Return: null while it must stay, otherwise the milliseconds before it closes (0: at once).
     */
    fun stopAfterMs(phase: Phase): Long? = when (phase) {
        Phase.PLAYING -> null
        Phase.PAUSED -> PAUSE_LIMIT_MS
        Phase.FINISHED -> 0L
    }
}
