/*
 * BackupScreen.kt - the Backup page of the settings and its options
 *
 * Draws the switch, the destination folder, the free space, the albums and "Libera spazio"; the state and every action
 * are BackupViewModel's.
 *
 * Version: 1.34.2
 */
package io.github.thamichele.smbcommander.backup

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import io.github.thamichele.smbcommander.ui.CONTENT_GAP
import android.app.Activity
import android.os.Build
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.thamichele.smbcommander.data.SavedFolder
import io.github.thamichele.smbcommander.ui.AppIcons
import io.github.thamichele.smbcommander.ui.ArancioProgress
import io.github.thamichele.smbcommander.ui.DangerButton
import io.github.thamichele.smbcommander.ui.GhostButton
import io.github.thamichele.smbcommander.ui.Notice
import io.github.thamichele.smbcommander.ui.NoticeKind
import io.github.thamichele.smbcommander.ui.PageHeader
import io.github.thamichele.smbcommander.ui.PrimaryButton
import io.github.thamichele.smbcommander.ui.SecondaryButton
import io.github.thamichele.smbcommander.ui.SectionLabel
import io.github.thamichele.smbcommander.ui.ToolButton
import io.github.thamichele.smbcommander.ui.arancioSwitchColors
import io.github.thamichele.smbcommander.ui.theme.Arancio
import io.github.thamichele.smbcommander.ui.theme.ArancioShape
import io.github.thamichele.smbcommander.ui.theme.ArancioType

/** Room between the cards of the page. */
private val CARD_GAP = 12.dp

/**
 * BackupScreen() - the "Backup" page of the settings: on or off, where to, free space, which albums
 * @param onBack back to the list of the settings
 * @param vm the settings and the state of the backup
 *
 * The switches of the backup are in [BackupOptions], on the "Opzioni" page.
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun BackupScreen(onBack: () -> Unit, vm: BackupViewModel = viewModel()) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val albums by vm.albums.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val savedCount by vm.savedCount.collectAsStateWithLifecycle()
    var permitted by remember { mutableStateOf(PhotoBackupWorker.hasMediaPermission(context)) }
    var choosingFolder by remember { mutableStateOf(false) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permitted = PhotoBackupWorker.hasMediaPermission(context)
        vm.loadAlbums()
    }
    LaunchedEffect(permitted) { if (permitted) vm.loadAlbums() }
    val freeSpace by vm.freeSpace.collectAsStateWithLifecycle()
    var confirmFree by remember { mutableStateOf(false) }
    val deleteFromPhone = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        vm.onDeleteResult(it.resultCode == Activity.RESULT_OK)
    }
    // more than one batch: the next system dialog follows the confirmed one
    val launchDelete = {
        vm.deleteRequest()?.let { deleteFromPhone.launch(IntentSenderRequest.Builder(it).build()) }
    }
    LaunchedEffect(freeSpace) {
        val f = freeSpace
        if (f is FreeSpace.Ready && f.continuing) launchDelete()
    }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(CARD_GAP),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Column {
                PageHeader(
                    context = "Impostazioni",
                    title = "Backup foto",
                    navigation = { ToolButton(AppIcons.Back, "Indietro", onBack) },
                )
                // the header scrolls with the cards: with the gap between items the first card stands CONTENT_GAP under it
                Spacer(Modifier.height(CONTENT_GAP - CARD_GAP))
            }
        }

        if (!permitted) {
            item { PermissionCard { askPermission.launch(PhotoBackupWorker.mediaPermissions()) } }
            return@LazyColumn
        }

        item { AutoBackupCard(settings, status, savedCount, progress, vm) }
        item { DestinationCard(settings.destination) { choosingFolder = true } }

        if (settings.destination != null) {
            item { FreeSpaceCard(freeSpace, onCheck = vm::checkFreeSpace, onFree = { confirmFree = true }, onClose = vm::resetFreeSpace) }
        }

        item { SectionTitle("Album da salvare") }
        item { AlbumsCard(albums, settings.albums, vm::toggleAlbum) }

        item { BackupFooter() }
    }

    if (confirmFree) {
        FreePhoneDialog(freeSpace as? FreeSpace.Ready, onDismiss = { confirmFree = false }) {
            confirmFree = false
            launchDelete()
        }
    }

    if (choosingFolder) {
        FolderChooser(
            folders = vm.folders.filter { it.onMainNas },
            selected = settings.destination,
            onDismiss = { choosingFolder = false },
            onChoose = {
                choosingFolder = false
                vm.setDestination(it)
            },
        )
    }
}

/* When the backup runs, and that nothing leaves the phone unless asked. */
@Composable
private fun BackupFooter() {
    Text(
        "Il backup parte da solo ogni ora quando sei sul Wi-Fi di casa e il NAS risponde. " +
            "Le foto vengono cancellate dal telefono solo se lo chiedi tu con «Libera spazio».",
        style = MaterialTheme.typography.bodySmall,
        color = Arancio.colors.textSecondary,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

/* Without the permission to read the gallery the page only asks for it. */
@Composable
private fun PermissionCard(onAsk: () -> Unit) {
    Card {
        Text("Per salvare le foto serve il permesso di leggere la galleria.", style = MaterialTheme.typography.bodyLarge)
        PrimaryButton(onClick = onAsk) { Text("Consenti l'accesso alle foto") }
    }
}

/* The switch of the automatic backup, with how the last run went and the one under way. */
@Composable
private fun AutoBackupCard(
    settings: BackupSettings,
    status: BackupStatus,
    savedCount: Int,
    progress: BackupProgress,
    vm: BackupViewModel,
) {
    val c = Arancio.colors
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Backup automatico", style = MaterialTheme.typography.titleMedium)
                Text(statusLine(settings, status, savedCount), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
            Switch(
                checked = settings.enabled,
                onCheckedChange = vm::setEnabled,
                enabled = settings.destination != null && settings.albums.isNotEmpty(),
                colors = arancioSwitchColors(),
            )
        }
        if (progress.running) {
            Text(
                if (progress.total > 0) "In corso: ${progress.done} di ${progress.total}" else "In corso…",
                style = MaterialTheme.typography.labelMedium,
                color = c.accentText,
            )
            ArancioProgress(if (progress.total > 0) progress.done.toFloat() / progress.total else null)
        } else if (settings.enabled) {
            SecondaryButton(onClick = { vm.runNow() }) { Text("Esegui ora") }
        }
        status.lastError?.let { Notice(NoticeKind.Error, "Ultimo backup non riuscito", it) }
    }
}

/* The folder of the NAS the photos go to; a tap chooses another. */
@Composable
private fun DestinationCard(destination: SavedFolder?, onClick: () -> Unit) {
    val c = Arancio.colors
    Card(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(AppIcons.Folder, contentDescription = null, tint = c.folder, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Cartella sul NAS", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                Text(
                    destination?.fullPath ?: "Scegli dove salvare le foto",
                    style = if (destination == null) MaterialTheme.typography.titleSmall else ArancioType.code,
                    color = if (destination == null) c.accentText else c.text,
                )
            }
            Icon(AppIcons.ChevronRight, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(20.dp))
        }
    }
}

