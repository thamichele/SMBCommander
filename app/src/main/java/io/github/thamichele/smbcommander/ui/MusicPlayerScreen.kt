// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * MusicPlayerScreen.kt - the music player, over the whole screen
 *
 * Opened from the mini player: the cover, the title and folder of the song,
 * the seek line and the same row of buttons as the video player, then the
 * songs of the queue. Draws only; the player is MusicController's, which
 * keeps playing with the screen off while a song plays.
 *
 * Version: 1.31.1
 */
package io.github.thamichele.smbcommander.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.thamichele.smbcommander.core.PlaybackTime
import io.github.thamichele.smbcommander.data.MusicState
import io.github.thamichele.smbcommander.ui.theme.Arancio
import io.github.thamichele.smbcommander.ui.theme.ArancioShape
import io.github.thamichele.smbcommander.ui.theme.ArancioType

/** The cover takes this share of the width... */
private const val COVER_WIDTH_SHARE = 0.66f
/** ...but never more than this. */
private val COVER_MAX = 280.dp
/** The note drawn when the song has no cover, as a share of the cover. */
private const val NOTE_SHARE = 0.4f
/** The step of the back and forward buttons, as in the video player: 10 s. */
private const val SEEK_STEP_MS = 10_000L
private const val SEEK_STEP_LABEL = "10 s"
/** Width kept for the number of a song in the queue. */
private val QUEUE_NUMBER_WIDTH = 28.dp

/** What the music player can do, handed over by the screen that shows it. */
class MusicPlayerActions(
    val onToggle: () -> Unit,
    val onNext: () -> Unit,
    val onPrevious: () -> Unit,
    val onSeek: (Long) -> Unit,
    val onSeekBy: (Long) -> Unit,
    val onPlayAt: (Int) -> Unit,
    val onHide: () -> Unit,
    val onClose: () -> Unit,
)

/**
 * MusicPlayerScreen() - the song playing, over the whole screen
 * @param music what the player is doing
 * @param actions what the buttons do
 *
 * Back and the arrow only hide it: the music goes on and the mini player
 * stays. The cross stops the music and closes the player.
 *
 * Context: composable; draw it over everything else.
 * Return: nothing.
 */
@Composable
fun MusicPlayerScreen(music: MusicState, actions: MusicPlayerActions) {
    BackHandler(onBack = actions.onHide)
    // drawn outside the Scaffold, which is what gives the other screens their text colour: without this the
    // titles would be black, unreadable on the dark theme
    CompositionLocalProvider(LocalContentColor provides Arancio.colors.text) {
        PlayerBody(music, actions)
    }
}

/* Private: header, then everything else in one list that scrolls on a short screen. */
@Composable
private fun PlayerBody(music: MusicState, actions: MusicPlayerActions) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Arancio.colors.background)
            .windowInsetsPadding(WindowInsets.systemBars)
            // touches stay here, they never reach the screen underneath
            .pointerInput(Unit) { detectTapGestures {} },
    ) {
        PageHeader(
            context = "Musica",
            title = music.folder.ifEmpty { "Lettore" },
            navigation = { ToolButton(AppIcons.Back, "Indietro", actions.onHide) },
        ) {
            ToolButton(AppIcons.Close, "Ferma e chiudi il lettore", actions.onClose)
        }
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(top = CONTENT_GAP, bottom = CONTENT_GAP),
        ) {
            item { Cover(music) }
            item { SongTitle(music) }
            item { MusicSeekLine(music, actions.onSeek) }
            item { MusicTransport(music, actions) }
            queue(music, actions.onPlayAt)
        }
    }
}

/* Private: the cover of the song, or a big note on the tinted ground of music files. */
@Composable
private fun Cover(music: MusicState) {
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val side = (maxWidth * COVER_WIDTH_SHARE).coerceAtMost(COVER_MAX)
        Box(
            Modifier.size(side).clip(ArancioShape.card).background(Arancio.colors.media.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center,
        ) {
            val cover = music.cover
            if (cover != null) {
                Image(cover.asImageBitmap(), contentDescription = "Copertina", contentScale = ContentScale.Crop, modifier = Modifier.size(side))
            } else {
                Icon(AppIcons.Music, contentDescription = null, tint = Arancio.colors.media, modifier = Modifier.size(side * NOTE_SHARE))
            }
        }
    }
}

