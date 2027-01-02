// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * FolderBlock.kt - a folder of the NAS in the block view: the drawing of FolderPicture with its own photos in it
 *
 * Asks FolderContents which files to show, once the folder has stayed on screen for a moment, and loads their
 * thumbnails like any other. It decides nothing about taps and names: that is the screen's job.
 *
 * Version: 1.33.0
 */
package io.github.thamichele.smbcommander.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.thamichele.smbcommander.SmbCommanderApp
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.data.Thumb
import io.github.thamichele.smbcommander.ui.theme.Arancio
import kotlinx.coroutines.delay

/* A folder flown past while scrolling never reads the NAS: it must stay this long first. */
private const val SETTLE_MS = 250L

private val SHEET_SHAPE = RoundedCornerShape(4.dp)
private val SHEET_EDGE = 1.5.dp

/**
 * FolderBlock() - a folder with the first photos or videos inside it
 * @param folder the folder
 * @param modifier its place, a square
 *
 * Context: composable; reads names and thumbnails from the NAS when they are not on the phone yet.
 * Return: nothing.
 */
@Composable
fun FolderBlock(folder: RemoteEntry, modifier: Modifier = Modifier) {
    val contents = (LocalContext.current.applicationContext as SmbCommanderApp).folderContents
    val files by produceState(contents.known(folder).orEmpty(), folder) {
        val known = contents.known(folder)
        if (known == null) delay(SETTLE_MS)
        value = known ?: contents.get(folder)
    }
    FolderPicture(Arancio.colors.folder, files.size, modifier) { i, place -> files.getOrNull(i)?.let { SheetPicture(it, place) } }
}

/* One picture in the folder; nothing at all until it is loaded, or when it cannot be. */
@Composable
private fun SheetPicture(file: RemoteEntry, place: Modifier) {
    var isLoaded by remember(file) { mutableStateOf(false) }
    AsyncImage(
        model = Thumb(file),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        onSuccess = { isLoaded = true },
        modifier = if (isLoaded) place.clip(SHEET_SHAPE).border(SHEET_EDGE, Color.White, SHEET_SHAPE) else place,
    )
}
