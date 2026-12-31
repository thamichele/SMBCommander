/*
 * PhoneCopies.kt - copies of NAS files opened, edited or shared by other apps
 *
 * Downloads a checked copy into a private folder, hands it to the other app and brings the changes back to the NAS.
 * Which version wins is decided by EditSync and, when both changed, by the user.
 *
 * Version: 1.31.4
 */
package io.github.thamichele.smbcommander.ui

import io.github.thamichele.smbcommander.SmbCommanderApp
import io.github.thamichele.smbcommander.core.EditSession
import io.github.thamichele.smbcommander.core.EditSync
import io.github.thamichele.smbcommander.core.Integrity
import io.github.thamichele.smbcommander.core.NasFileSystem
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.core.RemotePath
import io.github.thamichele.smbcommander.core.SyncDecision
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The copies on the phone; [onUploaded] is told the share and folder of each file put back on the NAS. */
class PhoneCopies(
    private val app: SmbCommanderApp,
    private val tasks: ScreenTasks,
    private val onUploaded: (share: String, dir: String) -> Unit,
) {

    private val repo = app.repository
    private val sessions = app.editSessions
    private val syncMutex = Mutex()

    private val _prompt = MutableStateFlow<SyncPrompt?>(null)

    /** The changed file the user must decide about; null when there is none. */
    val prompt: StateFlow<SyncPrompt?> = _prompt.asStateFlow()

    /**
     * open() - downloads a file and asks the screen to open it in another app
     * @param entry the file
     * @param edit true when the other app may change it
     *
     * The copy is tracked: when the user comes back and it changed, [sync] puts it back on the NAS.
     *
     * Context: launches a coroutine.
     * Return: the job of the download.
     */
    fun open(entry: RemoteEntry, edit: Boolean): Job = tasks.launch {
        val id = UUID.randomUUID().toString()
        val dir = File(app.cacheDir, "$EDIT_DIR/$id")
        downloadInto(dir) {
            val session = repo.io { fs ->
                dir.mkdirs()
                val local = File(dir, entry.name)
                val hash = download(fs, entry, local, "Apro ${entry.name}")
                val remote = fs.stat(entry.share, entry.path) ?: entry
                EditSession(
                    id = id,
                    share = entry.share,
                    path = entry.path,
                    localFile = local,
                    baseHash = hash,
                    remoteSize = remote.size,
                    remoteModified = remote.modified,
                    openedAt = System.currentTimeMillis(),
                )
            }
            sessions.put(session)
            tasks.send(UiEvent.OpenFile(session.localFile, entry.name, edit))
        }
    }

    /**
     * share() - hands files of the NAS to the share sheet of Android
     * @param entries the files; folders are left out, and the user is told
     *
     * Context: launches a coroutine.
     * Return: the job of the downloads.
     */
    fun share(entries: List<RemoteEntry>): Job = tasks.launch {
        val files = entries.filter { !it.isDirectory }
        if (files.isEmpty()) return@launch
        if (files.size < entries.size) tasks.message("Le cartelle non si possono condividere: condivido solo i file")
        val dir = app.shareCache.newFolder()
        downloadInto(dir) {
            val copies = repo.io { fs ->
                val used = HashSet<String>()
                files.mapIndexed { i, entry ->
                    // two files with the same name from different folders: the second becomes "name (2).ext"
                    val local = File(dir, uniqueName(entry.name, used))
                    val label = if (files.size == 1) "Preparo ${entry.name}" else "Preparo ${i + 1} di ${files.size}: ${entry.name}"
                    download(fs, entry, local, label)
                    local
                }
            }
            app.shareCache.scheduleCleanup()
            tasks.send(UiEvent.Share(copies))
        }
    }

    /* Private: runs a download; whatever stops it, no partial copy stays in [dir] and the progress bar goes away. */
    private suspend fun downloadInto(dir: File, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        } finally {
            tasks.hideProgress()
        }
    }

    /* Private: downloads [entry] into [local] and reads it back; returns its hash, or fails when the copy differs. */
    private fun download(fs: NasFileSystem, entry: RemoteEntry, local: File, label: String): String {
        val sent = local.outputStream().use { Integrity.download(fs, entry.share, entry.path, it, tasks.progress(label)) }
        if (EditSync.sha256(local) != sent) throw Integrity.mismatch(entry.name, "la copia sul telefono è diversa")
        return sent
    }

    private fun uniqueName(name: String, used: MutableSet<String>): String {
        if (used.add(name.lowercase())) return name
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        return generateSequence(2) { it + 1 }
            .map { n -> name.substring(0, dot) + " ($n)" + name.substring(dot) }
            .first { used.add(it.lowercase()) }
    }

    /**
     * forget() - drops a copy no app could open
     * @param file the copy
     *
     * Return: nothing.
     */
    fun forget(file: File) {
        sessions.all().firstOrNull { it.localFile == file }?.let(sessions::remove)
    }

    /**
     * sync() - puts the files edited in other apps back on the NAS
     *
     * A file that also changed on the NAS meanwhile is asked about in [prompt], and the others wait for the answer.
     *
     * Context: launches a coroutine; one run at a time.
     * Return: nothing.
     */
    fun sync() {
        if (!repo.isConfigured || _prompt.value != null) return
        tasks.launch {
            syncMutex.withLock {
                for (session in sessions.all()) {
                    val question = try {
                        syncOne(session)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        tasks.message("Non riesco a salvare «${RemotePath.name(session.path)}» sul NAS: ${e.readable()}")
                        null
                    }
                    if (question != null) {
                        _prompt.value = question
                        return@withLock
                    }
                }
            }
        }
    }

    /* Private: brings one file back when it changed; returns the question for the user when it cannot decide alone. */
    private suspend fun syncOne(session: EditSession): SyncPrompt? {
        if (!session.localFile.exists()) {
            sessions.remove(session)
            return null
        }
        val hash = withContext(Dispatchers.IO) { EditSync.sha256(session.localFile) }
        val remote = repo.io { it.stat(session.share, session.path) }
        when (EditSync.decide(session, hash, remote)) {
            SyncDecision.Unchanged ->
                if (System.currentTimeMillis() - session.openedAt > KEEP_UNCHANGED_MS) sessions.remove(session)
            SyncDecision.Upload -> {
                upload(session, session.path, hash)
                tasks.message("«${RemotePath.name(session.path)}» aggiornato sul NAS")
            }
            is SyncDecision.Conflict -> return SyncPrompt(session, remoteMissing = false)
            SyncDecision.RemoteMissing -> return SyncPrompt(session, remoteMissing = true)
        }
        return null
    }

    /**
     * overwrite() - answer to [prompt]: replaces the NAS version with the phone's
     *
     * Return: nothing.
     */
    fun overwrite() = answer { session ->
        upload(session, session.path, null)
        tasks.message("«${RemotePath.name(session.path)}» sovrascritto sul NAS")
    }

    /**
     * keepBoth() - answer to [prompt]: the phone's version goes next to the original as a copy
     *
     * Return: nothing.
     */
    fun keepBoth() = answer { session ->
        val copy = repo.io { EditSync.freeCopyPath(it, session.share, session.path, "dal telefono") }
        upload(session, copy, null)
        tasks.message("Salvato come «${RemotePath.name(copy)}»")
    }

    /**
     * discard() - answer to [prompt]: throws the phone's changes away
     *
     * Return: nothing.
     */
    fun discard() = answer { session ->
        sessions.remove(session)
        tasks.message("Modifiche del telefono scartate")
    }

    private fun answer(action: suspend (EditSession) -> Unit) {
        val asked = _prompt.value ?: return
        _prompt.value = null
        tasks.launch(onError = { tasks.message(it.readable()); sync() }) {
            action(asked.session)
            sync()
        }
    }

    /* Private: uploads the edited copy to [target] and makes that the new agreed version of the session. */
    private suspend fun upload(session: EditSession, target: String, knownHash: String?) {
        val label = "Salvo ${RemotePath.name(target)} sul NAS"
        try {
            val hash = knownHash ?: withContext(Dispatchers.IO) { EditSync.sha256(session.localFile) }
            val result = repo.io { EditSync.safeOverwrite(it, session.share, target, session.localFile, tasks.progress(label)) }
            sessions.put(
                session.copy(
                    path = target,
                    baseHash = hash,
                    remoteSize = result.size,
                    remoteModified = result.modified,
                    openedAt = System.currentTimeMillis(),
                )
            )
        } finally {
            tasks.hideProgress()
        }
        onUploaded(session.share, RemotePath.parent(target))
    }

    companion object {
        /** Folder of the cache with the copies opened in other apps. */
        const val EDIT_DIR = "edit"
        /** Unchanged copies are forgotten after a week: the editor is long closed by then. */
        private const val KEEP_UNCHANGED_MS = 7L * 24 * 60 * 60 * 1000
    }
}
