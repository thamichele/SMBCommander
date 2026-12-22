/*
 * MusicController.kt - the link between the screens and the music player service
 *
 * Starts and controls MusicService and turns its state into what the mini player and the music player show. When
 * the service closes (long pause, end of the queue, stop) the controller lets go of it and the players disappear.
 *
 * Version: 1.31.2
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

    private val _state = MutableStateFlow(MusicState())
    val state: StateFlow<MusicState> = _state.asStateFlow()

    /**
     * play() - plays songs of a folder from one of them on
     * @param songs the songs, in order
     * @param start the index of the first one to play
     *
     * Return: nothing; the other songs follow.
     */
    fun play(songs: List<RemoteEntry>, start: Int) = withController { c ->
        c.setMediaItems(songs.map(::itemOf), start.coerceIn(0, songs.lastIndex), 0)
        c.prepare()
        c.play()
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
                override fun onEvents(player: Player, events: Player.Events) = publish(events)
            })
            waiting.toList().also { waiting.clear() }.forEach { it(c) }
            publish()
        }, ContextCompat.getMainExecutor(context))
    }

    /* Private: the service let this controller go: forget it, so the next song starts the service again. */
    private fun released(c: MediaController) {
        if (controller !== c) return
        controller = null
        ticker?.cancel()
        c.release()
        _state.value = MusicState()
    }

    /*
     * Private: turns the player into the state of the screens. [events] are the changes that led here, null when
     * everything may have changed: the titles of the queue are read again only when the queue itself changed.
     */
    private fun publish(events: Player.Events? = null) {
        val c = controller ?: return
        val meta = c.mediaMetadata
        val previous = _state.value
        // decoded once per song, not at every change of the player
        val sameSong = previous.title == meta.title?.toString() && previous.cover != null
        val cover = if (sameSong) previous.cover else meta.artworkData?.let { bytes ->
            runCatching {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = 2 })
            }.getOrNull()
        }
        _state.value = MusicState(
            title = meta.title?.toString().orEmpty(),
            // the folder set by itemOf(), not the artist the file itself may name
            folder = c.currentMediaItem?.mediaMetadata?.artist?.toString().orEmpty(),
            queue = queueOf(c, previous.queue, events),
            subtitle = listOfNotNull(meta.artist?.toString(), meta.albumTitle?.toString()).distinct().joinToString(" · "),
            playing = c.isPlaying,
            buffering = c.playbackState == Player.STATE_BUFFERING,
            position = c.currentPosition.coerceAtLeast(0),
            duration = c.duration.takeIf { it > 0 } ?: 0,
            index = c.currentMediaItemIndex,
            count = c.mediaItemCount,
            cover = cover,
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
    private fun queueOf(c: MediaController, known: List<String>, events: Player.Events?): List<String> {
        val unchanged = events != null && !events.contains(Player.EVENT_TIMELINE_CHANGED) && known.size == c.mediaItemCount
        return if (unchanged) known else List(c.mediaItemCount) { c.getMediaItemAt(it).mediaMetadata.title?.toString().orEmpty() }
    }

    private companion object {
        /** How often the position moves while a song plays: twice a second. */
        const val TICK_MS = 500L
    }
}
