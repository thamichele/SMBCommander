// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * FileList.kt - the rows of a folder, with mouse, right-click menu and files dropped from other windows
 *
 * The same folder in blocks is in FileBlocks.kt, which takes clicks, menu and icons from here.
 * Shows what AppModel holds and sends every action back to it.
 */
package io.github.thamichele.smbcommander.desktop.ui

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.core.RemotePath
import io.github.thamichele.smbcommander.desktop.AppModel
import io.github.thamichele.smbcommander.desktop.Dialog
import io.github.thamichele.smbcommander.desktop.Listing
import io.github.thamichele.smbcommander.desktop.SortBy
import io.github.thamichele.smbcommander.desktop.data.Thumbnails
import io.github.thamichele.smbcommander.ui.AppIcons
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val DOUBLE_CLICK_MS = 400L
private val SIZE_WIDTH = 100.dp
private val DATE_WIDTH = 150.dp
private val DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")

private val IMAGES = setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "bmp", "tif", "tiff", "svg")
private val SOUNDS = setOf("mp3", "flac", "ogg", "opus", "wav", "m4a", "aac")
private val ARCHIVES = setOf("zip", "7z", "rar", "gz", "xz", "zst", "tar", "bz2")
private val DOCUMENTS = setOf("pdf", "doc", "docx", "odt", "txt", "md", "xls", "xlsx", "ods", "csv", "ppt", "pptx", "odp")

/**
 * FileList() - the folder shown, or the results of a search
 * @param model the app
 * @param onDownload asks where to save the selected elements
 *
 * Return: nothing.
 */
@Composable
fun FileList(model: AppModel, onDownload: () -> Unit) {
    val rows = model.rows
    Column(Modifier.fillMaxSize().fileDrop(model)) {
        ColumnHeaders(model)
        HorizontalDivider()
        Box(Modifier.fillMaxSize()) {
            val error = model.loadError
            when {
                model.folder == null -> Message("Aggiungi le cartelle del NAS che vuoi gestire da qui. Si vedono solo quelle.") {
                    TextButton(model::askFolder) { Text("Aggiungi una cartella") }
                }
                error != null -> Message(error) { TextButton(model::reload) { Text("Riprova") } }
                rows.isEmpty() && !model.isLoading -> Message(
                    if (model.filter.isBlank()) "Cartella vuota. Trascina qui dei file per caricarli." else "Nessun risultato"
                )
                // the results of a search say in which folder they are: only the rows have room for it
                model.settings.isGrid && model.found == null -> FileBlocks(model, rows, onDownload)
                else -> Rows(model, rows, onDownload)
            }
            if (model.isLoading) CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
    }
}

@Composable
private fun Rows(model: AppModel, rows: List<RemoteEntry>, onDownload: () -> Unit) {
    val state = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state) {
            items(rows, key = { it.path }) { entry -> EntryArea(model, entry, onDownload) { FileRow(model, entry) } }
        }
        VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

/**
 * EntryArea() - the right-click menu around an element, which selects it as a click does
 * @param model the app
 * @param entry the element
 * @param onDownload asks where to save the selected elements
 * @param content the row or block
 *
 * Return: nothing.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EntryArea(model: AppModel, entry: RemoteEntry, onDownload: () -> Unit, content: @Composable () -> Unit) {
    ContextMenuArea(items = {
        if (entry.path !in model.selected) model.click(entry, isCtrl = false, isShift = false)
        menuOf(model, entry, onDownload)
    }, content = content)
}

private fun menuOf(model: AppModel, entry: RemoteEntry, onDownload: () -> Unit): List<ContextMenuItem> = listOfNotNull(
    ContextMenuItem("Apri") { model.open(entry) },
    ContextMenuItem("Apri con app di sistema") { model.openOutside(entry) }
        .takeIf { !entry.isDirectory && model.selected.size == 1 },
    ContextMenuItem("Scarica…", onDownload),
    ContextMenuItem("Copia") { model.copySelection(isMove = false) },
    ContextMenuItem("Taglia") { model.copySelection(isMove = true) },
    ContextMenuItem("Rinomina…") { model.dialog = Dialog.Rename(entry) }.takeIf { model.selected.size == 1 },
    ContextMenuItem("Sposta nel cestino", model::discardSelection),
)

@Composable
private fun ColumnHeaders(model: AppModel) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Header(model, "Nome", SortBy.Name, Modifier.weight(1f))
        Header(model, "Dimensione", SortBy.Size, Modifier.width(SIZE_WIDTH))
        Header(model, "Modificato", SortBy.Modified, Modifier.width(DATE_WIDTH))
    }
}

@Composable
private fun Header(model: AppModel, label: String, column: SortBy, modifier: Modifier) {
    val sorting = model.sorting
    val arrow = if (sorting.by != column) "" else if (sorting.isDescending) " ↓" else " ↑"
    Text(
        label + arrow, modifier.clickable { model.sortBy(column) },
        style = MaterialTheme.typography.labelMedium, color = LocalPalette.current.textSecondary,
    )
}

/**
 * entryClicks() - selects an element at the first click and opens it at the second
 * @param model the app
 * @param entry the element
 *
 * Return: the modifier with the clicks added.
 */
@Composable
internal fun Modifier.entryClicks(model: AppModel, entry: RemoteEntry): Modifier {
    val keys = rememberUpdatedState(LocalWindowInfo.current.keyboardModifiers)
    // the selection answers at the first click, without waiting to see whether a second one comes
    val lastClick = remember { longArrayOf(0) }
    val onClick = {
        val now = System.currentTimeMillis()
        val isPlain = !keys.value.isCtrlPressed && !keys.value.isShiftPressed
        val isDouble = isPlain && now - lastClick[0] < DOUBLE_CLICK_MS
        lastClick[0] = if (isDouble) 0 else now
        if (isDouble) model.open(entry) else model.click(entry, keys.value.isCtrlPressed, keys.value.isShiftPressed)
    }
    return clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick)
}