/* Private: title and where the song is, centred and wrapped: never cut, whatever the size of the letters. */
@Composable
private fun SongTitle(music: MusicState) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            music.title.ifEmpty { "Musica" },
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        val where = listOf(music.subtitle, "brano ${music.index + 1} di ${music.count}").filter { it.isNotEmpty() }
        Text(
            music.error ?: where.joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = if (music.error != null) Arancio.colors.danger else Arancio.colors.textSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/*
 * Private: position, seek line, length, like the video player. While the
 * finger drags the line follows it; the song jumps once, when it lifts.
 */
@Composable
private fun MusicSeekLine(music: MusicState, onSeek: (Long) -> Unit) {
    var dragged by remember { mutableStateOf<Float?>(null) }
    val fraction = dragged ?: PlaybackTime.fraction(music.position, music.duration)
    val shownMs = if (dragged != null) PlaybackTime.positionAt(fraction, music.duration) else music.position
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        TimeLabel(PlaybackTime.format(shownMs))
        Slider(
            value = fraction,
            onValueChange = { dragged = it },
            onValueChangeFinished = {
                dragged?.let { onSeek(PlaybackTime.positionAt(it, music.duration)) }
                dragged = null
            },
            enabled = music.duration > 0,
            colors = SliderDefaults.colors(
                thumbColor = Arancio.colors.accent,
                activeTrackColor = Arancio.colors.accent,
                inactiveTrackColor = Arancio.colors.borderStrong,
                disabledThumbColor = Arancio.colors.textDisabled,
                disabledActiveTrackColor = Arancio.colors.border,
                disabledInactiveTrackColor = Arancio.colors.border,
            ),
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        TimeLabel(if (music.duration > 0) PlaybackTime.format(music.duration) else "–:––")
    }
}

/* Private: a time of the seek line, with digits all the same width so they do not dance. */
@Composable
private fun TimeLabel(text: String) {
    Text(text, style = ArancioType.data, color = Arancio.colors.textSecondary, maxLines = 1)
}

/* Private: previous, back 10 s, play or pause, forward 10 s, next: the buttons of the video player. */
@Composable
private fun MusicTransport(music: MusicState, actions: MusicPlayerActions) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolButton(AppIcons.Previous, "Brano precedente", actions.onPrevious)
        ToolButton(AppIcons.Rewind, "Indietro di 10 secondi", { actions.onSeekBy(-SEEK_STEP_MS) }, caption = SEEK_STEP_LABEL)
        Box(contentAlignment = Alignment.Center) {
            ToolButton(
                if (music.playing) AppIcons.Pause else AppIcons.Play,
                if (music.playing) "Pausa" else "Riproduci",
                actions.onToggle,
                isPrimary = true,
            )
            if (music.buffering) {
                CircularProgressIndicator(Modifier.size(toolButtonSize()), color = Arancio.colors.accent, strokeWidth = 2.dp)
            }
        }
        ToolButton(AppIcons.FastForward, "Avanti di 10 secondi", { actions.onSeekBy(SEEK_STEP_MS) }, caption = SEEK_STEP_LABEL)
        ToolButton(AppIcons.Next, "Brano successivo", actions.onNext)
    }
}

/* Private: the songs of the queue in a card; the one playing in the main colour, a tap plays another one. */
private fun LazyListScope.queue(music: MusicState, onPlayAt: (Int) -> Unit) {
    if (music.queue.size < 2) return
    item { SectionLabel("In coda", Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)) }
    itemsIndexed(music.queue) { index, title ->
        val isCurrent = index == music.index
        Row(
            Modifier
                .fillMaxWidth()
                .groupedRow(Arancio.colors, isFirst = index == 0, isLast = index == music.queue.lastIndex)
                .clickable { onPlayAt(index) }
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${index + 1}",
                style = ArancioType.data,
                color = Arancio.colors.textSecondary,
                textAlign = TextAlign.End,
                modifier = Modifier.width(QUEUE_NUMBER_WIDTH).padding(end = 10.dp),
            )
            Text(
                title.ifEmpty { "Brano ${index + 1}" },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isCurrent) FontWeight.Medium else FontWeight.Normal,
                color = if (isCurrent) Arancio.colors.accentText else Arancio.colors.text,
                modifier = Modifier.weight(1f),
            )
            if (isCurrent && music.duration > 0) TimeLabel(PlaybackTime.format(music.duration))
        }
    }
}
