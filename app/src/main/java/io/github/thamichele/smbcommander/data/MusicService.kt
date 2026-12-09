/*
 * MusicService.kt - plays music from the NAS in the background
 *
 * Streams like the videos: nothing is saved on the phone. Notification and lock screen controls come from Media3.
 * The service lives only while it is needed (core/MusicLifetime.kt): while a song plays, for ten minutes after a
 * pause, never after the queue has ended or been emptied. Then it releases the player and the session, so the
 * notification goes and the app's controller lets go of it.
 *
 * Version: 1.31.0
 */
package io.github.thamichele.smbcommander.data

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.thamichele.smbcommander.MainActivity
import io.github.thamichele.smbcommander.SmbCommanderApp
import io.github.thamichele.smbcommander.core.MusicLifetime

/**
 * Plays music from the NAS in the background, streaming like the videos: the notification and the lock screen get
 * the usual controls, headphones unplugged pause it, and it keeps the Wi-Fi awake while it plays. It is never left
 * running in the background with nothing to play: see [watchIdle].
 */
@OptIn(UnstableApi::class)
class MusicService : MediaSessionService() {

    private var session: MediaSession? = null
    private val handler = Handler(Looper.getMainLooper())
    private val closeIfIdle = Runnable { if (phase() != MusicLifetime.Phase.PLAYING) close() }

    override fun onCreate() {
        super.onCreate()
        val app = application as SmbCommanderApp
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(SmbDataSource.Factory(app.repository)))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        val open = PendingIntent.getActivity(this, 1, MainActivity.open(this), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(open).setCallback(Callback()).build()
        watchIdle(player)
    }

    /*
     * Private: every change of the player restarts the countdown of MusicLifetime: none while playing, ten minutes
     * after a pause, a moment after the end of the queue (the moment lets a new queue replace the old one).
     */
    private fun watchIdle(player: Player) {
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                handler.removeCallbacks(closeIfIdle)
                val delay = MusicLifetime.stopAfterMs(phase()) ?: return
                handler.postDelayed(closeIfIdle, delay.coerceAtLeast(END_GRACE_MS))
            }
        })
    }

    /* Private: what the player is doing, for the life of the service. */
    private fun phase(): MusicLifetime.Phase {
        val player = session?.player ?: return MusicLifetime.Phase.FINISHED
        return MusicLifetime.phase(
            playWhenReady = player.playWhenReady,
            hasError = player.playerError != null,
            isEnded = player.playbackState == Player.STATE_ENDED,
            songCount = player.mediaItemCount,
        )
    }

    /*
     * Private: lets everything go. Releasing the session takes the notification away and disconnects the app's
     * controller, which unbinds: with nothing bound and nothing started the system destroys the service.
     */
    private fun close() {
        handler.removeCallbacks(closeIfIdle)
        val s = session ?: return
        session = null
        removeSession(s)
        s.player.release()
        s.release()
        stopSelf()
    }

    /**
     * Songs come only from this app: other apps (a watch, the car) may pause or skip, never queue files of the NAS.
     * The address of each song is rebuilt from its id, which is what crosses between the app and the service.
     */
    private inner class Callback : MediaSession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            if (controller.packageName != packageName) return Futures.immediateFuture(mutableListOf())
            return Futures.immediateFuture(
                mediaItems.mapNotNull { item ->
                    val id = item.mediaId
                    val share = id.substringBefore('/')
                    if (share.isEmpty()) null
                    else item.buildUpon().setUri(SmbDataSource.uri(share, id.substringAfter('/', ""))).build()
                }.toMutableList()
            )
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** The app swiped away while nothing plays: nothing to keep alive. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (phase() != MusicLifetime.Phase.PLAYING) close()
    }

    override fun onDestroy() {
        close()
        super.onDestroy()
    }

    private companion object {
        /** After the end of the queue the service waits this long, in case a new queue is on its way: 2 s. */
        const val END_GRACE_MS = 2_000L
    }
}
