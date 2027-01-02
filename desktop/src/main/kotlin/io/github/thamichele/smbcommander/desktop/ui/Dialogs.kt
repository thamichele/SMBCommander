// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * Dialogs.kt - the windows over the list: names, conflicts, bin, forgetting the NAS
 *
 * Shows the Dialog of the model and hands the answer back to it.
 */
package io.github.thamichele.smbcommander.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.thamichele.smbcommander.core.Conflict
import io.github.thamichele.smbcommander.core.FileTrash
import io.github.thamichele.smbcommander.core.RemotePath
import io.github.thamichele.smbcommander.desktop.AppModel
import io.github.thamichele.smbcommander.desktop.Dialog
import io.github.thamichele.smbcommander.desktop.data.Folder

/* Names listed in a question; the others are only counted. */
private const val MAX_NAMES = 5

/**
 * AppDialog() - the dialog the model asks for, if any
 * @param model the app
 *
 * Return: nothing.
 */
@Composable
fun AppDialog(model: AppModel) {
    val close = { model.dialog = null }
    when (val dialog = model.dialog) {
        null -> Unit
        Dialog.NewFolder -> NameDialog("Nuova cartella", "", "Crea", close, model::createFolder)
        is Dialog.AddFolder -> AddFolderDialog(dialog.suggestions, close, model::addFolder)
        is Dialog.Rename -> NameDialog("Rinomina", dialog.entry.name, "Rinomina", close) { model.rename(dialog.entry, it) }
        is Dialog.Clash -> ClashDialog(dialog, close)
        is Dialog.Trash -> TrashDialog(model, dialog, close)
        Dialog.Forget -> ConfirmDialog(
            "Dimenticare questo NAS?",
            "Vengono cancellati indirizzo, utente, password e copie dei file aperti. Le modifiche non ancora arrivate " +
                "sul NAS, se non risponde, vanno perse. I file sul NAS non si toccano.",
            "Dimentica", close, model::forget,
        )
    }
}

/**
 * ConfirmDialog() - a question with a yes and a no
 * @param title the question
 * @param text what happens
 * @param action the label of the yes
 * @param onClose called in both cases
 * @param onConfirm called for the yes
 *
 * Return: nothing.
 */
@Composable
fun ConfirmDialog(title: String, text: String, action: String, onClose: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton({ onClose(); onConfirm() }) { Text(action, color = LocalPalette.current.danger) } },
        dismissButton = { TextButton(onClose) { Text("Annulla") } },
    )
}

@Composable
private fun NameDialog(title: String, initial: String, action: String, onClose: () -> Unit, onName: (String) -> Unit) {
    // the name without its extension starts selected: it is the part that usually changes
    val stem = initial.lastIndexOf('.').let { if (it > 0) it else initial.length }
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, stem))) }
    val isValid = RemotePath.isValidName(value.text) && value.text != initial
    val confirm = { if (isValid) { onClose(); onName(value.text) } }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value, { value = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                isError = value.text.isNotEmpty() && !RemotePath.isValidName(value.text),
                supportingText = { Text("Non si possono usare \\ / : * ? \" < > |") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { confirm() }),
            )
        },
        confirmButton = { TextButton(confirm, enabled = isValid) { Text(action) } },
        dismissButton = { TextButton(onClose) { Text("Annulla") } },
    )
}

@Composable
private fun AddFolderDialog(suggestions: List<String>, onClose: () -> Unit, onAdd: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val add = { input: String -> if (Folder.parse(input) != null) { onClose(); onAdd(input) } }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Aggiungi una cartella") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Nome della cartella condivisa, anche nascosta, eventualmente seguito da una sottocartella.")
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                    placeholder = { Text("es. Multimedia/Foto") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { add(text) }),
                )
                if (suggestions.isNotEmpty()) {
                    Text("Condivise visibili sul NAS", color = LocalPalette.current.textSecondary)
                    LazyColumn(Modifier.heightIn(max = 240.dp)) {
                        items(suggestions) { name -> TextButton({ add(name) }) { Text(name) } }
                    }
                }
            }
        },
        confirmButton = { TextButton({ add(text) }, enabled = Folder.parse(text) != null) { Text("Aggiungi") } },
        dismissButton = { TextButton(onClose) { Text("Annulla") } },
    )
}

@Composable
private fun ClashDialog(dialog: Dialog.Clash, onClose: () -> Unit) {
    val choose = { conflict: Conflict -> onClose(); dialog.go(conflict) }
    val more = dialog.names.size - MAX_NAMES
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Nomi già presenti") },
        text = {
            Column {
                dialog.names.take(MAX_NAMES).forEach { Text("• $it", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (more > 0) Text("e altri $more")
                Text("Le cartelle con lo stesso nome vengono unite, tranne se tieni entrambi.")
            }
        },
        confirmButton = {
            Row {
                TextButton({ choose(Conflict.Replace) }) { Text("Sostituisci", color = LocalPalette.current.danger) }
                TextButton({ choose(Conflict.Skip) }) { Text("Salta") }
                TextButton({ choose(Conflict.KeepBoth) }) { Text("Tieni entrambi") }
            }
        },
        dismissButton = { TextButton(onClose) { Text("Annulla") } },
    )
}

@Composable
private fun TrashDialog(model: AppModel, dialog: Dialog.Trash, onClose: () -> Unit) {
    var doomed by remember { mutableStateOf<List<FileTrash.Item>?>(null) }
    val items = dialog.items
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Cestino di ${dialog.share}") },
        text = {
            when {
                items == null -> Text("Lettura…")
                items.isEmpty() -> Text("Il cestino è vuoto.")
                else -> LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(items, key = { it.slot }) { item -> TrashRow(item, model) { doomed = listOf(item) } }
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text("Chiudi") } },
        dismissButton = {
            if (!items.isNullOrEmpty()) {
                TextButton({ doomed = items }) { Text("Svuota", color = LocalPalette.current.danger) }
            }
        },
    )
    doomed?.let { list ->
        val what = if (list.size == 1) "«${list[0].entry.name}»" else "${list.size} elementi"
        ConfirmDialog("Eliminare $what per sempre?", "Non si può annullare.", "Elimina", { doomed = null }) {
            model.deleteForGood(list)
        }
    }
}

@Composable
private fun TrashRow(item: FileTrash.Item, model: AppModel, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(item.entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.original, color = LocalPalette.current.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TextButton({ model.restore(listOf(item)) }) { Text("Ripristina") }
        TextButton(onDelete) { Text("Elimina", color = LocalPalette.current.danger) }
    }
}
