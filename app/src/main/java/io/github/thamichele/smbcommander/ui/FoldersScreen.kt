/*
 * FoldersScreen.kt - the start screen: only the folders the user added
 *
 * Nothing of the NAS appears on its own; adding and removing folders is AppViewModel's job.
 *
 * Version: 1.34.2
 */
package io.github.thamichele.smbcommander.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.thamichele.smbcommander.core.NasShares
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.data.OtherNas
import io.github.thamichele.smbcommander.data.SavedFolder
import io.github.thamichele.smbcommander.ui.theme.Arancio
import io.github.thamichele.smbcommander.ui.theme.ArancioShape
import io.github.thamichele.smbcommander.ui.theme.ArancioType

/* Narrowest block of the start screen: two side by side on a phone. */
private val FOLDER_TILE_MIN = 150.dp

/* The icon of a whole NAS takes this part of its block. */
private const val NAS_ICON_SHARE = 0.5f

/**
 * FoldersScreen() - the start screen: only the folders the user added, hidden shares included
 * @param vm the folders and their actions
 *
 * Nothing appears on its own.
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun FoldersScreen(vm: AppViewModel) {
    val extras by vm.extras.collectAsStateWithLifecycle()
    val folders by vm.folders.collectAsStateWithLifecycle()
    val otherNas by vm.otherNas.collectAsStateWithLifecycle()
    val host = remember { vm.savedHost() }
    val mainUser = remember { vm.savedUser() }
    val isGrid by vm.foldersGrid.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    var addingNas by remember { mutableStateOf(false) }
    var editingNas by remember { mutableStateOf<OtherNas?>(null) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            PageHeader(context = host, title = "Le mie cartelle") {
                if (folders.isNotEmpty()) {
                    ToolButton(if (isGrid) AppIcons.List else AppIcons.Grid, if (isGrid) "Vista elenco" else "Vista a blocchi", vm::toggleFoldersGrid)
                }
                if (extras.wakeOnLan) ToolButton(AppIcons.Power, "Accendi il NAS", { vm.wakeNas() })
                ToolButton(AppIcons.Delete, "Cestino", vm::openTrash)
                ToolButton(AppIcons.Settings, "Impostazioni", vm::openSettings)
            }
            if (folders.isEmpty()) {
                EmptyState(
                    icon = AppIcons.FolderPlus,
                    title = "Nessuna cartella",
                    text = "Aggiungi le cartelle del NAS che vuoi gestire da qui. Funziona anche con le cartelle " +
                        "condivise nascoste: basta scriverne il nome.",
                ) {
                    PrimaryButton(onClick = { adding = true }) {
                        Icon(AppIcons.FolderPlus, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Aggiungi una cartella")
                    }
                }
            } else {
                val card: @Composable (SavedFolder) -> Unit = { folder ->
                    // reading the list of NAS here draws the card again when a NAS is renamed
                    val nas = otherNas.find { NasShares.nasOf(folder.share) == it.id }
                    val actions = FolderActions(
                        open = { vm.openSaved(folder) },
                        remove = { vm.removeFolder(folder) },
                        editNas = nas?.takeIf { folder.isNas }?.let { { editingNas = it } },
                    )
                    val access = if (extras.showNasOnFolders && !folder.isNas) accessLine(folder, nas, host, mainUser) else null
                    if (isGrid) FolderTile(folder, folderDetail(folder, nas), access, actions)
                    else FolderCard(folder, folderDetail(folder, nas), access, actions)
                }
                FolderCollection(folders, isGrid, card)
            }
        }
        if (folders.isNotEmpty()) {
            AccentFab(AppIcons.Plus, "Aggiungi una cartella", onClick = { adding = true }, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp))
        }
    }

    if (adding) {
        AddFolderDialog(vm, onDismiss = { adding = false }, onAddNas = { adding = false; addingNas = true })
    }
    if (addingNas || editingNas != null) {
        NasDialog(vm, editingNas, onDismiss = { addingNas = false; editingNas = null })
    }
}

/* The folders of the start screen, one under the other or in blocks. */
@Composable
private fun FolderCollection(folders: List<SavedFolder>, isGrid: Boolean, card: @Composable (SavedFolder) -> Unit) {
    val padding = PaddingValues(start = 16.dp, end = 16.dp, top = CONTENT_GAP, bottom = 96.dp)
    if (isGrid) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(FOLDER_TILE_MIN),
            contentPadding = padding,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) { gridItems(folders, key = { it.fullPath }) { card(it) } }
    } else {
        LazyColumn(contentPadding = padding, verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
            items(folders, key = { it.fullPath }) { card(it) }
        }
    }
}

/* The NAS a folder is on and the user the app logs in with, for the option of the settings. */
private fun accessLine(folder: SavedFolder, nas: OtherNas?, mainHost: String, mainUser: String): String {
    val host = if (folder.onMainNas) mainHost else nas?.server?.host.orEmpty()
    val user = if (folder.onMainNas) mainUser else nas?.server?.username.orEmpty()
    return listOfNotNull(
        host.ifEmpty { null }?.let { "NAS $it" },
        user.ifEmpty { null }?.let { "utente $it" },
    ).joinToString(" · ")
}

/* Second line of a card: where the folder is, or the address of a whole other NAS; null when the name says it all. */
private fun folderDetail(folder: SavedFolder, nas: OtherNas?): String? = when {
    folder.isNas -> nas?.server?.host?.let { "NAS · $it" } ?: "NAS"
    folder.shown != folder.name -> folder.shown
    else -> null
}

