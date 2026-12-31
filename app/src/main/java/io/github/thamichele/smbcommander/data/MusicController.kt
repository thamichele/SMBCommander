/*
 * MusicController.kt - the link between the screens and the music player service
 *
 * Starts and controls MusicService and turns its state into what the mini player and the music player show. When
 * the service closes (long pause, end of the queue, stop) the controller lets go of it and the players disappear.
 *
 * Version: 1.31.4
 */
package io.github.thamichele.smbcommander.data

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.core.RemotePath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the mini player and the music player show. */
data class MusicState(
    val title: String = "",
    val subtitle: String = "",
    val folder: String = "",
    val queue: List<String> = emptyList(),
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val position: Long = 0,
    val duration: Long = 0,
    val index: Int = 0,
    val count: Int = 0,
    val cover: Bitmap? = null,
    val error: String? = null,
) {
    val active: Boolean get() = count > 0
}

/** The app's side of [MusicService]: starts the songs of a folder and follows what plays. */
class MusicController(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var controller: MediaController? = null
    private var connecting = false
    private val waiting = ArrayList<(MediaController) -> Unit>()
    private var ticker: Job? = null
    private val cover = SongCover(scope, onReady = { publish() })

    private val _state = MutableStateFlow(MusicState())
    val state: StateFlow<MusicState> = _state.asStateFlow()

    /**
     * play() - plays songs of a folder from one of them on
     * @param songs the songs, in order; with none nothing happens
     * @param start the index of the first one to play
     *
     * Return: nothing; the other songs follow.
     */
    fun play(songs: List<RemoteEntry>, start: Int) {
        if (songs.isEmpty()) return
        withController { c ->
            c.setMediaItems(songs.map(::itemOf), start.coerceIn(0, songs.lastIndex), 0)
            c.prepare()
            c.play()
        }
    }

    /**
     * toggle() - pauses or plays again
     *
     * Return: nothing.
     */
    fun toggle() = withController { if (it.isPlaying) it.pause() else it.play() }
    /**
     * next() - skips to the next song
     *
     * Return: nothing.
     */
    fun next() = withController { it.seekToNextMediaItem() }
    /**
     * previous() - goes back to the previous song
     *
     * Return: nothing.
     */
    fun previous() = withController { it.seekToPreviousMediaItem() }
    /**
     * playAt() - plays a song of the queue from its start
     * @param index the song, as counted in [MusicState.queue]
     *
     * Return: nothing.
     */
    fun playAt(index: Int) = withController {
        if (index !in 0 until it.mediaItemCount) return@withController
        it.seekTo(index, 0)
        it.play()
    }
    /**
     * seekBy() - moves inside the song by a step
     * @param deltaMs how far, in milliseconds; negative goes back
     *
     * Return: nothing.
     */
    fun seekBy(deltaMs: Long) = withController {
        val end = it.duration.takeIf { d -> d > 0 } ?: Long.MAX_VALUE
        it.seekTo((it.currentPosition + deltaMs).coerceIn(0, end))
    }
    /**
     * seek() - jumps inside the song
     * @param position where, in milliseconds
     *
     * Return: nothing.
     */
    fun seek(position: Long) = withController { it.seekTo(position) }

    /**
     * stop() - stops and empties the queue: the mini player closes and the service goes
     *
     * Return: nothing.
     */
    fun stop() {
        // a song asked while the service was still starting must not play after this
        waiting.clear()
        // nothing to stop without a controller: connecting now would only start the service for nothing
        val c = controller ?: return
        c.stop()
        c.clearMediaItems()
    }

    private fun itemOf(song: RemoteEntry): MediaItem {
        val folder = RemotePath.name(RemotePath.parent(song.path)).ifEmpty { song.share }
        return MediaItem.Builder()
            .setUri(SmbDataSource.uri(song.share, song.path))
            .setMediaId(song.share + "/" + song.path)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(song.name.substringBeforeLast('.'))
                    .setArtist(folder)
                    .build()
            )
            .build()
    }

    private fun withController(block: (MediaController) -> Unit) {
        controller?.let { return block(it) }
        waiting += block
        if (connecting) return
        connecting = true
        val token = SessionToken(context, ComponentName(context, MusicService::class.java))
        val future = MediaController.Builder(context, token)
            // the service closed itself (long pause, end of the queue): let it go, the players disappear
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) = released(controller)
            })
            .buildAsync()
        future.addListener({
            connecting = false
            val c = runCatching { future.get() }.getOrNull()
            if (c == null) {
                waiting.clear()
                _state.value = MusicState(error = "Il lettore musicale non si è avviato")
                return@addListener
            }
            controller = c
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) =
                    publish(isQueueChanged = events.contains(Player.EVENT_TIMELINE_CHANGED))
            })
            waiting.toList().also { waiting.clear() }.forEach { it(c) }
            publish(isQueueChanged = true)
        }, ContextCompat.getMainExecutor(context))
    }

    /* Private: the service let this controller go: forget it, so the next song starts the service again. */
    private fun released(c: MediaController) {
        if (controller !== c) return
        controller = null
        ticker?.cancel()
        cover.clear()
        c.release()
        _state.value = MusicState()
    }

    /*
     * Private: turns the player into the state of the screens. The titles of the queue are read again only when
     * [isQueueChanged]: a long queue is slow to read.
     */
    private fun publish(isQueueChanged: Boolean = false) {
        val c = controller ?: return
        val meta = c.mediaMetadata
        val songId = c.currentMediaItem?.mediaId
        _state.value = MusicState(
            title = meta.title?.toString().orEmpty(),
            // the folder set by itemOf(), not the artist the file itself may name
            folder = c.currentMediaItem?.mediaMetadata?.artist?.toString().orEmpty(),
            queue = queueOf(c, _state.value.queue, isQueueChanged),
            subtitle = listOfNotNull(meta.artist?.toString(), meta.albumTitle?.toString()).distinct().joinToString(" · "),
            playing = c.isPlaying,
            buffering = c.playbackState == Player.STATE_BUFFERING,
            position = c.currentPosition.coerceAtLeast(0),
            duration = c.duration.takeIf { it > 0 } ?: 0,
            index = c.currentMediaItemIndex,
            count = c.mediaItemCount,
            cover = cover.of(songId, meta.artworkData),
            error = c.playerError?.let { "Non riesco a riprodurre il brano: ${it.errorCodeName}" },
        )
        if (c.isPlaying && ticker?.isActive != true) {
            ticker = scope.launch {
                while (isActive && controller?.isPlaying == true) {
                    // nobody is looking (screen off, app in the background): no wake-ups until someone looks again
                    if (_state.subscriptionCount.value == 0) _state.subscriptionCount.first { it > 0 } else delay(TICK_MS)
                    _state.value = _state.value.copy(position = controller?.currentPosition?.coerceAtLeast(0) ?: 0)
                }
            }
        }
    }

    /* Private: the titles of the queue, the ones already known while the queue stays the same. */
    private fun queueOf(c: MediaController, known: List<String>, isChanged: Boolean): List<String> {
        if (!isChanged && known.size == c.mediaItemCount) return known
        return List(c.mediaItemCount) { c.getMediaItemAt(it).mediaMetadata.title?.toString().orEmpty() }
    }

    private companion object {
        /** How often the position moves while a song plays: twice a second. */
        const val TICK_MS = 500L
    }
}

