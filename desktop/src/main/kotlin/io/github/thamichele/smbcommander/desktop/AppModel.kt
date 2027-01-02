// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * AppModel.kt - the state of the window and everything the user can do with it
 *
 * Joins the NAS (core), the PC (data) and the screens (ui). Every function is called on the main thread; what blocks
 * runs on the IO threads.
 */
package io.github.thamichele.smbcommander.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.thamichele.smbcommander.core.Conflict
import io.github.thamichele.smbcommander.core.DiskSpace
import io.github.thamichele.smbcommander.core.FileTrash
import io.github.thamichele.smbcommander.core.FolderScan
import io.github.thamichele.smbcommander.core.NasException
import io.github.thamichele.smbcommander.core.NasFileSystem
import io.github.thamichele.smbcommander.core.NasServer
import io.github.thamichele.smbcommander.core.NasShares
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.core.RemotePath
import io.github.thamichele.smbcommander.core.SmbNasFileSystem
import io.github.thamichele.smbcommander.core.TransferLog
import io.github.thamichele.smbcommander.core.Transfers
import io.github.thamichele.smbcommander.core.ZipArchive
import io.github.thamichele.smbcommander.core.ZipExtract
import io.github.thamichele.smbcommander.desktop.data.EditSessions
import io.github.thamichele.smbcommander.desktop.data.Folder
import io.github.thamichele.smbcommander.desktop.data.Keyring
import io.github.thamichele.smbcommander.desktop.data.LocalTransfers
import io.github.thamichele.smbcommander.desktop.data.PrivateFiles
import io.github.thamichele.smbcommander.desktop.data.Settings
import io.github.thamichele.smbcommander.desktop.data.SettingsStore
import io.github.thamichele.smbcommander.desktop.data.Thumbnails
import io.github.thamichele.smbcommander.desktop.data.VideoFrameReader
import io.github.thamichele.smbcommander.desktop.data.cleanEnvironment
import io.github.thamichele.smbcommander.desktop.data.isAccessDenied
import io.github.thamichele.smbcommander.desktop.data.readable
import io.github.thamichele.smbcommander.desktop.media.MediaCenter
import io.github.thamichele.smbcommander.desktop.media.PhotoFile
import io.github.thamichele.smbcommander.desktop.media.isPhoto
import io.github.thamichele.smbcommander.desktop.media.isSong
import io.github.thamichele.smbcommander.desktop.media.isVideo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.skia.Image
import java.io.File
import java.io.IOException
import java.util.UUID

/** Elements put aside by Copy or Cut, waiting for Paste. */
data class Clip(val items: List<RemoteEntry>, val isMove: Boolean)

/** A message at the bottom of the window; [undo] takes back what it tells. */
data class Notice(val text: String, val undo: (() -> Unit)? = null)

/** The window open over the list, if any. */
sealed interface Dialog {
    data object NewFolder : Dialog
    /** [suggestions] are the shares the NAS announces and the user has not added. */
    data class AddFolder(val suggestions: List<String>) : Dialog
    data object Forget : Dialog
    data class Rename(val entry: RemoteEntry) : Dialog
    /** Names already taken at the destination: [go] runs with what the user chose. */
    data class Clash(val names: List<String>, val go: (Conflict) -> Unit) : Dialog
    data class Trash(val share: String, val items: List<FileTrash.Item>?) : Dialog
}