/* What can be done with a folder of the start screen; [editNas] only for the folder of a whole other NAS. */
private class FolderActions(val open: () -> Unit, val remove: () -> Unit, val editNas: (() -> Unit)?)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderCard(folder: SavedFolder, detail: String?, access: String?, actions: FolderActions) {
    val c = Arancio.colors
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(ArancioShape.card)
            .background(c.surface)
            .border(1.dp, c.border, ArancioShape.card)
            .combinedClickable(onClick = actions.open, onLongClick = { menu = true })
            .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).background(c.folder.copy(alpha = 0.16f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (folder.isNas) AppIcons.Server else AppIcons.Folder, contentDescription = null, tint = c.folder, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        FolderTexts(folder, detail, access, Modifier.weight(1f))
        FolderMenu(folder, actions, menu) { menu = it }
    }
}

/* The same folder as a block: its preview, and the texts and the menu under it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderTile(folder: SavedFolder, detail: String?, access: String?, actions: FolderActions) {
    val c = Arancio.colors
    var menu by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(ArancioShape.card)
            .background(c.surface)
            .border(1.dp, c.border, ArancioShape.card)
            .combinedClickable(onClick = actions.open, onLongClick = { menu = true }),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).padding(8.dp), contentAlignment = Alignment.Center) {
            if (folder.isNas) {
                Icon(AppIcons.Server, contentDescription = null, tint = c.folder, modifier = Modifier.fillMaxSize(NAS_ICON_SHARE))
            } else {
                // no date is known here: what the preview shows is looked at again after a few minutes
                FolderBlock(RemoteEntry(folder.share, folder.path, isDirectory = true, size = 0, modified = 0), Modifier.fillMaxSize())
            }
        }
        Row(Modifier.padding(start = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FolderTexts(folder, detail, access, Modifier.weight(1f))
            FolderMenu(folder, actions, menu) { menu = it }
        }
    }
}

@Composable
private fun FolderTexts(folder: SavedFolder, detail: String?, access: String?, modifier: Modifier) {
    val c = Arancio.colors
    Column(modifier) {
        Text(folder.name, style = MaterialTheme.typography.titleSmall)
        if (detail != null) Text(detail, style = ArancioType.data, color = c.textSecondary)
        if (!access.isNullOrEmpty()) Text(access, style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
    }
}

@Composable
private fun FolderMenu(folder: SavedFolder, actions: FolderActions, isOpen: Boolean, onOpen: (Boolean) -> Unit) {
    Box {
        ToolButton(AppIcons.More, "Azioni per ${folder.name}", { onOpen(true) })
        ArancioMenu(expanded = isOpen, onDismissRequest = { onOpen(false) }) {
            actions.editNas?.let { edit ->
                ArancioMenuItem(AppIcons.Rename, "Modifica il collegamento") { onOpen(false); edit() }
            }
            ArancioMenuItem(AppIcons.Close, "Togli dall'elenco", danger = true) { onOpen(false); actions.remove() }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddFolderDialog(vm: AppViewModel, onDismiss: () -> Unit, onAddNas: () -> Unit) {
    val suggestions by vm.suggestions.collectAsStateWithLifecycle()
    val folders by vm.folders.collectAsStateWithLifecycle()
    val checking by vm.checkingFolder.collectAsStateWithLifecycle()
    val otherNas by vm.otherNas.collectAsStateWithLifecycle()
    var text by remember { mutableStateOf("") }
    // null: the main NAS
    var nasId by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(nasId) { vm.loadSuggestions(nasId) }
    val shareOf = { s: String -> if (nasId == null) s else NasShares.of(nasId!!, s) }
    val available = suggestions.filter { s -> folders.none { it.path.isEmpty() && it.share.equals(shareOf(s), ignoreCase = true) } }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Arancio.colors.surfaceRaised,
        title = { Text("Aggiungi una cartella", style = MaterialTheme.typography.titleLarge) },
        text = {
            // with the keyboard open and many shares it does not all fit
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (otherNas.isNotEmpty()) {
                    Text("Su quale NAS", style = MaterialTheme.typography.labelMedium, color = Arancio.colors.textSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("Principale", nasId == null) { nasId = null }
                        otherNas.forEach { nas -> Pill(nas.name, nasId == nas.id) { nasId = nas.id } }
                    }
                }
                Text(
                    "Nome della cartella condivisa, anche nascosta, eventualmente seguito da una sottocartella.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Arancio.colors.textSecondary,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    placeholder = { Text("es. Multimedia/Foto") },
                    shape = ArancioShape.control,
                    colors = arancioFieldColors(),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                if (available.isNotEmpty()) {
                    Text(
                        "Condivise visibili sul NAS",
                        style = MaterialTheme.typography.labelMedium,
                        color = Arancio.colors.textSecondary,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        available.forEach { share -> Pill(share, text.trim() == share) { text = share } }
                    }
                }
                GhostButton(onClick = onAddNas) {
                    Icon(AppIcons.Server, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Collega un altro NAS")
                }
            }
        },
        confirmButton = {
            PrimaryButton(
                onClick = { vm.addFolder(text, nasId, onAdded = onDismiss) },
                enabled = text.isNotBlank() && !checking,
            ) {
                if (checking) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Arancio.colors.onAccent)
                } else {
                    Text("Aggiungi")
                }
            }
        },
        dismissButton = { GhostButton(onClick = onDismiss) { Text("Annulla") } },
    )
}
