// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * VideoFramePlan.kt - where in a video the frames of its animated preview are taken
 *
 * Pure arithmetic: given the length of a video, it picks about ten moments spread evenly from just after the start
 * to just before the end, and says how precisely they must be reached. It reads nothing: the apps pass the length the
 * decoder reported and extract the frames themselves.
 *
 * Version: 1.33.0
 */
package io.github.thamichele.smbcommander.core

/** The moments of a video shown in turn by its preview in the lists. */
object VideoFramePlan {

    /** Frames of a preview, unless the video is too short for them: each is a read on the NAS and a file in the cache. */
    const val MAX_FRAMES = 10

    /** How long the preview shows each frame, as Michele asked. */
    const val SHOW_MS = 1_000L

    /* The very first and last frames are often black or a fade: this much of the video is left out at each end. */
    private const val MARGIN_FRACTION = 0.05
    private const val MAX_MARGIN_MS = 10_000L

    /* Two frames closer than this would look the same. */
    private const val MIN_GAP_MS = 750L

    /* When the length is unknown: one frame, just after the start. */
    private const val FALLBACK_MS = 2_000L

    /* Up to this length reaching the exact moment costs little; above, the nearest key frame is close enough. */
    private const val EXACT_UP_TO_MS = 30_000L

    /**
     * positions() - the moments of the frames of a video's animated preview
     * @param durationMs length of the video in milliseconds; zero or less when unknown
     *
     * A short video gets fewer frames: a clip of one second gets two, one shorter still gets one, which means no
     * animation at all.
     *
     * Return: one to MAX_FRAMES moments in milliseconds, sorted.
     */
    fun positions(durationMs: Long): List<Long> {
        if (durationMs <= 0) return listOf(FALLBACK_MS)
        val margin = (durationMs * MARGIN_FRACTION).toLong().coerceAtMost(MAX_MARGIN_MS)
        val span = durationMs - margin * 2
        val steps = (span / MIN_GAP_MS).coerceAtMost(MAX_FRAMES - 1L)
        if (steps == 0L) return listOf(durationMs / 2)
        return (0..steps).map { margin + span * it / steps }
    }

    /**
     * isExact() - tells whether the frames must be taken at the very moment asked
     * @param durationMs length of the video in milliseconds; zero or less when unknown
     *
     * A short video may have only one or two key frames: taking the nearest ones would show the same frame ten times.
     *
     * Return: true for exact frames, false when the nearest key frame will do.
     */
    fun isExact(durationMs: Long): Boolean = durationMs in 1..EXACT_UP_TO_MS
}