/**
 * The cover of the song playing, decoded once and away from the main thread; [onReady] hears when a new one can be
 * shown. Songs of the same album share the picture, songs with the same title do not. For the main thread only.
 */
private class SongCover(private val scope: CoroutineScope, private val onReady: () -> Unit) {

    private var songId: String? = null
    private var artwork: ByteArray? = null
    private var picture: Bitmap? = null
    private var decoding: Job? = null

    /**
     * of() - the cover to show for a song
     * @param song the id of the song playing
     * @param bytes the picture its tags hold, null when there is none or the tags are not read yet
     *
     * Return: the cover, or null when there is none or it is still being decoded.
     */
    fun of(song: String?, bytes: ByteArray?): Bitmap? {
        // a player preparing the same song again forgets its tags for a moment: the cover stays
        if (bytes == null) return picture.takeIf { song == songId }
        // the very same array is the picture of before: after a skip the controller names the new song at once, and
        // for a moment still gives the tags of the old one, which must not become the cover of the new
        if (bytes === artwork) return picture
        val isKnown = bytes.contentEquals(artwork)
        songId = song
        artwork = bytes
        if (!isKnown) decode(bytes)
        return picture
    }

    /**
     * clear() - forgets the cover: the music is over
     *
     * Return: nothing.
     */
    fun clear() {
        decoding?.cancel()
        songId = null
        artwork = null
        picture = null
    }

    private fun decode(bytes: ByteArray) {
        picture = null
        decoding?.cancel()
        decoding = scope.launch {
            picture = withContext(Dispatchers.Default) {
                val half = BitmapFactory.Options().apply { inSampleSize = 2 }
                // a cover that cannot be decoded is like no cover
                runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, half) }.getOrNull()
            }
            onReady()
        }
    }
}
