/*
 * MiniPlayer.kt - the song playing, over every screen
 *
 * Draws only; the player is MusicController's. A tap opens MusicPlayerScreen.
 *
 * Version: 1.31.2
 */
package io.github.thamichele.smbcommander.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import io.github.thamichele.smbcommander.core.PlaybackTime
import io.github.thamichele.smbcommander.data.MusicState
import io.github.thamichele.smbcommander.ui.theme.Arancio
import io.github.thamichele.smbcommander.ui.theme.ArancioShape


/**
 * MiniPlayer() - the song playing, over every screen
 * @param music what the player is doing
 * @param onToggle play or pause
 * @param onNext next song
 * @param onOpen open the music player over the whole screen
 * @param modifier placement
 *
 * A tap opens the music player, where the rest of the buttons are.
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun MiniPlayer(
    music: MusicState,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Arancio.colors
    Column(
        modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .floating(c)
            .clip(ArancioShape.panel)
            .clickable(onClickLabel = "Apri il lettore", onClick = onOpen),
    ) {
        Row(Modifier.padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(COVER).clip(ArancioShape.control).background(c.media.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                val cover = music.cover
                if (cover != null) {
                    Image(remember(cover) { cover.asImageBitmap() }, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(COVER))
                } else {
                    Icon(AppIcons.Music, contentDescription = null, tint = c.media, modifier = Modifier.size(22.dp))
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(music.title.ifEmpty { "Musica" }, style = MaterialTheme.typography.titleSmall)
                Text(
                    music.error ?: listOf(music.subtitle, "${music.index + 1} di ${music.count}").filter { it.isNotEmpty() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (music.error != null) c.danger else c.textSecondary,
                )
            }
            PlayButton(music.playing, onToggle)
            ToolButton(AppIcons.Next, "Brano successivo", onNext)
        }
        if (music.buffering) {
            ArancioProgress(null)
        } else {
            ArancioProgress(PlaybackTime.fraction(music.position, music.duration))
        }
    }
}

/** Side of the cover of the mini player. */
private val COVER = 44.dp

/* Private: play or pause, filled with the main colour like the Play of the video player. */
@Composable
private fun PlayButton(isPlaying: Boolean, onToggle: () -> Unit) = ToolButton(
    if (isPlaying) AppIcons.Pause else AppIcons.Play,
    if (isPlaying) "Pausa" else "Riproduci",
    onToggle,
    isPrimary = true,
)
