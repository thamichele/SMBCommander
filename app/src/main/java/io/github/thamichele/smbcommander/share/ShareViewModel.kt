/*
 * ShareViewModel.kt - state and actions of Salva sul NAS
 *
 * Browses the user's folders and uploads the shared files with the usual checks.
 *
 * Version: 1.31.3
 */
package io.github.thamichele.smbcommander.share

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.thamichele.smbcommander.NasChange
import io.github.thamichele.smbcommander.SmbCommanderApp
import io.github.thamichele.smbcommander.core.EditSync
import io.github.thamichele.smbcommander.core.NaturalOrder
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.core.RemotePath
import io.github.thamichele.smbcommander.data.SavedFolder
import io.github.thamichele.smbcommander.data.describe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ShareState(
    /** Null: choosing among "Le mie cartelle"; otherwise the folder being browsed for the destination. */
    val folder: SavedFolder? = null,
    val subfolders: List<RemoteEntry> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    /** "Carico 2 di 5: foto.jpg" while uploading. */
    val progress: String? = null,
    val fraction: Float? = null,
)

class ShareViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SmbCommanderApp
    private var uris: List<Uri> = emptyList()
    private var text: String? = null
    private var saving: Job? = null

    private val _state = MutableStateFlow(ShareState())
    val state: StateFlow<ShareState> = _state.asStateFlow()

    val configured: Boolean get() = app.repository.isConfigured
    val folders: List<SavedFolder> get() = app.folders.all()

    /** How many items are being shared: the text counts as one file. */
    val count: Int get() = uris.size + if (uris.isEmpty() && !text.isNullOrBlank()) 1 else 0

    /**
     * take() - takes what another app shared
     * @param uris the files
     * @param text a shared text, saved as a .txt file when no file came with it
     *
     * Return: nothing.
     */
    fun take(uris: List<Uri>, text: String?) {
        this.uris = uris
        this.text = text
    }

    /**
     * open() - browses a folder for the destination
     * @param folder the folder
     *
     * Return: nothing; its subfolders arrive in [state].
     */
    fun open(folder: SavedFolder) {
        _state.value = ShareState(folder = folder, loading = true)
        viewModelScope.launch {
            try {
                val list = app.repository.io { it.list(folder.share, folder.path) }
                    .filter { it.isDirectory && !it.name.startsWith(".") && !it.name.startsWith("@") }
                    .sortedWith(compareBy(NaturalOrder) { it.name })
                _state.update { if (it.folder == folder) it.copy(subfolders = list, loading = false) else it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { if (it.folder == folder) it.copy(loading = false, error = e.message ?: e.javaClass.simpleName) else it }
            }
        }
    }

    /**
     * up() - goes up one folder
     *
     * Return: false when already at the list of saved folders.
     */
    fun up(): Boolean {
        val folder = _state.value.folder ?: return false
        if (_state.value.progress != null) return true
        val saved = folders.firstOrNull { it.share == folder.share && (folder.path == it.path) }
        val parent = folder.parent()?.takeIf { up -> folders.any { it.contains(up.share, up.path) } }
        if (saved != null || parent == null) {
            _state.value = ShareState()
        } else {
            open(parent)
        }
        return true
    }

    /**
     * saveHere() - uploads everything into the folder being browsed
     * @param onDone gets the message to show
     *
     * Return: nothing.
     */
    fun saveHere(onDone: (String) -> Unit) {
        val folder = _state.value.folder ?: return
        // the job, not only the progress: a second tap may come before the first file has a name to show
        if (saving?.isActive == true) return
        saving = viewModelScope.launch {
            var saved = 0
            try {
                if (uris.isEmpty() && !text.isNullOrBlank()) {
                    saveText(folder, text.orEmpty())
                    saved = 1
                }
                for ((i, uri) in uris.withIndex()) {
                    saveFile(folder, uri, if (uris.size > 1) "Carico ${i + 1} di ${uris.size}: " else "Carico ")
                    saved++
                }
                onDone((if (saved == 1) "1 file salvato" else "$saved file salvati") + " in ${folder.name}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(progress = null, fraction = null, error = "Salvati $saved file, poi: ${e.message ?: e.javaClass.simpleName}")
                }
            } finally {
                // also after an error: the files saved before it are already there
                if (saved > 0) app.nasChanged.tryEmit(NasChange(folder.share, folder.path))
            }
        }
    }

    private suspend fun saveText(folder: SavedFolder, text: String) {
        val bytes = text.toByteArray()
        val stamp = SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.ITALY).format(Date())
        _state.update { it.copy(progress = "Salvo il testo", fraction = null) }
        upload(folder, "Testo condiviso $stamp.txt", bytes.size.toLong()) { ByteArrayInputStream(bytes) }
    }

    private suspend fun saveFile(folder: SavedFolder, uri: Uri, label: String) {
        val resolver = getApplication<Application>().contentResolver
        // asks the other app, which may take its time: not on the main thread
        val (name, size) = withContext(Dispatchers.IO) { resolver.describe(uri) }
        _state.update { it.copy(progress = label + name, fraction = null) }
        upload(folder, name, size) { resolver.openInputStream(uri) ?: error("Impossibile leggere «$name»") }
    }

    /* A new file in [folder]: next to one with the same name, never over it. */
    private suspend fun upload(folder: SavedFolder, name: String, size: Long, open: () -> InputStream) {
        app.repository.io { fs ->
            val target = EditSync.freePath(fs, folder.share, RemotePath.child(folder.path, name))
            EditSync.safeUpload(fs, folder.share, target, size, open, replace = false) { done, total ->
                _state.update { it.copy(fraction = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null) }
            }
        }
    }
}
