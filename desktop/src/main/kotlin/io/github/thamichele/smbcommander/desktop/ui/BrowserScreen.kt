// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * BrowserScreen.kt - the main window: the folders of the user on the left, folder on the right, transfers at the bottom
 *
 * Shows what AppModel holds. The rows of the folder are in FileList.kt.
 */
package io.github.thamichele.smbcommander.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.thamichele.smbcommander.core.RemotePath
import io.github.thamichele.smbcommander.desktop.AppModel
import io.github.thamichele.smbcommander.desktop.Dialog
import io.github.thamichele.smbcommander.desktop.Listing
import io.github.thamichele.smbcommander.desktop.TransferJob
import io.github.thamichele.smbcommander.ui.AppIcons

private val SIDEBAR_WIDTH = 220.dp

/**
 * BrowserScreen() - the files of the NAS
 * @param model the app
 * @param searchFocus moves the keyboard to the search field
 * @param onUpload asks which files of the PC to upload
 * @param onDownload asks where to save the selected elements
 *
 * Return: nothing.
 */
@Composable
fun BrowserScreen(model: AppModel, searchFocus: FocusRequester, onUpload: () -> Unit, onDownload: () -> Unit) {
    Row(Modifier.fillMaxSize()) {
        Sidebar(model)
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Toolbar(model, onUpload, onDownload)
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Trail(model, Modifier.weight(1f))
                SearchField(model, searchFocus)
            }
            Column(Modifier.weight(1f)) { FileList(model, onDownload) }
            if (model.jobs.list.isNotEmpty()) JobList(model)
            MusicBar(model.media)
        }
    }
}

@Composable
private fun Sidebar(model: AppModel) {
    val p = LocalPalette.current
    Column(Modifier.width(SIDEBAR_WIDTH).fillMaxHeight().background(p.raised).padding(8.dp)) {
        Text(model.settings.host, Modifier.padding(8.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1)
        LazyColumn(Modifier.weight(1f)) {
            items(model.folders) { folder ->
                SideItem(
                    AppIcons.Folder, folder.name, isActive = folder == model.folder,
                    onRemove = { model.removeFolder(folder) },
                ) { model.openFolder(folder) }
            }
        }
        model.space?.let {
            Text(
                "${Listing.size(it.free)} liberi su ${Listing.size(it.total)}", Modifier.padding(8.dp),
                style = MaterialTheme.typography.bodySmall, color = p.textSecondary,
            )
        }
        SideItem(AppIcons.Plus, "Aggiungi cartella") { model.askFolder() }
        SideItem(AppIcons.Delete, "Cestino", onClick = model::openTrash)
        SideItem(AppIcons.Power, "Dimentica NAS") { model.dialog = Dialog.Forget }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("Tema scuro")
            Switch(model.settings.isDark, model::setDark)
        }
        VersionLabel(Modifier.padding(8.dp))
    }
}

@Composable
private fun SideItem(icon: ImageVector, label: String, isActive: Boolean = false, onRemove: (() -> Unit)? = null, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (isActive) p.selection else Color.Transparent)
            .clickable(onClick = onClick).padding(8.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = if (isActive) p.accentText else p.textSecondary)
        Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (isActive && onRemove != null) {
            IconButton(onRemove, Modifier.size(20.dp)) { Icon(AppIcons.Close, "Togli dall'elenco", Modifier.size(16.dp)) }
        }
    }
}

@Composable
private fun Toolbar(model: AppModel, onUpload: () -> Unit, onDownload: () -> Unit) {
    val hasSelection = model.selected.isNotEmpty()
    val hasShare = model.folder != null
    Row(Modifier.fillMaxWidth().padding(4.dp).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        IconButton(model::back, enabled = model.canGoBack || model.found != null) { Icon(AppIcons.Back, "Indietro") }
        IconButton(model::reload) { Icon(AppIcons.Refresh, "Aggiorna") }
        val isGrid = model.settings.isGrid
        IconButton({ model.setGrid(!isGrid) }) {
            Icon(if (isGrid) AppIcons.List else AppIcons.Grid, if (isGrid) "Vista elenco" else "Vista a blocchi")
        }
        Action(AppIcons.Upload, "Carica", hasShare, onUpload)
        Action(AppIcons.FolderPlus, "Nuova cartella", hasShare) { model.dialog = Dialog.NewFolder }
        Action(AppIcons.Download, "Scarica", hasSelection, onDownload)
        Action(AppIcons.Copy, "Copia", hasSelection) { model.copySelection(isMove = false) }
        Action(AppIcons.Move, "Taglia", hasSelection) { model.copySelection(isMove = true) }
        model.clip?.let { Action(AppIcons.Check, "Incolla qui (${it.items.size})", true, model::paste) }
        Action(AppIcons.Delete, "Elimina", hasSelection, model::discardSelection)
    }
}

@Composable
private fun Action(icon: ImageVector, label: String, isEnabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick, enabled = isEnabled) {
        Icon(icon, null, Modifier.size(18.dp))
        Text(label, Modifier.padding(start = 6.dp))
    }
}

/* The folders from the one the user added down to the one shown; each opens with a click. */
@Composable
private fun Trail(model: AppModel, modifier: Modifier) {
    val folder = model.folder
    // the empty place keeps the search field on its side
    if (folder == null) return Spacer(modifier)
    val scroll = rememberScrollState()
    LaunchedEffect(model.path, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(modifier.horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
        TextButton({ model.go(folder.path) }) { Text(folder.name) }
        var current = folder.path
        for (part in model.path.removePrefix(folder.path).split('/').filter { it.isNotEmpty() }) {
            current = RemotePath.child(current, part)
            val target = current
            Icon(AppIcons.ChevronRight, null, Modifier.size(16.dp), tint = LocalPalette.current.textSecondary)
            TextButton({ model.go(target) }) { Text(part) }
        }
    }
}

@Composable
private fun SearchField(model: AppModel, focus: FocusRequester) {
    OutlinedTextField(
        model.filter, model::search, Modifier.width(260.dp).focusRequester(focus), singleLine = true,
        placeholder = { Text("Cerca") },
        leadingIcon = { Icon(AppIcons.Search, null, Modifier.size(18.dp)) },
    )
    if (model.filter.isNotBlank() && model.found == null) {
        TextButton(model::searchBelow) { Text("Anche nelle sottocartelle") }
    }
}

@Composable
internal fun JobList(model: AppModel) {
    HorizontalDivider()
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 180.dp).background(LocalPalette.current.raised)) {
        items(model.jobs.list) { JobRow(model, it) }
    }
}

@Composable
private fun JobRow(model: AppModel, job: TransferJob) {
    val p = LocalPalette.current
    val error = job.error
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(job.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                error ?: job.detail, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = if (error != null) p.danger else p.textSecondary,
            )
            val fraction = job.fraction
            if (error == null && fraction != null) LinearProgressIndicator({ fraction }, Modifier.fillMaxWidth())
        }
        if (error != null) TextButton({ model.jobs.retry(job) }) { Text("Riprova") }
        IconButton({ model.jobs.stop(job) }) { Icon(AppIcons.Close, if (error != null) "Togli" else "Annulla") }
    }
}