/* The albums of the phone, each with a check when the backup saves it. */
@Composable
private fun AlbumsCard(albums: List<Album>, chosen: Set<String>, onToggle: (String) -> Unit) {
    val c = Arancio.colors
    if (albums.isEmpty()) {
        Text(
            "Nessun album trovato sul telefono.",
            style = MaterialTheme.typography.bodyLarge,
            color = c.textSecondary,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        return
    }
    Card(padding = PaddingValues(vertical = 4.dp), spacing = 0.dp) {
        albums.forEachIndexed { i, album ->
            if (i > 0) Divider()
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onToggle(album.id) }
                    .padding(start = 4.dp, end = 16.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = album.id in chosen,
                    onCheckedChange = { onToggle(album.id) },
                    colors = CheckboxDefaults.colors(checkedColor = c.accent, checkmarkColor = c.onAccent, uncheckedColor = c.borderStrong),
                )
                Spacer(Modifier.width(4.dp))
                Text(album.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text("${album.count}", style = ArancioType.data, color = c.textSecondary)
            }
        }
    }
}

/* Asks before the photos already on the NAS leave the phone; Android asks once more after it. */
@Composable
private fun FreePhoneDialog(ready: FreeSpace.Ready?, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Arancio.colors.surfaceRaised,
        title = { Text("Eliminare dal telefono?", style = MaterialTheme.typography.titleLarge) },
        text = {
            Text(
                "${ready?.items?.size ?: 0} foto e video (${formatSize(ready?.bytes ?: 0)}) verranno eliminati dal " +
                    "telefono. Sul NAS restano, e li vedi nella Galleria. Android ti chiederà un'ultima conferma.",
                style = MaterialTheme.typography.bodyLarge,
            )
        },
        confirmButton = { DangerButton(onClick = onConfirm) { Text("Elimina dal telefono") } },
        dismissButton = { GhostButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

/**
 * BackupOptions() - the switches of the backup, for the "Opzioni" page of the settings
 * @param vm the settings of the backup
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun BackupOptions(vm: BackupViewModel = viewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    Card(padding = PaddingValues(vertical = 4.dp), spacing = 0.dp, margin = 0.dp) {
        Option("Includi i video", "I video occupano molto spazio sul NAS", settings.includeVideos, vm::setIncludeVideos)
        Divider()
        Option("Dividi per anno e mese", "Per esempio 2026/10", settings.byMonth, vm::setByMonth)
        Divider()
        Option("Solo quando è in carica", "Il backup aspetta che il telefono sia collegato", settings.chargingOnly, vm::setChargingOnly)
        Divider()
        Option(
            "Notifica dello stato",
            "Foto ancora da salvare, ultimo backup ed eventuali errori",
            settings.statusNotification,
            vm::setStatusNotification,
        )
    }
}

@Composable
private fun FreeSpaceCard(state: FreeSpace, onCheck: () -> Unit, onFree: () -> Unit, onClose: () -> Unit) {
    val c = Arancio.colors
    Card {
        Text("Libera spazio sul telefono", style = MaterialTheme.typography.titleMedium)
        when (state) {
            FreeSpace.Idle -> {
                Text(
                    "Elimina dal telefono le foto già salvate dal backup: quelle caricate e verificate dall'app (anche se " +
                        "poi le hai cancellate dal NAS) e quelle che sul NAS hanno una copia identica (stessa " +
                        "dimensione e stessa impronta SHA-256).",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary,
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    SecondaryButton(onClick = onCheck) { Text("Controlla") }
                } else {
                    Text("Serve Android 11 o successivo.", style = MaterialTheme.typography.bodySmall, color = c.danger)
                }
            }
            is FreeSpace.Checking -> {
                Text(
                    if (state.total > 0) "Controllo ${state.done} di ${state.total}…" else "Preparazione…",
                    style = MaterialTheme.typography.labelMedium,
                    color = c.accentText,
                )
                ArancioProgress(if (state.total > 0) state.done.toFloat() / state.total else null)
                GhostButton(onClick = onClose) { Text("Annulla") }
            }
            is FreeSpace.Ready -> if (state.items.isEmpty()) {
                Text(
                    "Nessuna foto da eliminare: quelle sul telefono non sono ancora state salvate dal backup, o sono già " +
                        "state tolte.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary,
                )
                GhostButton(onClick = onClose) { Text("Chiudi") }
            } else {
                Text(formatSize(state.bytes), style = ArancioType.figure, color = c.text)
                Text(
                    "da liberare: ${state.items.size} foto e video sono già stati salvati dal backup.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.textSecondary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DangerButton(
                        onClick = onFree,
                    ) { Text("Elimina dal telefono") }
                    GhostButton(onClick = onClose) { Text("Annulla") }
                }
            }
            is FreeSpace.Freed -> {
                Notice(NoticeKind.Success, "Liberati ${formatSize(state.bytes)}", "Eliminati ${state.count} file dal telefono.")
                GhostButton(onClick = onClose) { Text("Chiudi") }
            }
            is FreeSpace.Failed -> {
                Notice(NoticeKind.Error, state.message)
                SecondaryButton(onClick = onCheck) { Text("Riprova") }
            }
        }
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
    else -> "%.0f KB".format(bytes / 1024.0)
}

private fun statusLine(settings: BackupSettings, status: BackupStatus, saved: Int): String = when {
    settings.destination == null -> "Scegli prima la cartella sul NAS"
    settings.albums.isEmpty() -> "Scegli almeno un album"
    !settings.enabled -> "Disattivato"
    status.lastRun == 0L -> "Attivo · in attesa del primo backup"
    else -> "Attivo · ultimo controllo " +
        DateUtils.getRelativeTimeSpanString(status.lastRun, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS) +
        " · $saved salvati"
}

@Composable
private fun Card(
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(16.dp),
    spacing: Dp = 12.dp,
    margin: Dp = 16.dp,
    content: @Composable () -> Unit,
) {
    val c = Arancio.colors
    Column(
        Modifier
            .padding(horizontal = margin)
            .fillMaxWidth()
            .clip(ArancioShape.card)
            .background(c.surface)
            .border(1.dp, c.border, ArancioShape.card)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(spacing),
    ) { content() }
}

@Composable
private fun Divider() {
    Box(Modifier.fillMaxWidth().padding(start = 16.dp).height(1.dp).background(Arancio.colors.border))
}

@Composable
private fun SectionTitle(text: String) {
    SectionLabel(text, Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 2.dp))
}

@Composable
private fun Option(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = Arancio.colors
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = arancioSwitchColors(),
        )
    }
}

/** Picks the destination among "Le mie cartelle"; a new one is added there first. */
@Composable
private fun FolderChooser(
    folders: List<SavedFolder>,
    selected: SavedFolder?,
    onDismiss: () -> Unit,
    onChoose: (SavedFolder) -> Unit,
) {
    var choice by remember { mutableStateOf(selected) }
    val c = Arancio.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surfaceRaised,
        title = { Text("Dove salvare le foto", style = MaterialTheme.typography.titleLarge) },
        text = {
            if (folders.isEmpty()) {
                Text(
                    "Aggiungi prima una cartella in «Le mie cartelle», per esempio una sottocartella «Foto telefono».",
                    style = MaterialTheme.typography.bodyLarge,
                )
            } else {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    folders.forEach { f ->
                        Row(
                            Modifier.fillMaxWidth().clickable { choice = f }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = choice == f,
                                onClick = { choice = f },
                                colors = RadioButtonDefaults.colors(selectedColor = c.accent, unselectedColor = c.borderStrong),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(f.shown, style = ArancioType.code)
                        }
                    }
                }
            }
        },
        confirmButton = {
            PrimaryButton(
                onClick = { choice?.let(onChoose) },
                enabled = choice != null,
            ) { Text("Usa questa cartella") }
        },
        dismissButton = { GhostButton(onClick = onDismiss) { Text("Annulla") } },
    )
}
