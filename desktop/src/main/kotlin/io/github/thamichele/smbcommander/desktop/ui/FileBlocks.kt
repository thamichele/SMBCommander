// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * FileBlocks.kt - a folder shown in blocks: photos, videos that show their frames in turn, folders with what they hold
 *
 * Same elements, clicks and menu as the rows of FileList.kt. Asks Thumbnails for the small copies, and only for what
 * stays on screen; it never reads the NAS itself.
 */
package io.github.thamichele.smbcommander.desktop.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.decodeToImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.core.VideoFramePlan
import io.github.thamichele.smbcommander.desktop.AppModel
import io.github.thamichele.smbcommander.desktop.data.Thumbnails
import io.github.thamichele.smbcommander.ui.AppIcons
import io.github.thamichele.smbcommander.ui.FolderPicture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.abs

private val BLOCK_MIN = 140.dp
private val BLOCK_SHAPE = RoundedCornerShape(12.dp)
private val SHEET_SHAPE = RoundedCornerShape(4.dp)
private const val ICON_SHARE = 0.34f
private const val ICON_GROUND_ALPHA = 0.12f

/* What is flown past while scrolling never reads the NAS: it must stay this long first. */
private const val SETTLE_MS = 200L
private const val VIDEO_SETTLE_MS = 600L
private const val FADE_MS = 250

/**
 * FileBlocks() - the folder shown, in blocks
 * @param model the app
 * @param rows its elements, in order
 * @param onDownload asks where to save the selected elements
 *
 * Return: nothing.
 */
@Composable
fun FileBlocks(model: AppModel, rows: List<RemoteEntry>, onDownload: () -> Unit) {
    val state = rememberLazyGridState()
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            GridCells.Adaptive(BLOCK_MIN), Modifier.fillMaxSize(), state, PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(rows, key = { it.path }) { entry -> EntryArea(model, entry, onDownload) { Block(model, entry) } }
        }
        VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
private fun Block(model: AppModel, entry: RemoteEntry) {
    val ground = if (entry.path in model.selected) LocalPalette.current.selection else Color.Transparent
    Column(
        Modifier.fillMaxWidth().clip(BLOCK_SHAPE).background(ground).entryClicks(model, entry).padding(6.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val thumbnails = model.thumbnails
            when {
                entry.isDirectory -> FolderBlock(thumbnails, entry)
                thumbnails != null && Thumbnails.hasPicture(entry) -> PictureBlock(thumbnails, entry)
                else -> IconBlock(entry)
            }
        }
        Text(
            entry.name, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, minLines = 2, maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun IconBlock(entry: RemoteEntry) {
    val (icon, color) = iconOf(entry, LocalPalette.current)
    Box(Modifier.fillMaxSize().background(color.copy(alpha = ICON_GROUND_ALPHA), BLOCK_SHAPE), Alignment.Center) {
        Icon(icon, null, Modifier.fillMaxSize(ICON_SHARE), tint = color)
    }
}

/* A photo, or a video with its frames in turn; the icon until there is something to show. */
@Composable
private fun PictureBlock(thumbnails: Thumbnails, entry: RemoteEntry) {
    val picture = rememberPicture(thumbnails, entry)
    if (picture == null) return IconBlock(entry)
    Image(picture, null, Modifier.fillMaxSize().clip(BLOCK_SHAPE), contentScale = ContentScale.Crop)
    if (!Thumbnails.isVideo(entry)) return
    VideoCycle(thumbnails, entry)
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Box(Modifier.size(32.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape), Alignment.Center) {
            Icon(AppIcons.Play, null, Modifier.size(18.dp), tint = Color.White)
        }
    }
}

/* The frames of a video over its still, one a second, while the window is the one in use. */
@Composable
private fun VideoCycle(thumbnails: Thumbnails, video: RemoteEntry) {
    val window = LocalWindowInfo.current
    var shown by remember(video) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(thumbnails, video) {
        delay(VIDEO_SETTLE_MS)
        val frames = thumbnails.frames(video)
        if (frames.size < 2) return@LaunchedEffect
        // previews side by side do not change all at the same instant
        delay(abs(video.path.hashCode().toLong()) % VideoFramePlan.SHOW_MS)
        var next = 0
        snapshotFlow { window.isWindowFocused }.collectLatest { isFocused ->
            while (isFocused) {
                // a frame dropped from the cache meanwhile is only skipped
                load(frames[next])?.let { shown = it }
                next = (next + 1) % frames.size
                delay(VideoFramePlan.SHOW_MS)
            }
        }
    }
    Crossfade(shown, Modifier.fillMaxSize().clip(BLOCK_SHAPE), tween(FADE_MS)) { frame ->
        if (frame != null) Image(frame, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun FolderBlock(thumbnails: Thumbnails?, folder: RemoteEntry) {
    val files by produceState(thumbnails?.knownInside(folder).orEmpty(), thumbnails, folder) {
        if (thumbnails == null) return@produceState
        if (thumbnails.knownInside(folder) == null) delay(SETTLE_MS)
        value = thumbnails.inside(folder)
    }
    FolderPicture(LocalPalette.current.accent, files.size, Modifier.fillMaxSize()) { i, place ->
        val picture = files.getOrNull(i)?.let { rememberPicture(thumbnails ?: return@let null, it) }
        if (picture != null) {
            Image(picture, null, place.clip(SHEET_SHAPE).border(1.5.dp, Color.White, SHEET_SHAPE), contentScale = ContentScale.Crop)
        }
    }
}

/* The small copy of a file, or null while it is being made and when there is none. */
@Composable
private fun rememberPicture(thumbnails: Thumbnails, entry: RemoteEntry): ImageBitmap? {
    // key(): without it another file in the same place would keep the picture of the one before
    val picture = key(thumbnails, entry) {
        produceState(Recent[entry]) {
            if (value != null) return@produceState
            val file = thumbnails.cached(entry) ?: run {
                delay(SETTLE_MS)
                thumbnails.picture(entry)
            }
            value = file?.let { load(it) }?.also { Recent[entry] = it }
        }
    }
    return picture.value
}

/* A file the cache dropped a moment ago is the same as one never made; a broken one goes, to be made again. */
private suspend fun load(file: File): ImageBitmap? = withContext(Dispatchers.IO) {
    try {
        file.readBytes().decodeToImageBitmap()
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        file.delete()
        null
    }
}

/* The pictures seen last, kept in memory so that scrolling back shows them at once. Main thread only. */
private object Recent {
    /* About half a megabyte each. */
    private const val MAX = 150
    private val pictures = object : LinkedHashMap<RemoteEntry, ImageBitmap>(MAX, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<RemoteEntry, ImageBitmap>) = size > MAX
    }

    operator fun get(entry: RemoteEntry): ImageBitmap? = pictures[entry]
    operator fun set(entry: RemoteEntry, picture: ImageBitmap) {
        pictures[entry] = picture
    }
}
