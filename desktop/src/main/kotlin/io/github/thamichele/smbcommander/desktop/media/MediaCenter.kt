// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * MediaCenter.kt - what is being watched and what is being listened to
 *
 * Holds the pages of the viewer and the queue of the songs, and hands each file to its player. The screens are in ui.
 * Called from the main thread only.
 */
package io.github.thamichele.smbcommander.desktop.media

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.thamichele.smbcommander.core.NasFileSystem
import io.github.thamichele.smbcommander.core.RemoteEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import org.jetbrains.skia.Image

/** The viewer and the music of the window. [scope] runs on the main thread. */
class MediaCenter(private val scope: CoroutineScope) {
    private companion object {
        const val COVER_SIDE_PX = 800
        /* Later than this, "previous" goes back to the start of the song, as players do. */
        const val RESTART_AFTER_MS = 3_000L
    }

    private var fs: NasFileSystem? = null

    /** The photos and videos of the viewer, in the order of the list; empty while it is closed. */
    var pages by mutableStateOf<List<RemoteEntry>>(emptyList())
        private set
    var page by mutableStateOf(0)
        private set

    /** The file the viewer shows, or null while it is closed. */
    val viewed: RemoteEntry? get() = pages.getOrNull(page)

    /** The player of the viewer; made at the first video. */
    var video by mutableStateOf<MpvPlayer?>(null)
        private set

    /** The songs playing, in the order of the list; empty without music. */
    var songs by mutableStateOf<List<RemoteEntry>>(emptyList())
        private set
    var songIndex by mutableStateOf(0)
        private set
    var music by mutableStateOf<MpvPlayer?>(null)
        private set
    var cover by mutableStateOf<Image?>(null)
        private set

    /** The music player covers the window; otherwise only its bar at the bottom is shown. */
    var isMusicOpen by mutableStateOf(false)
    private var coverJob: Job? = null

    /** False when libmpv is missing: then videos and songs open with the programs of the PC. */
    val canPlay: Boolean get() = LibMpv.instance != null

    /**
     * view() - opens the viewer
     * @param nas where the files are
     * @param entries the photos and videos to turn through
     * @param first the one shown first
     *
     * Return: nothing; a video starts at once.
     */
    fun view(nas: NasFileSystem, entries: List<RemoteEntry>, first: RemoteEntry) {
        fs = nas
        pages = entries
        page = entries.indexOf(first).coerceAtLeast(0)
        show()
    }

    /**
     * turn() - shows another page of the viewer
     * @param delta how many pages ahead; negative goes back. Nothing happens past the ends
     *
     * Return: nothing.
     */
    fun turn(delta: Int) {
        val to = page + delta
        if (to !in pages.indices) return
        page = to
        show()
    }

    /**
     * dropPage() - takes away the file shown, which has left its folder, and shows the next one
     *
     * Return: nothing; the viewer closes after the last one.
     */
    fun dropPage() {
        pages = pages - listOfNotNull(viewed).toSet()
        page = page.coerceIn(0, maxOf(0, pages.lastIndex))
        show()
    }

    /**
     * closeViewer() - closes the viewer and its video
     *
     * Return: nothing.
     */
    fun closeViewer() {
        pages = emptyList()
        page = 0
        show()
    }

    private fun show() {
        val nas = fs ?: return
        val entry = viewed
        if (entry == null || !entry.isVideo) {
            video?.stop()
            return
        }
        // two sounds together are never wanted
        music?.pause()
        val lib = LibMpv.instance ?: return
        val player = video ?: MpvPlayer(lib, scope, hasVideo = true) {}.also { video = it }
        player.load(nas, entry)
    }

    /**
     * play() - plays a song, and after it the other ones
     * @param nas where the songs are
     * @param list the songs, in order
     * @param first the one to start from
     *
     * Return: nothing.
     */
    fun play(nas: NasFileSystem, list: List<RemoteEntry>, first: RemoteEntry) {
        fs = nas
        songs = list
        playAt(list.indexOf(first).coerceAtLeast(0))
    }

    /**
     * playAt() - plays a song of the queue
     * @param index which one; nothing happens outside the queue
     *
     * Return: nothing.
     */
    fun playAt(index: Int) {
        val nas = fs ?: return
        val song = songs.getOrNull(index) ?: return
        val lib = LibMpv.instance ?: return
        songIndex = index
        val player = music ?: MpvPlayer(lib, scope, hasVideo = false, onEnded = ::nextSong).also { music = it }
        player.load(nas, song)
        loadCover(nas, song)
    }

    /**
     * nextSong() - plays the next song; after the last one the music stays still at its end
     *
     * Return: nothing.
     */
    fun nextSong() = playAt(songIndex + 1)

    /**
     * previousSong() - goes back to the start of the song, or to the one before when it has just started
     *
     * Return: nothing.
     */
    fun previousSong() {
        val player = music ?: return
        if (songIndex == 0 || player.positionMs > RESTART_AFTER_MS) player.seekTo(0) else playAt(songIndex - 1)
    }

    /**
     * stopMusic() - stops the music and closes its player
     *
     * Return: nothing.
     */
    fun stopMusic() {
        music?.stop()
        songs = emptyList()
        songIndex = 0
        isMusicOpen = false
        coverJob?.cancel()
        showCover(null)
    }

    /**
     * pause() - stops for a moment what is playing, as another program is about to open
     *
     * Return: nothing.
     */
    fun pause() {
        video?.pause()
        music?.pause()
    }

    private fun loadCover(nas: NasFileSystem, song: RemoteEntry) {
        coverJob?.cancel()
        showCover(null)
        coverJob = scope.launch {
            val found = try {
                runInterruptible(Dispatchers.IO) {
                    VideoFrames.first(nas, song, COVER_SIDE_PX).use(Image::makeFromBitmap)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // most songs have no cover: a note is drawn instead
                null
            }
            showCover(found)
        }
    }

    private fun showCover(image: Image?) {
        val old = cover
        cover = image
        old?.close()
    }

    /**
     * close() - stops everything, before the connection ends
     *
     * Context: the files on the NAS are closed in the background.
     * Return: the threads that close them.
     */
    fun close(): List<Thread> {
        closeViewer()
        stopMusic()
        val closing = listOfNotNull(video, music).map { it.close() }
        video = null
        music = null
        fs = null
        return closing
    }
}
