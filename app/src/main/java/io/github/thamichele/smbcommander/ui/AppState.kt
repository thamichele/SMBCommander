/*
 * AppState.kt - what the screens of the app show: the screen itself, the listing, the transfers, a deletion, the bin
 *
 * Plain values made by AppViewModel and read by the screens; no NAS access and nothing of Android beyond files.
 *
 * Version: 1.31.4
 */
package io.github.thamichele.smbcommander.ui

import io.github.thamichele.smbcommander.core.Conflict
import io.github.thamichele.smbcommander.core.EditSession
import io.github.thamichele.smbcommander.core.FileTrash
import io.github.thamichele.smbcommander.core.NaturalOrder
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.core.ZipArchive
import java.io.File

sealed interface Screen {
    data object Setup : Screen
    data object Shares : Screen
    data object Backup : Screen
    data class Browser(val share: String, val path: String) : Screen

    data object Gallery : Screen

    /** The quick cleanup of the gallery: one photo at a time, swipe to keep or discard. */
    data object Cleanup : Screen

    /** A ZIP archive on the NAS opened like a folder, at [dir] inside it; back goes up, then to [returnTo]. */
    data class Archive(val returnTo: Browser, val entry: RemoteEntry, val dir: String) : Screen

    /** The bin of the file browser, every share together; back returns to [returnTo]. */
    data class Trash(val returnTo: Screen) : Screen

    /** Full-screen photos, swiping through [images] starting at [index]; back returns to [returnTo]. */
    data class Viewer(val returnTo: Screen, val images: List<RemoteEntry>, val index: Int) : Screen
}

enum class SortMode { Name, Date, Size }

data class Transfer(val label: String, val done: Long, val total: Long) {
    val fraction: Float? get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
}

/** How one file of a deletion went. */
data class DeletionStep(val entry: RemoteEntry, val outcome: Outcome, val error: String? = null) {
    enum class Outcome { Deleted, Skipped, Failed }
}

/**
 * A deletion of several files, step by step: first the photos of the backup are hashed for the list of deleted ones
 * ([preparing] of [preparingTotal]), then each file is deleted in turn ([current]) and its outcome added to [steps].
 */
data class Deletion(
    val total: Int,
    val preparing: Int? = null,
    val preparingNote: String = "Calcolo le impronte per l'elenco delle eliminate",
    val preparingTotal: Int = 0,
    val current: RemoteEntry? = null,
    val steps: List<DeletionStep> = emptyList(),
    val stopping: Boolean = false,
    val finished: Boolean = false,
    val error: String? = null,
) {
    val left: Int get() = total - steps.size
    val deleted: List<RemoteEntry> get() = steps.filter { it.outcome == DeletionStep.Outcome.Deleted }.map { it.entry }
    val skipped: List<RemoteEntry> get() = steps.filter { it.outcome == DeletionStep.Outcome.Skipped }.map { it.entry }
    val failed: List<DeletionStep> get() = steps.filter { it.outcome == DeletionStep.Outcome.Failed }

    /**
     * message() - the outcome of a deletion of a single file, for a short message
     * @param done the text when the file was deleted
     *
     * Return: [done], or why the file was skipped or not deleted; without steps the error, or [done].
     */
    fun message(done: String): String = steps.firstOrNull()?.let {
        when (it.outcome) {
            DeletionStep.Outcome.Deleted -> done
            DeletionStep.Outcome.Skipped -> "«${it.entry.name}» non era più sul NAS: saltato"
            DeletionStep.Outcome.Failed -> it.error ?: "«${it.entry.name}» non eliminato"
        }
    } ?: error ?: done
}

/** A file changed on the phone that cannot simply be uploaded. */
data class SyncPrompt(val session: EditSession, val remoteMissing: Boolean)

data class BrowserState(
    val entries: List<RemoteEntry> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val sort: SortMode = SortMode.Name,
    val query: String = "",
    val searching: Boolean = false,
    val showHidden: Boolean = false,
    val grid: Boolean = false,
    /** Search also in the subfolders: the results come from [deepResults], not from [entries]. */
    val deep: Boolean = false,
    val deepResults: List<RemoteEntry> = emptyList(),
    /** The search in the subfolders is still walking; [deepFolder] is the folder it is reading. */
    val deepBusy: Boolean = false,
    val deepFolder: String = "",
) {
    /** True while the list shows matches from every level under the folder. */
    val showingDeep: Boolean get() = searching && deep && query.isNotBlank()

    /** What the list shows: hidden and system entries filtered out, search applied, folders first. Worked out once. */
    val visible: List<RemoteEntry> by lazy {
        if (showingDeep) return@lazy deepResults
        val needle = query.trim()
        val filtered = entries.filter { e ->
            (showHidden || !(e.name.startsWith(".") || e.name.startsWith("@"))) &&
                (needle.isEmpty() || e.name.contains(needle, ignoreCase = true))
        }
        val order = when (sort) {
            SortMode.Name -> compareBy<RemoteEntry, String>(NaturalOrder) { it.name }
            SortMode.Date -> compareByDescending { it.modified }
            SortMode.Size -> compareByDescending<RemoteEntry> { it.size }.thenBy(NaturalOrder) { it.name }
        }
        filtered.sortedWith(compareByDescending<RemoteEntry> { it.isDirectory }.then(order))
    }
}

/** Entries waiting for "Incolla qui" in another folder. */
data class Clipboard(val entries: List<RemoteEntry>, val move: Boolean)

/** The optional functions as the settings show them. */
data class ExtrasState(
    val lock: Boolean,
    val wakeOnLan: Boolean,
    val wakeMac: String,
    val followNas: Boolean,
    /** A video opened from a list starts by itself. */
    val autoplayVideo: Boolean,
    /** Each folder of File shows in small the NAS it is on and the user. */
    val showNasOnFolders: Boolean = false,
)

/** The folder of a ZIP archive being shown. */
data class ArchiveState(
    val items: List<ZipArchive.Entry> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

/** The bin of the file browser as the screen shows it. */
data class TrashState(
    val items: List<FileTrash.Item> = emptyList(),
    val loading: Boolean = true,
    val working: Boolean = false,
    val error: String? = null,
)

/** Some of the elements about to go into a folder are already there: [go] runs with the user's choice. */
data class ConflictAsk(val names: List<String>, val total: Int, val go: (Conflict) -> Unit)

sealed interface UiEvent {
    data class Message(val text: String) : UiEvent
    /** A message with a button, such as "Annulla" after moving something to the bin. */
    data class MessageWithAction(val text: String, val action: String, val onAction: () -> Unit) : UiEvent
    data class OpenFile(val file: File, val name: String, val edit: Boolean) : UiEvent
    /** Temporary copies ready for the system's share sheet. */
    data class Share(val files: List<File>) : UiEvent
}
