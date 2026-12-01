/*
 * ShareScreen.kt - the screen of Salva sul NAS: choose the folder, then upload
 *
 * Draws only; the folder list and the upload are ShareViewModel's.
 *
 * Version: 1.30.0
 */
package io.github.thamichele.smbcommander.share

import io.github.thamichele.smbcommander.ui.CONTENT_GAP
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.thamichele.smbcommander.data.SavedFolder
import io.github.thamichele.smbcommander.ui.AppIcons
import io.github.thamichele.smbcommander.ui.ArancioProgress
import io.github.thamichele.smbcommander.ui.EmptyState
import io.github.thamichele.smbcommander.ui.Notice
import io.github.thamichele.smbcommander.ui.NoticeKind
import io.github.thamichele.smbcommander.ui.PageHeader
import io.github.thamichele.smbcommander.ui.PrimaryButton
import io.github.thamichele.smbcommander.ui.SkeletonList
import io.github.thamichele.smbcommander.ui.ToolButton
import io.github.thamichele.smbcommander.ui.theme.Arancio
import io.github.thamichele.smbcommander.ui.theme.ArancioType

/**
 * ShareScreen() - Salva sul NAS: choose the folder, then upload what was shared
 * @param vm the folders and the upload
 * @param onDone called with the message to show when the upload ended
 * @param onCancel called when the user gives up
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun ShareScreen(vm: ShareViewModel, onDone: (String) -> Unit, onCancel: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val c = Arancio.colors
    BackHandler { if (!vm.up()) onCancel() }

    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding().navigationBarsPadding()) {
        val folder = state.folder
        val what = if (vm.count == 1) "1 file" else "${vm.count} file"
        PageHeader(
            context = if (folder == null) "Salva sul NAS · $what" else folder.shown,
            title = folder?.name ?: "Dove salvare?",
            navigation = { ToolButton(AppIcons.Back, "Indietro", { if (!vm.up()) onCancel() }) },
        )
        when {
            !vm.configured -> Message("Apri prima SMBCommander e collega il NAS.")
            vm.count == 0 -> Message("Non c'è nulla da salvare in quello che hai condiviso.")
            folder == null -> {
                val folders = vm.folders
                if (folders.isEmpty()) {
                    Message("Aggiungi prima una cartella in «Le mie cartelle» dell'app.")
                } else {
                    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = CONTENT_GAP)) {
                        items(folders, key = { it.fullPath }) { f -> FolderRow(f.name, f.shown) { vm.open(f) } }
                    }
                }
            }
            else -> {
                Box(Modifier.weight(1f)) {
                    when {
                        state.loading -> SkeletonList(rows = 6)
                        else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = CONTENT_GAP)) {
                            // the shares listed by another NAS all have an empty path: the share is part of the key
                            items(state.subfolders, key = { it.share + "/" + it.path }) { sub ->
                                FolderRow(sub.name, null) { vm.open(SavedFolder(sub.share, sub.path)) }
                            }
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(c.nav)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    state.error?.let { Notice(NoticeKind.Error, it) }
                    val progress = state.progress
                    if (progress != null) {
                        Text(progress, style = MaterialTheme.typography.titleSmall)
                        ArancioProgress(state.fraction)
                    } else {
                        PrimaryButton(
                            onClick = { vm.saveHere(onDone) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text("Salva qui $what") }
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderRow(name: String, detail: String?, onClick: () -> Unit) {
    val c = Arancio.colors
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).background(c.folder.copy(alpha = 0.16f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(AppIcons.Folder, contentDescription = null, tint = c.folder, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            if (detail != null) Text(detail, style = ArancioType.data, color = c.textSecondary)
        }
        Icon(AppIcons.ChevronRight, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun Message(text: String) {
    EmptyState(icon = AppIcons.Folder, title = text)
}
