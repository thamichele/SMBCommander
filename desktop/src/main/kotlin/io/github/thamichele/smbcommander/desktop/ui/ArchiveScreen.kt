// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * ArchiveScreen.kt - inside a ZIP of the NAS, folder by folder
 *
 * Shows what ArchiveBrowser holds. Opening and extracting are done by AppModel.
 */
package io.github.thamichele.smbcommander.desktop.ui

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.core.ZipArchive
import io.github.thamichele.smbcommander.desktop.AppModel
import io.github.thamichele.smbcommander.desktop.Listing
import io.github.thamichele.smbcommander.ui.AppIcons

/**
 * ArchiveScreen() - the archive open, over the files
 * @param model the app
 *
 * Return: nothing.
 */
@Composable
fun ArchiveScreen(model: AppModel) {
    val archive = model.archive
    val entry = archive.entry ?: return
    Surface(Modifier.fillMaxSize()) {
        Column {
            Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                IconButton(archive::up) { Icon(AppIcons.Back, "Indietro") }
                Text(
                    (listOf(entry.name) + archive.dir.split('/').filter { it.isNotEmpty() }).joinToString(" / "),
                    Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                TextButton({ model.extractFromArchive(null) }, enabled = archive.items.isNotEmpty()) { Text("Estrai tutto sul NAS") }
                IconButton(archive::close) { Icon(AppIcons.Close, "Chiudi l'archivio") }
            }
            HorizontalDivider()
            val items = archive.items
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                when {
                    archive.error != null -> Text(archive.error.orEmpty(), color = LocalPalette.current.danger)
                    archive.isLoading -> CircularProgressIndicator()
                    items.isEmpty() -> Text("Archivio vuoto", color = LocalPalette.current.textSecondary)
                    else -> LazyColumn(Modifier.fillMaxSize()) {
                        items(items, key = { it.path }) { ItemRow(model, entry.share, it) }
                    }
                }
            }
            if (model.jobs.list.isNotEmpty()) JobList(model)
        }
    }
}

/* A double click opens, as in the list of the files. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ItemRow(model: AppModel, share: String, item: ZipArchive.Entry) {
    val p = LocalPalette.current
    val open = { if (item.isDirectory) model.archive.show(item.path) else model.openFromArchive(item) }
    ContextMenuArea({
        listOf(ContextMenuItem("Apri", open), ContextMenuItem("Estrai nella cartella del NAS") { model.extractFromArchive(item) })
    }) {
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = {}, onDoubleClick = open).padding(horizontal = 16.dp, vertical = 7.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            val (icon, color) = iconOf(RemoteEntry(share, item.path, item.isDirectory, item.size, item.modified), p)
            Icon(icon, null, Modifier.size(22.dp), tint = color)
            Text(item.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val detail = if (item.isDirectory) "" else if (item.encrypted) "Protetto da password" else Listing.size(item.size)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
        }
    }
}
