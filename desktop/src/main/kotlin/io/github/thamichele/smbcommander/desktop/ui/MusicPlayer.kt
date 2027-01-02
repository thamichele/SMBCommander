// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * MusicPlayer.kt - the music: a bar under the files, and the player over the whole window, as on Android
 *
 * Shows what MediaCenter holds. Hiding the player does not stop the music.
 */
package io.github.thamichele.smbcommander.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.desktop.media.MediaCenter
import io.github.thamichele.smbcommander.desktop.media.MpvPlayer
import io.github.thamichele.smbcommander.ui.AppIcons

private const val NOTE_SHARE = 0.4f
private const val NOTE_GROUND_ALPHA = 0.15f
private const val SONG_SHARE = 0.21f
private val SONG_MAX = 220.dp
private val COVER_SIZE = 280.dp
private val COVER_MIN = 96.dp

/* Title on two lines, seek line, buttons and volume, with the space between them. */
private val CONTROLS_HEIGHT = 310.dp

private val RemoteEntry.songName: String get() = name.substringBeforeLast('.')

/* The title written in the file, or its name when it has none. */
private fun titleOf(player: MpvPlayer): String = player.title.ifBlank { player.entry?.songName.orEmpty() }

/**
 * MusicBar() - the song playing, under the files; a click opens the whole player
 * @param media the music; nothing is drawn without songs
 *
 * Return: nothing.
 */
@Composable
fun MusicBar(media: MediaCenter) {
    val player = media.music ?: return
    if (media.songs.isEmpty()) return
    val p = LocalPalette.current
    HorizontalDivider()
    BoxWithConstraints(Modifier.fillMaxWidth().background(p.raised)) {
        // in a narrow window the title gives its room to the seek line
        val songWidth = (maxWidth * SONG_SHARE).coerceAtMost(SONG_MAX)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Row(
                Modifier.width(songWidth).clip(RoundedCornerShape(10.dp)).clickable { media.isMusicOpen = true }.padding(4.dp),
                Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
            ) {
                Cover(media, 40.dp)
                Column {
                    Text(titleOf(player), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Subtitle(media, player, maxLines = 1)
                }
            }
            SongTransport(media, player)
            SeekLine(player, Modifier.weight(1f))
            IconButton(media::stopMusic) { Icon(AppIcons.Close, "Ferma la musica") }
        }
    }
}

/**
 * MusicScreen() - the music player over the whole window, with the songs that follow
 * @param media the music
 *
 * Return: nothing.
 */
@Composable
fun MusicScreen(media: MediaCenter) {
    val player = media.music ?: return
    Surface(Modifier.fillMaxSize()) {
        Column {
            Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                IconButton({ media.isMusicOpen = false }) { Icon(AppIcons.Back, "Torna ai file") }
                Text("Musica", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                IconButton(media::stopMusic) { Icon(AppIcons.Close, "Ferma e chiudi il lettore") }
            }
            Row(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(32.dp)) {
                Song(media, player, Modifier.weight(1f).fillMaxHeight())
                if (media.songs.size > 1) Queue(media, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

/* The song with its controls; in a low window the cover gets smaller, so that the controls stay whole. */
@Composable
private fun Song(media: MediaCenter, player: MpvPlayer, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val cover = (maxHeight - CONTROLS_HEIGHT).coerceIn(COVER_MIN, COVER_SIZE)
        Column(Modifier.fillMaxSize(), Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Cover(media, cover)
            Text(
                titleOf(player), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Subtitle(media, player, maxLines = 2)
            SeekLine(player)
            SongTransport(media, player)
            Volume(player)
        }
    }
}

@Composable
private fun SongTransport(media: MediaCenter, player: MpvPlayer) {
    Transport(player, media::previousSong, media::nextSong.takeIf { media.songIndex < media.songs.lastIndex })
}

@Composable
private fun Subtitle(media: MediaCenter, player: MpvPlayer, maxLines: Int = Int.MAX_VALUE) {
    val p = LocalPalette.current
    val error = player.error
    val place = "brano ${media.songIndex + 1} di ${media.songs.size}"
    Text(
        error ?: listOf(player.artist, place).filter { it.isNotBlank() }.joinToString(" · "),
        style = MaterialTheme.typography.bodySmall, color = if (error != null) p.danger else p.textSecondary,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis,
    )
}

/* The cover inside the song, or a note on the ground of music files. */
@Composable
private fun Cover(media: MediaCenter, size: Dp) {
    val p = LocalPalette.current
    val image = media.cover
    val picture = remember(image) { image?.toComposeImageBitmap() }
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size / 14)).background(p.media.copy(alpha = NOTE_GROUND_ALPHA)),
        contentAlignment = Alignment.Center,
    ) {
        if (picture != null) Image(picture, "Copertina", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(AppIcons.Music, null, Modifier.size(size * NOTE_SHARE), tint = p.media)
    }
}

@Composable
private fun Queue(media: MediaCenter, modifier: Modifier) {
    val p = LocalPalette.current
    Column(modifier) {
        Text("In coda", Modifier.padding(8.dp), style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
        LazyColumn {
            itemsIndexed(media.songs) { index, song ->
                val isCurrent = index == media.songIndex
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .background(if (isCurrent) p.selection else Color.Transparent)
                        .clickable { media.playAt(index) }.padding(horizontal = 8.dp, vertical = 10.dp),
                    Arrangement.spacedBy(12.dp),
                ) {
                    Text("${index + 1}", Modifier.width(32.dp), p.textSecondary, textAlign = TextAlign.End)
                    Text(
                        song.songName, color = if (isCurrent) p.accentText else p.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
