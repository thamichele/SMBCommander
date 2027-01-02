// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * MediaControls.kt - buttons, seek line and volume, the same under a video and in the music player
 *
 * Shows an MpvPlayer and sends every touch back to it. Which file comes next is decided by who uses them.
 */
package io.github.thamichele.smbcommander.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.thamichele.smbcommander.core.PlaybackTime
import io.github.thamichele.smbcommander.desktop.media.MpvPlayer
import io.github.thamichele.smbcommander.ui.AppIcons

/** How far the buttons and the arrow keys move, as on Android. */
const val SEEK_STEP_MS = 10_000L

/**
 * Transport() - previous, back 10 s, play or pause, forward 10 s, next
 * @param player the player
 * @param onPrevious what "previous" does, or null when there is nothing before
 * @param onNext what "next" does, or null when there is nothing after
 *
 * Return: nothing.
 */
@Composable
fun Transport(player: MpvPlayer, onPrevious: (() -> Unit)?, onNext: (() -> Unit)?) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ onPrevious?.invoke() }, enabled = onPrevious != null) { Icon(AppIcons.Previous, "Precedente") }
        IconButton({ player.seekBy(-SEEK_STEP_MS) }) { Icon(AppIcons.Rewind, "Indietro di 10 secondi") }
        Box(contentAlignment = Alignment.Center) {
            FilledIconButton(player::toggle, Modifier.size(48.dp)) {
                Icon(if (player.isPlaying) AppIcons.Pause else AppIcons.Play, if (player.isPlaying) "Pausa" else "Riproduci")
            }
            if (player.isBuffering) CircularProgressIndicator(Modifier.size(56.dp), strokeWidth = 2.dp)
        }
        IconButton({ player.seekBy(SEEK_STEP_MS) }) { Icon(AppIcons.FastForward, "Avanti di 10 secondi") }
        IconButton({ onNext?.invoke() }, enabled = onNext != null) { Icon(AppIcons.Next, "Successivo") }
    }
}

/**
 * SeekLine() - position, line, length; while it is dragged the file waits, and jumps once at the end
 * @param player the player
 * @param modifier where it goes
 *
 * Return: nothing.
 */
@Composable
fun SeekLine(player: MpvPlayer, modifier: Modifier = Modifier) {
    var dragged by remember(player.entry) { mutableStateOf<Float?>(null) }
    val length = player.durationMs
    val fraction = dragged ?: PlaybackTime.fraction(player.positionMs, length)
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        TimeLabel(if (dragged != null) PlaybackTime.positionAt(fraction, length) else player.positionMs)
        Slider(
            fraction, { dragged = it }, Modifier.weight(1f), enabled = length > 0, colors = sliderColors(),
            onValueChangeFinished = {
                dragged?.let { player.seekTo(PlaybackTime.positionAt(it, length)) }
                dragged = null
            },
        )
        TimeLabel(length.takeIf { it > 0 })
    }
}

@Composable
private fun sliderColors() = SliderDefaults.colors(inactiveTrackColor = LocalPalette.current.border)

@Composable
private fun TimeLabel(ms: Long?) {
    Text(
        ms?.let(PlaybackTime::format) ?: "–:––", style = MaterialTheme.typography.labelMedium,
        color = LocalPalette.current.textSecondary, maxLines = 1,
    )
}

/**
 * Volume() - how loud the player is
 * @param player the player
 *
 * Return: nothing.
 */
@Composable
fun Volume(player: MpvPlayer) {
    Row(Modifier.padding(horizontal = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text("Volume", style = MaterialTheme.typography.labelMedium, color = LocalPalette.current.textSecondary)
        Slider(player.volume, player::changeVolume, Modifier.width(110.dp), colors = sliderColors())
    }
}