@Composable
private fun FileRow(model: AppModel, entry: RemoteEntry) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(10.dp))
            .background(if (entry.path in model.selected) p.selection else Color.Transparent)
            .entryClicks(model, entry)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        val (icon, color) = iconOf(entry, p)
        Icon(icon, null, Modifier.size(22.dp), tint = color)
        Column(Modifier.weight(1f)) {
            Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (model.found != null) {
                Text(
                    "/" + RemotePath.parent(entry.path), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = p.textSecondary,
                )
            }
        }
        val small = MaterialTheme.typography.bodySmall
        Text(if (entry.isDirectory) "" else Listing.size(entry.size), Modifier.width(SIZE_WIDTH - 12.dp), p.textSecondary, style = small)
        Text(dateOf(entry.modified), Modifier.width(DATE_WIDTH), p.textSecondary, style = small)
    }
}

private fun dateOf(millis: Long): String = DATE_FORMAT.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

internal fun iconOf(entry: RemoteEntry, p: Palette): Pair<ImageVector, Color> = when {
    entry.isDirectory -> AppIcons.Folder to p.accent
    entry.extension in IMAGES -> AppIcons.Image to p.image
    entry.extension in Thumbnails.VIDEOS -> AppIcons.Video to p.media
    entry.extension in SOUNDS -> AppIcons.Music to p.media
    entry.extension in ARCHIVES -> AppIcons.Archive to p.textSecondary
    entry.extension in DOCUMENTS -> AppIcons.Document to p.document
    else -> AppIcons.File to p.textSecondary
}

@Composable
private fun Message(text: String, action: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        Text(text, Modifier.widthIn(max = 520.dp), color = LocalPalette.current.textSecondary, textAlign = TextAlign.Center)
        action()
    }
}

/* Files dropped from another window are uploaded into the folder shown. */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
private fun Modifier.fileDrop(model: AppModel): Modifier {
    val target = remember(model) {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val files = try {
                    event.awtTransferable.getTransferData(DataFlavor.javaFileListFlavor) as? List<*>
                } catch (_: IOException) {
                    // the other window took the files back, or closed
                    return false
                } catch (_: UnsupportedFlavorException) {
                    return false
                }
                model.upload(files.orEmpty().filterIsInstance<File>())
                return true
            }
        }
    }
    return dragAndDropTarget({ it.awtTransferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor) }, target)
}