/** The state of the app. [openFs] connects to a NAS: the tests give one in memory. */
class AppModel(
    private val scope: CoroutineScope,
    private val store: SettingsStore,
    private val keyring: Keyring,
    private val stateDir: File,
    private val openFs: (NasServer) -> Pair<NasFileSystem, String> = ::connectSmb,
    private val launchFile: (File) -> Unit = ::xdgOpen,
    private val cacheDir: File = Config.cacheDir(),
    private val videoFrames: VideoFrameReader = VideoFrameReader { _, _, _, _, _, _ -> throw UnsupportedOperationException() },
) {
    private companion object {
        const val SYNC_EVERY_MS = 2_000L
        const val CLOSE_TIMEOUT_MS = 15_000L
        const val STOP_TIMEOUT_MS = 5_000L

        /* A .desktop file is run by the desktop instead of being shown, and it comes from the network. */
        const val LAUNCHER_EXTENSION = "desktop"
        const val LAUNCHER_REFUSED = "Un file .desktop avvia un programma: scaricalo e aprilo tu, se ti fidi"
    }

    var settings by mutableStateOf(store.load())
        private set

    /* The connection, or null while the sign-in screen is shown. */
    private var fs by mutableStateOf<NasFileSystem?>(null)
    val isConnected: Boolean get() = fs != null

    /** The small copies shown in the block view, or null while not connected. */
    var thumbnails by mutableStateOf<Thumbnails?>(null)
        private set
    var isConnecting by mutableStateOf(false)
        private set
    var connectError by mutableStateOf<String?>(null)
        private set

    /** The folders the user added: the only ones shown and read. */
    val folders: List<Folder> get() = settings.folders

    /** The one of [folders] being shown, or null before the first is added. */
    var folder by mutableStateOf<Folder?>(null)
        private set
    private val share: String? get() = folder?.share
    var path by mutableStateOf("")
        private set
    var space by mutableStateOf<DiskSpace?>(null)
        private set
    private var entries by mutableStateOf<List<RemoteEntry>>(emptyList())
    var isLoading by mutableStateOf(false)
        private set
    var loadError by mutableStateOf<String?>(null)
        private set
    var filter by mutableStateOf("")
        private set

    /** Results of a search in the subfolders, or null while the folder itself is shown. */
    var found by mutableStateOf<List<RemoteEntry>?>(null)
        private set
    var sorting by mutableStateOf(Sorting())
        private set
    var selected by mutableStateOf<Set<String>>(emptySet())
        private set
    private var anchor: String? = null
    var clip by mutableStateOf<Clip?>(null)
        private set
    var dialog by mutableStateOf<Dialog?>(null)
    var notice by mutableStateOf<Notice?>(null)
    val jobs = Jobs(scope)

    /** The viewer of photos and videos, and the music. */
    val media = MediaCenter(scope)

    /** The ZIP being looked at. */
    val archive = ArchiveBrowser(scope)

    /** Something covers the list: its shortcuts must not act on files nobody sees. */
    val isCovered: Boolean get() = media.viewed != null || media.isMusicOpen || archive.entry != null

    /* Files taken out of archives to be opened: copies, thrown away at the next start. */
    private val extractedDir get() = File(stateDir, "zip")
    private val history = mutableStateListOf<Pair<Folder, String>>()
    val canGoBack: Boolean get() = history.isNotEmpty()

    private var loading: Job? = null
    private var edits: EditSessions? = null
    private val editsTurn = Mutex()

    /* The rows under the results of a search are not those of the NAS any more: read again when the search ends. */
    private var isStale = false

    /** The rows of the list, sorted again only when something they depend on changes. */
    val rows: List<RemoteEntry>
        get() {
            val results = found
            return sorted(results ?: entries, if (results != null) "" else filter, sorting)
        }

    /* One answer kept with what it was asked; derivedStateOf would miss the results that come from an IO thread. */
    private class Sorted(val from: List<RemoteEntry>, val filter: String, val sorting: Sorting) {
        val rows = Listing.shown(from, filter, sorting)
    }

    @Volatile
    private var lastSorted = Sorted(emptyList(), "", Sorting())

    private fun sorted(from: List<RemoteEntry>, filter: String, sorting: Sorting): List<RemoteEntry> {
        val last = lastSorted
        if (last.from === from && last.filter == filter && last.sorting == sorting) return last.rows
        return Sorted(from, filter, sorting).also { lastSorted = it }.rows
    }
    val selection: List<RemoteEntry> get() = rows.filter { it.path in selected }

    /**
     * start() - connects with the saved settings, if the keyring has the password, and watches the open files
     *
     * Return: nothing.
     */
    fun start() {
        scope.launch { io { extractedDir.deleteRecursively() } }
        scope.launch {
            while (true) {
                delay(SYNC_EVERY_MS)
                syncEdits()
            }
        }
        val saved = settings
        if (saved.host.isEmpty()) return
        isConnecting = true
        scope.launch {
            val password = io { keyring.load(saved.host, saved.username) }
            isConnecting = false
            if (password != null) connect(saved.host, saved.username, password, saved.domain, remember = false)
        }
    }

    /**
     * connect() - signs in to the NAS and keeps the settings once it worked
     * @param host address or name of the NAS
     * @param username the user
     * @param password the password
     * @param domain the domain, usually empty
     * @param remember store the password in the keyring
     *
     * The same address must show the identity it was paired with, or nothing is sent to it.
     *
     * Return: nothing; [connectError] tells what went wrong.
     */
    fun connect(host: String, username: String, password: String, domain: String, remember: Boolean) {
        if (isConnecting) return
        val address = host.trim()
        val user = username.trim()
        if (address.isEmpty() || user.isEmpty()) {
            connectError = "Scrivi l'indirizzo del NAS e l'utente"
            return
        }
        isConnecting = true
        connectError = null
        scope.launch {
            try {
                val paired = if (address.equals(settings.host, ignoreCase = true)) settings.serverId else ""
                val (opened, id) = io { openFs(NasServer(address, user, password, domain.trim(), paired)) }
                val isOther = id != settings.serverId
                begin(
                    opened,
                    settings.copy(
                        host = address, username = user, domain = domain.trim(), serverId = id,
                        folders = if (isOther) emptyList() else settings.folders,
                    ),
                )
                if (remember && !io { keyring.save(address, user, password) }) {
                    notice = Notice("Nessun portachiavi disponibile: la password andrà riscritta al prossimo avvio")
                }
                folders.firstOrNull()?.let(::openFolder)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                connectError = e.readable()
            } finally {
                isConnecting = false
            }
        }
    }

    /* Prepares what works on the connection just opened, which is closed again when something fails. */
    private suspend fun begin(opened: NasFileSystem, new: Settings) {
        try {
            saveSettings(new)
            edits = io { openEdits(new.serverId) }
            thumbnails = Thumbnails(io { PrivateFiles.makeDir(thumbnailsDir) }, new.serverId, opened, videoFrames)
            fs = opened
        } finally {
            if (fs !== opened) withContext(NonCancellable + Dispatchers.IO) { opened.close() }
        }
    }

    /**
     * forget() - closes the connection and deletes settings, password and local copies
     *
     * Changes still on the PC are sent first, when the NAS answers.
     *
     * Return: nothing.
     */
    fun forget() {
        scope.launch {
            val old = settings
            withTimeoutOrNull(CLOSE_TIMEOUT_MS) { syncEdits() }
            editsTurn.withLock {
                // before the sign-in no list is open yet, but copies of earlier runs may be there
                io { (edits ?: openEdits(old.serverId)).clear() }
                edits = null
            }
            disconnect()
            io {
                keyring.forget(old.host, old.username)
                thumbnailsDir.deleteRecursively()
                extractedDir.deleteRecursively()
            }
            saveSettings(Settings(isDark = old.isDark, isGrid = old.isGrid))
        }
    }

    private val thumbnailsDir get() = File(cacheDir, "thumbs")

    private fun openEdits(serverId: String) = EditSessions(PrivateFiles.makeDir(File(stateDir, "edit")), serverId)

    private suspend fun disconnect() {
        // a transfer cut short takes its temporary file off the NAS: it needs the connection for that
        withTimeoutOrNull(STOP_TIMEOUT_MS) { jobs.stopAll() }
        archive.close()
        // the files being played are closed on the NAS before the connection is
        val closing = media.close()
        io { closing.forEach { it.join() } }
        val old = fs
        fs = null
        thumbnails = null
        loading?.cancel()
        folder = null
        entries = emptyList()
        found = null
        clip = null
        dialog = null
        history.clear()
        io { old?.close() }
    }

    /**
     * close() - sends the last changes and closes the connection, before the window goes
     *
     * Context: suspends for a few seconds at most.
     * Return: nothing.
     */
    suspend fun close() {
        withTimeoutOrNull(CLOSE_TIMEOUT_MS) {
            syncEdits()
            disconnect()
        }
    }

    /**
     * setDark() - chooses the ground of the window
     * @param isDark the dark one
     *
     * Return: nothing.
     */
    fun setDark(isDark: Boolean) {
        scope.launch { saveSettings(settings.copy(isDark = isDark)) }
    }

    /**
     * setGrid() - chooses how folders are shown
     * @param isGrid in blocks, with previews
     *
     * Return: nothing.
     */
    fun setGrid(isGrid: Boolean) {
        scope.launch { saveSettings(settings.copy(isGrid = isGrid)) }
    }

    private suspend fun saveSettings(new: Settings) {
        settings = new
        try {
            io { store.save(new) }
        } catch (e: IOException) {
            notice = Notice("Impostazioni non salvate: ${e.readable()}")
        }
    }

    /* Why [where] does not open. Right sign-in and a forbidden folder are easily taken for a wrong password. */
    private fun whyNotOpened(e: Exception, where: String): String =
        if (!e.isAccessDenied()) e.readable()
        else "L'accesso al NAS è riuscito, ma l'utente «${settings.username}» non ha il permesso di aprire «$where». " +
            "Scegli un'altra cartella, o dai il permesso dalle impostazioni del NAS."

    /**
     * addFolder() - adds a folder once it really opened, and shows it
     * @param input what the user typed or picked, such as "Multimedia/Foto" or "Backup$"
     *
     * Return: nothing.
     */
    fun addFolder(input: String) = act { nas ->
        val typed = Folder.parse(input) ?: return@act
        try {
            io { nas.list(typed.share, typed.path) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            notice = Notice("Non aggiunta: ${whyNotOpened(e, typed.shown)}")
            return@act
        }
        val known = folders.firstOrNull { it.fullPath.equals(typed.fullPath, ignoreCase = true) }
        if (known == null) saveSettings(settings.copy(folders = folders + typed))
        openFolder(known ?: typed)
    }

    /**
     * removeFolder() - takes a folder off the list; nothing changes on the NAS
     * @param gone the folder
     *
     * Return: nothing.
     */
    fun removeFolder(gone: Folder) {
        history.removeAll { it.first == gone }
        val left = folders - gone
        scope.launch { saveSettings(settings.copy(folders = left)) }
        if (folder != gone) return
        val next = left.firstOrNull()
        if (next != null) return show(next, next.path)
        loading?.cancel()
        folder = null
        path = ""
        entries = emptyList()
        found = null
        isLoading = false
        loadError = null
        space = null
        clearSelection()
    }

    /**
     * askFolder() - opens the window that adds a folder, with the names the NAS announces as shortcuts
     *
     * Only names: nothing inside those shares is read. A NAS that does not tell them leaves just the text field.
     *
     * Return: nothing.
     */
    fun askFolder() {
        dialog = Dialog.AddFolder(emptyList())
        val nas = fs ?: return
        scope.launch {
            val names = io { runCatching { nas.listShares() }.getOrDefault(emptyList()) }
            val new = names.filter { name -> folders.none { it.fullPath.equals(name, ignoreCase = true) } }
            if (dialog is Dialog.AddFolder) dialog = Dialog.AddFolder(new)
        }
    }

    /**
     * openFolder() - shows one of the folders of the user
     * @param wanted the folder
     *
     * Return: nothing.
     */
    fun openFolder(wanted: Folder) = go(wanted, wanted.path)

    /**
     * go() - opens a folder inside the one of the user being shown
     * @param toPath its path in the share
     *
     * Return: nothing.
     */
    fun go(toPath: String) {
        folder?.let { go(it, toPath) }
    }

    private fun go(to: Folder, toPath: String) {
        val here = folder
        if (here != null && (here != to || path != toPath)) history += here to path
        show(to, toPath)
    }

    /**
     * back() - goes to the folder shown before this one
     *
     * Return: nothing.
     */
    fun back() {
        if (found != null) return search("")
        val (to, toPath) = history.removeLastOrNull() ?: return
        show(to, toPath)
    }

    /**
     * up() - goes to the folder that holds this one, never above the one the user added
     *
     * Return: nothing.
     */
    fun up() {
        folder?.let { if (path != it.path) go(RemotePath.parent(path)) }
    }

    private fun show(to: Folder, toPath: String) {
        val isOtherShare = share != to.share
        folder = to
        path = toPath
        entries = emptyList()
        filter = ""
        found = null
        clearSelection()
        if (isOtherShare) space = null
        reload()
    }

    /**
     * reload() - reads the folder shown again
     *
     * Return: nothing.
     */
    fun reload() {
        val nas = fs ?: return
        val here = share ?: return
        val dir = path
        loading?.cancel()
        found = null
        isStale = true
        loading = load({ whyNotOpened(it, NasShares.display(here, dir)) }) {
            val listed = io { nas.list(here, dir) }
            entries = listed
            isStale = false
            selected = selected intersect listed.mapTo(HashSet()) { it.path }
            space = io { runCatching { nas.space(here) }.getOrNull() }
        }
    }

    /* Shows what changed on the NAS; the results of a search stay until the user leaves them. */
    private fun refresh() {
        if (found == null) reload() else isStale = true
    }

    /**
     * search() - filters the folder shown while the user types
     * @param text the text; blank shows everything again
     *
     * Return: nothing.
     */
    fun search(text: String) {
        if (found != null) {
            loading?.cancel()
            found = null
            isLoading = false
            if (isStale) reload()
        }
        filter = text
        clearSelection()
    }

    /**
     * searchBelow() - looks for the text of the filter in every subfolder too
     *
     * Return: nothing; the results arrive in [found] as they are seen.
     */
    fun searchBelow() {
        val nas = fs ?: return
        val here = share ?: return
        val dir = path
        val query = filter
        if (query.isBlank()) return
        loading?.cancel()
        clearSelection()
        found = emptyList()
        loading = load {
            val seen = mutableListOf<RemoteEntry>()
            io {
                // one update per folder, not per result: a list of thousands is not rebuilt thousands of times
                FolderScan.search(nas, here, dir, query, stopped = { Thread.currentThread().isInterrupted },
                    onFolder = { if (seen.size != found?.size) found = seen.toList() }) { seen += it }
            }
            found = seen.toList()
        }
    }

    /* Runs one reading of the list: the spinner and the error belong to the last one started. */
    private fun load(why: (Exception) -> String = { it.readable() }, block: suspend () -> Unit): Job {
        isLoading = true
        loadError = null
        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (loading === job) loadError = why(e)
            } finally {
                if (loading === job) isLoading = false
            }
        }
        loading = job
        job.start()
        return job
    }

    /**
     * sortBy() - sorts by a column, or turns its direction
     * @param column the column
     *
     * Return: nothing.
     */
    fun sortBy(column: SortBy) {
        sorting = sorting.toggled(column)
    }

    /**
     * click() - selects rows as file managers do
     * @param entry the row
     * @param isCtrl Ctrl is down
     * @param isShift Shift is down
     *
     * Return: nothing.
     */
    fun click(entry: RemoteEntry, isCtrl: Boolean, isShift: Boolean) {
        selected = Listing.select(rows.map { it.path }, selected, anchor, entry.path, isCtrl, isShift)
        if (!isShift) anchor = entry.path
    }

    /**
     * selectAll() - selects every row
     *
     * Return: nothing.
     */
    fun selectAll() {
        selected = rows.mapTo(HashSet()) { it.path }
    }

    /**
     * clearSelection() - selects nothing
     *
     * Return: nothing.
     */
    fun clearSelection() {
        selected = emptySet()
        anchor = null
    }

    /**
     * open() - enters a folder, or opens a file: photos, videos, songs and ZIP archives here, the others outside
     * @param entry the element
     *
     * The other photos and videos of the list, or its other songs, follow the one opened.
     *
     * Return: nothing.
     */
    fun open(entry: RemoteEntry) {
        val nas = fs ?: return
        fun isViewable(e: RemoteEntry) = e.isPhoto || (e.isVideo && media.canPlay)
        when {
            entry.isDirectory -> go(entry.path)
            isViewable(entry) -> media.view(nas, rows.filter(::isViewable), entry)
            entry.isSong && media.canPlay -> media.play(nas, rows.filter { it.isSong }, entry)
            ZipArchive.isZip(entry.name) -> archive.open(nas, entry)
            else -> openOutside(entry)
        }
    }

    /**
     * openOutside() - opens a file with the program the PC has for it; what is saved there goes back to the NAS
     * @param entry the file
     *
     * Return: nothing.
     */
    fun openOutside(entry: RemoteEntry) {
        if (entry.extension == LAUNCHER_EXTENSION) {
            notice = Notice(LAUNCHER_REFUSED)
            return
        }
        media.pause()
        val nas = fs ?: return
        val sessions = edits ?: return
        jobs.add("Apertura di «${entry.name}»", onDone = {}) { listener ->
            val current = nas.stat(entry.share, entry.path) ?: entry
            val transfers = LocalTransfers(nas, listener)
            // the watcher of the open files waits: both change the list of sessions
            val local = runBlocking {
                editsTurn.withLock { sessions.open(current) { transfers.downloadFile(current, it) } }
            }
            launchFile(local)
        }
    }

    /**
     * openFromArchive() - takes a file out of the archive on the screen and opens it with the program of the PC
     * @param item the file
     *
     * It is a copy: what is changed there goes neither into the archive nor to the NAS.
     *
     * Return: nothing.
     */
    fun openFromArchive(item: ZipArchive.Entry) {
        val nas = fs ?: return
        val zip = archive.entry ?: return
        if (RemotePath.extension(item.name) == LAUNCHER_EXTENSION) {
            notice = Notice(LAUNCHER_REFUSED)
            return
        }
        jobs.add("Apertura di «${item.name}»", onDone = {}) { listener ->
            // a folder of its own: two archives may hold files with the same name
            val dir = PrivateFiles.makeDir(File(PrivateFiles.makeDir(extractedDir), UUID.randomUUID().toString()))
            val local = File(dir, item.name)
            nas.openRandom(zip.share, zip.path).use { reader ->
                LocalTransfers.save(ZipArchive.read(reader).open(item), local) { listener.onProgress(item.name, it, item.size) }
            }
            launchFile(local)
        }
    }

    /**
     * extractFromArchive() - extracts part of the archive on the screen next to it, on the NAS
     * @param item a file or folder of the archive, or null for everything, into a new folder named after it
     *
     * Return: nothing.
     */
    fun extractFromArchive(item: ZipArchive.Entry?) {
        val nas = fs ?: return
        val zip = archive.entry ?: return
        val toShare = zip.share
        val folder = RemotePath.parent(zip.path)
        val base = if (item == null) "" else RemotePath.parent(item.path)
        val name = item?.name ?: zip.name.substringBeforeLast('.').ifEmpty { zip.name }
        val toDir = if (item == null) RemotePath.child(folder, name) else folder
        askClashes(nas, toShare, folder, listOf(name)) { conflict ->
            val log = TransferLog()
            jobs.add("Estrazione di «$name»", onDone = ::refresh) { listener ->
                nas.openRandom(toShare, zip.path).use { reader ->
                    val content = ZipArchive.read(reader)
                    if (item == null && nas.stat(toShare, toDir) == null) nas.createDirectory(toShare, toDir)
                    ZipExtract.extract(
                        nas, content, content.filesUnder(item?.path.orEmpty()), base, toShare, toDir, conflict, log,
                        listener::onProgress,
                    )
                }
                scope.launch { notice = Notice("Estratto in ${NasShares.display(toShare, toDir)}") }
            }
        }
    }

    /**
     * readPhoto() - reads a photo for the viewer
     * @param entry the photo
     *
     * Context: blocking, unlike the other functions: called on an IO thread.
     * Return: the picture, to be closed by the caller; throws when it cannot be read.
     */
    fun readPhoto(entry: RemoteEntry): Image = PhotoFile.load(fs ?: throw NasException("NAS non collegato"), entry)

    /**
     * discardViewed() - moves the file shown by the viewer to the bin, and shows the next one
     *
     * Return: nothing.
     */
    fun discardViewed() {
        val entry = media.viewed ?: return
        click(entry, isCtrl = false, isShift = false)
        media.dropPage()
        discardSelection()
    }

    private suspend fun syncEdits() {
        val nas = fs ?: return
        val report = editsTurn.withLock {
            val sessions = edits ?: return
            io { sessions.sync(nas) }
        }
        if (report.sent.isNotEmpty()) notice = Notice("Modifiche salvate sul NAS: ${report.sent.joinToString()}")
        report.notes.firstOrNull()?.let { notice = Notice(it) }
        if (report.sent.isNotEmpty()) refresh()
    }

    /**
     * createFolder() - makes a folder in the one shown
     * @param name its name, already checked
     *
     * Return: nothing.
     */
    fun createFolder(name: String) = act { nas ->
        val here = share ?: return@act
        val target = RemotePath.child(path, name)
        io { nas.createDirectory(here, target) }
        reload()
    }

    /**
     * rename() - gives an element another name, never one already taken
     * @param entry the element
     * @param name the new name, already checked
     *
     * Return: nothing.
     */
    fun rename(entry: RemoteEntry, name: String) = act { nas ->
        io { nas.rename(entry.share, entry.path, RemotePath.child(RemotePath.parent(entry.path), name), replace = false) }
        reload()
    }

    /**
     * discardSelection() - moves the selected elements to the bin of their share
     *
     * Return: nothing; the message shown offers to undo.
     */
    fun discardSelection() {
        val items = selection
        if (items.isEmpty()) return
        act { nas ->
            val done = mutableListOf<FileTrash.Item>()
            try {
                io { items.forEach { done += FileTrash.discard(nas, it) } }
            } finally {
                if (done.isNotEmpty()) {
                    val what = if (done.size == 1) "«${done[0].entry.name}»" else "${done.size} elementi"
                    notice = Notice("$what nel cestino") { restore(done) }
                    dropFound(done.map { it.original })
                }
                refresh()
            }
        }
    }

    /* Takes what went to the bin off the results of a search, with what was inside it. */
    private fun dropFound(gone: List<String>) {
        fun isGone(path: String) = gone.any { path == it || path.startsWith("$it/") }
        found = found?.filterNot { isGone(it.path) }
        selected = selected.filterNotTo(HashSet(), ::isGone)
    }

    /**
     * restore() - puts elements of the bin back where they were
     * @param items the elements
     *
     * Return: nothing.
     */
    fun restore(items: List<FileTrash.Item>) = act { nas ->
        try {
            io { items.forEach { FileTrash.restore(nas, it) } }
        } finally {
            reload()
            refreshTrash(nas)
        }
    }

    /**
     * deleteForGood() - deletes elements of the bin, with no way back
     * @param items the elements
     *
     * Return: nothing.
     */
    fun deleteForGood(items: List<FileTrash.Item>) = act { nas ->
        try {
            io { items.forEach { FileTrash.delete(nas, it) } }
        } finally {
            refreshTrash(nas)
        }
    }

    /**
     * openTrash() - shows the bin of the share, without what is older than 30 days: that is deleted now
     *
     * Return: nothing.
     */
    fun openTrash() {
        val here = share ?: return
        dialog = Dialog.Trash(here, null)
        act { nas ->
            io { FileTrash.purge(nas, here) }
            refreshTrash(nas)
        }
    }

    private suspend fun refreshTrash(nas: NasFileSystem) {
        val open = dialog as? Dialog.Trash ?: return
        val items = io { FileTrash.contents(nas, open.share) }
        if (dialog is Dialog.Trash) dialog = open.copy(items = items)
    }

    /**
     * copySelection() - puts the selected elements aside for Paste
     * @param isMove they leave their folder
     *
     * Return: nothing.
     */
    fun copySelection(isMove: Boolean) {
        if (selection.isNotEmpty()) clip = Clip(selection, isMove)
    }

    /**
     * paste() - copies or moves here what was put aside
     *
     * Return: nothing.
     */
    fun paste() {
        val nas = fs ?: return
        val what = clip ?: return
        val toShare = share ?: return
        val toDir = path
        // in its own folder a copy gets a number without asking, and a move has nothing to do
        val isHere = what.items.all { it.share == toShare && RemotePath.parent(it.path) == toDir }
        if (isHere && what.isMove) return
        askClashes(nas, toShare, toDir, if (isHere) emptyList() else what.items.map { it.name }) { conflict ->
            if (what.isMove) {
                // asked twice before the first answer: the second one has nothing left to move
                if (clip !== what) return@askClashes
                clip = null
            }
            val log = TransferLog()
            val verb = if (what.isMove) "Spostamento" else "Copia"
            jobs.add("$verb di ${describe(what.items.map { it.name })}", onDone = ::refresh) { listener ->
                for (item in what.items) {
                    if (what.isMove) Transfers.move(nas, item, toShare, toDir, listener, conflict, log)
                    else Transfers.copy(nas, item, toShare, toDir, listener, conflict, log)
                }
            }
        }
    }

    /**
     * upload() - sends files and folders of the PC into the folder shown
     * @param files the files and folders
     *
     * Return: nothing.
     */
    fun upload(files: List<File>) {
        val nas = fs ?: return
        val toShare = share ?: return
        val toDir = path
        if (files.isEmpty()) return
        askClashes(nas, toShare, toDir, files.map { it.name }) { conflict ->
            val log = TransferLog()
            var leftOut = emptyList<File>()
            val onDone = {
                refresh()
                if (leftOut.isNotEmpty()) notice = Notice("Non caricati (nome vietato dal NAS, collegamento o file speciale): ${describe(leftOut.map { it.name })}")
            }
            jobs.add("Caricamento di ${describe(files.map { it.name })}", onDone) { listener ->
                leftOut = LocalTransfers(nas, listener).upload(files, toShare, toDir, conflict, log)
            }
        }
    }

    /**
     * download() - saves the selected elements into a folder of the PC
     * @param dir the folder
     *
     * Return: nothing.
     */
    fun download(dir: File) {
        val nas = fs ?: return
        val items = selection
        if (items.isEmpty()) return
        val log = TransferLog()
        jobs.add("Download di ${describe(items.map { it.name })}", onDone = {}) { listener ->
            LocalTransfers(nas, listener).download(items, dir, log)
            scope.launch { notice = Notice("Salvato in $dir") }
        }
    }

    /* Runs [go] at once when no name is taken, otherwise after the user chose what to do. */
    private fun askClashes(nas: NasFileSystem, toShare: String, toDir: String, names: List<String>, go: (Conflict) -> Unit) = act {
        val taken = if (names.isEmpty()) emptySet() else io { nas.list(toShare, toDir) }.mapTo(HashSet()) { it.name.lowercase() }
        val clashes = names.filter { it.lowercase() in taken }
        if (clashes.isEmpty()) go(Conflict.KeepBoth) else dialog = Dialog.Clash(clashes, go)
    }

    private fun describe(names: List<String>): String = if (names.size == 1) "«${names[0]}»" else "${names.size} elementi"

    /* Runs a quick action on the NAS; an error becomes a message. */
    private fun act(block: suspend (NasFileSystem) -> Unit) {
        val nas = fs ?: return
        scope.launch {
            try {
                block(nas)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = Notice(e.readable())
            }
        }
    }

    private suspend fun <T> io(block: () -> T): T = runInterruptible(Dispatchers.IO, block)
}

/* Connects for real; returns the file system and the identity of the NAS. */
private fun connectSmb(server: NasServer): Pair<NasFileSystem, String> {
    val fs = SmbNasFileSystem(server)
    try {
        fs.connect()
    } catch (e: Exception) {
        fs.close()
        throw e
    }
    return fs to fs.serverId
}

/* Opens a file with the program the desktop has for it. */
private fun xdgOpen(file: File) {
    ProcessBuilder("xdg-open", file.absolutePath).cleanEnvironment()
        .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
}
