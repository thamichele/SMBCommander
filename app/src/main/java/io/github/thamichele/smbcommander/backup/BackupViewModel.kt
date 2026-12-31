/*
 * BackupViewModel.kt - state and actions of the Backup page: settings, progress, Libera spazio
 *
 * Saves the settings, reschedules the backup and checks which phone photos were already backed up before offering
 * to delete them from the phone. The deletion itself is asked to Android, which shows its own confirmation.
 *
 * Version: 1.31.3
 */
package io.github.thamichele.smbcommander.backup

import android.app.Application
import android.content.IntentSender
import android.os.Build
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.github.thamichele.smbcommander.SmbCommanderApp
import io.github.thamichele.smbcommander.core.BackupPlacement
import io.github.thamichele.smbcommander.core.DeletedPhotos
import io.github.thamichele.smbcommander.core.Integrity
import io.github.thamichele.smbcommander.core.NasFileSystem
import io.github.thamichele.smbcommander.core.RemotePath
import io.github.thamichele.smbcommander.core.StoppableNasFileSystem
import io.github.thamichele.smbcommander.data.SavedFolder
import io.github.thamichele.smbcommander.widget.BackupWidget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "Libera spazio": photos on the phone that were already backed up, and may be deleted from the phone. */
sealed interface FreeSpace {
    data object Idle : FreeSpace
    data class Checking(val done: Int, val total: Int) : FreeSpace
    /** [continuing]: a batch was just deleted and the dialog for the next one should follow. */
    data class Ready(val items: List<MediaItem>, val continuing: Boolean = false) : FreeSpace {
        val bytes: Long get() = items.sumOf { it.size }
    }
    data class Freed(val count: Int, val bytes: Long) : FreeSpace
    data class Failed(val message: String) : FreeSpace
}

/** What the backup screen shows about a run in progress. */
data class BackupProgress(val running: Boolean, val done: Int, val total: Int)

class BackupViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SmbCommanderApp
    private val store = app.backupSettings

    private val _settings = MutableStateFlow(store.load())
    val settings: StateFlow<BackupSettings> = _settings.asStateFlow()

    private val _status = MutableStateFlow(store.status())
    val status: StateFlow<BackupStatus> = _status.asStateFlow()

    private val _albums = MutableStateFlow<List<Album>>(emptyList())
    val albums: StateFlow<List<Album>> = _albums.asStateFlow()

    private val _savedCount = MutableStateFlow(0)
    val savedCount: StateFlow<Int> = _savedCount.asStateFlow()

    val folders: List<SavedFolder> get() = app.folders.all()

    private val wm = WorkManager.getInstance(application)

    val progress: StateFlow<BackupProgress> = combine(
        wm.getWorkInfosForUniqueWorkFlow(BackupScheduler.PERIODIC),
        wm.getWorkInfosForUniqueWorkFlow(BackupScheduler.NOW),
    ) { periodic, now ->
        val running = (periodic + now).firstOrNull { it.state == WorkInfo.State.RUNNING }
        if (running == null) {
            // a run just ended: refresh the summary
            _status.value = store.status()
            _savedCount.value = app.backupLedger.size()
            BackupProgress(false, 0, 0)
        } else {
            BackupProgress(
                true,
                running.progress.getInt(PhotoBackupWorker.PROGRESS_DONE, 0),
                running.progress.getInt(PhotoBackupWorker.PROGRESS_TOTAL, 0),
            )
        }
    }
        // the first look at the ledger reads its file
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BackupProgress(false, 0, 0))

    /**
     * loadAlbums() - reads the albums of the phone once the gallery permission is there
     *
     * Return: the job reading them.
     */
    fun loadAlbums() = viewModelScope.launch {
        if (!PhotoBackupWorker.hasMediaPermission(app)) return@launch
        val scanner = MediaScanner(app)
        val list = withContext(Dispatchers.IO) { scanner.albums(_settings.value.includeVideos) }
        _albums.value = list
        _savedCount.value = withContext(Dispatchers.IO) { app.backupLedger.size() }
        // first time: preselect the camera
        if (_settings.value.albums.isEmpty()) {
            scanner.cameraAlbum(list)?.let { update(_settings.value.copy(albums = setOf(it.id))) }
        }
    }

    /**
     * setEnabled() - turns the backup on or off
     * @param on the new state
     *
     * Return: nothing.
     */
    fun setEnabled(on: Boolean) {
        update(_settings.value.copy(enabled = on))
        if (on) runNow()
    }

    /**
     * setDestination() - chooses the folder of the NAS the photos go to
     * @param folder the folder
     *
     * Return: nothing.
     */
    fun setDestination(folder: SavedFolder) = update(_settings.value.copy(destination = folder))

    /**
     * toggleAlbum() - adds an album of the phone to the backup, or takes it out
     * @param id the MediaStore bucket id
     *
     * Return: nothing.
     */
    fun toggleAlbum(id: String) {
        val current = _settings.value.albums
        update(_settings.value.copy(albums = if (id in current) current - id else current + id))
    }

    /**
     * setIncludeVideos() - also saves the videos, or not
     * @param on the new state
     *
     * Return: nothing.
     */
    fun setIncludeVideos(on: Boolean) {
        update(_settings.value.copy(includeVideos = on))
        loadAlbums()
    }

    /**
     * setByMonth() - sorts the photos into "2026/10" subfolders, or not
     * @param on the new state
     *
     * Return: nothing.
     */
    fun setByMonth(on: Boolean) = update(_settings.value.copy(byMonth = on))

    /**
     * setChargingOnly() - runs the backup only while charging, or not
     * @param on the new state
     *
     * Return: nothing.
     */
    fun setChargingOnly(on: Boolean) = update(_settings.value.copy(chargingOnly = on))

    /**
     * setStatusNotification() - shows the backup status notification, or not
     * @param on the new state
     *
     * Return: nothing.
     */
    fun setStatusNotification(on: Boolean) = update(_settings.value.copy(statusNotification = on))

    /**
     * runNow() - starts a run right away
     *
     * Return: nothing.
     */
    fun runNow() = BackupScheduler.runNow(app, _settings.value)

    private val _freeSpace = MutableStateFlow<FreeSpace>(FreeSpace.Idle)
    val freeSpace: StateFlow<FreeSpace> = _freeSpace.asStateFlow()
    private var freeJob: Job? = null

    /**
     * checkFreeSpace() - finds the photos of the chosen albums that are already backed up
     *
     * A photo counts as backed up when this app uploaded it (the ledger, even if it was later deleted or moved on the
     * NAS), when the backup folder has a file with the same size and SHA-256, or when it is in the list of photos
     * deleted from the Gallery. Once freed, no backed up photo should be left on the phone.
     *
     * Return: nothing; the result arrives in [freeSpace].
     */
    fun checkFreeSpace() {
        val settings = _settings.value
        val destination = settings.destination ?: return
        freeJob?.cancel()
        _freeSpace.value = FreeSpace.Checking(0, 0)
        freeJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val items = MediaScanner(app).items(settings.albums, settings.includeVideos)
                // closing the dialog stops the check also in the middle of a long video
                val fs = StoppableNasFileSystem(app.repository.fs()) { !isActive }
                val deleted = runCatching { DeletedPhotos.read(fs, destination.share, destination.path) }
                    .getOrDefault(emptySet())
                val deletedSizes = DeletedPhotos.sizes(deleted)
                val safe = ArrayList<MediaItem>()
                for ((i, item) in items.withIndex()) {
                    ensureActive()
                    _freeSpace.value = FreeSpace.Checking(i, items.size)
                    if (isBackedUp(fs, settings, item, deleted, deletedSizes)) safe += item
                }
                ensureActive()
                _freeSpace.value = FreeSpace.Ready(safe)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // a check already closed must not show its error over the page
                ensureActive()
                _freeSpace.value = FreeSpace.Failed("NAS non raggiungibile: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    /**
     * isBackedUp() - tells whether a phone photo may be freed
     * @param fs the NAS
     * @param settings the backup settings, with a destination
     * @param item the photo on the phone
     * @param deleted the lines of the list of photos deleted from the Gallery
     * @param deletedSizes the sizes in [deleted]: only those need a hash
     *
     * The photo is hashed at most once, and only when the ledger does not know it.
     *
     * Context: blocking.
     * Return: true when the photo was uploaded by this app, is in the backup folder or was deleted from the Gallery.
     */
    private fun isBackedUp(
        fs: NasFileSystem,
        settings: BackupSettings,
        item: MediaItem,
        deleted: Set<String>,
        deletedSizes: Set<Long>,
    ): Boolean {
        // uploaded and verified by this app: deleting it on the NAS afterwards does not bring it back on the phone
        if (app.backupLedger.contains(item.key)) return true
        val destination = settings.destination ?: return false
        // a photo unreadable on the phone hashes to "", which matches nothing: it stays
        val hash by lazy {
            runCatching { PhotoBackupWorker.openOriginal(app, item).use { Integrity.sha256(it) } }.getOrDefault("")
        }
        val folder = PhotoBackupWorker.folderFor(destination.path, item, settings.byMonth)
        val target = RemotePath.child(folder, PhotoBackupWorker.remoteName(item))
        if (BackupPlacement.find(fs, destination.share, target, item.size) { hash } is BackupPlacement.AlreadyThere) {
            return true
        }
        return item.size in deletedSizes && hash.isNotEmpty() &&
            DeletedPhotos.entry(item.size, hash) in deleted
    }

    private var freedCount = 0
    private var freedBytes = 0L

    /**
     * deleteRequest() - the system dialog that deletes the next batch from the phone
     *
     * Batches keep the request small enough for Android; after each confirmed one the screen asks for the next.
     *
     * Return: the request to show, or null when nothing is left.
     */
    fun deleteRequest(): IntentSender? {
        val ready = _freeSpace.value as? FreeSpace.Ready ?: return null
        if (ready.items.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        if (ready.continuing) _freeSpace.value = ready.copy(continuing = false)
        val batch = ready.items.take(DELETE_BATCH).map { it.uri }
        return MediaStore.createDeleteRequest(app.contentResolver, batch).intentSender
    }

    /**
     * onDeleteResult() - takes the answer of the system dialog
     * @param deleted false when the user said no: then nothing is deleted
     *
     * Return: nothing.
     */
    fun onDeleteResult(deleted: Boolean) {
        val ready = _freeSpace.value as? FreeSpace.Ready ?: return
        if (!deleted) {
            if (freedCount > 0) finishFreeing()
            return
        }
        val batch = ready.items.take(DELETE_BATCH)
        freedCount += batch.size
        freedBytes += batch.sumOf { it.size }
        val left = ready.items.drop(DELETE_BATCH)
        if (left.isEmpty()) finishFreeing() else _freeSpace.value = FreeSpace.Ready(left, continuing = true)
    }

    private fun finishFreeing() {
        _freeSpace.value = FreeSpace.Freed(freedCount, freedBytes)
        freedCount = 0
        freedBytes = 0
        loadAlbums()
    }

    /**
     * resetFreeSpace() - closes "Libera spazio"
     *
     * Return: nothing.
     */
    fun resetFreeSpace() {
        freeJob?.cancel()
        freedCount = 0
        freedBytes = 0
        _freeSpace.value = FreeSpace.Idle
    }

    private companion object {
        const val DELETE_BATCH = 1000
    }

    private fun update(settings: BackupSettings) {
        _settings.value = settings
        store.save(settings)
        BackupScheduler.apply(app, settings)
        BackupNotifier.update(app)
        BackupWidget.updateAll(app)
    }
}
